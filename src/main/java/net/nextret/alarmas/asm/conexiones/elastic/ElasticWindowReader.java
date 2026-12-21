package net.nextret.alarmas.asm.conexiones.elastic;

import com.google.gson.*;
import net.nextret.alarmas.asm.configuracion.FiltroResultados;
import java.net.URL;
import java.time.*;
import java.util.*;

/** PIT + search_after: lectura completa de ventana fija sin cambios en documentos. */
public final class ElasticWindowReader {
    public interface Consumer { void accept(JsonObject hit) throws Exception; }

    /** El transporte valida HTTP y entrega el JSON; nunca debe devolver errores como datos. */
    public interface Transport {
        JsonObject request(URL node, String path, String method, JsonObject body) throws Exception;
    }

    private final Properties p;
    private final FiltroResultados filtro;
    private final Transport transport;
    private final JsonObject stats = new JsonObject();

    public ElasticWindowReader(Properties p, Transport transport) {
        this.p = Objects.requireNonNull(p, "configuracion");
        this.filtro = FiltroResultados.configurado(p) ? new FiltroResultados(p) : null;
        this.transport = Objects.requireNonNull(transport, "transporte");
    }

    public JsonObject stats() { return stats.deepCopy(); }

    private JsonObject call(URL node, String path, String method, JsonObject body) throws Exception {
        return transport.request(node, path, method, body);
    }
    private static void completeShards(JsonObject body,boolean search) {
        if(search && (!body.has("timed_out") || body.get("timed_out").getAsBoolean()))throw new IllegalArgumentException("Busqueda incompleta o timed_out");
        if(!body.has("_shards") || !body.getAsJsonObject("_shards").has("failed") || body.getAsJsonObject("_shards").get("failed").getAsInt()!=0)
            throw new IllegalArgumentException("Respuesta incompleta o shards fallidos");
        JsonObject shards=body.getAsJsonObject("_shards");
        if(!shards.has("total") || !shards.has("successful") || shards.get("total").getAsInt()<0 || shards.get("successful").getAsInt()!=shards.get("total").getAsInt())
            throw new IllegalArgumentException("No se confirmo el conjunto completo de shards");
    }
    public void read(Instant from,Instant until,Consumer consumer) throws Exception {
        read(from,until,consumer,()->true);
    }
    public static final class Stopped extends IllegalArgumentException {Stopped(){super("Duracion de la prueba finalizada; ventana no confirmada");}}
    public void read(Instant from,Instant until,Consumer consumer,java.util.function.BooleanSupplier running) throws Exception {
        String stream=p.getProperty("elastic.dataStream","itnow-asm");
        if(!stream.matches("[a-z0-9][a-z0-9._-]*"))throw new IllegalArgumentException("Indice/data stream invalido");
        int pageSize=ConsultaLectorElastic.positive(p,"report.pageSize",500),maxDocuments=ConsultaLectorElastic.positive(p,"report.maxDocuments",1000000);
        if(pageSize>2000)throw new IllegalArgumentException("report.pageSize no puede superar 2000");
        String[] configured=p.getProperty("elastic.nodes","").split(",");
        if(configured.length>10)throw new IllegalArgumentException("Demasiados nodos");
        List<URL> nodes=new ArrayList<URL>();for(String raw:configured)nodes.add(ConsultaLectorElastic.endpoint(raw.trim()));
        URL node=null;String pit=null;JsonArray attempts=new JsonArray();
        for(URL candidate:nodes) {
            if(!running.getAsBoolean())throw new Stopped();
            try {
                JsonObject opened=call(candidate,"/"+stream+"/_pit?keep_alive=2m&allow_partial_search_results=false","POST",null);
                // Conservar el ID para liberarlo incluso si la respuesta de shards es invalida.
                pit=ConsultaLectorElastic.required(opened,"id");node=candidate;completeShards(opened,false);break;
            } catch(Exception e) {
                if(pit!=null) {try{JsonObject close=new JsonObject();close.addProperty("id",pit);call(candidate,"/_pit","DELETE",close);}catch(Exception ignored){}pit=null;node=null;}
                JsonObject attempt=new JsonObject();attempt.addProperty("node",candidate.toString());attempt.addProperty("failure",safe(e));attempts.add(attempt);
            }
        }
        stats.add("intentosApertura",attempts);
        if(node==null || pit==null)throw new IllegalArgumentException("No se pudo abrir PIT en los nodos configurados; revisar intentosApertura");
        stats.addProperty("nodo",node.toString());stats.addProperty("indiceLogico",stream);
        long count=0,total=-1;int pages=0;JsonArray cursor=null;Instant lastTime=null;long lastShard=0;
        try {
            for(;;) {
                if(!running.getAsBoolean())throw new Stopped();
                JsonObject query=ConsultaLectorElastic.query(from,until);query.addProperty("size",pageSize);
                JsonObject bool=query.getAsJsonObject("query").getAsJsonObject("bool");
                if(Boolean.parseBoolean(p.getProperty("query.includeExcluded","false")))bool.remove("must_not");
                if(filtro!=null)filtro.aplicarElastic(bool.getAsJsonArray("filter"));
                else {
                String technology=p.getProperty("query.technology","").trim();
                if(!technology.isEmpty()) {JsonObject term=new JsonObject(),value=new JsonObject();value.addProperty("technology",technology);term.add("term",value);bool.getAsJsonArray("filter").add(term);}
                if(Boolean.parseBoolean(p.getProperty("query.betaOnly","false")))bool.getAsJsonArray("filter").add(ConsultaLectorElastic.beta());
                }
                if(Boolean.parseBoolean(p.getProperty("query.resultOnly","false"))) {
                    JsonObject term=new JsonObject(),value=new JsonObject();value.addProperty("type","Result");term.add("term",value);bool.getAsJsonArray("filter").add(term);
                }
                query.addProperty("track_total_hits",cursor==null);query.addProperty("_source",true);query.addProperty("timeout","30s");
                if(Boolean.parseBoolean(p.getProperty("query.minimalSource","false"))) {
                    JsonArray fields=new JsonArray();for(String field:new String[]{"id","technology","idCliente","idTest","idPaso","idRobot","idError","idGrupTest","nombreTest","nombrePaso","nombreRobot","@timestamp","errorMsg","aiErrorClass","aiErrorReason","type","onDemand"})fields.add(field);query.add("_source",fields);
                }
                JsonArray sort=new JsonArray();JsonObject timestamp=new JsonObject(),order=new JsonObject();order.addProperty("order","asc");order.addProperty("format","strict_date_optional_time_nanos");timestamp.add("@timestamp",order);sort.add(timestamp);
                JsonObject shard=new JsonObject();shard.addProperty("_shard_doc","asc");sort.add(shard);query.add("sort",sort);
                JsonObject point=new JsonObject();point.addProperty("id",pit);point.addProperty("keep_alive","2m");query.add("pit",point);
                if(cursor!=null)query.add("search_after",cursor.deepCopy());
                if(cursor==null && Boolean.parseBoolean(p.getProperty("query.trace","false"))) {
                    JsonObject shown=query.deepCopy();shown.getAsJsonObject("pit").addProperty("id","<PIT_TEMPORAL>");
                    stats.add("primeraConsulta",shown);stats.addProperty("metodoBusqueda","POST");stats.addProperty("rutaBusqueda","/_search?allow_partial_search_results=false");
                }
                JsonObject response=call(node,"/_search?allow_partial_search_results=false","POST",query);
                if(response.has("pit_id"))pit=ConsultaLectorElastic.required(response,"pit_id");
                completeShards(response,true);pages++;
                JsonObject hits=response.getAsJsonObject("hits");
                if(hits.has("total") && !hits.get("total").isJsonNull()) {
                    JsonObject totalInfo=hits.getAsJsonObject("total");
                    if(!"eq".equals(totalInfo.get("relation").getAsString()))throw new IllegalArgumentException("El total no es exacto");
                    long expected=totalInfo.get("value").getAsBigDecimal().longValueExact();
                    if(expected<0 || (total>=0 && total!=expected))throw new IllegalArgumentException("El total cambio durante el PIT");total=expected;
                }
                if(total<0)throw new IllegalArgumentException("Falta total exacto en la primera pagina");
                stats.addProperty("totalEsperado",total);
                if(total>maxDocuments)throw new IllegalArgumentException("Limite report.maxDocuments insuficiente; no se truncan resultados");
                JsonArray batch=hits.getAsJsonArray("hits");if(batch.size()>pageSize)throw new IllegalArgumentException("Pagina mayor a la solicitada");
                if(Boolean.parseBoolean(p.getProperty("query.trace","false"))) {
                    if(!stats.has("paginas"))stats.add("paginas",new JsonArray());
                    JsonObject page=new JsonObject();page.addProperty("pagina",pages);page.addProperty("documentos",batch.size());
                    if(batch.size()>0){page.add("primerSort",batch.get(0).getAsJsonObject().get("sort"));page.add("ultimoSort",batch.get(batch.size()-1).getAsJsonObject().get("sort"));}
                    stats.getAsJsonArray("paginas").add(page);
                }
                if(batch.size()==0){if(count!=total)throw new IllegalArgumentException("Faltan documentos para completar la ventana");break;}
                for(JsonElement item:batch) {
                    if(!running.getAsBoolean())throw new Stopped();
                    JsonObject hit=item.getAsJsonObject();JsonArray position=hit.getAsJsonArray("sort");
                    if(position==null || position.size()!=2)throw new IllegalArgumentException("Documento sin cursor de orden estable");
                    Instant t=OffsetDateTime.parse(position.get(0).getAsString()).toInstant();long d=position.get(1).getAsBigDecimal().longValueExact();
                    if(t.isBefore(from) || !t.isBefore(until))throw new IllegalArgumentException("Resultado ordenado fuera de ventana");
                    if(Boolean.parseBoolean(p.getProperty("query.strictSourceTimestamp","true"))) {
                        Instant sourceTime=OffsetDateTime.parse(ConsultaLectorElastic.required(hit.getAsJsonObject("_source"),"@timestamp")).toInstant();
                        if(!t.equals(sourceTime))throw new IllegalArgumentException("Timestamp de _source inconsistente con el orden de Elastic");
                    }
                    if(lastTime!=null && (t.isBefore(lastTime) || (t.equals(lastTime) && d<=lastShard)))throw new IllegalArgumentException("Cursor repetido o resultados fuera de orden");
                    if(++count>maxDocuments || count>total)throw new IllegalArgumentException("Cantidad recibida inconsistente");
                    stats.addProperty("documentosRecibidos",count);consumer.accept(hit);lastTime=t;lastShard=d;cursor=position.deepCopy();
                }
                stats.addProperty("paginasConDocumentos",pages);
            }
            stats.addProperty("paginasConsultadas",pages);stats.addProperty("documentosRecibidos",count);stats.addProperty("lecturaCompleta",true);
        } finally {
            try {JsonObject close=new JsonObject();close.addProperty("id",pit);JsonObject closed=call(node,"/_pit","DELETE",close);
                if(!closed.has("succeeded") || !closed.get("succeeded").getAsBoolean())throw new IllegalArgumentException("Liberacion PIT no confirmada");
                stats.addProperty("pitLiberado",true);}
            catch(Exception e){stats.addProperty("pitLiberado",false);stats.addProperty("notaPit","No se confirmo liberacion; expirara por keep_alive");}
        }
    }
    public static String safe(Exception e) {
        return e instanceof IllegalArgumentException && !(e instanceof NumberFormatException)?e.getMessage():e.getClass().getSimpleName()+": revisar red, TLS, respuesta JSON o configuracion";
    }
}
