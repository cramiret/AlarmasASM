package net.nextret.alarmas.asm.configuracion;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
/** Credenciales de SQL en el mismo properties local; solo pregunta campos ausentes. */
public final class CredencialesSql {
 private CredencialesSql(){}
 public static void obtener(Path archivo,Properties p,BufferedReader entrada)throws Exception {
  String user=p.getProperty("sql.username",""),pass=p.getProperty("sql.password","");boolean cambio=false;
  if(user.trim().isEmpty()){System.out.print("Usuario SQL Server: ");System.out.flush();user=entrada.readLine();if(user==null||user.trim().isEmpty())throw new EOFException("Falta usuario SQL");user=user.trim();cambio=true;}
  if(pass.trim().isEmpty()){Console c=System.console();char[] a;if(c!=null)a=c.readPassword("Password SQL Server (oculta): ");else{System.out.print("Password SQL Server: ");System.out.flush();String s=entrada.readLine();a=s==null?null:s.toCharArray();}if(a==null)throw new EOFException("Falta password SQL");try{pass=new String(a);if(pass.trim().isEmpty())throw new IllegalArgumentException("Password SQL vacia");}finally{Arrays.fill(a,'\0');}cambio=true;}
  p.setProperty("sql.username",user);p.setProperty("sql.password",pass);
  if(cambio){Path tmp=Files.createTempFile(archivo.toAbsolutePath().getParent(),"config-sql-",".tmp");try{try(Writer w=Files.newBufferedWriter(tmp,StandardCharsets.UTF_8)){p.store(w,"Configuracion local AlarmasASM; contiene credenciales");}try{Files.move(tmp,archivo,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,archivo,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(tmp);}}
 }
}
