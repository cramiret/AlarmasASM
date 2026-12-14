package asm;

import net.nextret.alarmas.asm.procesamiento.Engine;

import net.nextret.alarmas.asm.dominio.Model.*;
import com.google.gson.*;
import java.time.Instant;
import java.util.*;

/** Reconstruccion en memoria. Usa Engine sin JDBC, perfiles ni notificaciones. */
public final class IncidentReport {
    private final Engine engine=new Engine();
    private final Policy policy;
    private final boolean onlyDown;
    private final int maxIncidents;
    private final boolean includeHistory;
    private final int maxHistoryEvents;
    private int historyEvents;
    private final JsonArray orderObservations=new JsonArray();
    private final Set<String> receipts=new HashSet<String>();
    private final Map<String,Instant> last=new HashMap<String,Instant>();
    private final Map<String,Entry> active=new HashMap<String,Entry>();
    private final List<Entry> entries=new ArrayList<Entry>();
    private final Map<Integer,Long> errorCounts=new TreeMap<Integer,Long>();
    private long valid,duplicates,ambiguous,late,healthy;
    private static final class Entry {
        Alarm alarm;JsonObject json=new JsonObject();JsonArray changes=new JsonArray(),history=new JsonArray();boolean reachedDown;int failures,maxFailures;
    }
    public IncidentReport(Policy policy,boolean onlyDown,int maxIncidents){this(policy,onlyDown,maxIncidents,false,Integer.MAX_VALUE);}
    public IncidentReport(Policy policy,boolean onlyDown,int maxIncidents,boolean includeHistory,int maxHistoryEvents){
        this.policy=policy;this.onlyDown=onlyDown;this.maxIncidents=maxIncidents;this.includeHistory=includeHistory;this.maxHistoryEvents=maxHistoryEvents;
    }
    public void accept(Event event) {acceptTraced(event);}
    public JsonObject state(String key) {
        Entry entry=active.get(key);JsonObject state=new JsonObject();
        state.addProperty("estado",entry==null?"SIN_INCIDENCIA":entry.alarm.state);
        state.addProperty("contador",entry==null?0:entry.alarm.counter);
        state.addProperty("enRecuperacion",entry!=null && entry.alarm.recovering);return state;
    }
    public JsonObject acceptTraced(Event event) {
        String key=event.alarmKey();JsonObject trace=new JsonObject();trace.addProperty("claveSeguimiento",key);
        trace.add("antes",state(key));trace.add("despues",state(key));
        if(!receipts.add(event.key)){duplicates++;return decision(trace,"DUPLICADO","Identidad origen/_index/_id ya contada; no modifica el contador.");}
        valid++;errorCounts.put(event.error,errorCounts.containsKey(event.error)?errorCounts.get(event.error)+1:1L);
        Instant previousTime=last.get(key);
        if(previousTime!=null && !event.time.isAfter(previousTime)) {
            if(event.time.equals(previousTime))ambiguous++;else late++;
            decision(trace,event.time.equals(previousTime)?"AMBIGUO":"TARDIO","Se conserva la politica actual: no reevaluar resultados empatados o anteriores al ultimo aplicado del mismo paso.");
            if(includeHistory) {
                JsonObject observation=historyEvent(event,trace,false);
                if(orderObservations.size()<1000)orderObservations.add(observation);
                Entry current=active.get(key);if(current!=null && !event.time.isBefore(current.alarm.start))appendHistory(current,observation);
            }
            return trace;
        }
        Entry entry=active.get(key);Decision decision=engine.evaluate(event,entry==null?null:entry.alarm,policy);
        last.put(key,event.time);
        if(decision.alarm==null){healthy++;return decision(trace,"OK_SIN_INCIDENCIA","Resultado OK sin incidencia abierta para este cliente/entorno/tour/paso.");}
        if(entry==null) {
            if(entries.size()>=maxIncidents)throw new IllegalArgumentException("Limite report.maxIncidents superado; no se entrega un reporte completo truncado");
            entry=new Entry();entry.json.addProperty("referenciaPrueba",entries.size()+1);
            entry.json.addProperty("idCliente",event.client);entry.json.addProperty("entorno",event.technology);
            entry.json.addProperty("idTest",event.test);entry.json.addProperty("idPaso",event.step);
            entry.json.addProperty("fechaInicioObservadaUtc",event.time.toString());entry.json.add("cambiosEstado",entry.changes);
            if(includeHistory)entry.json.add("historial",entry.history);
            entries.add(entry);active.put(key,entry);
        }
        entry.alarm=decision.alarm;
        if(!event.ok){entry.failures++;entry.maxFailures=Math.max(entry.maxFailures,entry.alarm.counter);}
        entry.reachedDown|="DOWN".equals(entry.alarm.state);
        JsonObject row=entry.json;Event failure=entry.alarm.failure;
        row.addProperty("nombreTest",failure.testName);row.addProperty("nombrePaso",failure.stepName);
        row.addProperty("idRobotUltimoFallo",failure.robot);row.addProperty("nombreRobotUltimoFallo",failure.robotName);
        row.addProperty("idErrorUltimoFallo",failure.error);row.addProperty("tipoError",failure.errorText);
        row.addProperty("claseErrorIa",failure.aiClass);row.addProperty("razonamientoIa",failure.aiReason);
        row.addProperty("indiceUltimoFallo",failure.index);row.addProperty("documentoUltimoFallo",failure.documentId);
        row.addProperty("fechaUltimoFalloUtc",failure.time.toString());row.addProperty("fechaUltimaObservacionUtc",event.time.toString());
        row.addProperty("estadoFinal",decision.close?"RECUPERADA":entry.alarm.state);
        row.addProperty("severidadMaxima",entry.reachedDown?"DOWN":"WARNING");row.addProperty("alcanzoDown",entry.reachedDown);
        row.addProperty("fallosObservados",entry.failures);row.addProperty("maxFallosConsecutivos",entry.maxFailures);
        row.addProperty("contadorMotorFinal",entry.alarm.counter);
        if(entry.alarm.down!=null)row.addProperty("fechaDownUtc",entry.alarm.down.toString());
        if(decision.close){row.addProperty("fechaCierreObservadaUtc",event.time.toString());row.addProperty("tipoCierre","RECUPERACION");active.remove(key);}
        if(!"FALLO_REPETIDO".equals(decision.event) && !"RECUPERACION_PARCIAL".equals(decision.event)) {
            JsonObject change=new JsonObject();change.addProperty("fechaUtc",event.time.toString());change.addProperty("evento",decision.event);
            change.addProperty("contadorMotor",entry.alarm.counter);entry.changes.add(change);
        }
        JsonObject after=new JsonObject();after.addProperty("estado",decision.close?"RECUPERADA":entry.alarm.state);
        after.addProperty("contador",entry.alarm.counter);after.addProperty("enRecuperacion",entry.alarm.recovering);trace.add("despues",after);
        trace.addProperty("referenciaIncidenciaPrueba",row.get("referenciaPrueba").getAsInt());
        String why=decision.close?"OK del mismo paso: umbral de recuperacion alcanzado y seguimiento cerrado."
            :event.ok?"OK del mismo paso: recuperacion parcial; contador ahora cuenta OK consecutivos."
            :"DOWN".equals(entry.alarm.state)?"Fallo del mismo paso: umbral DOWN alcanzado o severidad DOWN conservada."
            :"Fallo del mismo paso: WARNING; aun no alcanza la tolerancia DOWN.";
        decision(trace,decision.event,why);
        if(includeHistory)appendHistory(entry,historyEvent(event,trace,true));
        return trace;
    }
    private static JsonObject historyEvent(Event event,JsonObject trace,boolean applied) {
        JsonObject history=trace.deepCopy();history.addProperty("fechaUtc",event.time.toString());history.addProperty("idError",event.error);history.addProperty("aplicado",applied);
        history.addProperty("resultado",event.ok?"OK":"FALLO");history.addProperty("idRobot",event.robot);history.addProperty("nombreRobot",event.robotName);
        history.addProperty("indiceElastic",event.index);history.addProperty("documentoElastic",event.documentId);history.addProperty("identificadorResultado",event.resultId);
        history.addProperty("errorOriginal",event.errorText);history.addProperty("claseErrorIa",event.aiClass);history.addProperty("razonamientoIa",event.aiReason);return history;
    }
    private void appendHistory(Entry entry,JsonObject history) {
        if(historyEvents>=maxHistoryEvents)throw new IllegalArgumentException("Limite report.maxHistoryEvents superado; no se trunca el historial");
        entry.history.add(history);historyEvents++;
    }
    private static JsonObject decision(JsonObject trace,String action,String reason){trace.addProperty("accion",action);trace.addProperty("motivo",reason);return trace;}
    public JsonObject result() {
        JsonObject report=new JsonObject(),summary=new JsonObject();JsonArray rows=new JsonArray();
        int down=0,warningOnly=0,open=0,closed=0,warningChanges=0,downChanges=0,recoveryChanges=0;
        for(Entry e:entries) {
            if(onlyDown && !e.reachedDown)continue;
            rows.add(e.json);
            if(e.reachedDown)down++;else warningOnly++;
            if("RECUPERADA".equals(e.json.get("estadoFinal").getAsString()))closed++;else open++;
            for(JsonElement item:e.changes) {
                String change=item.getAsJsonObject().get("evento").getAsString();
                if("WARNING".equals(change))warningChanges++;else if("DOWN".equals(change))downChanges++;else if("RECUPERACION".equals(change))recoveryChanges++;
            }
        }
        summary.addProperty("resultadosUnicos",valid);summary.addProperty("duplicadosOmitidos",duplicates);
        summary.addProperty("ambiguosSinReevaluar",ambiguous);summary.addProperty("tardiosSinReevaluar",late);
        summary.addProperty("okSinIncidencia",healthy);summary.addProperty("incidenciasDetectadas",entries.size());
        summary.addProperty("incidenciasReportadas",rows.size());summary.addProperty("alcanzaronDown",down);
        summary.addProperty("soloWarning",warningOnly);summary.addProperty("abiertasAlFinal",open);summary.addProperty("recuperadas",closed);
        summary.addProperty("cambiosWarning",warningChanges);summary.addProperty("cambiosDown",downChanges);summary.addProperty("cambiosRecuperacion",recoveryChanges);
        summary.addProperty("warningOmitidasPorFiltro",entries.size()-rows.size());
        if(includeHistory)summary.addProperty("eventosHistorial",historyEvents);
        if(includeHistory) {
            report.add("observacionesDeOrden",orderObservations);summary.addProperty("observacionesDeOrdenMostradas",orderObservations.size());
            summary.addProperty("observacionesDeOrdenOmitidas",ambiguous+late-orderObservations.size());
        }
        JsonObject codes=new JsonObject();for(Map.Entry<Integer,Long> e:errorCounts.entrySet())codes.addProperty(e.getKey().toString(),e.getValue());
        summary.add("codigosErrorObservados",codes);
        report.add("resumen",summary);report.addProperty("aplicacionSinAmbiguedades",ambiguous==0 && late==0);
        report.add("incidencias",rows);return report;
    }
}
