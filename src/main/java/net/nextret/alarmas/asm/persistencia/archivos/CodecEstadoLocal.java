package net.nextret.alarmas.asm.persistencia.archivos;

import com.google.gson.*;
import java.time.Instant;
import net.nextret.alarmas.asm.dominio.Model.*;

/** Serializacion explicita de fechas; no depende de reflexion sobre java.time. */
public final class CodecEstadoLocal {
    private CodecEstadoLocal() {}
    public static void fecha(JsonObject j, String campo, Instant instante) { j.addProperty(campo, instante == null ? null : instante.toString()); }
    public static String texto(JsonObject j, String campo) { return !j.has(campo) || j.get(campo).isJsonNull() ? null : j.get(campo).getAsString(); }
    public static Instant fecha(JsonObject j, String campo) { String valor = texto(j, campo); return valor == null ? null : Instant.parse(valor); }
    public static JsonObject evento(Event e) {
        JsonObject j = new JsonObject();
        j.addProperty("index", e.index); j.addProperty("documentId", e.documentId); j.addProperty("resultId", e.resultId);
        j.addProperty("technology", e.technology); j.addProperty("testName", e.testName); j.addProperty("stepName", e.stepName);
        j.addProperty("robotName", e.robotName); j.addProperty("errorText", e.errorText); j.addProperty("aiClass", e.aiClass);
        j.addProperty("aiReason", e.aiReason); j.addProperty("key", e.key); j.addProperty("client", e.client);
        j.addProperty("test", e.test); j.addProperty("step", e.step); j.addProperty("robot", e.robot);
        j.addProperty("error", e.error); j.addProperty("group", e.group); fecha(j, "time", e.time);
        j.addProperty("ok", e.ok); j.add("source", e.source == null ? JsonNull.INSTANCE : e.source.deepCopy());
        return j;
    }
    public static Event evento(JsonObject j) {
        Event e = new Event(); e.index = texto(j, "index"); e.documentId = texto(j, "documentId"); e.resultId = texto(j, "resultId");
        e.technology = texto(j, "technology"); e.testName = texto(j, "testName"); e.stepName = texto(j, "stepName");
        e.robotName = texto(j, "robotName"); e.errorText = texto(j, "errorText"); e.aiClass = texto(j, "aiClass");
        e.aiReason = texto(j, "aiReason"); e.key = texto(j, "key"); e.client = j.get("client").getAsInt();
        e.test = j.get("test").getAsInt(); e.step = j.get("step").getAsInt(); e.robot = j.get("robot").getAsInt();
        e.error = j.get("error").getAsInt(); e.group = j.get("group").isJsonNull() ? null : j.get("group").getAsInt();
        e.time = fecha(j, "time"); e.ok = j.get("ok").getAsBoolean();
        e.source = j.get("source").isJsonNull() ? null : j.getAsJsonObject("source").deepCopy(); return e;
    }
    public static JsonObject alarma(Alarm a) {
        JsonObject j = new JsonObject(); j.addProperty("id", a.id); j.addProperty("state", a.state);
        j.addProperty("counter", a.counter); j.addProperty("recovering", a.recovering);
        if(a.recoveryCounter>0)j.addProperty("recoveryCounter",a.recoveryCounter);
        fecha(j, "start", a.start); fecha(j, "last", a.last); fecha(j, "down", a.down); fecha(j, "up", a.up);
        j.add("failure", a.failure == null ? JsonNull.INSTANCE : evento(a.failure)); return j;
    }
    public static Alarm alarma(JsonObject j) {
        Alarm a = new Alarm(); a.id = j.get("id").getAsInt(); a.state = texto(j, "state"); a.counter = j.get("counter").getAsInt();
        a.recovering = j.get("recovering").getAsBoolean(); a.recoveryCounter=j.has("recoveryCounter")?j.get("recoveryCounter").getAsInt():0; a.start = fecha(j, "start"); a.last = fecha(j, "last");
        a.down = fecha(j, "down"); a.up = fecha(j, "up");
        if (!j.get("failure").isJsonNull()) a.failure = evento(j.getAsJsonObject("failure")); return a;
    }
}
