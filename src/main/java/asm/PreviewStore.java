package asm;

import net.nextret.alarmas.asm.procesamiento.Engine;
import net.nextret.alarmas.asm.dominio.Model.*;
import com.google.gson.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/** Simulador durable LOCAL; no sustituye las transacciones SQL. */
public final class PreviewStore {
    private final Path path;
    private final OfflineReader reader;
    private final String source;
    private final Engine engine=new Engine();
    private JsonObject data;
    public PreviewStore(Path path, OfflineReader reader,String source) throws Exception {
        this.path=path; this.reader=reader; this.source=source;
        if(Files.exists(path)) {
            data=new JsonParser().parse(new String(Files.readAllBytes(path),StandardCharsets.UTF_8)).getAsJsonObject();
            if(!source.equals(data.get("source").getAsString())) throw new IllegalArgumentException("El estado pertenece a otro origen");
        } else {
            data=new JsonObject(); data.addProperty("source",source);
            for(String k:Arrays.asList("receipts","alarms","last","closed")) data.add(k,new JsonObject());
        }
    }
    public String process(Event e,Policy policy) {
        JsonObject receipts=data.getAsJsonObject("receipts"), alarms=data.getAsJsonObject("alarms"), last=data.getAsJsonObject("last");
        if(receipts.has(e.key)) return "DUPLICADO";
        String k=e.alarmKey(), result;
        Instant previousTime=last.has(k)?Instant.parse(last.get(k).getAsString()):null;
        if(previousTime!=null && !e.time.isAfter(previousTime)) result=e.time.equals(previousTime)?"AMBIGUO":"TARDIO";
        else {
            Alarm a=alarms.has(k) ? decode(alarms.getAsJsonObject(k)) : null;
            Decision d=engine.evaluate(e,a,policy);
            if(d.alarm==null) result="SIN_INCIDENCIA";
            else {
                JsonObject encoded=encode(d.alarm);
                if(d.close) {
                    encoded.addProperty("TipoCierre","RECUPERACION");
                    encoded.addProperty("FechaFinIncidenciaUtc",e.time.toString());
                    data.getAsJsonObject("closed").add(e.key,encoded); alarms.remove(k);
                } else alarms.add(k,encoded);
                result="APLICADO";
            }
            last.addProperty(k,e.time.toString());
        }
        receipts.addProperty(e.key,result); return result;
    }
    public void commit() throws Exception {
        Path parent=path.toAbsolutePath().getParent(); Files.createDirectories(parent);
        Path temp=Files.createTempFile(parent,"asm-", ".tmp");
        try {
            byte[] bytes=new GsonBuilder().setPrettyPrinting().create().toJson(data).getBytes(StandardCharsets.UTF_8);
            try(java.nio.channels.FileChannel ch=java.nio.channels.FileChannel.open(temp,StandardOpenOption.WRITE)) {
                java.nio.ByteBuffer buffer=java.nio.ByteBuffer.wrap(bytes); while(buffer.hasRemaining()) ch.write(buffer); ch.force(true);
            }
            Files.move(temp,path.toAbsolutePath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }
    public int activeCount() { return data.getAsJsonObject("alarms").size(); }
    public int closedCount() { return data.getAsJsonObject("closed").size(); }
    private JsonObject encode(Alarm a) {
        JsonObject j=new JsonObject(); j.addProperty("state",a.state); j.addProperty("counter",a.counter);
        j.addProperty("recovering",a.recovering); j.addProperty("start",a.start.toString()); j.addProperty("last",a.last.toString());
        if(a.down!=null) j.addProperty("down",a.down.toString()); if(a.up!=null) j.addProperty("up",a.up.toString());
        if(a.failure!=null) {
            JsonObject h=new JsonObject(); h.addProperty("_index",a.failure.index); h.addProperty("_id",a.failure.documentId);
            h.add("_source",a.failure.source); j.add("failure",h);
        }
        return j;
    }
    private Alarm decode(JsonObject j) {
        Alarm a=new Alarm(); a.state=j.get("state").getAsString(); a.counter=j.get("counter").getAsInt();
        a.recovering=j.get("recovering").getAsBoolean(); a.start=Instant.parse(j.get("start").getAsString()); a.last=Instant.parse(j.get("last").getAsString());
        if(j.has("down")) a.down=Instant.parse(j.get("down").getAsString()); if(j.has("up")) a.up=Instant.parse(j.get("up").getAsString());
        if(j.has("failure")) a.failure=reader.normalize(j.getAsJsonObject("failure")); return a;
    }
}
