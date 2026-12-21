package net.nextret.alarmas.asm.ejecucion.sql;

import com.google.gson.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import net.nextret.alarmas.asm.configuracion.FiltroResultados;
import net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader;
import net.nextret.alarmas.asm.notificaciones.webhook.ColaWebhookSql;
import net.nextret.alarmas.asm.reportes.sql.ReporteEjecucionSql;
import net.nextret.alarmas.asm.logs.LogErroresAcotado;
import net.nextret.alarmas.asm.dominio.Model.Alarm;

public final class PruebasFiltrosV03 {
 static int n;static final Instant T=PruebasSqlV02.T;
 static void ok(boolean b,String s){n++;if(!b)throw new AssertionError(s);}
 interface Tarea{void ejecutar()throws Exception;}
 static void falla(Tarea t,String s)throws Exception{boolean error=false;try{t.ejecutar();}catch(IllegalArgumentException e){error=true;}ok(error,s);}
 static Properties defaults(){Properties p=new Properties();p.setProperty("query.technologies","MASM");return p;}
 static void reglas()throws Exception{
  FiltroResultados f=new FiltroResultados(defaults());ok(f.acepta("MASM","BETA_Tour","Robot"),"Default tour BETA_");ok(f.acepta("MASM","Tour","robotbEtA"),"Default robot Beta sin mayusculas");ok(!f.acepta("MASM","beta_Tour","Robot"),"Tour sensible a mayusculas por defecto");ok(!f.acepta("SELENIUM","BETA_Tour","RobotBeta"),"Default excluye Selenium");ok(!f.acepta("MASM",null,null),"Nombres ausentes no cumplen filtro activo");
  Properties p=defaults();p.setProperty("query.names.operator","AND");f=new FiltroResultados(p);ok(!f.acepta("MASM","BETA_Tour","Robot"),"AND exige robot tambien");ok(f.acepta("MASM","BETA_Tour","RobotBeta"),"AND acepta ambas");p.setProperty("query.robotName.contains","");f=new FiltroResultados(p);ok(f.acepta("MASM","BETA_Tour",null),"AND con una condicion vacia solo usa la configurada");
  p.setProperty("query.testName.contains","");f=new FiltroResultados(p);ok(f.acepta("MASM",null,null),"Dos contains vacios admiten todos los nombres MASM");ok(!f.acepta("SELENIUM","BETA_","Beta"),"Vaciar nombres no desactiva filtro de tecnologia");
  p.setProperty("query.technologies","SELENIUM, MASM");f=new FiltroResultados(p);ok(f.acepta("SELENIUM","Web","R")&&f.tecnologiasCsv().equals("MASM,SELENIUM"),"Lista de tecnologias canonica");
  p.setProperty("query.testName.contains","x*?_[a]\\z");f=new FiltroResultados(p);ok(f.acepta("MASM","prefix x*?_[a]\\z suffix","R"),"Contains es literal");ok(!f.acepta("MASM","xOTRO_z","R"),"Comodines de entrada no amplian alcance");JsonArray filters=new JsonArray();f.aplicarElastic(filters);String pat=filters.get(1).getAsJsonObject().getAsJsonObject("bool").getAsJsonArray("filter").get(0).getAsJsonObject().getAsJsonObject("wildcard").getAsJsonObject("nombreTest").get("value").getAsString();ok(pat.equals("*x\\*\\?_[a]\\\\z*"),"Escapa comodines y barra para Elastic");ok(filters.get(0).getAsJsonObject().getAsJsonObject("terms").getAsJsonArray("technology").size()==2,"Terms para varias tecnologias");
  Properties old=new Properties();old.setProperty("query.technology","MASM");old.setProperty("query.betaOnly","true");FiltroResultados m=new FiltroResultados(old);m.aplicar(old);ok(!old.containsKey("query.betaOnly")&&!old.containsKey("query.technology")&&old.getProperty("query.testName.contains").equals("BETA_"),"Migra configuracion v0.2 sin cambiar seleccion");ok(new FiltroResultados(old).descripcion().equals(new FiltroResultados(defaults()).descripcion()),"Defaults iguales tras migracion");
  old.setProperty("query.testName.contains","");old.setProperty("query.robotName.contains","");ok(new FiltroResultados(old).acepta("MASM","Tour no beta","Robot"),"Blancos explicitos no vuelven a BETA al reiniciar");
  for(String[] par:new String[][]{{"query.technologies",""},{"query.technologies","MASM,MASM"},{"query.technologies","SFTP"},{"query.names.operator","XOR"},{"query.testName.ignoreCase","si"},{"query.robotName.ignoreCase","1"}}){Properties bad=defaults();bad.setProperty(par[0],par[1]);falla(()->new FiltroResultados(bad),"Rechaza configuracion invalida "+par[0]+"="+par[1]);}
  Properties conflicto=defaults();conflicto.setProperty("query.technology","SELENIUM");falla(()->new FiltroResultados(conflicto),"No acepta configuraciones nuevas y antiguas contradictorias");
 }
 static class Captura extends PruebasSqlV02.Elastic {
  JsonObject primera;List<JsonObject> consultas=new ArrayList<JsonObject>();public JsonObject request(java.net.URL u,String path,String method,JsonObject body){if(path.startsWith("/_search")){consultas.add(body.deepCopy());if(primera==null)primera=body.deepCopy();}return super.request(u,path,method,body);}
 }
 static void consulta()throws Exception{
  Properties p=PruebasSqlV02.config(Paths.get("."));p.remove("query.technology");p.remove("query.betaOnly");p.setProperty("query.technologies","MASM");p.setProperty("query.testName.contains","CLIENTE_");p.setProperty("query.robotName.contains","ROBOT-X");p.setProperty("query.names.operator","AND");Captura tr=new Captura();new ElasticWindowReader(p,tr).read(T.minusSeconds(120),T,h->{});JsonArray fs=tr.primera.getAsJsonObject("query").getAsJsonObject("bool").getAsJsonArray("filter");ok(fs.get(1).getAsJsonObject().getAsJsonObject("term").get("technology").getAsString().equals("MASM"),"Consulta usa tecnologia configurada");JsonArray nombres=fs.get(2).getAsJsonObject().getAsJsonObject("bool").getAsJsonArray("filter");ok(nombres.size()==2&&nombres.get(0).getAsJsonObject().getAsJsonObject("wildcard").getAsJsonObject("nombreTest").get("value").getAsString().equals("*CLIENTE_*"),"Consulta AND usa texto literal configurado, no BETA fijo");
  p.setProperty("query.testName.contains","");p.setProperty("query.robotName.contains","");Captura todos=new Captura();new ElasticWindowReader(p,todos).read(T.minusSeconds(120),T,h->{});ok(!todos.primera.toString().contains("wildcard"),"Consulta sin nombres no agrega filtro BETA oculto");
 }
 static void instantanea()throws Exception{
  final Properties p=PruebasSqlV02.config(Paths.get("."));p.remove("query.technology");p.remove("query.betaOnly");p.setProperty("query.technologies","MASM");
  Captura c=new Captura(){public JsonObject request(java.net.URL u,String path,String method,JsonObject b){JsonObject r=super.request(u,path,method,b);if(path.startsWith("/_search"))p.setProperty("query.testName.contains","OTRO");return r;}};
  c.datos.add(PruebasSqlV02.hit("pagina",T.minusSeconds(20),1));new ElasticWindowReader(p,c).read(T.minusSeconds(120),T,h->{});
  ok(c.consultas.size()==2&&c.consultas.get(0).getAsJsonObject("query").equals(c.consultas.get(1).getAsJsonObject("query")),"El filtro permanece inmutable entre paginas aunque cambie Properties");
 }
 static void servicio(Path dir)throws Exception{
  Properties p=PruebasSqlV02.config(dir);p.remove("query.technology");p.remove("query.betaOnly");p.setProperty("query.technologies","MASM");p.setProperty("query.testName.contains","");p.setProperty("query.robotName.contains","");PruebasSqlV02.Elastic e=new PruebasSqlV02.Elastic();for(int i=1;i<=2;i++){JsonObject h=PruebasSqlV02.hit("sin-beta-"+i,T.minusSeconds(100-i),19);h.getAsJsonObject("_source").addProperty("nombreTest","Tour normal Pixel9");h.getAsJsonObject("_source").addProperty("nombreRobot","Robot normal");e.datos.add(h);}PruebasSqlV02.Db db=new PruebasSqlV02.Db();ReporteEjecucionSql r=new ReporteEjecucionSql(dir.resolve("reportes"));try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"filtro-todos")){ServicioAlarmasSql s=new ServicioAlarmasSql(p,db,e,cola,r,new LogErroresAcotado(dir.resolve("error.log")),()->true,false);s.iniciar(true);s.inicial(0,T);ok(db.act.values().iterator().next().counter==2,"Motor procesa MASM sin BETA al vaciar filtros");ok(r.datos.getAsJsonObject("filtrosEfectivos").get("sinFiltroPorNombre").getAsBoolean(),"Reporte publica filtros efectivos");ok(r.datos.getAsJsonObject("ultimoCiclo").get("resultadosConfirmados").getAsInt()==2,"Reporte separa resultados confirmados");}
  // Ante una respuesta Elastic fuera del filtro, abortar antes de escribir SQL.
  Properties limitado=PruebasSqlV02.config(dir);PruebasSqlV02.Db otro=new PruebasSqlV02.Db();try(ColaWebhookSql c=new ColaWebhookSql(dir.resolve("fuera"),"filtro-fuera")){ServicioAlarmasSql s=PruebasSqlV02.servicio(dir.resolve("fallo"),limitado,otro,e,c,false);s.iniciar(true);falla(()->s.inicial(0,T),"Valida la misma seleccion en el consumidor");ok(otro.hashes.isEmpty()&&otro.progreso==null,"Fuera de alcance no escribe recibos ni progreso");}
  // Un cambio de nombre del robot no reinicia una incidencia previa de la misma clave.
  Properties q=PruebasSqlV02.config(dir);q.remove("query.technology");q.remove("query.betaOnly");q.setProperty("query.technologies","MASM");q.setProperty("query.testName.contains","");q.setProperty("query.robotName.contains","RobotNuevo");PruebasSqlV02.Db anterior=new PruebasSqlV02.Db();Alarm semilla=PruebasSqlV02.semilla();anterior.act.put(semilla.failure.alarmKey(),semilla);PruebasSqlV02.Elastic el=new PruebasSqlV02.Elastic();JsonObject h=PruebasSqlV02.hit("renombrado",T.minusSeconds(20),1);h.getAsJsonObject("_source").addProperty("nombreRobot","RobotNuevo");el.datos.add(h);try(ColaWebhookSql c=new ColaWebhookSql(dir.resolve("renombre"),"renombre")){ServicioAlarmasSql s=PruebasSqlV02.servicio(dir.resolve("renombre-report"),q,anterior,el,c,false);s.iniciar(true);s.inicial(0,T);ok(anterior.act.size()==1&&anterior.act.values().iterator().next().counter==4,"Mantiene contador al cambiar nombre y filtros");}
 }
 public static void main(String[] args)throws Exception{Path p=Files.createTempDirectory("asm-filtros-v03-");try{reglas();consulta();instantanea();servicio(p);System.out.println("PruebasFiltrosV03 OK: "+n+" comprobaciones; sin servicios externos.");}finally{try(java.util.stream.Stream<Path> fs=Files.walk(p)){for(Path f:(Iterable<Path>)fs.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(f);}}}
}
