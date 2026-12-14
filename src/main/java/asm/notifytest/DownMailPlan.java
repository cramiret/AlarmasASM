package asm.notifytest;

import com.google.gson.*;
import java.util.*;

/** Un mensaje historico por transicion DOWN, nunca por cada fallo repetido. */
final class DownMailPlan {
    private DownMailPlan() {}
    static void validate(JsonObject report) {
        if(!report.has("lecturaCompleta") || !report.get("lecturaCompleta").getAsBoolean())throw new Settings.Problem("LECTURA_INCOMPLETA_NO_SE_ENVIAN_CORREOS");
        if(!report.has("aplicacionSinAmbiguedades") || !report.get("aplicacionSinAmbiguedades").getAsBoolean())throw new Settings.Problem("ORDEN_AMBIGUO_O_TARDIO_NO_SE_ENVIAN_CORREOS");
        if(!"itnow-asm".equals(Settings.text(report,"indiceLogico")) || !"MASM".equals(Settings.text(report,"tecnologiaConsultada")) || !report.has("seleccionBETA") || report.get("toleranciaError").getAsInt()!=2 || report.get("toleranciaUp").getAsInt()!=1)throw new Settings.Problem("REPORTE_FUERA_DEL_ALCANCE_MASM_BETA_2_1");
        java.time.Instant from=java.time.Instant.parse(Settings.nonempty(report,"desdeUtc")),until=java.time.Instant.parse(Settings.nonempty(report,"hastaUtcExclusiva"));
        java.time.Duration duration=java.time.Duration.between(from,until);long seconds=duration.getSeconds();if(duration.getNano()!=0 || seconds<3600 || seconds>100*3600L || seconds%3600!=0)throw new Settings.Problem("EL_REPORTE_DEBE_ABARCAR_DE_1_A_100_HORAS_ENTERAS");
        try{if(report.has("horasConsultadas") && report.get("horasConsultadas").getAsBigDecimal().intValueExact()!=seconds/3600)throw new Settings.Problem("LAS_HORAS_NO_COINCIDEN_CON_LA_VENTANA");}catch(ArithmeticException invalid){throw new Settings.Problem("LAS_HORAS_DEBEN_SER_ENTERAS");}
    }
    static JsonArray create(JsonObject report) {
        validate(report);JsonArray payloads=new JsonArray();Set<String> seen=new HashSet<String>();
        for(JsonElement item:report.getAsJsonArray("incidencias")) {
            JsonObject incident=item.getAsJsonObject();if(!incident.get("alcanzoDown").getAsBoolean())continue;
            JsonObject down=null;for(JsonElement h:incident.getAsJsonArray("historial")){JsonObject event=h.getAsJsonObject();if("DOWN".equals(Settings.text(event,"accion")) && event.get("aplicado").getAsBoolean()){if(down!=null)throw new Settings.Problem("MAS_DE_UN_DOWN_POR_INCIDENCIA");down=event;}}
            if(down==null)throw new Settings.Problem("FALTA_HISTORIAL_DEL_DOWN");
            String index=Settings.nonempty(down,"indiceElastic"),document=Settings.nonempty(down,"documentoElastic");
            JsonArray identity=new JsonArray();for(String part:new String[]{"mail-elastic-beta-24h-v1",index,document,Settings.nonempty(incident,"idCliente"),Settings.nonempty(incident,"idTest"),Settings.nonempty(incident,"idPaso"),"DOWN"})identity.add(part);
            String id=UUID.nameUUIDFromBytes(identity.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            if(!seen.add(id))throw new Settings.Problem("DOWN_REPETIDO_EN_EL_PLAN");
            JsonObject e=new JsonObject();e.addProperty("version",1);e.addProperty("modo","PRUEBA_REPRODUCCION");e.addProperty("eventoId",id);e.add("incidenciaId",JsonNull.INSTANCE);e.addProperty("tipoEvento","DOWN");
            for(String key:new String[]{"idCliente","entorno","idTest","idPaso","nombreTest","nombrePaso"})e.add(key,incident.get(key));e.add("referenciaIncidenciaPrueba",incident.get("referenciaPrueba"));
            e.add("idRobot",down.get("idRobot"));e.add("nombreRobot",down.get("nombreRobot"));e.add("estadoAnterior",down.getAsJsonObject("antes").get("estado"));e.add("estadoNuevo",down.getAsJsonObject("despues").get("estado"));
            e.add("fechaInicioIncidenciaUtc",incident.get("fechaInicioObservadaUtc"));e.add("fechaResultadoUtc",down.get("fechaUtc"));e.add("ejecucionesConsecutivas",down.getAsJsonObject("despues").get("contador"));e.add("enRecuperacion",down.getAsJsonObject("despues").get("enRecuperacion"));
            e.add("codigoError",down.get("idError"));e.add("errorOriginal",down.get("errorOriginal"));e.add("claseErrorIA",down.get("claseErrorIa"));e.add("razonamientoIA",down.get("razonamientoIa"));e.add("resultadoId",down.get("identificadorResultado"));JsonObject ref=new JsonObject();ref.addProperty("indice",index);ref.addProperty("id",document);e.add("referenciaDocumento",ref);
            JsonObject context=new JsonObject();context.add("hastaUtcExclusiva",report.get("hastaUtcExclusiva"));context.add("estadoFinal",incident.get("estadoFinal"));context.add("contadorFinal",incident.get("contadorMotorFinal"));if(incident.has("fechaCierreObservadaUtc"))context.add("fechaCierreObservadaUtc",incident.get("fechaCierreObservadaUtc"));e.add("contextoReporte",context);Settings.validateEvent(e);payloads.add(e);
        }
        if(payloads.size()!=report.getAsJsonObject("resumen").get("alcanzaronDown").getAsInt())throw new Settings.Problem("EL_PLAN_NO_COINCIDE_CON_EL_REPORTE");return payloads;
    }
}
