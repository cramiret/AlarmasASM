package net.nextret.alarmas.asm.ejecucion.sql;
import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.nextret.alarmas.asm.dominio.Model;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.configuracion.*;
import net.nextret.alarmas.asm.conexiones.elastic.ClienteElasticHttps;
import net.nextret.alarmas.asm.persistencia.sql.*;
import net.nextret.alarmas.asm.notificaciones.webhook.ColaWebhookSql;
import net.nextret.alarmas.asm.notificaciones.webhook.MapeadorWebhook;
import net.nextret.alarmas.asm.reportes.sql.ReporteEjecucionSql;
import net.nextret.alarmas.asm.logs.LogErroresAcotado;

/** Java 8: 00 historico; 01 continuo; validar-sql escribe SOLO datos sinteticos y revierte. */
public final class AplicacionAlarmasSql {
 public static void main(String[] args){if(args.length==1&&args[0].equals("--version")){System.out.println("AlarmasASM v0.3.2 - SQL directo - Java 8 - webhook "+MapeadorWebhook.CONTRATO);return;}int codigo=ejecutar(args);if(codigo!=0)System.exit(codigo);}
 static int ejecutar(String[] args){LogErroresAcotado log=null;AtomicBoolean activo=new AtomicBoolean(true);Thread principal=Thread.currentThread();Thread cierre=new Thread(()->{activo.set(false);principal.interrupt();try{principal.join(15000);}catch(InterruptedException ignored){}},"asm-v032-cierre");boolean hook=false;
  try {
   if(args.length!=2||!Arrays.asList("00","01","validar-sql").contains(args[0]))throw new IllegalArgumentException("Uso: java -Djsse.enableCBCProtection=false -jar AlarmasASM-v0.3.2.jar 00|01|validar-sql config/asm-v032.local.properties");
   Path archivo=Paths.get(args[1]);Properties p=new Properties();try(Reader r=Files.newBufferedReader(archivo,StandardCharsets.UTF_8)){p.load(r);}log=new LogErroresAcotado(Paths.get(p.getProperty("log.errorsFile","logs/errores-bd.log")));for(String k:p.stringPropertyNames())if(k.toLowerCase(Locale.ROOT).contains("password"))log.secreto(p.getProperty(k));configurar(p);
   BufferedReader entrada=new BufferedReader(new InputStreamReader(System.in));boolean prueba=args[0].equals("validar-sql"),inicial=args[0].equals("00");int horas=0,intervalo=120;boolean webhook=false,cargar=false;
   if(!prueba)new MapeadorWebhook(p);
   if(!prueba){if(inicial)horas=numero(entrada,"Ultimas horas (0..240; 0 = 120 segundos): ",0,240);else intervalo=numero(entrada,"Intervalo en segundos (ejemplo 120): ",1,86400);webhook=siNo(entrada,"Enviar notificaciones por webhook S/N: ");cargar=siNo(entrada,"Cargar las alertas activas de SQL en memoria S/N (recomendado S): ");}
   CredencialesSql.obtener(archivo,p,entrada);log.secreto(p.getProperty("sql.password"));
   JsonObject identidad=identidad(p);ConexionSql conexion=new ConexionSql(p);
   try(RepositorioAlarmasSql db=new RepositorioAlarmasSql(conexion::abrir,p,identidad)){
    db.contexto();System.out.println("Conexion y esquema SQL correctos. CBC="+System.getProperty("jsse.enableCBCProtection","NO_DEFINIDA"));
    if(prueba){db.close();pruebaRollback(conexion,p);return 0;}
    String[] claves=CredencialesElastic.obtener(archivo,p,new CredencialesElastic.Entrada(){public String usuario(String actual)throws IOException{System.out.print("Usuario Elastic: ");System.out.flush();return entrada.readLine();}public char[] password()throws IOException{Console c=System.console();if(c!=null)return c.readPassword("Password Elastic (oculta): ");System.out.print("Password Elastic: ");System.out.flush();String s=entrada.readLine();return s==null?null:s.toCharArray();}});log.secreto(claves[1]);
    ClienteElasticHttps elastic=new ClienteElasticHttps(p,claves[0],claves[1]);Arrays.fill(claves,null);
    String huella=Model.hex(Model.digest(p.getProperty("sql.host","localhost"),p.getProperty("sql.port","1433"),"UserManagement",p.getProperty("state.source"),p.getProperty("webhook.url"),new MapeadorWebhook(p).configuracion().toString()));
    try(ColaWebhookSql cola=new ColaWebhookSql(Paths.get(p.getProperty("state.directory","estado-sql-v02")),huella)){
     ReporteEjecucionSql reporte=new ReporteEjecucionSql(Paths.get(p.getProperty("report.directory","reportes-sql-v02")));reporte.datos.addProperty("modo",args[0]);reporte.datos.add("contratoWebhook",new MapeadorWebhook(p).configuracion());reporte.datos.addProperty("cbcProtection",System.getProperty("jsse.enableCBCProtection","NO_DEFINIDA"));reporte.datos.addProperty("toleranciaError",p.getProperty("toleranciaError"));reporte.datos.addProperty("toleranciaUp",p.getProperty("toleranciaUp"));
     ServicioAlarmasSql servicio=new ServicioAlarmasSql(p,db,elastic,cola,reporte,log,activo::get,webhook);Runtime.getRuntime().addShutdownHook(cierre);hook=true;servicio.iniciar(cargar);System.out.println("Reporte: "+reporte.carpeta.toAbsolutePath().resolve("resumen-ejecucion.html"));
     if(inicial)servicio.inicial(horas,Instant.now());else {int ciclos=0,max=entero(p,"poll.maxCycles",0,0,1000000);while(activo.get()&&(max==0||ciclos<max)){
      long inicio=System.nanoTime();try{servicio.continuo(Instant.now());System.out.println("Ciclo SQL completado: "+Instant.now());}catch(Exception e){if(!activo.get())break;log.error("CICLO_SQL",e);System.err.println("Ciclo con error; consultar el reporte y logs/errores-bd.log. Se reintentara sin adelantar progreso SQL.");}
      ciclos++;if(max>0&&ciclos>=max)break;long esperar=Math.max(1000,intervalo*1000L-(System.nanoTime()-inicio)/1000000);try{Thread.sleep(esperar);}catch(InterruptedException e){activo.set(false);}
     }}
    }
   }
   return 0;
  }catch(Exception e){if(log!=null)log.error("ARRANQUE_O_EJECUCION_SQL",e);System.err.println("Ejecucion detenida: "+e.getClass().getSimpleName()+". Consultar el log acotado de errores.");return 1;}
  finally{activo.set(false);if(hook)try{Runtime.getRuntime().removeShutdownHook(cierre);}catch(IllegalStateException ignored){}}
 }
 static JsonObject identidad(Properties p){JsonObject j=new JsonObject(),c=new JsonObject();for(Map.Entry<String,Integer> e:ServicioAlarmasSql.catalogo(p).entrySet())c.addProperty(e.getKey(),e.getValue());j.add("clientes",c);j.addProperty("origen",p.getProperty("state.source"));FiltroResultados f=new FiltroResultados(p);j.add("tecnologias",f.tecnologiasJson());if(f.tecnologiasJson().size()==1)j.addProperty("tecnologia",f.tecnologiasCsv());return j;}
 static void configurar(Properties p){for(String[] d:new String[][]{{"state.source","ASM_MASM_BETA_SQL_V02"},{"elastic.dataStream","itnow-asm"},{"toleranciaError","2"},{"toleranciaUp","1"},{"query.resultOnly","true"},{"query.includeExcluded","false"},{"query.minimalSource","false"},{"query.strictSourceTimestamp","true"}}){if(!p.containsKey(d[0]))p.setProperty(d[0],d[1]);}
  for(String[] fijo:new String[][]{{"query.resultOnly","true"},{"query.includeExcluded","false"},{"query.minimalSource","false"},{"query.strictSourceTimestamp","true"}})if(!p.getProperty(fijo[0]).equals(fijo[1]))throw new IllegalArgumentException("Esta entrega requiere "+fijo[0]+"="+fijo[1]);
  new FiltroResultados(p).aplicar(p);
  if(!p.getProperty("state.source").matches("[A-Za-z0-9_:/.-]{1,128}"))throw new IllegalArgumentException("state.source invalido");
  entero(p,"toleranciaError",2,1,1000000);entero(p,"toleranciaUp",1,1,1000000);entero(p,"webhook.maxPerCycle",100,1,10000);entero(p,"webhook.retrySeconds",30,1,86400);
 }
 static int entero(Properties p,String k,int d,int min,int max){int v=Integer.parseInt(p.getProperty(k,Integer.toString(d)));if(v<min||v>max)throw new IllegalArgumentException("Valor fuera de rango: "+k);return v;}
 private static boolean siNo(BufferedReader r,String pregunta)throws IOException{for(;;){System.out.print(pregunta);System.out.flush();String s=r.readLine();if(s==null)throw new EOFException("Entrada finalizada");if(s.trim().equalsIgnoreCase("S"))return true;if(s.trim().equalsIgnoreCase("N"))return false;System.out.println("Responder S o N");}}
 private static int numero(BufferedReader r,String pregunta,int min,int max)throws IOException{for(;;){System.out.print(pregunta);System.out.flush();String s=r.readLine();if(s==null)throw new EOFException("Entrada finalizada");try{int n=Integer.parseInt(s.trim());if(n>=min&&n<=max)return n;}catch(NumberFormatException ignored){}System.out.println("Introducir un entero de "+min+" a "+max);}}
 static void pruebaRollback(ConexionSql conexion,Properties p)throws Exception {
  Properties q=new Properties();q.putAll(p);q.setProperty("state.source","ASM_TEST_V02_"+UUID.randomUUID().toString());q.setProperty("sql.batchSize","1");q.remove("query.technology");q.setProperty("query.technologies","MASM");JsonObject id=identidad(q);Instant desde=Instant.parse("2001-01-01T00:00:00Z");LoteResultadosSql lote=new LoteResultadosSql(q.getProperty("state.source"),Collections.<String,Alarm>emptyMap(),Collections.<String,Instant>emptyMap(),2000000000,new Policy(2,1,false));
  try(java.sql.Connection c=conexion.abrir();java.sql.Statement s=c.createStatement()){s.setQueryTimeout(15);try(java.sql.ResultSet r=s.executeQuery("SELECT COUNT(*) FROM (SELECT IncidenciaId FROM dbo.AlarmasActivasASM WHERE idCliente=1 AND idTest=2147000001 UNION ALL SELECT IncidenciaId FROM dbo.AlarmasCerradasASM WHERE idCliente=1 AND idTest=2147000001) x")){r.next();if(r.getInt(1)!=0)throw new java.sql.SQLException("Tour reservado de prueba ocupado; no se modificara");}}
  for(int n=1;n<=41;n++){Event e=new Event();e.client=1;e.test=2147000001;e.step=1;e.robot=1;e.group=1;e.index="itnow-asm";e.documentId="prueba-v02-"+n;e.resultId=e.documentId;e.technology="MASM";e.testName="BETA_Prueba_Persistencia_V02_Pixel9";e.robotName="RobotBetaTest";e.stepName="1 - Prueba sintetica";e.time=desde.plusSeconds(n);e.error=n==41?0:1;e.ok=e.error==0;e.source=new JsonObject();e.errorText="Dato sintetico para prueba con ROLLBACK";lote.aplicar(e,false);}
  try(RepositorioAlarmasSql prueba=new RepositorioAlarmasSql(conexion::abrir,q,id)){
   JsonObject antes=prueba.conteos();prueba.guardar(lote.registros,desde.plusSeconds(60),desde.plusSeconds(41),true);JsonObject despues=prueba.conteos();if(!antes.equals(despues))throw new IllegalStateException("Los conteos cambiaron tras ROLLBACK");System.out.println("OK: 40 fallos, contador archivado 40, recuperacion y cierre por trigger; ROLLBACK confirmado. IDENTITY puede haber avanzado.");
   ReporteEjecucionSql reporte=new ReporteEjecucionSql(Paths.get(p.getProperty("report.directory","reportes-sql-v02")));reporte.datos.addProperty("modo","VALIDACION_SQL_ROLLBACK");reporte.datos.addProperty("resultado","OK_REVERTIDA");reporte.datos.addProperty("fallosSinteticos",40);reporte.datos.addProperty("recuperacionesSinteticas",1);reporte.datos.addProperty("contadorEsperadoAlArchivar",40);reporte.datos.add("conteosAntes",antes);reporte.datos.add("conteosDespues",despues);reporte.datos.addProperty("cbcProtection",System.getProperty("jsse.enableCBCProtection","NO_DEFINIDA"));reporte.guardar();System.out.println("Validacion guardada en "+reporte.carpeta.toAbsolutePath());
  }
 }
}
