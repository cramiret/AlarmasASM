package net.nextret.alarmas.asm.procesamiento;

import net.nextret.alarmas.asm.dominio.Model;
import net.nextret.alarmas.asm.configuracion.CatalogoIndices;
import com.google.gson.*;
import net.nextret.alarmas.asm.dominio.Model.Event;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

public final class NormalizadorResultado {
    public int excluded;
    private final Set<String> technologies;
    private final String source;
    private final CatalogoIndices clients;
    public NormalizadorResultado(String source, String technologies, CatalogoIndices clients) {
        this.source=source;
        this.clients=Objects.requireNonNull(clients,"Catalogo de clientes obligatorio");
        this.technologies=new HashSet<String>(Arrays.asList(technologies.split(",")));
    }
    public List<Event> read(List<Path> paths) throws IOException {
        List<Event> all=new ArrayList<Event>();
        for(Path path:paths) {
            try(Reader reader=Files.newBufferedReader(path,StandardCharsets.UTF_8)) {
                JsonObject response=JsonParser.parseReader(reader).getAsJsonObject();
                if(response.has("timed_out") && response.get("timed_out").getAsBoolean()) throw new IllegalArgumentException("Respuesta incompleta: timed_out");
                if(response.has("_shards") && response.getAsJsonObject("_shards").get("failed").getAsInt()!=0) throw new IllegalArgumentException("Respuesta con shards fallidos");
                JsonArray hits=response.getAsJsonObject("hits").getAsJsonArray("hits");
                for(JsonElement hit:hits) {
                    Event event=accept(hit.getAsJsonObject());if(event!=null)all.add(event);
                }
            } catch(RuntimeException e) { throw new IllegalArgumentException("Archivo " + path.getFileName() + ": " + e.getMessage(),e); }
        }
        Collections.sort(all,Comparator.comparing((Event e)->e.time).thenComparing(e->e.index).thenComparing(e->e.documentId));
        return all;
    }
    public Event accept(JsonObject hit) {
        JsonObject s=hit.getAsJsonObject("_source");String demand=optional(s,"onDemand");
        if("true".equalsIgnoreCase(demand) || "GroupedResult".equals(optional(s,"type"))) {excluded++;return null;}
        if(demand!=null && !"false".equalsIgnoreCase(demand)) throw new IllegalArgumentException("onDemand no reconocido");
        if(!"Result".equals(required(s,"type"))) throw new IllegalArgumentException("Tipo de documento no admitido");
        return normalize(hit);
    }
    public Event normalize(JsonObject h) {
        Event e=new Event(); e.source=h.getAsJsonObject("_source"); JsonObject s=e.source;
        e.index=bounded(required(h,"_index"),512,"_index"); e.documentId=bounded(required(h,"_id"),512,"_id");
        e.key=Model.hex(Model.digest(source,e.index,e.documentId));
        e.resultId=bounded(required(s,"id"),256,"id");
        e.technology=bounded(required(s,"technology"),50,"technology");
        if(!technologies.contains(e.technology)) throw new IllegalArgumentException("Tecnologia no habilitada: " + e.technology);
        e.client=clients.resolve(e.index);
        if(optional(s,"idCliente")!=null && integer(s,"idCliente")!=e.client)
            throw new IllegalArgumentException("idCliente del documento no coincide con el cliente del indice");
        e.test=integer(s,"idTest"); e.step=integer(s,"idPaso");
        e.robot=integer(s,"idRobot"); e.error=integer(s,"idError");
        if(e.client<1 || e.test<1 || e.step<1 || e.robot<1) throw new IllegalArgumentException("IDs funcionales deben ser positivos");
        e.group=optional(s,"idGrupTest")==null ? null : integer(s,"idGrupTest");
        e.ok=e.error==0;
        e.time=OffsetDateTime.parse(required(s,"@timestamp")).toInstant();
        if(e.time.getNano()%1000000!=0) throw new IllegalArgumentException("Timestamp con precision mayor a milisegundos");
        e.testName=bounded(optional(s,"nombreTest"),512,"nombreTest"); e.stepName=bounded(optional(s,"nombrePaso"),512,"nombrePaso");
        e.robotName=bounded(optional(s,"nombreRobot"),512,"nombreRobot");
        e.errorText=optional(s,"errorMsg"); e.aiClass=bounded(optional(s,"aiErrorClass"),512,"aiErrorClass"); e.aiReason=optional(s,"aiErrorReason");
        return e;
    }
    static int integer(JsonObject s,String key) { return new java.math.BigDecimal(required(s,key)).intValueExact(); }
    static String required(JsonObject s,String key) {
        String v=optional(s,key); if(v==null || v.trim().isEmpty()) throw new IllegalArgumentException("Falta campo " + key); return v;
    }
    static String optional(JsonObject s,String key) {
        JsonElement v=s.get(key); if(v==null || v.isJsonNull()) return null;
        if(!v.isJsonPrimitive()) throw new IllegalArgumentException("Campo no escalar: " + key);
        return v.getAsString();
    }
    static String bounded(String value,int max,String name) {
        if(value!=null && value.length()>max) throw new IllegalArgumentException("Campo supera longitud: " + name); return value;
    }
}
