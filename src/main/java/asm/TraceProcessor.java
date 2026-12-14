package asm;

import net.nextret.alarmas.asm.dominio.Model.*;
import com.google.gson.*;
import java.util.*;

/** Traza de todos los documentos; validaciones fallidas no crean continuidad ficticia. */
public final class TraceProcessor {
    private final OfflineReader reader;private final ClientIndexCatalog clients;private final IncidentReport motor;
    private final Set<String> blocked=new HashSet<String>();private boolean globalBlock;
    private final JsonArray rows=new JsonArray();private int errors,blockedCount,excluded;
    public TraceProcessor(Properties p) {
        Properties mapping=new Properties();mapping.setProperty("preview.clientIndices",p.getProperty("report.clientIndices","itnow-asm:1"));clients=ClientIndexCatalog.preview(mapping);
        reader=new OfflineReader("traza:"+p.getProperty("elastic.dataStream","itnow-asm"),"MASM",clients);
        motor=new IncidentReport(new Policy(ElasticConnectionTest.positive(p,"report.toleranciaError",2),ElasticConnectionTest.positive(p,"report.toleranciaUp",1),false),false,ElasticConnectionTest.positive(p,"report.maxIncidents",10000));
    }
    private String tracking(JsonObject hit) {
        JsonObject s=hit.getAsJsonObject("_source");int client=clients.resolve(OfflineReader.required(hit,"_index"));
        String technology=OfflineReader.required(s,"technology");int test=OfflineReader.integer(s,"idTest"),step=OfflineReader.integer(s,"idPaso");
        if(test<1 || step<1)throw new IllegalArgumentException("IDs de seguimiento no positivos");
        return client+":"+technology+":"+test+":"+step;
    }
    public void accept(JsonObject hit) {
        JsonObject row=new JsonObject();row.addProperty("orden",rows.size()+1);row.add("documentoElastic",hit.deepCopy());rows.add(row);
        JsonObject trace=new JsonObject();row.add("procesamiento",trace);String key=null;
        try {
            JsonObject source=hit.getAsJsonObject("_source");
            if(!"MASM".equals(OfflineReader.required(source,"technology")))throw new IllegalArgumentException("Documento recibido fuera del filtro technology=MASM");
            String demand=OfflineReader.optional(source,"onDemand");
            if("GroupedResult".equals(OfflineReader.optional(source,"type")) || "true".equalsIgnoreCase(demand)) {
                reader.accept(hit);excluded++;trace.addProperty("accion","EXCLUIDO");trace.addProperty("motivo","GroupedResult u onDemand=true: se muestra, pero no participa en el motor.");return;
            }
            key=tracking(hit);trace.addProperty("claveSeguimiento",key);trace.add("antes",motor.state(key));trace.add("despues",motor.state(key));
            if(globalBlock || blocked.contains(key)) {
                blockedCount++;trace.addProperty("accion","BLOQUEADO_POR_ERROR_PREVIO");trace.addProperty("motivo","No se conoce la continuidad tras un registro invalido; no se cuentan fallos ni recuperaciones posteriores de este seguimiento.");return;
            }
            Event event=reader.accept(hit);
            if(!event.time.equals(java.time.OffsetDateTime.parse(hit.getAsJsonArray("sort").get(0).getAsString()).toInstant()))
                throw new IllegalArgumentException("Timestamp de _source inconsistente con el orden de Elastic");
            row.add("procesamiento",motor.acceptTraced(event));
        } catch(Exception e) {
            errors++;if(key==null)globalBlock=true;else blocked.add(key);
            trace.addProperty("accion","ERROR_VALIDACION");trace.addProperty("motivo",ElasticWindowReader.safe(e));
        }
    }
    public JsonObject result() {
        JsonObject result=motor.result();
        for(JsonElement item:result.getAsJsonArray("incidencias")) {
            JsonObject incident=item.getAsJsonObject();String key=incident.get("idCliente").getAsString()+":"+incident.get("entorno").getAsString()+":"+incident.get("idTest").getAsString()+":"+incident.get("idPaso").getAsString();
            incident.addProperty("evaluacionCompletaDelPaso",!globalBlock && !blocked.contains(key));
        }
        result.add("registros",rows);result.addProperty("procesamientoCompleto",errors==0 && blockedCount==0);
        JsonObject summary=result.getAsJsonObject("resumen");summary.addProperty("registrosMostrados",rows.size());summary.addProperty("excluidos",excluded);
        summary.addProperty("erroresValidacion",errors);summary.addProperty("bloqueadosPorErrorPrevio",blockedCount);
        return result;
    }
}
