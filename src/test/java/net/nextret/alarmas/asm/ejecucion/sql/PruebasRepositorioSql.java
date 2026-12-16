package net.nextret.alarmas.asm.ejecucion.sql;

import com.google.gson.JsonObject;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import net.nextret.alarmas.asm.persistencia.sql.RepositorioAlarmasSql;
import net.nextret.alarmas.asm.configuracion.CredencialesSql;

/** Prueba el contrato JDBC y sus fallos; no simula ni afirma ejecutar el dialecto SQL Server. */
public final class PruebasRepositorioSql {
 static int checks;
 static void ok(boolean b,String s){checks++;if(!b)throw new AssertionError(s);}
 static Object base(Class<?> t){if(t==boolean.class)return false;if(t==int.class)return 0;if(t==long.class)return 0L;return null;}
 static final class Jdbc implements InvocationHandler {
  boolean cerrado,falloEscritura,falloCommit,falloRestaurar,falloReserva;int commits,rollbacks,cierres,modos,ejecuciones;boolean selectTabla;
  Connection abrir(){return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},this);}
  public Object invoke(Object proxy,Method m,Object[] a)throws Throwable {
   String n=m.getName();
   if(n.equals("isClosed"))return cerrado;
   if(n.equals("close")){cerrado=true;cierres++;return null;}
   if(n.equals("setAutoCommit")){modos++;if(Boolean.TRUE.equals(a[0])&&commits>0&&falloRestaurar)throw new SQLException("Fallo al restaurar modo");return null;}
   if(n.equals("commit")){commits++;if(falloCommit)throw new SQLException("Respuesta COMMIT perdida");return null;}
   if(n.equals("rollback")){rollbacks++;return null;}
   if(n.equals("createStatement"))return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Statement.class},(p,x,v)->{
    if(x.getName().equals("execute")){ejecuciones++;String sql=(String)v[0];if(sql.startsWith("SELECT TOP (1)"))selectTabla=true;if(falloReserva&&sql.contains("LockOwner='Session'"))throw new SQLException("Reserva denegada");if(falloEscritura&&sql.contains("DECLARE @Fuente"))throw new SQLException("Escritura rechazada");return false;}
    if(x.getName().equals("getUpdateCount"))return -1;
    return base(x.getReturnType());
   });
   return base(m.getReturnType());
  }
 }
 static RepositorioAlarmasSql repo(Jdbc j){Properties p=new Properties();p.setProperty("sql.batchSize","1");JsonObject id=new JsonObject(),c=new JsonObject();c.addProperty("itnow-asm",1);id.add("clientes",c);id.addProperty("origen","TEST_JDBC");id.addProperty("tecnologia","MASM");return new RepositorioAlarmasSql(j::abrir,p,id);}
 static void jdbc()throws Exception {
  Jdbc bien=new Jdbc();try(RepositorioAlarmasSql r=repo(bien)){r.guardar(Collections.emptyList(),Instant.EPOCH,null,false);ok(bien.commits==1&&bien.rollbacks==0,"COMMIT unico");ok(bien.selectTabla,"Abre transaccion sobre tabla antes del applock");ok(!r.commitIncierto(),"Confirmacion inequívoca");}ok(bien.cerrado,"Cierra y libera sesion");
  Jdbc error=new Jdbc();error.falloEscritura=true;try(RepositorioAlarmasSql r=repo(error)){boolean f=false;try{r.guardar(Collections.emptyList(),Instant.EPOCH,null,false);}catch(SQLException ex){f=true;}ok(f&&error.commits==0&&error.rollbacks==1,"Error en lote revierte sin COMMIT");ok(!r.commitIncierto()&&error.cerrado,"Rollback conocido cierra conexion");}
  for(boolean restaurar:new boolean[]{false,true}){Jdbc perdido=new Jdbc();perdido.falloCommit=!restaurar;perdido.falloRestaurar=restaurar;try(RepositorioAlarmasSql r=repo(perdido)){boolean f=false;try{r.guardar(Collections.emptyList(),Instant.EPOCH,null,false);}catch(SQLException ex){f=true;}ok(f&&r.commitIncierto(),"Conserva lote si falla COMMIT o restauracion posterior");ok(perdido.cerrado,"Invalida sesion incierta");}}
  Jdbc reserva=new Jdbc();reserva.falloReserva=true;try(RepositorioAlarmasSql r=repo(reserva)){boolean f=false;try{r.conexion();}catch(SQLException ex){f=true;}ok(f&&reserva.cerrado&&reserva.cierres==1,"Reserva denegada no deja sesion sin bloqueo");}
 }
 static void credenciales()throws Exception {
  Path dir=Files.createTempDirectory("asm-cred-sql-");try{Path f=dir.resolve("asm.local.properties");Properties p=new Properties();p.setProperty("auth.elastic.username","prueba-elastic");p.setProperty("auth.elastic.password","clave-elastic-ficticia");p.setProperty("sql.username","");p.setProperty("sql.password","");Files.write(f,new byte[0]);CredencialesSql.obtener(f,p,new BufferedReader(new StringReader("prueba-sql\nclave-sql-ficticia\n")));Properties guardado=new Properties();try(Reader r=Files.newBufferedReader(f,StandardCharsets.UTF_8)){guardado.load(r);}ok(guardado.getProperty("sql.username").equals("prueba-sql")&&guardado.getProperty("sql.password").equals("clave-sql-ficticia"),"Solicita y guarda SQL en mismo properties");ok(guardado.getProperty("auth.elastic.password").equals("clave-elastic-ficticia"),"Conserva credenciales Elastic");byte[] antes=Files.readAllBytes(f);CredencialesSql.obtener(f,p,new BufferedReader(new StringReader("")));ok(Arrays.equals(antes,Files.readAllBytes(f)),"Credenciales embebidas no preguntan ni reescriben");p.setProperty("sql.password","");CredencialesSql.obtener(f,p,new BufferedReader(new StringReader("reemplazo-ficticio\n")));ok(p.getProperty("sql.username").equals("prueba-sql")&&p.getProperty("sql.password").equals("reemplazo-ficticio"),"Pregunta solo parametro vacio");}finally{try(java.util.stream.Stream<Path> fs=Files.walk(dir)){for(Path f:(Iterable<Path>)fs.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(f);}}
 }
 public static void main(String[] args)throws Exception{jdbc();credenciales();System.out.println("PruebasRepositorioSql OK: "+checks+" comprobaciones JDBC/credenciales; sin acceso externo.");}
}
