package asm;

import net.nextret.alarmas.asm.dominio.Model;

import net.nextret.alarmas.asm.dominio.Model.*;
import com.google.gson.*;
import java.time.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.net.*;
import java.sql.*;

public final class PollingTests {
    static int checks;static void check(boolean b,String text){checks++;if(!b)throw new AssertionError(text);}
    static Properties properties(){Properties p=new Properties();p.setProperty("elastic.nodes","https://localhost:9200");p.setProperty("engine.toleranciaError","2");p.setProperty("engine.toleranciaUp","1");p.setProperty("report.pageSize","1");PeriodicMasmApp.configure(p);return p;}
    static Event event(int n,boolean ok) {
        Event e=new Event();e.client=1;e.test=100;e.step=3;e.robot=2;e.error=ok?0:19;e.ok=ok;e.group=1050;e.technology="MASM";
        e.index=".ds-itnow-asm-2026.12.09-000001";e.documentId="doc-"+n;e.resultId="resultado-"+n;e.key=Model.hex(Model.digest(PeriodicMasmApp.SOURCE,e.index,e.documentId));e.time=Instant.parse("2026-12-10T12:00:00Z").plusSeconds(n*60);
        e.testName="BETA_MOB_AQX_Android_Pixel9_r2";e.stepName="Paso <script>";e.robotName="RobotMasmBeta02";e.errorText=ok?null:"Error";
        JsonObject s=new JsonObject();s.addProperty("id",e.resultId);s.addProperty("idTest",e.test);s.addProperty("idPaso",e.step);s.addProperty("idRobot",e.robot);s.addProperty("idError",e.error);s.addProperty("idGrupTest",e.group);s.addProperty("technology",e.technology);s.addProperty("type","Result");s.addProperty("@timestamp",e.time.toString());
        s.addProperty("nombreTest",e.testName);s.addProperty("nombrePaso",e.stepName);s.addProperty("nombreRobot",e.robotName);s.addProperty("errorMsg",e.errorText);s.addProperty("pathReport","reporte.html");s.addProperty("pathLog","paso.log");s.addProperty("urlFailed","archivo.zip");s.addProperty("browser","CHROME");e.source=s;return e;
    }
    static JsonObject hit(Event e){JsonObject h=new JsonObject();h.addProperty("_index",e.index);h.addProperty("_id",e.documentId);h.add("_source",e.source.deepCopy());h.getAsJsonObject("_source").addProperty("@timestamp",e.time.toString());JsonArray sort=new JsonArray();sort.add(e.time.toString());sort.add(Integer.parseInt(e.documentId.substring(4)));h.add("sort",sort);return h;}
    static void mapping() {
        check("iPhone17".equals(TechnologyDetails.mobile("BETA_iphone17_r1")),"iPhone17 sin separador");check("iPhone14".equals(TechnologyDetails.mobile("BETA_Iphone_14_r1")),"iPhone con separador");
        check("iPhone17 Pro Max".equals(TechnologyDetails.mobile("BETA_iPhone17ProMax_r1")),"Variante Pro Max");check("Pixel9".equals(TechnologyDetails.mobile("BETA_Android_Pixel9_r2")),"Pixel9");
        check("Pixel9 Pro XL".equals(TechnologyDetails.mobile("BETA_Pixel9_Pro_XL_r1")),"Variante Pixel");check(TechnologyDetails.mobile("BETA_Android_Desconocido")==null,"No inventar modelo");check(TechnologyDetails.mobile("BETA_iPhone17_Pixel9")==null,"No elegir arbitrariamente entre dos modelos");
        Map<String,Object> m=TechnologyDetails.map(event(1,false));check(m.get("UrlFailed")==null && m.get("Browser")==null,"No llenar campos Selenium con resultados MASM");check("reporte.html".equals(m.get("PathReport")) && "paso.log".equals(m.get("PathLog")),"Campos MASM report/log directos");
        Event selenium=event(1,false);selenium.technology="SELENIUM";m=TechnologyDetails.map(selenium);check("archivo.zip".equals(m.get("UrlFailed")) && "CHROME".equals(m.get("Browser")) && m.get("Movil")==null,"Campos Selenium literales y movil NULL");
    }
    static void transactions() throws Exception {
        JdbcMemory memory=new JdbcMemory();try(JdbcStore db=new JdbcStore(properties(),memory.connection(),false)) {
            db.acquirePollingLease();Event first=event(1,false);ProcessResult warning=db.processDetailed(first);int id=warning.incidenceId;
            check("WARNING".equals(warning.action) && memory.committed.active.size()==1,"Crear activa WARNING");check(memory.committed.events.size()==1 && memory.committed.receipts.size()==1,"Estado, evento y recibo confirmados");
            check("Pixel9".equals(memory.committed.details.get(id).get("Movil")) && memory.committed.details.get(id).get("UrlFailed")==null,"Persistir mapeo tecnologico confirmado");
            check(db.process(first).equals("DUPLICADO") && memory.committed.events.size()==1,"Relectura no duplica contador/eventos");
            check(db.processDetailed(event(2,false)).action.equals("DOWN"),"Segundo fallo DOWN");db.process(event(3,false));check(memory.committed.active.get(id).get("EjecucionesConsecutivas").equals(3) && memory.committed.events.size()==3,"Persistir fallos repetidos e historial activo");
            memory.failReceipt=true;boolean failed=false;try{db.process(event(4,false));}catch(SQLException e){failed=true;}
            check(failed && memory.committed.active.get(id).get("EjecucionesConsecutivas").equals(3) && memory.committed.events.size()==3 && memory.committed.receipts.size()==3,"Fallo de recibo revierte todos los cambios del documento");
            db.process(event(4,false));Event same=event(5,true);same.time=event(4,false).time;check(db.process(same).equals("AMBIGUO"),"Igual timestamp no recupera sin evidencia ordenada");
            Event late=event(6,true);late.time=event(4,false).time.minusSeconds(1);check(db.process(late).equals("TARDIO"),"Tardio no modifica estado");
            ProcessResult up=db.processDetailed(event(7,true));check(up.closed && up.counterAfter==1 && up.action.equals("RECUPERACION"),"UP con una recuperacion");
            check(memory.committed.active.isEmpty() && memory.committed.details.isEmpty() && memory.committed.events.isEmpty() && memory.committed.closed.size()==1,"Doble de trigger archiva y borra detalle/eventos");
            check(memory.committed.closed.get(id).get("TipoCierre").equals("RECUPERACION") && memory.committed.closed.get(id).get("FechaUpUtc")!=null,"Cerrada conserva metadatos de recuperacion");
            check(db.process(first).equals("DUPLICADO") && memory.committed.active.isEmpty(),"Fallo antiguo no reabre tras cierre");
            Instant until=Instant.parse("2026-12-10T12:10:00Z");db.completeWindow(until);check(until.equals(db.checkpoint()),"Checkpoint durable independiente del timestamp observado");
            failed=false;try{db.completeWindow(until.minusSeconds(60));}catch(SQLException e){failed=true;}check(failed && until.equals(db.checkpoint()),"No retroceder checkpoint");
            Event wrong=event(1,false);wrong.client=2;failed=false;try{db.process(wrong);}catch(SQLException e){failed=true;}check(failed,"No reasignar un recibo consolidado a otro cliente");
            check(memory.statements.stream().noneMatch(s->s.contains("AlarmasTest") || s.contains("AlarmasPerfil") || s.contains("AlarmasNotificacion")),"Sin leer perfiles/tolerancias ni tocar cola de envios");
        }
    }
    static final class Clock implements PollSchedule.Clock {long nanos;public long nanoTime(){return nanos;}public Instant utc(){return Instant.EPOCH.plusNanos(nanos);}public void sleep(long ms){nanos+=TimeUnit.MILLISECONDS.toNanos(ms);}}
    static void schedule()throws Exception {
        Clock c=new Clock();List<Long> starts=new ArrayList<Long>();PollSchedule.run(c,0,TimeUnit.HOURS.toNanos(2),TimeUnit.MINUTES.toNanos(2),running->{starts.add(c.nanos);check(running.getAsBoolean(),"Nunca iniciar despues del limite");});
        check(starts.size()==60 && starts.get(0)==0 && starts.get(59)==TimeUnit.MINUTES.toNanos(118),"Dos horas, lectura inmediata y cada dos minutos");
        Clock slow=new Clock();List<Long> slowStarts=new ArrayList<Long>();PollSchedule.run(slow,0,TimeUnit.MINUTES.toNanos(10),TimeUnit.MINUTES.toNanos(2),running->{slowStarts.add(slow.nanos);slow.nanos+=TimeUnit.MINUTES.toNanos(3);});
        check(slowStarts.equals(Arrays.asList(0L,TimeUnit.MINUTES.toNanos(4),TimeUnit.MINUTES.toNanos(8))),"Descartar turnos vencidos, sin ejecuciones simultaneas ni avalancha");
        Clock delayed=new Clock();delayed.nanos=TimeUnit.HOURS.toNanos(2);int[] count={0};PollSchedule.run(delayed,0,TimeUnit.HOURS.toNanos(2),TimeUnit.MINUTES.toNanos(2),r->count[0]++);check(count[0]==0,"Tiempo de autenticacion cuenta en las dos horas desde el arranque");
    }
    static final class Window implements ElasticWindowReader.Transport {
        final List<Event> docs;int page;int failPage=-1;String pit="p0";final Instant from,until;
        Window(Instant from,Instant until,Event... docs){this.from=from;this.until=until;this.docs=Arrays.asList(docs);}
        public ElasticConnectionTest.Reply request(URL n,String path,String method,JsonObject body) {
            if(path.contains("/_pit?"))return new ElasticConnectionTest.Reply(200,"{\"id\":\"p0\",\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}}");if(method.equals("DELETE"))return new ElasticConnectionTest.Reply(200,"{\"succeeded\":true}");
            JsonObject range=body.getAsJsonObject("query").getAsJsonObject("bool").getAsJsonArray("filter").get(0).getAsJsonObject().getAsJsonObject("range").getAsJsonObject("@timestamp");check(range.get("gte").getAsString().equals(from.toString()) && range.get("lt").getAsString().equals(until.toString()),"Ventana calculada desde checkpoint con solapamiento");
            if(page==failPage)return new ElasticConnectionTest.Reply(503,"");JsonArray batch=new JsonArray();if(page<docs.size())batch.add(hit(docs.get(page)));
            JsonObject data=new JsonObject(),r=new JsonObject(),total=new JsonObject(),shards=new JsonObject();if(page==0){total.addProperty("value",docs.size());total.addProperty("relation","eq");data.add("total",total);}data.add("hits",batch);r.add("hits",data);r.addProperty("timed_out",false);shards.addProperty("total",1);shards.addProperty("successful",1);shards.addProperty("failed",0);r.add("_shards",shards);r.addProperty("pit_id","p"+(++page));return new ElasticConnectionTest.Reply(200,r.toString());
        }
    }
    static void cycles()throws Exception {
        Properties p=properties();JdbcMemory memory=new JdbcMemory();Path temp=Files.createTempDirectory("asm-poll-report-");
        try(JdbcStore db=new JdbcStore(p,memory.connection(),false)) {
            db.acquirePollingLease();PollCycle.Store store=PollCycle.store(db);Instant base=Instant.parse("2026-12-10T12:00:00Z");Event a=event(1,false),b=event(5,false),c=event(6,false),up=event(7,true);c.time=base.plusSeconds(330);
            PollRunReport report=new PollRunReport(temp,base);
            JsonObject one=PollCycle.execute(p,store,new ElasticWindowReader(p,new Window(base,base.plusSeconds(240),a)),base.plusSeconds(240),()->true);report.cycle(one);
            check("COMPLETADA".equals(one.get("estado").getAsString()) && db.checkpoint().equals(base.plusSeconds(240)),"Primera lectura de cuatro minutos confirma checkpoint");
            Window broken=new Window(base,base.plusSeconds(360),a,b,c);broken.failPage=2;JsonObject two=PollCycle.execute(p,store,new ElasticWindowReader(p,broken),base.plusSeconds(360),()->true);report.cycle(two);
            check("FALLIDA".equals(two.get("estado").getAsString()) && db.checkpoint().equals(base.plusSeconds(240)),"Fallo de pagina conserva checkpoint previo");
            check(memory.committed.receipts.size()==2 && memory.committed.active.values().iterator().next().get("EjecucionesConsecutivas").equals(2),"Prefijo ya confirmado conserva recibos y DOWN");
            JsonObject three=PollCycle.execute(p,store,new ElasticWindowReader(p,new Window(base,base.plusSeconds(480),a,b,c,up)),base.plusSeconds(480),()->true);report.cycle(three);
            check(PollRunReport.count(three.getAsJsonObject("contadores"),"DUPLICADO")==2 && memory.committed.closed.size()==1 && memory.committed.active.isEmpty(),"Reintento omite prefijo, completa y recupera una vez");
            JsonObject four=PollCycle.execute(p,store,new ElasticWindowReader(p,new Window(base.plusSeconds(240),base.plusSeconds(600),b,c,up)),base.plusSeconds(600),()->true);report.cycle(four);
            check(PollRunReport.count(four.getAsJsonObject("contadores"),"DUPLICADO")==3 && db.checkpoint().equals(base.plusSeconds(600)),"Ventana normal de seis minutos: dos nuevos y cuatro solapados");
            report.finish("FINALIZADA_CON_OBSERVACIONES");report.save();check(Files.exists(report.directory.resolve("resumen-ejecucion.html")) && report.data.getAsJsonObject("totales").get("DUPLICADO").getAsInt()==6,"Reporte conserva actividad y duplicados por ejecucion");
            String html=new String(Files.readAllBytes(report.directory.resolve("resumen-ejecucion.html")),java.nio.charset.StandardCharsets.UTF_8);check(html.contains("FALLO_REPETIDO") && html.contains("RECUPERACION") && !html.contains("<script>"),"HTML conserva historial aun tras borrado de eventos por cierre y escapa texto");
            JsonObject incidence=report.data.getAsJsonArray("incidenciasObservadas").get(0).getAsJsonObject();
            check(report.data.getAsJsonArray("incidenciasObservadas").size()==1 && incidence.get("resultadosEnEnsayo").getAsInt()==4 && "RECUPERADA".equals(incidence.get("ultimoEstadoObservado").getAsString()),"Resumen agrupa historial entre ciclos sin contar duplicados");
            check(report.data.getAsJsonObject("totales").get("nuevosProcesados").getAsInt()==4 && html.contains("Paso &lt;script&gt;") && html.contains("Error 19"),"Total nuevos y evidencia de paso/error visibles con escape HTML");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(temp)){for(Path path:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.delete(path);}}
    }
    static void deadline()throws Exception {
        Properties p=properties();JdbcMemory memory=new JdbcMemory();Instant base=Instant.parse("2026-12-10T12:00:00Z");
        try(JdbcStore db=new JdbcStore(p,memory.connection(),false)) {
            db.acquirePollingLease();JsonObject result=PollCycle.execute(p,PollCycle.store(db),new ElasticWindowReader(p,new Window(base,base.plusSeconds(240),event(1,false),event(2,false))),base.plusSeconds(240),()->memory.committed.receipts.isEmpty());
            check("DETENIDA_POR_DURACION".equals(result.get("estado").getAsString()) && db.checkpoint()==null,"Limite de duracion no confirma una ventana parcial");
            check(memory.committed.receipts.size()==1 && memory.committed.active.values().iterator().next().get("EjecucionesConsecutivas").equals(1),"Al vencer duracion conserva solo prefijo confirmado, sin segundo fallo");
        }
    }
    public static void main(String[] args)throws Exception{mapping();transactions();schedule();cycles();deadline();System.out.println("OK: "+checks+" comprobaciones de ensayo SQL/planificacion/mapeo con JDBC simulado. SQL Server real pendiente.");}
}
