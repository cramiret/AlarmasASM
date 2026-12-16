package net.nextret.alarmas.asm.logs;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.sql.SQLException;
import java.util.*;
/** Un solo archivo <=2.000.000 bytes. Conserva las lineas UTF-8 mas recientes, sin archivos .1. */
public final class LogErroresAcotado {
 public static final int LIMITE=2000000;
 private final Path archivo;private final List<String> secretos=new ArrayList<String>();
 public LogErroresAcotado(Path archivo)throws IOException{this.archivo=archivo.toAbsolutePath();Files.createDirectories(this.archivo.getParent());}
 public void secreto(String s){if(s!=null&&!s.isEmpty())secretos.add(s);}
 public synchronized void error(String fase,Throwable error){
  StringBuilder s=new StringBuilder(Instant.now()+" | "+fase+"\n");Set<Throwable> vistos=Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());
  for(Throwable t=error;t!=null&&vistos.add(t)&&vistos.size()<12;t=t.getCause()){
   s.append(t.getClass().getName()).append(": ").append(t.getMessage()).append('\n');if(t instanceof SQLException)s.append("SQLState=").append(((SQLException)t).getSQLState()).append(" codigo=").append(((SQLException)t).getErrorCode()).append('\n');
   int n=0;for(StackTraceElement f:t.getStackTrace()){if(n++==12)break;s.append("  ").append(f).append('\n');}
  }
  String texto=s.toString();for(String clave:secretos)texto=texto.replace(clave,"[OCULTO]");
  try{agregar(texto);}catch(IOException e){System.err.println("No se pudo guardar el log acotado: "+e.getClass().getSimpleName());}
 }
 public synchronized void agregar(String texto)throws IOException {
  byte[] nuevo=texto.getBytes(StandardCharsets.UTF_8);if(nuevo.length>LIMITE/2){int desde=nuevo.length-LIMITE/2;while(desde<nuevo.length&&(nuevo[desde]&0xc0)==0x80)desde++;nuevo=Arrays.copyOfRange(nuevo,desde,nuevo.length);}
  long size=Files.exists(archivo)?Files.size(archivo):0;
  if(size+nuevo.length<=LIMITE){Files.write(archivo,nuevo,StandardOpenOption.CREATE,StandardOpenOption.APPEND);return;}
  int conservar=LIMITE-nuevo.length;byte[] cola;
  try(RandomAccessFile f=new RandomAccessFile(archivo.toFile(),"r")){int n=(int)Math.min(size,conservar);cola=new byte[n];f.seek(size-n);f.readFully(cola);}
  int inicio=0;while(inicio<cola.length&&cola[inicio]!='\n')inicio++;if(inicio<cola.length)inicio++;
  try(OutputStream out=Files.newOutputStream(archivo,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING)){out.write(cola,inicio,cola.length-inicio);out.write(nuevo);}
 }
}
