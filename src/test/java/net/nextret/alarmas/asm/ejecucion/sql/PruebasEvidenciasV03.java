package net.nextret.alarmas.asm.ejecucion.sql;

import com.google.gson.*;
import java.lang.reflect.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.persistencia.sql.*;
import net.nextret.alarmas.asm.exportacion.sql.*;
import net.nextret.alarmas.asm.persistencia.archivos.CodecEstadoLocal;

public final class PruebasEvidenciasV03 {
 static int n;static void ok(boolean b,String m){n++;if(!b)throw new AssertionError(m);}
 static Event evento(String tecnologia,JsonObject raw){Event e=PruebasSqlV02.semilla().failure;e.technology=tecnologia;e.testName="Tour normal iPhone17";e.robotName="Robot normal";e.source=raw;e.time=Instant.parse("2026-12-21T12:00:00Z");e.documentId="evidencias";e.resultId="evidencias";return e;}
 static JsonObject tx(Event e){LoteResultadosSql l=new LoteResultadosSql("PRUEBA_V03",Collections.emptyMap(),Collections.emptyMap(),1,new Policy(2,1,false));return l.aplicar(e,false);}
 static Map<String,Object> detalle(String tec,JsonObject raw){return new MapeadorIncidenciaSql(true).mapear(tx(evento(tec,raw))).getDetalle();}
 static void mapeo()throws Exception {
  for(String log:new String[]{"20261217182109_100031.txt","carpeta/log.zip"})for(String report:new String[]{"20261217182109_100031.html","https://evidencia.invalid/reporte.zip?q=1"}){
   JsonObject s=new JsonObject();s.addProperty("pathError","captura.jpeg");s.addProperty("pathVideo","video.flv");s.addProperty("harFile",log);s.addProperty("urlFailed",report);s.addProperty("pathLog","NO_USAR.log");s.addProperty("pathReport","NO_USAR.html");Map<String,Object> d=detalle("MASM",s);
   ok(d.get("PathLog").equals(log)&&d.get("PathReport").equals(report),"MASM toma harFile/urlFailed literales, incluso ZIP");ok(d.get("PathHar")==null&&d.get("UrlFailed")==null,"MASM limpia destinos exclusivos Selenium");ok(d.get("PathCaptura").equals("captura.jpeg")&&d.get("PathVideo").equals("video.flv"),"Conserva captura y video");ok(d.get("Movil").equals("iPhone17")&&d.get("Browser")==null,"MASM normal sin BETA usa mismo mapeo");
   Map<String,String> row=new HashMap<String,String>();for(Map.Entry<String,Object> en:d.entrySet())if(en.getValue() instanceof String)row.put(en.getKey(),(String)en.getValue());JsonObject restaurado=RestauradorEvidenciasSql.restaurar("MASM",row::get);Map<String,Object> otra=detalle("MASM",restaurado);for(String k:Arrays.asList("PathLog","PathReport","PathCaptura","PathVideo","PathHar","UrlFailed"))ok(Objects.equals(d.get(k),otra.get(k)),"Escritura-recarga-escritura conserva "+k);
  }
  Map<String,Object> vacio=detalle("MASM",new JsonObject());for(String k:Arrays.asList("PathLog","PathReport","PathCaptura","PathVideo","PathHar","UrlFailed"))ok(vacio.get(k)==null,"Ausencia se conserva NULL: "+k);
  JsonObject web=new JsonObject();web.addProperty("harFile","sesion.har");web.addProperty("urlFailed","https://web.invalid/login");web.addProperty("browser","Chrome");Map<String,Object> d=detalle("SELENIUM",web);ok(d.get("PathHar").equals("sesion.har")&&d.get("UrlFailed").equals("https://web.invalid/login"),"Conserva mapeo existente Selenium");ok(d.get("PathLog")==null&&d.get("PathReport")==null&&d.get("Browser").equals("Chrome"),"No aplica reglas MASM a Selenium");
  Map<String,String> viejo=new HashMap<String,String>();viejo.put("PathHar","log-antiguo.txt");viejo.put("PathCaptura","foto.png");JsonObject v=RestauradorEvidenciasSql.restaurar("MASM",viejo::get);ok(v.get("harFile").getAsString().equals("log-antiguo.txt"),"Recupera TXT mal ubicado en PathHar sin alterar SQL");ok(v.get("urlFailed").isJsonNull(),"No inventa informe perdido cambiando extension");
  viejo.put("PathLog","log-correcto.zip");viejo.put("PathReport","reporte-correcto.html");viejo.put("UrlFailed","reporte-antiguo.html");v=RestauradorEvidenciasSql.restaurar("MASM",viejo::get);ok(v.get("harFile").getAsString().equals("log-correcto.zip")&&v.get("urlFailed").getAsString().equals("reporte-correcto.html"),"Prioridad a columnas corregidas cuando hay datos antiguos");
  viejo.clear();viejo.put("PathHar","traza.har");v=RestauradorEvidenciasSql.restaurar("MASM",viejo::get);ok(v.get("harFile").isJsonNull(),"No confunde HAR real con log MASM legado");
  JsonObject s=new JsonObject();s.addProperty("harFile","log.txt");s.addProperty("urlFailed","informe.html");JsonObject t=tx(evento("SELENIUM",web));JsonObject identidad=new JsonObject(),clientes=new JsonObject();clientes.addProperty("itnow-asm",1);identidad.add("clientes",clientes);identidad.addProperty("origen","PRUEBA_V03");JsonArray tech=new JsonArray();tech.add("MASM");tech.add("SELENIUM");identidad.add("tecnologias",tech);String sql=LotePersistenciaSql.construir(Collections.singletonList(t),identidad,Instant.parse("2026-12-21T12:01:00Z"),Instant.parse("2026-12-21T12:00:00Z"));ok(sql.contains("SELENIUM"),"Carga SQL valida lista de tecnologias del origen");
 }
 static Map<String,Object> fila(int id,String tec,String tour,String robot){Map<String,Object> r=new HashMap<String,Object>();r.put("IncidenciaId",id);r.put("idCliente",1);r.put("idTest",100000+id);r.put("idPaso",2);r.put("idRobot",4);r.put("idGrupTest",575);r.put("idError",1);r.put("Entorno",tec);r.put("NameTest",tour);r.put("NameRobot",robot);r.put("NamePaso","2 - Login");r.put("TipoError","fallo");r.put("ClaseErrorIa","Timeout");r.put("Estado","DOWN");r.put("EjecucionesConsecutivas",3);r.put("EnRecuperacion",false);r.put("NameIdentificador","resultado-"+id);r.put("D_Identificador","resultado-"+id);r.put("PathCaptura","foto.png");r.put("PathVideo","video.mp4");r.put("PathLog","correcto-"+id+".txt");r.put("PathReport","correcto-"+id+".html");for(String k:Arrays.asList("D_Fecha","FechaLastUpdateUtc","FechaInicioIncidenciaUtc","FechaDownUtc"))r.put(k,Timestamp.from(Instant.parse("2026-12-21T12:00:00Z")));return r;}
 static class Jdbc implements InvocationHandler{
  List<Map<String,Object>> filas=new ArrayList<Map<String,Object>>();List<String> consultas=new ArrayList<String>();boolean cerrado;
  Connection abrir(){return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},this);}
  public Object invoke(Object proxy,Method m,Object[] a)throws Exception{
   switch(m.getName()){
    case "isClosed":return cerrado;
    case "close":cerrado=true;return null;
    case "createStatement":return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Statement.class},(p,met,args)->{
     if(met.getName().equals("execute"))return false;
     if(met.getName().equals("getUpdateCount"))return -1;
     if(met.getName().equals("executeQuery")){String q=(String)args[0];consultas.add(q);List<Map<String,Object>> seleccion=new ArrayList<Map<String,Object>>();for(Map<String,Object> r:filas)if(q.contains("N'"+r.get("Entorno")+"'"))seleccion.add(r);int[] pos={-1};return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{ResultSet.class},(obj,mm,aa)->{
      if(mm.getName().equals("next"))return ++pos[0]<seleccion.size();
      Object v=aa!=null&&aa.length>0?seleccion.get(pos[0]).get(aa[0]):null;
      if(mm.getName().equals("getString"))return v==null?null:v.toString();
      if(mm.getName().equals("getInt"))return v==null?0:((Number)v).intValue();
      if(mm.getName().equals("getBoolean"))return Boolean.TRUE.equals(v);
      if(mm.getName().equals("getTimestamp"))return v;
      return PruebasRepositorioSql.base(mm.getReturnType());
     });}
     return PruebasRepositorioSql.base(met.getReturnType());
    });
    default:return PruebasRepositorioSql.base(m.getReturnType());
   }
  }
 }
 static void recargaJdbc()throws Exception{
  Jdbc j=new Jdbc();j.filas.add(fila(93,"MASM","BETA_Tour_iPhone17","Robot"));j.filas.add(fila(94,"MASM","Tour normal","Robot"));Map<String,Object> web=fila(95,"SELENIUM","BETA_WEB","RobotBeta");web.put("PathHar","web.har");web.put("UrlFailed","https://web.invalid/");j.filas.add(web);
  Properties p=new Properties();p.setProperty("query.technologies","MASM");JsonObject id=AplicacionAlarmasSql.identidad(p);
  try(RepositorioAlarmasSql r=new RepositorioAlarmasSql(j::abrir,p,id)){Map<String,Alarm> scope=r.cargarActivas();ok(scope.size()==1,"Recarga aplica nombres y tecnologia configurados");Alarm a=scope.values().iterator().next();ok(a.id==93&&a.counter==3&&a.state.equals("DOWN"),"Recarga mantiene identidad, estado y contador");ok(a.failure.source.get("harFile").getAsString().equals("correcto-93.txt")&&a.failure.source.get("urlFailed").getAsString().equals("correcto-93.html"),"Recarga JDBC reconstruye campos Elastic desde PathLog y PathReport");ok(r.cargarContextoActivas().size()==2,"Conserva contexto de otras activas MASM sin exponerlas como seleccionadas");ok(!j.consultas.get(0).contains("BETA_")&&j.consultas.get(0).contains("N'MASM'"),"SQL selecciona tecnologia; nombres se evaluan con la misma regla literal Java");}
  Properties todos=new Properties();todos.setProperty("query.technologies","MASM,SELENIUM");todos.setProperty("query.testName.contains","");todos.setProperty("query.robotName.contains","");j.cerrado=false;try(RepositorioAlarmasSql r=new RepositorioAlarmasSql(j::abrir,todos,AplicacionAlarmasSql.identidad(todos))){Map<String,Alarm> scope=r.cargarActivas();ok(scope.size()==3,"Carga varias tecnologias cuando estan configuradas");for(Alarm a:scope.values())if(a.failure.technology.equals("SELENIUM"))ok(a.failure.source.get("harFile").getAsString().equals("web.har"),"Recarga Selenium conserva PathHar");}
 }
 public static void main(String[] args)throws Exception{mapeo();recargaJdbc();System.out.println("PruebasEvidenciasV03 OK: "+n+" comprobaciones de mapeo, reinicio y JDBC simulado; sin SQL real.");}
}
