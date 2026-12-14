package asm;
import net.nextret.alarmas.asm.dominio.Model.Event;
import com.google.gson.*;

/** Resultado de una transaccion confirmada; no contiene credenciales ni _source completo. */
public final class ProcessResult {
    public String status,action,before,after;
    public Integer incidenceId,counterBefore,counterAfter;
    public boolean opened,closed,recoveryBefore,recoveryAfter;
    private final Event event;
    ProcessResult(Event event){this.event=event;}
    public JsonObject json() {
        JsonObject j=new JsonObject();j.addProperty("estadoProceso",status);j.addProperty("evento",action);j.addProperty("incidenciaId",incidenceId);
        j.addProperty("estadoAnterior",before);j.addProperty("estadoPosterior",after);j.addProperty("contadorAnterior",counterBefore);j.addProperty("contadorPosterior",counterAfter);
        j.addProperty("incidenciaNueva",opened);j.addProperty("incidenciaCerrada",closed);j.addProperty("fechaResultadoUtc",event.time.toString());
        j.addProperty("enRecuperacionAnterior",recoveryBefore);j.addProperty("enRecuperacionPosterior",recoveryAfter);
        j.addProperty("idCliente",event.client);j.addProperty("entorno",event.technology);j.addProperty("idTest",event.test);j.addProperty("idPaso",event.step);j.addProperty("idRobot",event.robot);j.addProperty("idError",event.error);
        j.addProperty("nombreTest",event.testName);j.addProperty("nombrePaso",event.stepName);j.addProperty("nombreRobot",event.robotName);
        j.addProperty("errorOriginal",event.errorText);j.addProperty("claseErrorIa",event.aiClass);j.addProperty("razonamientoIa",event.aiReason);
        j.addProperty("indiceElastic",event.index);j.addProperty("documentoElastic",event.documentId);j.addProperty("identificadorResultado",event.resultId);return j;
    }
}
