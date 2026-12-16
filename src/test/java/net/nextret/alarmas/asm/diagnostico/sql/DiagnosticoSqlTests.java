package net.nextret.alarmas.asm.diagnostico.sql;

import com.google.gson.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Validacion del contrato y del flujo de lectura con JDBC simulado. */
public final class DiagnosticoSqlTests {
 static int checks,consultas,timeouts;
 static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
 static int errores(JsonArray a){int n=0;for(JsonElement e:a)if(e.getAsJsonObject().get("nivel").getAsString().equals("ERROR"))n++;return n;}
 static JsonObject snapshot(JsonObject recurso){
  JsonObject d=new JsonObject();for(String k:Arrays.asList("columnas","pk","triggers","identidades","fk","permisos","catalogoClientes","checks"))d.add(k,new JsonArray());
  for(Map.Entry<String,JsonElement> t:recurso.getAsJsonObject("tablas").entrySet()){
   for(JsonElement x:t.getValue().getAsJsonObject().getAsJsonArray("columnas")){
    JsonObject e=x.getAsJsonObject(),a=new JsonObject();a.addProperty("Tabla",t.getKey());a.add("Columna",e.get("columna"));a.add("Tipo",e.get("tipo"));a.add("Longitud",e.get("longitud"));a.add("Escala",e.get("escala"));a.add("Nulable",e.get("nulable"));a.add("Identidad",e.get("identidad"));d.getAsJsonArray("columnas").add(a);
    if(e.get("identidad").getAsBoolean()){JsonObject i=new JsonObject();i.addProperty("Tabla",t.getKey());i.addProperty("Incremento",1);i.addProperty("Semilla",1);i.addProperty("UltimoValor",54);d.getAsJsonArray("identidades").add(i);}
   }
   int n=0;for(JsonElement pk:t.getValue().getAsJsonObject().getAsJsonArray("pk")){JsonObject i=new JsonObject();i.addProperty("Tabla",t.getKey());i.add("Columna",pk);i.addProperty("Orden",++n);d.getAsJsonArray("pk").add(i);}
   for(String p:Arrays.asList("SELECT","INSERT","UPDATE","DELETE")){JsonObject i=new JsonObject();i.addProperty("Tabla",t.getKey());i.addProperty("Permiso",p);i.addProperty("Valor",1);d.getAsJsonArray("permisos").add(i);}
  }
  JsonObject t=new JsonObject();t.add("Nombre",recurso.get("trigger"));t.addProperty("Deshabilitado",false);t.addProperty("EnLugarDe",false);t.addProperty("Evento","DELETE");t.addProperty("Definicion","INSERT INTO dbo.AlarmasCerradasASM SELECT * FROM deleted");d.getAsJsonArray("triggers").add(t);
  JsonObject c=new JsonObject();c.addProperty("idCliente",1);c.addProperty("NombreCliente","Cliente de prueba");c.addProperty("IndexElasticCliente","itnow-asm");d.getAsJsonArray("catalogoClientes").add(c);return d;
 }
 static Object defecto(Class<?> t){if(t==boolean.class)return false;if(t==int.class)return 0;if(t==long.class)return 0L;return null;}
 static ResultSet filas(JsonArray a){
  List<JsonObject> list=new ArrayList<JsonObject>();for(JsonElement e:a)list.add(e.getAsJsonObject());List<String> cols=new ArrayList<String>();if(!list.isEmpty())cols.addAll(list.get(0).keySet());int[] index={-1};
  ResultSetMetaData md=(ResultSetMetaData)Proxy.newProxyInstance(DiagnosticoSqlTests.class.getClassLoader(),new Class<?>[]{ResultSetMetaData.class},(p,m,x)->m.getName().equals("getColumnCount")?cols.size():m.getName().equals("getColumnLabel")?cols.get((Integer)x[0]-1):defecto(m.getReturnType()));
  return (ResultSet)Proxy.newProxyInstance(DiagnosticoSqlTests.class.getClassLoader(),new Class<?>[]{ResultSet.class},(p,m,x)->{
   if(m.getName().equals("next"))return ++index[0]<list.size();if(m.getName().equals("getMetaData"))return md;
   if(m.getName().equals("getObject")){JsonElement e=list.get(index[0]).get(cols.get((Integer)x[0]-1));if(e==null||e.isJsonNull())return null;if(e.getAsJsonPrimitive().isBoolean())return e.getAsBoolean();if(e.getAsJsonPrimitive().isNumber())return e.getAsBigDecimal();return e.getAsString();}return defecto(m.getReturnType());
  });
 }
 static JsonArray fila(String k,String valor){JsonObject o=new JsonObject();o.addProperty(k,valor);JsonArray a=new JsonArray();a.add(o);return a;}
 static Connection conexion(JsonObject data){
  Statement stmt=(Statement)Proxy.newProxyInstance(DiagnosticoSqlTests.class.getClassLoader(),new Class<?>[]{Statement.class},(p,m,x)->{
   if(m.getName().equals("setQueryTimeout")){check(((Integer)x[0])==5,"Aplica timeout por consulta");timeouts++;return null;}
   if(m.getName().equals("executeQuery")){
    String sql=(String)x[0];consultas++;check(sql.startsWith("SELECT "),"Solo SELECT al driver");
    JsonArray a=new JsonArray();
    if(sql.contains("HAS_PERMS_BY_NAME")) {JsonObject o=new JsonObject();o.addProperty("Valor",1);a.add(o);}
    else if(sql.contains("COUNT_BIG")){JsonObject o=new JsonObject();o.addProperty("Filas",0);a.add(o);}
    else if(sql.contains("SERVERPROPERTY"))a=fila("BaseActual","UserManagement");
    else if(sql.contains("sys.identity_columns"))a=data.getAsJsonArray("identidades");
    else if(sql.contains("sys.foreign_keys"))a=data.getAsJsonArray("fk");
    else if(sql.contains("sys.triggers"))a=data.getAsJsonArray("triggers");
    else if(sql.contains("sys.check_constraints"))a=data.getAsJsonArray("checks");
    else if(sql.contains("i.is_primary_key"))a=data.getAsJsonArray("pk");
    else if(sql.contains("FROM sys.tables t JOIN sys.columns"))a=data.getAsJsonArray("columnas");
    else if(sql.contains("FROM dbo.Clientes"))a=data.getAsJsonArray("catalogoClientes");
    else throw new SQLException("Consulta no prevista en la prueba");return filas(a);
   }
   if(m.getName().startsWith("execute")||m.getName().equals("addBatch"))throw new AssertionError("Intento de escritura");return defecto(m.getReturnType());
  });
  return (Connection)Proxy.newProxyInstance(DiagnosticoSqlTests.class.getClassLoader(),new Class<?>[]{Connection.class},(p,m,x)->m.getName().equals("createStatement")?stmt:defecto(m.getReturnType()));
 }
 public static void main(String[] args)throws Exception {
  Path temp=Files.createTempDirectory("asm-sql-diag-");
  try {
   JsonObject esperado=InspectorEsquemaSql.esperado(),correcto=snapshot(esperado);check(esperado.getAsJsonObject("tablas").size()==6,"Seis tablas en contrato");check(errores(InspectorEsquemaSql.evaluar(correcto,esperado))==0,"Esquema correcto aceptado");
   JsonObject mod=correcto.deepCopy();mod.getAsJsonArray("columnas").remove(0);check(errores(InspectorEsquemaSql.evaluar(mod,esperado))>0,"Detecta columna ausente");
   mod=correcto.deepCopy();mod.getAsJsonArray("columnas").get(1).getAsJsonObject().addProperty("Tipo","bigint");check(errores(InspectorEsquemaSql.evaluar(mod,esperado))>0,"Detecta tipo distinto");
   mod=correcto.deepCopy();mod.getAsJsonArray("columnas").get(0).getAsJsonObject().addProperty("Identidad",false);check(errores(InspectorEsquemaSql.evaluar(mod,esperado))>0,"Detecta falta IDENTITY");
   mod=correcto.deepCopy();mod.getAsJsonArray("triggers").get(0).getAsJsonObject().addProperty("Deshabilitado",true);check(errores(InspectorEsquemaSql.evaluar(mod,esperado))>0,"Detecta trigger deshabilitado");
   mod=correcto.deepCopy();mod.getAsJsonArray("pk").remove(0);check(errores(InspectorEsquemaSql.evaluar(mod,esperado))>0,"Detecta PK incompleta");
   for(String sql:Arrays.asList("DELETE FROM x","SELECT 1; DELETE FROM x","SELECT x INTO y FROM z")){
    boolean fallo=false;try{InspectorEsquemaSql.consulta(null,sql,5);}catch(IllegalArgumentException e){fallo=true;}check(fallo,"Rechaza SQL con escrituras");
   }
   try(RegistroDiagnostico log=new RegistroDiagnostico(temp.resolve("salida"))){
    String secreto="Prueba\\\"clave-á";log.secreto(secreto);log.error("TEST",new SQLException("Mensaje con "+secreto,"08001",123));log.guardar();
    JsonObject j=JsonParser.parseString(new String(Files.readAllBytes(log.carpeta.resolve("diagnostico.json")),StandardCharsets.UTF_8)).getAsJsonObject();check(j.getAsJsonArray("errores").size()==1,"JSON valido con excepcion");check(!new String(Files.readAllBytes(log.carpeta.resolve("diagnostico.log")),StandardCharsets.UTF_8).contains(secreto),"Log no filtra clave");
    JsonObject recogido=InspectorEsquemaSql.recoger(conexion(correcto),log,5);check(errores(InspectorEsquemaSql.evaluar(recogido,esperado))==0,"Inspector completo con JDBC simulado");check(consultas==timeouts && consultas>30,"Todas las consultas acotadas");
   }
   Path cfg=temp.resolve("diagnostico.local.properties");Properties p=new Properties();p.setProperty("sql.username","");p.setProperty("sql.password","");try(Writer w=Files.newBufferedWriter(cfg,StandardCharsets.UTF_8)){p.store(w,"");}
   ConfiguracionDiagnosticoSql c=new ConfiguracionDiagnosticoSql(cfg,null);String[] claves=c.credenciales(new ConfiguracionDiagnosticoSql.Entrada(){public String usuario(){return "usuario-test";}public char[] password(){return "clave-test".toCharArray();}});check(claves[0].equals("usuario-test"),"Solicita credenciales vacias");
   Properties conexion=c.conexion(claves[0],claves[1]);check(!c.url().contains("clave-test")&&conexion.getProperty("password").equals("clave-test"),"Secretos separados de URL");
   ConfiguracionDiagnosticoSql recargada=new ConfiguracionDiagnosticoSql(cfg,"localhost");String[] guardadas=recargada.credenciales(new ConfiguracionDiagnosticoSql.Entrada(){public String usuario(){throw new AssertionError();}public char[] password(){throw new AssertionError();}});check(guardadas[1].equals("clave-test"),"Reinicio usa properties guardadas");check(recargada.host.equals("localhost"),"Permite host local para servidor");
   boolean fallo=false;try{new ConfiguracionDiagnosticoSql(cfg,"localhost;password=otra");}catch(IllegalArgumentException e){fallo=true;}check(fallo,"Rechaza parametros en host");
   System.out.println("DiagnosticoSqlTests OK: "+checks+" comprobaciones. Conexion SQL real pendiente.");
  } finally {try(java.util.stream.Stream<Path> s=Files.walk(temp)){for(Path p:(Iterable<Path>)s.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(p);}}
 }
}
