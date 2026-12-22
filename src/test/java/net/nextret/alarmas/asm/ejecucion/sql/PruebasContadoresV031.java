package net.nextret.alarmas.asm.ejecucion.sql;

import com.google.gson.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.procesamiento.Engine;
import net.nextret.alarmas.asm.procesamiento.NormalizadorResultado;
import net.nextret.alarmas.asm.configuracion.CatalogoIndices;
import net.nextret.alarmas.asm.persistencia.archivos.CodecEstadoLocal;
import net.nextret.alarmas.asm.persistencia.sql.*;
import net.nextret.alarmas.asm.exportacion.sql.*;
import net.nextret.alarmas.asm.notificaciones.webhook.*;
import net.nextret.alarmas.asm.reportes.sql.ReporteEjecucionSql;
import net.nextret.alarmas.asm.logs.LogErroresAcotado;

/** Casos de negocio v0.3.1; JDBC y Elastic simulados. No ejecuta SQL Server ni envia avisos. */
public final class PruebasContadoresV031 {
 static int n;static final Instant T=PruebasSqlV02.T;
 static void ok(boolean b,String m){n++;if(!b)throw new AssertionError(m);}
 static Event evento(String id,Instant fecha,int error){return new NormalizadorResultado("PRUEBA_V02","MASM",new CatalogoIndices(Collections.singletonMap("itnow-asm",1))).accept(PruebasSqlV02.hit(id,fecha,error));}
 static int contar(String s,String x){int n=0,p=0;while((p=s.indexOf(x,p))>=0){n++;p+=x.length();}return n;}
 static void motor()throws Exception{
  Engine e=new Engine();Policy p=new Policy(2,3,false);Alarm a=null;
  for(int i=1;i<=40;i++){Decision d=e.evaluate(evento("fallo-"+i,T.plusSeconds(i),19),a,p);a=d.alarm;ok(a.counter==i&&a.recoveryCounter==0&&!a.recovering,"Fallo consecutivo "+i+" no se satura al alcanzar DOWN");}
  ok(a.state.equals("DOWN"),"Estado DOWN tras umbral");Alarm previa=a;Decision parcial=e.evaluate(evento("up-1",T.plusSeconds(41),0),a,p);a=parcial.alarm;ok(a.counter==40&&a.recovering&&a.recoveryCounter==1&&!parcial.close,"Primer UP mantiene 40 fallos");ok(!previa.recovering&&previa.counter==40&&previa.recoveryCounter==0,"Evaluacion no muta estado confirmado");
  Decision segundo=e.evaluate(evento("up-2",T.plusSeconds(42),0),a,p);a=segundo.alarm;ok(a.counter==40&&a.recoveryCounter==2&&!segundo.close&&a.state.equals("DOWN"),"UP parcial conserva contador y severidad");
  Decision cierre=e.evaluate(evento("up-3",T.plusSeconds(43),0),a,p);ok(cierre.close&&cierre.alarm.counter==40&&cierre.alarm.recoveryCounter==3&&cierre.alarm.up.equals(T.plusSeconds(43)),"Tercer UP cierra conservando los 40 fallos");
  Decision interrumpe=e.evaluate(evento("nuevo-fallo",T.plusSeconds(43),1),a,p);ok(interrumpe.alarm.counter==1&&interrumpe.alarm.recoveryCounter==0&&!interrumpe.alarm.recovering&&interrumpe.alarm.state.equals("DOWN"),"Fallo interrumpe UP y comienza racha 1 conservando DOWN");
  Alarm max=PruebasSqlV02.semilla();max.counter=Integer.MAX_VALUE;boolean error=false;try{e.evaluate(evento("desborde",T,1),max,p);}catch(ArithmeticException ex){error=true;}ok(error&&max.counter==Integer.MAX_VALUE,"Desbordamiento no corrompe contador previo");
 }
 static final class Db extends PruebasSqlV02.Db {
  final Properties p;final List<String> comandos=new ArrayList<String>();final List<JsonObject> registros=new ArrayList<JsonObject>();final Map<Integer,Integer> contadoresCerrados=new HashMap<Integer,Integer>();
  Db(Properties p){this.p=p;}
  @Override public Map<String,Alarm> cargarActivas(){Map<String,Alarm> m=super.cargarActivas();for(Alarm a:m.values())a.recoveryCounter=a.recovering?1:0;return m;}
  @Override public void guardar(List<JsonObject> txs,Instant hasta,Instant observado,boolean rollback)throws Exception{
   String sql=LotePersistenciaSql.construir(txs,AplicacionAlarmasSql.identidad(p),hasta,observado);super.guardar(txs,hasta,observado,rollback);if(rollback)return;comandos.add(sql);
   for(JsonObject t:txs){registros.add(t.deepCopy());if(t.has("cerrar")&&t.get("cerrar").getAsBoolean()){JsonObject a=t.getAsJsonObject("registro").getAsJsonObject("alarma");contadoresCerrados.put(a.get("id").getAsInt(),a.get("counter").getAsInt());}}
  }
 }
 static ServicioAlarmasSql servicio(Path dir,Properties p,Db db,PruebasSqlV02.Elastic elastic,ColaWebhookSql cola,ReporteEjecucionSql reporte)throws Exception{return new ServicioAlarmasSql(p,db,elastic,cola,reporte,new LogErroresAcotado(dir.resolve("errores.log")),()->true,false);}
 static JsonObject activa(ReporteEjecucionSql r){return r.datos.getAsJsonArray("activasSql").get(0).getAsJsonObject();}
 static void cuarentaYcierre(Path dir)throws Exception{
  Properties p=PruebasSqlV02.config(dir);Db db=new Db(p);PruebasSqlV02.Elastic elastic=new PruebasSqlV02.Elastic();for(int i=1;i<=40;i++)elastic.datos.add(PruebasSqlV02.hit("r-"+i,T.minusSeconds(100-i),19));ReporteEjecucionSql reporte=new ReporteEjecucionSql(dir.resolve("reportes"));
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"fallos-exclusivos")){
   ServicioAlarmasSql s=servicio(dir,p,db,elastic,cola,reporte);s.iniciar(true);s.inicial(0,T);ok(db.act.values().iterator().next().counter==40&&db.hashes.size()==40,"00 confirma 40 fallos y sus recibos");String sql=db.comandos.get(0);ok(contar(sql,"INSERT INTO dbo.[AlarmasActivasEventos]")==2,"Solo WARNING/DOWN crean eventos, no 38 repeticiones");ok(contar(sql,"Contador consolidado: sin evento ni detalle por repeticion.")==1&&sql.contains("[EjecucionesConsecutivas]=40"),"Un UPDATE consolidado vuelca contador 40 al finalizar lote");ok(contar(sql,"INSERT INTO dbo.[AlarmasActivasDetalle]")==2,"Repeticiones no reemplazan el detalle");
   for(int i=41;i<=43;i++)elastic.datos.add(PruebasSqlV02.hit("r-"+i,T.plusSeconds(i-40),1));s.continuo(T.plusSeconds(120));ok(db.act.values().iterator().next().counter==43,"01 actualiza 40 -> 43 sin cambiar estado");sql=db.comandos.get(1);ok(sql.contains("[EjecucionesConsecutivas]=43")&&!sql.contains("INSERT INTO dbo.[AlarmasActivasEventos]")&&!sql.contains("INSERT INTO dbo.[AlarmasActivasDetalle]"),"Ciclo con repeticiones solo actualiza resumen y recibos");
   elastic.datos.add(PruebasSqlV02.hit("up-final",T.plusSeconds(121),0));s.continuo(T.plusSeconds(240));ok(db.act.isEmpty()&&db.cerradas==1&&db.contadoresCerrados.values().iterator().next()==43,"UP=1 archiva incidencia con 43 fallos");sql=db.comandos.get(2);String actualizacion=Arrays.stream(sql.split("\n")).filter(l->l.contains("UPDATE dbo.[AlarmasActivasASM] SET")).findFirst().get();ok(!actualizacion.contains("[EjecucionesConsecutivas]"),"El OK no escribe la columna de fallos");ok(sql.contains("DELETE FROM dbo.AlarmasActivasASM")&&sql.contains("AND EjecucionesConsecutivas=43"),"Archivo por trigger verifica que se conserve 43");ok(!sql.contains("[recoveryCounter]")&&!sql.contains("ALTER TABLE"),"No crea ni persiste columna de UP");
   JsonObject cerrada=reporte.datos.getAsJsonArray("cerradasDuranteEjecucion").get(0).getAsJsonObject();ok(cerrada.get("counter").getAsInt()==43&&cerrada.get("recoveryCounter").getAsInt()==1,"Reporte distingue fallos archivados y UP");JsonObject aviso=ColaWebhookSql.aviso(p.getProperty("state.source"),db.registros.get(db.registros.size()-1),p);String resumen=aviso.getAsJsonObject("cuerpo").get("Summary").getAsString();ok(resumen.contains("OK consecutivos: 1")&&!resumen.contains("OK consecutivos: 43"),"Webhook UP conserva contador de recuperaciones correcto");
  }
 }
 static void parcialYreinicio(Path dir)throws Exception{
  Properties p=PruebasSqlV02.config(dir);p.setProperty("toleranciaUp","3");Db db=new Db(p);Alarm seed=PruebasSqlV02.semilla();seed.counter=40;db.act.put(seed.failure.alarmKey(),seed);PruebasSqlV02.Elastic elastic=new PruebasSqlV02.Elastic();elastic.datos.add(PruebasSqlV02.hit("up-a",T.minusSeconds(60),0));
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"recuperacion-parcial")){
   ReporteEjecucionSql r=new ReporteEjecucionSql(dir.resolve("reportes"));ServicioAlarmasSql s=servicio(dir,p,db,elastic,cola,r);s.iniciar(true);s.inicial(0,T);ok(db.act.values().iterator().next().counter==40&&db.act.values().iterator().next().recovering,"Primer UP solo activa EnRecuperacion y conserva 40");ok(!db.comandos.get(0).contains("INSERT INTO dbo.[AlarmasActivasEventos]"),"UP parcial no crea evento de recuperacion");
   elastic.datos.add(PruebasSqlV02.hit("up-b",T.plusSeconds(60),0));s.continuo(T.plusSeconds(120));ok(activa(r).get("counter").getAsInt()==40&&activa(r).get("recoveryCounter").getAsInt()==2,"Dentro de la ejecucion acumula 2 UP en memoria, SQL sigue en 40");s.continuo(T.plusSeconds(121));ok(activa(r).get("recoveryCounter").getAsInt()==2,"Relectura duplicada no suma UP");
  }
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"recuperacion-parcial")){
   ReporteEjecucionSql r=new ReporteEjecucionSql(dir.resolve("reinicio"));ServicioAlarmasSql s=servicio(dir,p,db,elastic,cola,r);s.iniciar(true);ok(activa(r).get("counter").getAsInt()==40&&activa(r).get("recoveryCounter").getAsInt()==1,"Al reiniciar desde SQL EnRecuperacion equivale a primer UP");
   elastic.datos.add(PruebasSqlV02.hit("up-c",T.plusSeconds(180),0));s.continuo(T.plusSeconds(240));ok(db.act.size()==1&&activa(r).get("recoveryCounter").getAsInt()==2,"UP nuevo tras reinicio es segundo; no cierra anticipadamente");elastic.datos.add(PruebasSqlV02.hit("up-d",T.plusSeconds(300),0));s.continuo(T.plusSeconds(360));ok(db.act.isEmpty()&&db.contadoresCerrados.get(7)==40,"Al alcanzar umbral despues del reinicio archiva 40 fallos");
  }
 }
 static void rollbackUP(Path dir)throws Exception{
  Properties p=PruebasSqlV02.config(dir);p.setProperty("toleranciaUp","2");Db db=new Db(p);Alarm seed=PruebasSqlV02.semilla();seed.counter=40;db.act.put(seed.failure.alarmKey(),seed);PruebasSqlV02.Elastic elastic=new PruebasSqlV02.Elastic();elastic.datos.add(PruebasSqlV02.hit("up-con-fallo-sql",T.minusSeconds(60),0));
  try(ColaWebhookSql cola=new ColaWebhookSql(dir.resolve("cola"),"rollback-up")){
   ReporteEjecucionSql r=new ReporteEjecucionSql(dir.resolve("reportes"));ServicioAlarmasSql s=servicio(dir,p,db,elastic,cola,r);s.iniciar(true);db.falla=true;boolean fallo=false;try{s.inicial(0,T);}catch(java.sql.SQLException ex){fallo=true;}ok(fallo&&!db.act.values().iterator().next().recovering&&db.hashes.isEmpty(),"Rollback de UP no cambia flag, contador ni recibos confirmados");
   db.falla=false;s.inicial(0,T);ok(db.act.size()==1&&db.act.values().iterator().next().counter==40&&activa(r).get("recoveryCounter").getAsInt()==1,"Reintentar UP fallido lo cuenta una vez");elastic.datos.add(PruebasSqlV02.hit("segundo-up",T.plusSeconds(60),0));s.continuo(T.plusSeconds(120));ok(db.act.isEmpty()&&db.contadoresCerrados.get(7)==40,"Segundo UP real cierra sin adelanto por intento fallido");
  }
 }
 static void recargaRealDeClase()throws Exception{
  PruebasEvidenciasV03.Jdbc j=new PruebasEvidenciasV03.Jdbc();Map<String,Object> row=PruebasEvidenciasV03.fila(93,"MASM","BETA_Tour","RobotBeta");row.put("EnRecuperacion",true);row.put("EjecucionesConsecutivas",40);j.filas.add(row);Properties p=new Properties();try(RepositorioAlarmasSql r=new RepositorioAlarmasSql(j::abrir,p,AplicacionAlarmasSql.identidad(p))){Alarm a=r.cargarActivas().values().iterator().next();ok(a.counter==40&&a.recovering&&a.recoveryCounter==1,"Repositorio JDBC reconstruye 40 fallos y un UP desde flag SQL");}
 }
 public static void main(String[] args)throws Exception{Path p=Files.createTempDirectory("asm-contadores-v031-");try{motor();cuarentaYcierre(p.resolve("cuarenta"));parcialYreinicio(p.resolve("reinicio"));rollbackUP(p.resolve("rollback-up"));recargaRealDeClase();System.out.println("PruebasContadoresV031 OK: "+n+" comprobaciones; sin SQL/Elastic/webhook reales.");}finally{try(java.util.stream.Stream<Path> fs=Files.walk(p)){for(Path f:(Iterable<Path>)fs.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(f);}}}
}
