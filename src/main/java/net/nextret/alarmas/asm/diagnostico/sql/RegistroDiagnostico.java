package net.nextret.alarmas.asm.diagnostico.sql;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

/** Log secuencial UTF-8 y reporte persistido al finalizar cada fase. */
public final class RegistroDiagnostico implements AutoCloseable {
    public final Path carpeta;
    public final JsonObject reporte=new JsonObject();
    private final BufferedWriter log;
    private final List<String> secretos=new ArrayList<String>();
    public RegistroDiagnostico(Path raiz)throws IOException {
        carpeta=raiz.resolve(Instant.now().toString().replace(':','-')+"-"+UUID.randomUUID().toString().substring(0,8));Files.createDirectories(carpeta);
        log=Files.newBufferedWriter(carpeta.resolve("diagnostico.log"),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
        reporte.addProperty("version","diagnostico-sql-0.1");reporte.addProperty("inicioUtc",Instant.now().toString());reporte.addProperty("soloLectura",true);reporte.add("errores",new JsonArray());
    }
    public void secreto(String s){if(s!=null&&!s.isEmpty())secretos.add(s);}
    public String limpiar(String s){if(s==null)return "";for(String x:secretos)s=s.replace(x,"[OCULTO]");return s.replace('\r',' ').replace('\n',' ');}
    public synchronized void linea(String nivel,String fase,String mensaje)throws IOException {
        String s=Instant.now()+" | "+nivel+" | "+fase+" | "+limpiar(mensaje);log.write(s);log.newLine();log.flush();System.out.println(s);
    }
    public void error(String fase,Throwable e)throws IOException {
        JsonObject error=new JsonObject();error.addProperty("fase",fase);JsonArray causas=new JsonArray();Set<Throwable> vistos=Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());
        for(Throwable t=e;t!=null && vistos.add(t) && vistos.size()<12;t=t.getCause()) {
            JsonObject c=new JsonObject();c.addProperty("clase",t.getClass().getName());c.addProperty("mensaje",limpiar(t.getMessage()));
            if(t instanceof SQLException){c.addProperty("sqlState",((SQLException)t).getSQLState());c.addProperty("codigoSql",((SQLException)t).getErrorCode());}
            causas.add(c);linea("ERROR",fase,c.toString());
            int n=0;for(StackTraceElement frame:t.getStackTrace()){if(n++==12)break;linea("TRACE",fase,frame.toString());}
        }
        error.add("causas",causas);reporte.getAsJsonArray("errores").add(error);
    }
    public void guardar()throws IOException {
        String json=new GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(sanear(reporte));
        publicar("diagnostico.json",json);
        StringBuilder h=new StringBuilder("<!doctype html><html lang='es'><meta charset='utf-8'><title>Diagnostico SQL ASM</title><style>body{font:15px system-ui;margin:28px}pre{white-space:pre-wrap;overflow-wrap:anywhere}</style><h1>Diagnostico SQL ASM</h1><p>Solo lectura. Conexion y esquema.</p><pre>");h.append(esc(json)).append("</pre></html>");publicar("diagnostico.html",h.toString());
    }
    private JsonElement sanear(JsonElement e) {
        if(e==null||e.isJsonNull())return JsonNull.INSTANCE;
        if(e.isJsonObject()){JsonObject o=new JsonObject();for(Map.Entry<String,JsonElement> p:e.getAsJsonObject().entrySet())o.add(p.getKey(),sanear(p.getValue()));return o;}
        if(e.isJsonArray()){JsonArray a=new JsonArray();for(JsonElement x:e.getAsJsonArray())a.add(sanear(x));return a;}
        return e.getAsJsonPrimitive().isString()?new JsonPrimitive(limpiar(e.getAsString())):e.deepCopy();
    }
    private void publicar(String nombre,String texto)throws IOException {
        Path tmp=Files.createTempFile(carpeta,"reporte-",".tmp");
        try{Files.write(tmp,texto.getBytes(StandardCharsets.UTF_8));try{Files.move(tmp,carpeta.resolve(nombre),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,carpeta.resolve(nombre),StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(tmp);}
    }
    private static String esc(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");}
    public void close()throws IOException{log.close();}
}
