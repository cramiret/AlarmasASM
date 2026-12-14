package asm;

import net.nextret.alarmas.asm.dominio.Model;
import net.nextret.alarmas.asm.dominio.Model.*;
import com.google.gson.*;
import java.util.*;

/** Mensaje logico durable; su ID es estable en todos los intentos. */
public final class Notification {
    public String id, channel, catalog, payload, type;
    public int incident, client;
    public Integer profile;
    public static String eventType(Decision d) {
        if(d.close) return "UP";
        return "WARNING".equals(d.event) || "DOWN".equals(d.event) ? d.event : null;
    }
    public static Notification create(Event e, Decision d, Alarm previous, int incident) {
        Notification n=new Notification(); n.type=eventType(d);
        if(n.type==null) throw new IllegalArgumentException("No hay transicion notificable");
        n.id=UUID.nameUUIDFromBytes(Model.digest("notification-v1",e.key,n.type,Integer.toString(incident))).toString();
        n.incident=incident; n.client=e.client;
        Event f=d.alarm.failure;
        JsonObject j=new JsonObject();
        j.addProperty("version",1); j.addProperty("eventoId",n.id); j.addProperty("incidenciaId",incident);
        j.addProperty("tipoEvento",n.type); j.addProperty("idCliente",e.client); j.addProperty("entorno",e.technology);
        j.addProperty("idTest",e.test); j.addProperty("idPaso",e.step); j.addProperty("idRobot",f.robot);
        j.addProperty("nombreTest",f.testName); j.addProperty("nombrePaso",f.stepName); j.addProperty("nombreRobot",f.robotName);
        if(previous==null) j.add("estadoAnterior",JsonNull.INSTANCE); else j.addProperty("estadoAnterior",previous.state);
        j.addProperty("estadoNuevo",d.close ? "RECUPERADA" : d.alarm.state);
        j.addProperty("fechaInicioIncidenciaUtc",d.alarm.start.toString()); j.addProperty("fechaResultadoUtc",e.time.toString());
        if(d.close) j.addProperty("fechaFinIncidenciaUtc",e.time.toString());
        j.addProperty("resultadoId",e.resultId); j.addProperty("ejecucionesConsecutivas",d.alarm.counter);
        j.addProperty("enRecuperacion",d.alarm.recovering); j.addProperty("codigoError",f.error);
        j.addProperty("errorOriginal",f.errorText); j.addProperty("claseErrorIA",f.aiClass); j.addProperty("razonamientoIA",f.aiReason);
        j.addProperty("motivo",d.close ? "Recuperacion confirmada por OK del mismo paso" : previous!=null && "DOWN".equals(previous.state) && "WARNING".equals(d.alarm.state) ? "Downgrade por politica; no equivale a recuperacion" : "Cambio de estado por resultado del paso");
        n.payload=new Gson().toJson(j); return n;
    }
    public JsonObject settings() {
        return new JsonParser().parse(catalog).getAsJsonObject();
    }
    public static String required(JsonObject j,String k) {return OfflineReader.required(j,k);}
    public static int positive(Properties p,String k,int fallback) {
        int value=Integer.parseInt(p.getProperty(k,Integer.toString(fallback)));
        if(value<1) throw new IllegalArgumentException("Propiedad debe ser positiva: "+k); return value;
    }
    public static String header(String value) {
        if(value==null || value.indexOf('\r')>=0 || value.indexOf('\n')>=0) throw new IllegalArgumentException("Cabecera invalida"); return value;
    }
}
