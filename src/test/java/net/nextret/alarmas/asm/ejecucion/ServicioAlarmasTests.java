package net.nextret.alarmas.asm.ejecucion;

import com.google.gson.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.nextret.alarmas.asm.configuracion.*;
import net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader;
import net.nextret.alarmas.asm.notificaciones.webhook.DespachadorWebhook;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal;
import net.nextret.alarmas.asm.reportes.ReporteServicio;

/** Integracion completa sin servicios externos, SQL ni notificaciones reales. */
public final class ServicioAlarmasTests {
    private static int checks;
    private static void check(boolean v,String nombre){checks++;if(!v)throw new AssertionError(nombre);}
    private static final Instant T=Instant.parse("2026-12-14T10:00:00Z");
    private static JsonObject hit(String id,Instant fecha,int error) {
        JsonObject s=new JsonObject();s.addProperty("@timestamp",fecha.toString());s.addProperty("id",id);s.addProperty("idTest",100031);s.addProperty("idPaso",5);s.addProperty("idRobot",21);s.addProperty("idGrupTest",575);s.addProperty("idError",error);s.addProperty("technology","MASM");s.addProperty("type","Result");s.addProperty("onDemand",false);s.addProperty("nombreTest","BETA_iPhone17_<demo>");s.addProperty("nombreRobot","RobotBeta21");s.addProperty("nombrePaso","5 - Login");s.addProperty("errorMsg","Error de muestra");
        JsonObject h=new JsonObject();h.addProperty("_index",".ds-itnow-asm-2026.12.14-000001");h.addProperty("_id",id);h.add("_source",s);return h;
    }
    static class Elastic implements ElasticWindowReader.Transport {
        final List<JsonObject> datos=new ArrayList<JsonObject>();boolean fallar;
        public JsonObject request(java.net.URL nodo,String ruta,String metodo,JsonObject cuerpo) {
            JsonObject r=new JsonObject();
            if(ruta.contains("/_pit?")){r.addProperty("id","PIT_LOCAL");JsonObject sh=new JsonObject();sh.addProperty("total",1);sh.addProperty("successful",1);sh.addProperty("failed",0);r.add("_shards",sh);return r;}
            if(metodo.equals("DELETE")){r.addProperty("succeeded",true);return r;}
            JsonObject rango=cuerpo.getAsJsonObject("query").getAsJsonObject("bool").getAsJsonArray("filter").get(0).getAsJsonObject().getAsJsonObject("range").getAsJsonObject("@timestamp");
            Instant desde=Instant.parse(rango.get("gte").getAsString()),hasta=Instant.parse(rango.get("lt").getAsString());
            List<JsonObject> seleccion=new ArrayList<JsonObject>();for(JsonObject h:datos){Instant f=Instant.parse(h.getAsJsonObject("_source").get("@timestamp").getAsString());if(!f.isBefore(desde)&&f.isBefore(hasta))seleccion.add(h);}
            if(fallar && cuerpo.has("search_after"))throw new IllegalArgumentException("FALLO_PAGINA_SIMULADO");
            r.addProperty("timed_out",false);JsonObject sh=new JsonObject();sh.addProperty("total",1);sh.addProperty("successful",1);sh.addProperty("failed",0);r.add("_shards",sh);
            JsonObject hits=new JsonObject(),total=new JsonObject();total.addProperty("relation","eq");total.addProperty("value",seleccion.size());hits.add("total",total);JsonArray lote=new JsonArray();
            int offset=cuerpo.has("search_after")?cuerpo.getAsJsonArray("search_after").get(1).getAsInt()+1:0;
            for(int i=offset;i<seleccion.size()&&i<offset+cuerpo.get("size").getAsInt();i++){JsonObject h=seleccion.get(i).deepCopy();JsonArray sort=new JsonArray();sort.add(h.getAsJsonObject("_source").get("@timestamp"));sort.add(i);h.add("sort",sort);lote.add(h);}
            hits.add("hits",lote);r.add("hits",hits);return r;
        }
    }
    public static void main(String[] args)throws Exception {
        Path raiz=Files.createTempDirectory("asm-servicio-");
        try {
            Properties p=new Properties();p.setProperty("elastic.nodes","https://elastic.example.invalid:9200");p.setProperty("state.directory",raiz.resolve("estado").toString());p.setProperty("report.directory",raiz.resolve("reportes").toString());p.setProperty("sql.directory",raiz.resolve("sql").toString());p.setProperty("webhook.url","http://127.0.0.1:9999/");p.setProperty("report.pageSize","1");
            ConfiguracionServicio cfg=new ConfiguracionServicio(p);Elastic elastic=new Elastic();elastic.datos.add(hit("a",T.minusSeconds(90),19));elastic.datos.add(hit("b",T.minusSeconds(60),999));
            AtomicInteger enviados=new AtomicInteger();List<String> tipos=new ArrayList<String>();
            DespachadorWebhook webhook=new DespachadorWebhook(aviso->{enviados.incrementAndGet();tipos.add(aviso.getAsJsonObject("cuerpo").toString());return 202;},100);
            ReporteServicio reporte=new ReporteServicio(cfg.reportes);
            try(AlmacenEstadoLocal a=AlmacenEstadoLocal.abrir(cfg.estado,cfg.identidad())) {
                ServicioAlarmas servicio=new ServicioAlarmas(cfg,a,elastic,webhook,reporte,()->true);servicio.inicial(1,false,true,T);
                check(a.estado().get("fase").getAsString().equals("SINCRONIZANDO"),"00 pendiente sincronizar");check(enviados.get()==0,"00 N no envia");check(a.activas().size()==1,"Una activa");check(a.activas().get(0).getAsJsonObject().getAsJsonObject("alarma").get("state").getAsString().equals("DOWN"),"Tolerancia 2 produce DOWN");
                check(a.activas().get(0).getAsJsonObject().getAsJsonObject("alarma").get("counter").getAsInt()==2,"Errores 19 y desconocido cuentan");
                try{servicio.inicial(1,true,true,T);throw new AssertionError("00 no rechazo estado");}catch(IllegalStateException esperado){checks++;}
                try{servicio.inicial(241,true,true,T);throw new AssertionError("Horas no valido");}catch(IllegalArgumentException esperado){checks++;}
            }
            try(AlmacenEstadoLocal a=AlmacenEstadoLocal.abrir(cfg.estado,cfg.identidad())) {
                ServicioAlarmas servicio=new ServicioAlarmas(cfg,a,elastic,webhook,reporte,()->true);servicio.prepararContinuo();check(enviados.get()==1,"01 sincroniza solo DOWN actual");check(tipos.get(0).contains("\"Severity\":\"5\""),"Webhook sincronizado DOWN severidad 5");
                servicio.prepararContinuo();check(enviados.get()==1,"Sincronizacion idempotente");
                elastic.datos.add(hit("c",T.plusSeconds(30),0));servicio.continuo(T.plusSeconds(120));
                check(enviados.get()==2,"Recuperacion enviada");check(a.activas().size()==0,"Recuperacion cierra");check(a.estado().get("resultadosProcesados").getAsLong()==3,"Solapamiento sin duplicados");check(a.estado().get("incidenciasCerradas").getAsInt()==1,"Historico cerrado");
                servicio.continuo(T.plusSeconds(180));check(enviados.get()==2,"No repite eventos por solapamiento");
                String html=new String(Files.readAllBytes(reporte.carpeta.resolve("resumen-ejecucion.html")),StandardCharsets.UTF_8);
                check(html.contains("&lt;demo&gt;"),"HTML escapado");check(!html.contains("BETA_iPhone17_<demo>"),"Sin inyeccion HTML");
                check(Files.size(reporte.carpeta.resolve("intentos-webhook.jsonl"))>0,"Auditoria webhook");
                try(java.util.stream.Stream<Path> files=Files.list(cfg.sql)){check(files.anyMatch(f->f.toString().endsWith(".sql")),"SQL generado sin conexion");}
            }
            // 0 significa exactamente 120 segundos, con un unico SQL al terminar 00.
            p.setProperty("state.directory",raiz.resolve("cero").toString());p.setProperty("sql.directory",raiz.resolve("sql-cero").toString());cfg=new ConfiguracionServicio(p);
            elastic.datos.add(0,hit("antiguo",T.minusSeconds(121),19));elastic.datos.add(hit("repetido",T.minusSeconds(20),19));
            try(AlmacenEstadoLocal a=AlmacenEstadoLocal.abrir(cfg.estado,cfg.identidad())) {
                ServicioAlarmas servicio=new ServicioAlarmas(cfg,a,elastic,webhook,reporte,()->true);servicio.inicial(0,false,true,T);
                check(a.estado().getAsJsonObject("cargaInicial").get("desdeUtc").getAsString().equals(T.minusSeconds(120).toString()),"0 horas usa 120 segundos exactos");
                check(a.estado().get("resultadosProcesados").getAsInt()==3,"No procesa resultado anterior al tramo de 120 segundos");
                java.nio.file.Path vistas=a.generarVistas();JsonArray eventos=JsonParser.parseString(new String(Files.readAllBytes(vistas.resolve("AlarmasActivasEventos.json")),StandardCharsets.UTF_8)).getAsJsonArray();
                check(eventos.size()==2,"Vista SQL de eventos excluye repetidos");
                check(a.activas().get(0).getAsJsonObject().getAsJsonObject("alarma").get("counter").getAsInt()==3,"Repetido actualiza contador local");
                try(java.util.stream.Stream<Path> files=Files.list(cfg.sql)){check(files.filter(f->f.toString().endsWith(".sql")).count()==1,"Un solo script al finalizar 00");}
            }
            elastic.datos.remove(0);elastic.datos.remove(elastic.datos.size()-1);
            // Vuelve a la configuracion original para probar la carga interrumpida.
            p.setProperty("sql.directory",raiz.resolve("sql").toString());
            // Prefix committed before a page failure, then reopen and finish original 00 N.
            p.setProperty("state.directory",raiz.resolve("interrumpido").toString());cfg=new ConfiguracionServicio(p);elastic.fallar=true;
            try(AlmacenEstadoLocal a=AlmacenEstadoLocal.abrir(cfg.estado,cfg.identidad())) {
                ServicioAlarmas servicio=new ServicioAlarmas(cfg,a,elastic,webhook,reporte,()->true);
                try{servicio.inicial(1,false,false,T);throw new AssertionError("Fallo no propagado");}catch(IllegalArgumentException esperado){checks++;}
                check(a.cargaPendiente()!=null,"Rango inicial recuperable");check(a.estado().get("limiteCompletadoUtc").isJsonNull(),"Pagina fallida no confirma ventana");check(a.estado().get("resultadosProcesados").getAsInt()==1,"Prefijo duradero");
            }
            elastic.fallar=false;
            try(AlmacenEstadoLocal a=AlmacenEstadoLocal.abrir(cfg.estado,cfg.identidad())) {
                ServicioAlarmas servicio=new ServicioAlarmas(cfg,a,elastic,webhook,reporte,()->true);int antes=enviados.get();servicio.terminarCarga();check(enviados.get()==antes,"Reinicio respeta N");check(a.estado().get("resultadosProcesados").getAsInt()==2,"Prefijo sin duplicar");servicio.prepararContinuo();check(enviados.get()==antes+1,"Sincroniza al terminar carga retomada");
            }
            // Failed notification remains queued across restart; a different dispatcher retries it.
            try(AlmacenEstadoLocal a=AlmacenEstadoLocal.abrir(cfg.estado,cfg.identidad())) {
                elastic.datos.add(hit("d",T.plusSeconds(90),0));
                ServicioAlarmas servicio=new ServicioAlarmas(cfg,a,elastic,new DespachadorWebhook(aviso->503,100),reporte,()->true);servicio.continuo(T.plusSeconds(180));check(a.estado().get("avisosPendientes").getAsInt()==1,"HTTP 503 queda pendiente");
            }
            try(AlmacenEstadoLocal a=AlmacenEstadoLocal.abrir(cfg.estado,cfg.identidad())) {webhook.despachar(a);check(a.estado().get("avisosPendientes").getAsInt()==0,"Reintento tras reinicio");}
            System.out.println("ServicioAlarmasTests OK: "+checks+" comprobaciones; sin servicios externos");
        } finally {try(java.util.stream.Stream<Path> all=Files.walk(raiz)){for(Path f:(Iterable<Path>)all.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(f);}}
    }
}
