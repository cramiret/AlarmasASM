package net.nextret.alarmas.asm.ejecucion.sql;
import com.google.gson.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.sql.SQLException;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.persistencia.archivos.CodecEstadoLocal;
import net.nextret.alarmas.asm.persistencia.sql.*;
import net.nextret.alarmas.asm.exportacion.sql.*;
import net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader;
import net.nextret.alarmas.asm.notificaciones.webhook.*;
import net.nextret.alarmas.asm.reportes.sql.ReporteEjecucionSql;
import net.nextret.alarmas.asm.logs.LogErroresAcotado;

public final class PruebasSqlV02 {
 static int checks;static final Instant T=Instant.parse("2026-12-16T12:00:00Z");
 static void ok(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
 static JsonObject hit(String id,Instant t,int error){JsonObject s=new JsonObject();s.addProperty("id",id);s.addProperty("@timestamp",t.toString());s.addProperty("idTest",100031);s.addProperty("idPaso",5);s.addProperty("idRobot",21);s.addProperty("idGrupTest",575);s.addProperty("idError",error);s.addProperty("technology","MASM");s.addProperty("type","Result");s.addProperty("onDemand",false);s.addProperty("nombreTest","BETA_Prueba_iPhone17_<demo>");s.addProperty("nombreRobot","RobotBeta21");s.addProperty("nombrePaso","5 - Login");s.addProperty("errorMsg","Error original");JsonObject h=new JsonObject();h.addProperty("_index",".ds-itnow-asm-2026.12.16-000001");h.addProperty("_id",id);h.add("_source",s);return h;}
 static class Elastic implements ElasticWindowReader.Transport {
  List<JsonObject> datos=new ArrayList<JsonObject>();boolean fallarPagina;
  public JsonObject request(java.net.URL n,String ruta,String metodo,JsonObject b){JsonObject o=new JsonObject();JsonObject sh=new JsonObject();sh.addProperty("total",1);sh.addProperty("successful",1);sh.addProperty("failed",0);o.add("_shards",sh);if(ruta.contains("/_pit?")){o.addProperty("id","pit-prueba");return o;}if(metodo.equals("DELETE")){o.addProperty("succeeded",true);return o;}JsonObject r=b.getAsJsonObject("query").getAsJsonObject("bool").getAsJsonArray("filter").get(0).getAsJsonObject().getAsJsonObject("range").getAsJsonObject("@timestamp");Instant desde=Instant.parse(r.get("gte").getAsString()),hasta=Instant.parse(r.get("lt").getAsString());List<JsonObject> select=new ArrayList<JsonObject>();for(JsonObject x:datos){Instant f=Instant.parse(x.getAsJsonObject("_source").get("@timestamp").getAsString());if(!f.isBefore(desde)&&f.isBefore(hasta))select.add(x);}if(fallarPagina&&b.has("search_after"))throw new IllegalArgumentException("Fallo simulado de pagina");int offset=b.has("search_after")?b.getAsJsonArray("search_after").get(1).getAsInt()+1:0;JsonArray batch=new JsonArray();for(int i=offset;i<select.size()&&i<offset+b.get("size").getAsInt();i++){JsonObject x=select.get(i).deepCopy();JsonArray sort=new JsonArray();sort.add(x.getAsJsonObject("_source").get("@timestamp"));sort.add(i);x.add("sort",sort);batch.add(x);}JsonObject hs=new JsonObject(),total=new JsonObject();total.addProperty("value",select.size());total.addProperty("relation","eq");hs.add("total",total);hs.add("hits",batch);o.add("hits",hs);o.addProperty("timed_out",false);return o;}
 }
 static class Db implements AlmacenAlarmasSql {
  boolean fallaFecha;Map<String,Instant> ultimos=new HashMap<String,Instant>();
  public Map<String,Instant> ultimosResultados(){return new HashMap<String,Instant>(ultimos);}
  Map<String,Alarm> act=new LinkedHashMap<String,Alarm>();List<RepositorioAlarmasSql.Intervalo> cerr=new ArrayList<RepositorioAlarmasSql.Intervalo>();Set<String> hashes=new HashSet<String>(),docs=new HashSet<String>();Map<Integer,Integer> ids=new HashMap<Integer,Integer>();Instant progreso;boolean falla,ackPerdido,incierto;int cerradas,envios;
  public JsonObject contexto(){return new JsonObject();}public Instant progreso(){return progreso;}public int siguienteId(){int id=0;for(Alarm a:act.values())id=Math.max(id,a.id);for(int i:ids.values())id=Math.max(id,i);return id+1;}
  public Map<String,Alarm> cargarActivas(){Map<String,Alarm> m=new LinkedHashMap<String,Alarm>();for(Map.Entry<String,Alarm> e:act.entrySet())m.put(e.getKey(),e.getValue().copy());return m;}
  public Set<String> recibos(Instant d,Instant h){return new HashSet<String>(docs);}public List<RepositorioAlarmasSql.Intervalo> cerradas(Instant d,Instant h){return new ArrayList<RepositorioAlarmasSql.Intervalo>(cerr);}
  public void guardar(List<JsonObject> rs,Instant hasta,Instant obs,boolean rollback)throws Exception {
   incierto=false;if(falla)throw new SQLException("Fallo SQL simulado","08001");if(rollback)return;
   for(JsonObject t:rs){if(hashes.contains(t.get("huella").getAsString()))continue;if(t.get("clasificacion").getAsString().equals("APLICADO")){
     Alarm a=CodecEstadoLocal.alarma(t.getAsJsonObject("registro").getAsJsonObject("alarma"));Alarm previa=act.get(t.get("clave").getAsString());if(t.getAsJsonObject("evento").get("contadorAntes").getAsInt()==0&&previa!=null&&!previa.start.equals(a.start))throw new SQLException("Activa ya existente sin cargar");
     ids.put(a.id,a.id);if(t.get("cerrar").getAsBoolean()){act.remove(t.get("clave").getAsString());cerradas++;RepositorioAlarmasSql.Intervalo i=new RepositorioAlarmasSql.Intervalo();i.clave=t.get("clave").getAsString();i.desde=a.start;i.hasta=a.last;cerr.add(i);}else act.put(t.get("clave").getAsString(),a);
    }if(Arrays.asList("APLICADO","SIN_INCIDENCIA").contains(t.get("clasificacion").getAsString()))ultimos.put(t.get("clave").getAsString(),Instant.parse(t.get("fechaUtc").getAsString()));hashes.add(t.get("huella").getAsString());docs.add(LoteResultadosSql.documento(t.get("indice").getAsString(),t.get("documentoId").getAsString()));
   }progreso=hasta;if(ackPerdido){ackPerdido=false;incierto=true;throw new SQLException("Respuesta de COMMIT perdida","08S01");}
  }
  public Map<Integer,Integer> resolverIds(List<JsonObject> ts){Map<Integer,Integer> m=new HashMap<Integer,Integer>();for(JsonObject t:ts){int i=t.getAsJsonObject("registro").getAsJsonObject("alarma").get("id").getAsInt();m.put(i,ids.containsKey(i)?ids.get(i):i);}return m;}
  public int recibosConfirmados(List<String> hs){int n=0;for(String h:hs)if(hashes.contains(h))n++;return n;}public void fechaEnvio(int id,String t,Instant f)throws Exception{if(fallaFecha)throw new SQLException("Fallo de fecha SQL");if(!t.equals("WARNING"))envios++;}
  public JsonObject conteos(){JsonObject j=new JsonObject();j.addProperty("AlarmasActivasASM",act.size());j.addProperty("AlarmasCerradasASM",cerradas);return j;}public boolean commitIncierto(){return incierto;}public void close(){}
 }
 static Properties config(Path dir){Properties p=new Properties();p.setProperty("state.source","PRUEBA_V02");p.setProperty("elastic.nodes","https://elastic.example.invalid:9200");p.setProperty("client.indices","itnow-asm:1");p.setProperty("query.technology","MASM");p.setProperty("query.betaOnly","true");p.setProperty("query.resultOnly","true");p.setProperty("query.minimalSource","false");p.setProperty("report.pageSize","1");p.setProperty("webhook.url","http://127.0.0.1:1/");p.setProperty("webhook.allowHttp","true");p.setProperty("webhook.node","ISMSQLSRV1");return p;}
 static ServicioAlarmasSql servicio(Path dir,Properties p,Db db,Elastic elastic,ColaWebhookSql cola,boolean notificar)throws Exception{return new ServicioAlarmasSql(p,db,elastic,cola,new ReporteEjecucionSql(dir.resolve("reportes")),new LogErroresAcotado(dir.resolve("errores.log")),()->true,notificar);}
 static void basico(Path dir)throws Exception {
  Properties p=config(dir);Db db=new Db();Elastic e=new Elastic();e.datos.add(hit("a",T.minusSeconds(90),19));e.datos.add(hit("b",T.minusSeconds(60),999));
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"base-prueba")){
   ServicioAlarmasSql s=servicio(dir,p,db,e,cola,false);s.iniciar(true);s.inicial(0,T);ok(db.act.size()==1,"Dos fallos abren una sola activa");Alarm a=db.act.values().iterator().next();ok(a.state.equals("DOWN")&&a.counter==2,"19 y desconocido cuentan como fallo");ok(db.hashes.size()==2,"Dos recibos");ok(cola.resumen().get("pendientes").getAsInt()==0,"Webhook N no prepara avisos nuevos");
   e.datos.add(hit("c",T.plusSeconds(30),0));s.continuo(T.plusSeconds(120));ok(db.act.isEmpty()&&db.cerradas==1,"UP cierra incidencia");ok(db.hashes.size()==3,"Solapamiento sin duplicar");s.continuo(T.plusSeconds(240));ok(db.cerradas==1&&db.hashes.size()==3,"Otra vuelta idempotente");
   try(java.util.stream.Stream<Path> fs=Files.walk(dir)){ok(fs.noneMatch(f->f.toString().endsWith(".sql")),"No se generan scripts");}
  }
 }
 static void fallos(Path dir,boolean ack)throws Exception {
  Db db=new Db();Elastic e=new Elastic();e.datos.add(hit("a",T.minusSeconds(90),1));e.datos.add(hit("b",T.minusSeconds(60),1));Properties p=config(dir);db.falla=!ack;db.ackPerdido=ack;
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"prueba-fallo")){
   ServicioAlarmasSql s=servicio(dir,p,db,e,cola,false);s.iniciar(true);boolean fallo=false;try{s.inicial(0,T);}catch(SQLException x){fallo=true;}ok(fallo,"Propaga fallo SQL/COMMIT");ok(ack?db.hashes.size()==2:db.hashes.isEmpty(),"Solo SQL confirmado modifica datos");
  }
  db.falla=false;try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"prueba-fallo")){
   ServicioAlarmasSql reiniciado=servicio(dir,p,db,e,cola,false);reiniciado.iniciar(true);reiniciado.inicial(0,T);ok(db.hashes.size()==2,"Reinicio no duplica recibos");ok(db.act.values().iterator().next().counter==2,"Rollback/COMMIT perdido y nuevo proceso no duplican contador");ok(!Files.exists(dir.resolve("cola/lote-pendiente.json")),"Se resuelve el lote preparado");
  }
 }
 static void pagina(Path dir)throws Exception {
  Db db=new Db();Elastic e=new Elastic();e.datos.add(hit("a",T.minusSeconds(90),1));e.datos.add(hit("b",T.minusSeconds(60),1));e.fallarPagina=true;Properties p=config(dir);
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"prueba-pagina")){
   ServicioAlarmasSql s=servicio(dir,p,db,e,cola,false);s.iniciar(true);boolean fallo=false;try{s.inicial(0,T);}catch(IllegalArgumentException x){fallo=true;}ok(fallo&&db.hashes.isEmpty()&&db.progreso==null,"Pagina incompleta no persiste ni avanza");e.fallarPagina=false;s.inicial(0,T);ok(db.hashes.size()==2,"Relee correctamente despues del fallo");
  }
 }
 static Alarm semilla(){net.nextret.alarmas.asm.procesamiento.NormalizadorResultado n=new net.nextret.alarmas.asm.procesamiento.NormalizadorResultado("PRUEBA_V02","MASM",new net.nextret.alarmas.asm.configuracion.CatalogoIndices(Collections.singletonMap("itnow-asm",1)));Event e=n.accept(hit("semilla",T.minusSeconds(300),1));Alarm a=new Alarm();a.id=7;a.counter=3;a.state="DOWN";a.failure=e;a.start=T.minusSeconds(600);a.down=T.minusSeconds(400);a.last=e.time;return a;}
 static void hidratacion(Path dir)throws Exception {
  Db db=new Db();Alarm a=semilla();db.act.put(a.failure.alarmKey(),a);Properties p=config(dir);Elastic e=new Elastic();e.datos.add(hit("nuevo",T.minusSeconds(60),1));
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"prueba-hidratar")){
   ServicioAlarmasSql s=servicio(dir,p,db,e,cola,false);s.iniciar(true);s.inicial(0,T);ok(db.act.size()==1&&db.act.values().iterator().next().counter==4,"Carga SQL continua contador 3->4");
   LoteResultadosSql lote=new LoteResultadosSql("PRUEBA_V02",Collections.singletonMap(a.failure.alarmKey(),a),Collections.singletonMap(a.failure.alarmKey(),a.last),8,new Policy(2,1,false));Event nuevo=new net.nextret.alarmas.asm.procesamiento.NormalizadorResultado("PRUEBA_V02","MASM",new net.nextret.alarmas.asm.configuracion.CatalogoIndices(Collections.singletonMap("itnow-asm",1))).accept(hit("sql",T.minusSeconds(30),19));lote.aplicar(nuevo,false);
   JsonObject identidad=new JsonObject(),clientes=new JsonObject();clientes.addProperty("itnow-asm",1);identidad.add("clientes",clientes);identidad.addProperty("origen","PRUEBA_V02");identidad.addProperty("tecnologia","MASM");String sql=LotePersistenciaSql.construir(lote.registros,identidad,T,nuevo.time);ok(sql.contains("m.ContadorAnterior IS NULL"),"Inicializa estado previo desde SQL en lote incremental");ok(!sql.contains("INSERT INTO dbo.[AlarmasActivasEventos]"),"Repetido incremental no inserta evento");ok(sql.contains("[EjecucionesConsecutivas]=4"),"Consolida contador 4");ok(sql.contains("[FechaLastUpdateUtc]=CONVERT(datetime2(3)"),"Fecha de resultado permite hidratar en UTC");
  }
 }
 static void log(Path dir)throws Exception {
  Path f=dir.resolve("errores-bd.log");LogErroresAcotado l=new LogErroresAcotado(f);StringBuilder s=new StringBuilder();for(int i=0;i<20000;i++)s.append("á漢字");for(int i=0;i<40;i++)l.agregar("entrada-"+i+" "+s+"\n");ok(Files.size(f)<=2000000,"Log nunca supera 2 MB");String t=new String(Files.readAllBytes(f),StandardCharsets.UTF_8);ok(t.contains("entrada-39")&&!t.contains("entrada-0 "),"Recicla antiguas conservando ultimas");ok(t.indexOf('\uFFFD')<0,"Conserva limites UTF-8");l.secreto("clave-super-secreta");l.error("SQL",new SQLException("Fallo clave-super-secreta","08001"));ok(!new String(Files.readAllBytes(f),StandardCharsets.UTF_8).contains("clave-super-secreta"),"Log oculta claves");try(java.util.stream.Stream<Path> fs=Files.list(dir)){ok(fs.count()==1,"Un solo archivo, sin .1 ni backups");}
 }
 static void cambioWebhook(Path dir)throws Exception {
  Properties p=config(dir);Db db=new Db();Elastic e=new Elastic();e.datos.add(hit("a",T.minusSeconds(90),1));e.datos.add(hit("b",T.minusSeconds(60),1));net.nextret.alarmas.asm.procesamiento.NormalizadorResultado n=new net.nextret.alarmas.asm.procesamiento.NormalizadorResultado("PRUEBA_V02","MASM",new net.nextret.alarmas.asm.configuracion.CatalogoIndices(Collections.singletonMap("itnow-asm",1)));
  LoteResultadosSql l=new LoteResultadosSql("PRUEBA_V02",db.act,Collections.<String,Instant>emptyMap(),1,new Policy(2,1,false));for(JsonObject h:e.datos)l.aplicar(n.accept(h),false);
  try(ColaWebhookSql c=new ColaWebhookSql(dir.resolve("cola"),"prueba-envios")){
   c.preparar(l.registros,l.transiciones,true,p,"PRUEBA_V02");db.guardar(l.registros,T,T,false);c.activar(db);ok(c.resumen().get("pendientes").getAsInt()==2,"Encola WARNING/DOWN solo tras confirmar SQL");int enviados=c.despachar(db,av->503,100,0);ok(enviados==1,"Un fallo bloquea DOWN del mismo seguimiento");
   LoteResultadosSql up=new LoteResultadosSql("PRUEBA_V02",db.act,Collections.<String,Instant>emptyMap(),2,new Policy(2,1,false));up.aplicar(n.accept(hit("ok",T.plusSeconds(30),0)),false);c.preparar(up.registros,up.transiciones,false,p,"PRUEBA_V02");db.guardar(up.registros,T.plusSeconds(120),T.plusSeconds(30),false);c.activar(db);ok(c.resumen().get("pendientes").getAsInt()==3,"Webhook N conserva UP pendiente de un aviso anterior");
   List<String> orden=new ArrayList<String>();enviados=c.despachar(db,av->{orden.add(av.get("tipo").getAsString());return 202;},100,0);ok(enviados==3&&orden.equals(Arrays.asList("WARNING","DOWN","RECUPERACION")),"Al reactivar S respeta orden y recuperacion");ok(c.resumen().get("pendientes").getAsInt()==0,"Cola confirmada vacia");
  }
 }
 static void ordenSinActiva(Path dir)throws Exception {
  Properties p=config(dir);Db db=new Db();Elastic e=new Elastic();e.datos.add(hit("ok-nuevo",T.minusSeconds(30),0));
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"orden-durable")){ServicioAlarmasSql s=servicio(dir,p,db,e,cola,false);s.iniciar(true);s.inicial(0,T);}
  e.datos.add(0,hit("fallo-tardio",T.minusSeconds(60),1));
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"orden-durable")){ServicioAlarmasSql s=servicio(dir,p,db,e,cola,false);s.iniciar(true);s.inicial(0,T);ok(db.act.isEmpty(),"Reinicio sin activa respeta ultimo resultado SQL, no abre fallo tardio");ok(db.hashes.size()==2,"Registra recibo tardio sin bloquear progreso");}
 }
 static void aceptadoSinFecha(Path dir)throws Exception {
  Properties p=config(dir);Db db=new Db();Alarm a=semilla();db.act.put(a.failure.alarmKey(),a);int[] posts={0};
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"fecha-pendiente")){
   cola.sincronizar(db.act,p,"PRUEBA_V02");db.fallaFecha=true;boolean fallo=false;try{cola.despachar(db,av->{posts[0]++;return 202;},10,0);}catch(SQLException ex){fallo=true;}ok(fallo&&posts[0]==1,"Aceptado HTTP persiste aunque falle metadato SQL");
  }
  db.fallaFecha=false;try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"fecha-pendiente")){cola.despachar(db,av->{posts[0]++;return 202;},10,0);ok(posts[0]==1&&cola.resumen().get("pendientes").getAsInt()==0,"Reinicio confirma fecha sin repetir POST aceptado");}
  boolean fallo=false;try{new ColaWebhookSql(dir.resolve("cola"),"otra-identidad");}catch(java.io.IOException ex){fallo=true;}ok(fallo,"Rechaza cola de otra identidad");try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"fecha-pendiente")){ok(true,"Libera el bloqueo tras error de constructor");}
 }
 public static void main(String[] args)throws Exception {Path temp=Files.createTempDirectory("asm-v02-");try{basico(temp.resolve("basico"));fallos(temp.resolve("rollback"),false);fallos(temp.resolve("incierto"),true);pagina(temp.resolve("pagina"));hidratacion(temp.resolve("hidratacion"));log(temp.resolve("log"));cambioWebhook(temp.resolve("envios"));aceptadoSinFecha(temp.resolve("fecha"));ordenSinActiva(temp.resolve("orden"));System.out.println("PruebasSqlV02 OK: "+checks+" comprobaciones. JDBC real pendiente de prueba ROLLBACK en servidor.");}finally{try(java.util.stream.Stream<Path> fs=Files.walk(temp)){for(Path f:(Iterable<Path>)fs.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(f);}}}
}
