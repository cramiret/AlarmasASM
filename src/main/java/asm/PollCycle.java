package asm;

import net.nextret.alarmas.asm.dominio.Model.Event;
import com.google.gson.*;
import java.time.Instant;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Solo confirma el limite temporal despues de descargar y consolidar toda la ventana. */
public final class PollCycle {
    interface Store {
        Instant checkpoint() throws Exception;ClientIndexCatalog clients() throws Exception;
        ProcessResult process(Event e) throws Exception;void complete(Instant until) throws Exception;
    }
    static Store store(JdbcStore db){return new Store(){public Instant checkpoint()throws Exception{return db.checkpoint();}public ClientIndexCatalog clients()throws Exception{return db.clientIndices();}public ProcessResult process(Event e)throws Exception{return db.processDetailed(e);}public void complete(Instant until)throws Exception{db.completeWindow(until);}};}
    static JsonObject execute(Properties p,Store store,ElasticWindowReader window,Instant until,BooleanSupplier running) throws Exception {
        JsonObject result=new JsonObject();result.addProperty("estado","FALLIDA");result.addProperty("hastaUtcExclusiva",until.toString());
        JsonObject counts=new JsonObject();JsonArray events=new JsonArray();result.add("contadores",counts);result.add("eventos",events);
        Instant checkpoint=store.checkpoint();result.addProperty("checkpointAnteriorUtc",checkpoint==null?null:checkpoint.toString());
        if(checkpoint!=null && checkpoint.isAfter(until)){result.addProperty("estado","RELOJ_ANTERIOR_CHECKPOINT");return result;}
        Instant from=(checkpoint==null?until:checkpoint).minusSeconds(ElasticConnectionTest.positive(p,"poll.overlapMinutes",4)*60L);
        result.addProperty("desdeUtc",from.toString());
        OfflineReader reader=new OfflineReader(p.getProperty("source.key"),"MASM",store.clients());
        try {
            window.read(from,until,hit->{
                JsonObject s=hit.getAsJsonObject("_source");
                if(!"MASM".equals(OfflineReader.required(s,"technology")) || !BetaScope.matches(s))throw new IllegalArgumentException("Resultado fuera del alcance MASM BETA");
                Event event=reader.accept(hit);if(event==null){increment(counts,"EXCLUIDO");return;}
                ProcessResult applied=store.process(event);increment(counts,applied.status);
                if("APLICADO".equals(applied.status)){events.add(applied.json());increment(counts,applied.action);if(applied.opened)increment(counts,"INCIDENCIA_NUEVA");if(applied.closed)increment(counts,"INCIDENCIA_CERRADA");}
            },running);
            store.complete(until);result.addProperty("checkpointConfirmadoUtc",until.toString());result.addProperty("estado",counts.has("TARDIO") || counts.has("AMBIGUO")?"COMPLETADA_CON_OBSERVACIONES":"COMPLETADA");
        } catch(java.sql.SQLException sql) {
            result.addProperty("error",PollRunReport.error(sql));result.add("lectura",window.stats());throw new SqlCycleFailure(result,sql);
        } catch(Exception e) {
            result.addProperty("estado",e instanceof ElasticWindowReader.Stopped?"DETENIDA_POR_DURACION":"FALLIDA");result.addProperty("error",PollRunReport.error(e));
        }
        result.addProperty("excluidosPorLector",reader.excluded);result.add("lectura",window.stats());return result;
    }
    static void increment(JsonObject counts,String key){counts.addProperty(key,counts.has(key)?counts.get(key).getAsLong()+1:1);}
    static final class SqlCycleFailure extends Exception {final JsonObject report;SqlCycleFailure(JsonObject report,Exception cause){super(cause);this.report=report;}}
}
