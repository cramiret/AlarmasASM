package net.nextret.alarmas.asm.persistencia.sql;
import com.google.gson.*;
import net.nextret.alarmas.asm.configuracion.FiltroResultados;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.ejecucion.sql.LoteResultadosSql;
import net.nextret.alarmas.asm.exportacion.sql.LotePersistenciaSql;

/** Seis tablas, una transaccion por ejecucion/ciclo; reserva de escritor por sesion. */
public final class RepositorioAlarmasSql implements AlmacenAlarmasSql {
 public interface Fabrica {Connection abrir()throws Exception;}
 private final Fabrica fabrica;private final Properties p;private final FiltroResultados filtro;private final JsonObject identidad;private Connection db;public boolean commitIncierto;
 private static Calendar utc(){return Calendar.getInstance(TimeZone.getTimeZone("UTC"));}
 public RepositorioAlarmasSql(Fabrica fabrica,Properties p,JsonObject identidad){this.fabrica=fabrica;this.p=p;this.identidad=identidad;this.filtro=new FiltroResultados(p);}
 private int timeout(){return Integer.parseInt(p.getProperty("sql.queryTimeoutSeconds","30"));}
 public Connection conexion()throws Exception {
  if(db==null||db.isClosed()){
   db=fabrica.abrir();try{db.setAutoCommit(true);
   try(Statement s=db.createStatement()){s.setQueryTimeout(timeout());s.execute("DECLARE @R int; EXEC @R=sys.sp_getapplock @Resource=N'AlarmasASM-v02-UserManagement',@LockMode='Exclusive',@LockOwner='Session',@LockTimeout=0; IF @R<0 RAISERROR(N'Otro proceso ASM SQL esta conectado como escritor a esta base.',16,1);");}
   ejecutar(db,LotePersistenciaSql.esquema(),timeout());}catch(Exception e){invalidar();throw e;}
  }
  return db;
 }
 public JsonObject contexto()throws Exception {Connection c=conexion();JsonObject o=new JsonObject();try(Statement s=c.createStatement()){s.setQueryTimeout(timeout());try(ResultSet r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('ProductVersion')),CONVERT(nvarchar(128),SERVERPROPERTY('ServerName'))")){r.next();o.addProperty("base",r.getString(1));o.addProperty("versionMotor",r.getString(2));o.addProperty("servidor",r.getString(3));}}return o;}
 public Instant progreso()throws Exception {try(PreparedStatement s=conexion().prepareStatement("SELECT VentanaHastaUtc FROM dbo.AlarmasLecturaProgreso WHERE FuenteClave=?")){s.setQueryTimeout(timeout());s.setString(1,identidad.get("origen").getAsString());try(ResultSet r=s.executeQuery()){return r.next()?fecha(r,1):null;}}}
 public int siguienteId()throws Exception {try(Statement s=conexion().createStatement()){s.setQueryTimeout(timeout());try(ResultSet r=s.executeQuery("SELECT ISNULL(MAX(IncidenciaId),0) FROM (SELECT IncidenciaId FROM dbo.AlarmasActivasASM UNION ALL SELECT IncidenciaId FROM dbo.AlarmasCerradasASM) x")){r.next();return Math.addExact(r.getInt(1),1);}}}
 private String clientes(){StringJoiner j=new StringJoiner(",");for(JsonElement e:identidad.getAsJsonObject("clientes").asMap().values())j.add(Integer.toString(e.getAsInt()));return j.toString();}
 public Map<String,Alarm> cargarActivas()throws Exception {return cargarActivas(true);}
 public Map<String,Alarm> cargarContextoActivas()throws Exception {return cargarActivas(false);}
 private Map<String,Alarm> cargarActivas(boolean aplicarNombres)throws Exception {
  Map<String,Alarm> out=new LinkedHashMap<String,Alarm>();String q="SELECT a.*,d.FechaResultadoUtc AS D_Fecha,d.NameIdentificador AS D_Identificador,d.PathCaptura,d.PathVideo,d.PathHar,d.PathReport,d.PathLog,d.Browser,d.UrlFailed FROM dbo.AlarmasActivasASM a LEFT JOIN dbo.AlarmasActivasDetalle d ON d.IncidenciaId=a.IncidenciaId WHERE a.Entorno COLLATE Latin1_General_BIN2 IN ("+filtro.tecnologiasSql()+") AND a.idCliente IN ("+clientes()+")";
  try(Statement s=conexion().createStatement()){s.setQueryTimeout(timeout());try(ResultSet r=s.executeQuery(q)){while(r.next()){
   if(aplicarNombres&&!filtro.acepta(r.getString("Entorno"),r.getString("NameTest"),r.getString("NameRobot")))continue;
   if(out.size()>=10000)throw new SQLException("Demasiadas incidencias activas");Alarm a=new Alarm();Event e=new Event();e.client=r.getInt("idCliente");e.test=r.getInt("idTest");e.step=r.getInt("idPaso");e.robot=r.getInt("idRobot");e.error=r.getInt("idError");e.group=r.getInt("idGrupTest");e.technology=r.getString("Entorno");e.testName=r.getString("NameTest");e.robotName=r.getString("NameRobot");e.stepName=r.getString("NamePaso");e.errorText=r.getString("TipoError");e.aiClass=r.getString("ClaseErrorIa");e.aiReason=r.getString("DescErrorIa");e.resultId=r.getString("D_Identificador");if(e.resultId==null)e.resultId=r.getString("NameIdentificador");e.time=fecha(r,"D_Fecha");if(e.time==null)e.time=fecha(r,"FechaLastUpdateUtc");e.index=p.getProperty("elastic.dataStream","itnow-asm");e.documentId="sql-hidratacion-"+r.getInt("IncidenciaId");e.ok=false;e.source=new JsonObject();
   e.source=RestauradorEvidenciasSql.restaurar(e.technology,r::getString);
   a.id=r.getInt("IncidenciaId");a.state=r.getString("Estado");a.counter=r.getInt("EjecucionesConsecutivas");a.recovering=r.getBoolean("EnRecuperacion");a.recoveryCounter=a.recovering?1:0;a.start=fecha(r,"FechaInicioIncidenciaUtc");a.last=fecha(r,"FechaLastUpdateUtc");a.down=fecha(r,"FechaDownUtc");a.up=null;a.failure=e;
   if(!Arrays.asList("WARNING","DOWN").contains(a.state)||a.counter<1||e.error==0||a.start==null||a.last==null)throw new SQLException("Activa SQL incompleta/incompatible: "+a.id);
   if(out.put(e.alarmKey(),a)!=null)throw new SQLException("Dos activas para el mismo cliente/tecnologia/tour/paso; revisar datos");
  }}}
  return out;
 }
 /** Orden durable tambien para seguimientos que ya no tienen incidencia activa. */
 public Map<String,Instant> ultimosResultados()throws Exception {
  Map<String,Instant> out=new HashMap<String,Instant>();String q="SELECT idCliente,Entorno,idTest,idPaso,MAX(FechaResultadoUtc) FROM dbo.AlarmasResultadosProcesados WHERE idCliente IN ("+clientes()+") AND Entorno COLLATE Latin1_General_BIN2 IN ("+filtro.tecnologiasSql()+") AND EstadoProceso IN (N'APLICADO',N'SIN_INCIDENCIA') GROUP BY idCliente,Entorno,idTest,idPaso";
  try(Statement s=conexion().createStatement()){s.setQueryTimeout(timeout());try(ResultSet r=s.executeQuery(q)){while(r.next()){if(out.size()>=100000)throw new SQLException("Demasiados seguimientos en recibos SQL");out.put(r.getInt(1)+":"+r.getString(2)+":"+r.getInt(3)+":"+r.getInt(4),fecha(r,5));}}}return out;
 }
 public Set<String> recibos(Instant desde,Instant hasta)throws Exception {
  Set<String> seen=new HashSet<String>();try(PreparedStatement s=conexion().prepareStatement("SELECT IndiceElastic,DocumentoElastic FROM dbo.AlarmasResultadosProcesados WHERE idCliente IN ("+clientes()+") AND Entorno COLLATE Latin1_General_BIN2 IN ("+filtro.tecnologiasSql()+") AND FechaResultadoUtc>=? AND FechaResultadoUtc<?")){s.setQueryTimeout(timeout());s.setTimestamp(1,Timestamp.from(desde),utc());s.setTimestamp(2,Timestamp.from(hasta),utc());try(ResultSet r=s.executeQuery()){while(r.next()){if(seen.size()>=1000000)throw new SQLException("Demasiados recibos en rango");seen.add(LoteResultadosSql.documento(r.getString(1),r.getString(2)));}}}return seen;
 }
 public static final class Intervalo {public String clave;public Instant desde,hasta;}
 public List<Intervalo> cerradas(Instant desde,Instant hasta)throws Exception {
  List<Intervalo> out=new ArrayList<Intervalo>();try(PreparedStatement s=conexion().prepareStatement("SELECT idCliente,Entorno,idTest,idPaso,FechaInicioIncidenciaUtc,FechaFinIncidenciaUtc FROM dbo.AlarmasCerradasASM WHERE idCliente IN ("+clientes()+") AND Entorno COLLATE Latin1_General_BIN2 IN ("+filtro.tecnologiasSql()+") AND FechaFinIncidenciaUtc>=? AND FechaInicioIncidenciaUtc<?")){s.setQueryTimeout(timeout());s.setTimestamp(1,Timestamp.from(desde),utc());s.setTimestamp(2,Timestamp.from(hasta),utc());try(ResultSet r=s.executeQuery()){while(r.next()){if(out.size()>=100000)throw new SQLException("Demasiadas cerradas en rango");Intervalo i=new Intervalo();i.clave=r.getInt(1)+":"+r.getString(2)+":"+r.getInt(3)+":"+r.getInt(4);i.desde=fecha(r,5);i.hasta=fecha(r,6);out.add(i);}}}return out;
 }
 public void guardar(List<JsonObject> txs,Instant hasta,Instant observado,boolean rollbackPrueba)throws Exception {
  Connection c=conexion();commitIncierto=false;c.setAutoCommit(false);boolean intentoCommit=false;
  try {
   // SELECT sobre tabla inicia tambien la transaccion implicita de SQL Server antes del applock transaccional.
   ejecutar(c,"SELECT TOP (1) FuenteClave FROM dbo.AlarmasLecturaProgreso",timeout());
   if(txs.isEmpty())ejecutar(c,LotePersistenciaSql.construir(Collections.<JsonObject>emptyList(),identidad,hasta,observado),timeout());
   int tamano=Integer.parseInt(p.getProperty("sql.batchSize","500"));if(tamano<1||tamano>500)throw new IllegalArgumentException("sql.batchSize debe estar entre 1 y 500");
   for(int n=0;n<txs.size();n+=tamano)ejecutar(c,LotePersistenciaSql.construir(txs.subList(n,Math.min(n+tamano,txs.size())),identidad,hasta,observado),timeout());
   if(rollbackPrueba){validarRollback(c,txs);c.rollback();}else{intentoCommit=true;c.commit();}
   // Si falla tambien esta confirmacion del modo JDBC, conservar el lote local para verificar los recibos.
   c.setAutoCommit(true);
  } catch(Exception e){commitIncierto=intentoCommit;try{c.rollback();}catch(SQLException x){e.addSuppressed(x);}invalidar();throw e;}
 }
 /** Comprobaciones dentro de la transaccion sintetica, antes de revertirla. */
 private void validarRollback(Connection c,List<JsonObject> txs)throws SQLException {
  if(txs.size()!=41||!identidad.get("origen").getAsString().startsWith("ASM_TEST_V02_"))throw new SQLException("Lote reservado de validacion invalido");
  String fuente=identidad.get("origen").getAsString();
  try(PreparedStatement s=c.prepareStatement("SELECT COUNT(*) FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=?")){s.setString(1,fuente);s.setQueryTimeout(timeout());try(ResultSet r=s.executeQuery()){r.next();if(r.getInt(1)!=41)throw new SQLException("Validacion: faltan recibos sinteticos");}}
  String q="SELECT COUNT(*) FROM dbo.AlarmasCerradasASM WHERE idCliente=1 AND idTest=2147000001 AND idPaso=1 AND TipoCierre=N'RECUPERACION' AND EjecucionesConsecutivas=40 AND FechaFinIncidenciaUtc=CONVERT(datetime2(3),'2001-01-01T00:00:41.000',126)";
  try(Statement s=c.createStatement()){s.setQueryTimeout(timeout());try(ResultSet r=s.executeQuery(q)){r.next();if(r.getInt(1)!=1)throw new SQLException("Validacion: trigger, cierre o contador final incorrectos");}}
 }
 public Map<Integer,Integer> resolverIds(List<JsonObject> transiciones)throws Exception {
  Map<Integer,Integer> ids=new HashMap<Integer,Integer>();for(JsonObject t:transiciones){JsonObject a=t.getAsJsonObject("registro").getAsJsonObject("alarma"),f=a.getAsJsonObject("failure");int local=a.get("id").getAsInt();if(ids.containsKey(local))continue;
   String sql="SELECT IncidenciaId FROM (SELECT IncidenciaId,idCliente,Entorno,idTest,idPaso,FechaInicioIncidenciaUtc FROM dbo.AlarmasActivasASM UNION ALL SELECT IncidenciaId,idCliente,Entorno,idTest,idPaso,FechaInicioIncidenciaUtc FROM dbo.AlarmasCerradasASM) x WHERE idCliente=? AND Entorno=? AND idTest=? AND idPaso=? AND FechaInicioIncidenciaUtc=?";
   try(PreparedStatement s=conexion().prepareStatement(sql)){s.setQueryTimeout(timeout());s.setInt(1,f.get("client").getAsInt());s.setString(2,f.get("technology").getAsString());s.setInt(3,f.get("test").getAsInt());s.setInt(4,f.get("step").getAsInt());s.setTimestamp(5,Timestamp.from(Instant.parse(a.get("start").getAsString())),utc());try(ResultSet r=s.executeQuery()){if(!r.next())throw new SQLException("Incidencia no resuelta tras COMMIT");int id=r.getInt(1);if(r.next())throw new SQLException("Incidencia SQL ambigua");ids.put(local,id);}}
  }return ids;
 }
 public int recibosConfirmados(List<String> hashes)throws Exception {
  int n=0;for(int i=0;i<hashes.size();i+=300){List<String> lote=hashes.subList(i,Math.min(i+300,hashes.size()));StringJoiner q=new StringJoiner(",");for(String h:lote){if(!h.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Huella invalida");q.add("0x"+h);}try(Statement s=conexion().createStatement()){s.setQueryTimeout(timeout());try(ResultSet r=s.executeQuery("SELECT COUNT(*) FROM dbo.AlarmasResultadosProcesados WHERE DocumentoHash IN ("+q+")")){r.next();n+=r.getInt(1);}}}return n;
 }
 public void fechaEnvio(int id,String tipo,Instant instante)throws Exception {
  if(tipo.equals("WARNING"))return;String col=tipo.equals("DOWN")?"FechaEnvioDownUtc":"FechaEnvioUpUtc";Connection c=conexion();c.setAutoCommit(false);
  try{int filas=0;for(String tabla:Arrays.asList("AlarmasActivasASM","AlarmasCerradasASM"))try(PreparedStatement s=c.prepareStatement("UPDATE dbo."+tabla+" SET "+col+"=COALESCE("+col+",?) WHERE IncidenciaId=?")){s.setQueryTimeout(timeout());s.setTimestamp(1,Timestamp.from(instante),utc());s.setInt(2,id);filas+=s.executeUpdate();}if(filas!=1)throw new SQLException("Incidencia del aviso inexistente/duplicada");c.commit();}catch(Exception e){try{c.rollback();}catch(Exception ignored){}invalidar();throw e;}finally{if(db!=null)db.setAutoCommit(true);}
 }
 public JsonObject conteos()throws Exception {JsonObject o=new JsonObject();for(String t:Arrays.asList("AlarmasActivasASM","AlarmasActivasDetalle","AlarmasActivasEventos","AlarmasCerradasASM","AlarmasLecturaProgreso","AlarmasResultadosProcesados"))try(Statement s=conexion().createStatement()){s.setQueryTimeout(timeout());try(ResultSet r=s.executeQuery("SELECT COUNT_BIG(*) FROM dbo."+t)){r.next();o.addProperty(t,r.getLong(1));}}return o;}
 public static void ejecutar(Connection c,String sql,int timeout)throws SQLException {try(Statement s=c.createStatement()){s.setQueryTimeout(timeout);boolean datos=s.execute(sql);for(;;){if(datos){try(ResultSet r=s.getResultSet()){while(r.next()){} }}else if(s.getUpdateCount()==-1)break;datos=s.getMoreResults(Statement.CLOSE_CURRENT_RESULT);}}}
 private static Instant fecha(ResultSet r,String col)throws SQLException{Timestamp t=r.getTimestamp(col,utc());return t==null?null:t.toInstant();}
 private static Instant fecha(ResultSet r,int col)throws SQLException{Timestamp t=r.getTimestamp(col,utc());return t==null?null:t.toInstant();}
 public void invalidar(){if(db!=null)try{db.close();}catch(SQLException ignored){}db=null;}
 public boolean commitIncierto(){return commitIncierto;}
 public void close(){invalidar();}
}
