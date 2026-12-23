package net.nextret.alarmas.asm.notificaciones.webhook;

import com.google.gson.JsonObject;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;
import net.nextret.alarmas.asm.dominio.ClaveSeguimiento;

/** Contrato cliente v0.3.2. No realiza conexiones ni modifica el motor. */
public final class MapeadorWebhook {
    public static final String CONTRATO = "cliente-v032";
    private static final Pattern ESPACIOS = Pattern.compile("[\\s\\p{Z}]+");
    private final String eventType, escenario, source, subComponent, instructionId, application, applicationType;

    public MapeadorWebhook(Properties p) {
        Objects.requireNonNull(p, "configuracion");
        eventType = valor(p, "webhook.eventType", "ROBOTS", false);
        escenario = valor(p, "webhook.escenario", "Preproduccio", false);
        String entorno = escenario.toUpperCase(Locale.ROOT);
        boolean pre = Arrays.asList("PRE", "PREPRODUCCION", "PREPRODUCCIO").contains(entorno);
        boolean pro = Arrays.asList("PRODUCCION", "PRODUCCIO").contains(entorno);
        if (!pre && !pro)
            throw new IllegalArgumentException("webhook.escenario debe identificar PRE/Preproduccio o PRODUCCION/Produccio");
        source = valor(p, "webhook.source", "ROBOTS_ASM", false);
        subComponent = valor(p, "webhook.subComponent", "Externo / Nextret", true);
        instructionId = valor(p, "webhook.instructionId", "Webhook_ROBOTS_ASM", true);
        application = valor(p, "webhook.application", "", true);
        applicationType = valor(p, "webhook.applicationType", "", true);
        String destino = p.getProperty("webhook.url", "").trim();
        if (!destino.isEmpty()) {
            String host = URI.create(destino).getHost();
            if ("wbhongpr.lacaixa.es".equalsIgnoreCase(host) && !pre)
                throw new IllegalArgumentException("El endpoint PRE requiere escenario PRE o PREPRODUCCION");
            if ("wbhongps.lacaixa.es".equalsIgnoreCase(host) && !pro)
                throw new IllegalArgumentException("El endpoint PRO requiere escenario PRODUCCION");
        }
    }

    /** Identidad del contrato para impedir mezclar silenciosamente colas con cuerpos distintos. */
    public JsonObject configuracion() {
        JsonObject j = new JsonObject();
        j.addProperty("contrato", CONTRATO);
        j.addProperty("EventType", eventType);
        j.addProperty("Source", source);
        j.addProperty("SubComponent", subComponent);
        j.addProperty("InstructionID", instructionId);
        j.addProperty("Application", application);
        j.addProperty("ApplicationType", applicationType);
        j.addProperty("escenario", escenario);
        return j;
    }

    public JsonObject mapear(DatosEventoWebhook evento) {
        Objects.requireNonNull(evento, "evento");
        ClaveSeguimiento clave = evento.getSeguimiento();
        String tour = ESPACIOS.matcher(evento.getNombreTour().trim()).replaceAll("_");
        JsonObject json = new JsonObject();
        json.addProperty("EventType", eventType);
        json.addProperty("AlertName", tour);
        json.addProperty("AlertDescription", descripcion(evento));
        json.addProperty("Node", tour);
        json.addProperty("InstanceId", "Paso " + clave.getIdPaso());
        json.addProperty("Severity", evento.getTipo().getSeveridad());
        json.addProperty("Source", source);
        json.addProperty("ComponentType", clave.getTecnologia());
        json.addProperty("Component", evento.getNombreRobot());
        json.addProperty("SubComponent", subComponent);
        json.addProperty("Componente", tour);
        json.addProperty("Instancia", evento.getNombreRobot());
        json.addProperty("Identifier", "ASM_" + clave.getIdCliente() + "_" + clave.getTecnologia()
                + "_" + clave.getIdTest() + "_" + clave.getIdPaso());
        json.addProperty("Summary", resumen(evento));
        json.addProperty("InstructionID", instructionId);
        json.addProperty("escenario", escenario);
        json.addProperty("Application", application);
        json.addProperty("ApplicationType", applicationType);
        return json;
    }

    private static String descripcion(DatosEventoWebhook e) {
        if (e.getTipo() == TipoEventoWebhook.RECUPERACION)
            return "Recuperacion confirmada del tour " + e.getNombreTour()
                    + " en el paso " + e.getSeguimiento().getIdPaso() + ".";
        return "El tour " + e.getNombreTour() + " ha generado un error clasificado por la IA como: " + claseIa(e);
    }

    private static String resumen(DatosEventoWebhook e) {
        String paso = "paso " + e.getSeguimiento().getIdPaso();
        if (!vacio(e.getNombrePaso())) paso += " (" + e.getNombrePaso() + ")";
        boolean up = e.getTipo() == TipoEventoWebhook.RECUPERACION;
        String texto;
        if (up) texto = "El tour " + e.getNombreTour() + " se ha recuperado en el " + paso + ".";
        else {
            String error = vacio(e.getDescripcionError()) ? "Fallo detectado con idError="
                    + e.getIdErrorResultado() + "." : e.getDescripcionError();
            texto = "El tour " + e.getNombreTour() + " ha generado un error en el " + paso
                    + ": clasificado por la IA como: " + claseIa(e) + " | " + error;
        }
        return texto + " | " + e.getTipo().name() + " | Robot " + e.getNombreRobot()
                + " | " + (up ? "OK consecutivos" : "fallos consecutivos") + ": " + e.getEjecucionesConsecutivas()
                + " | UTC " + e.getFechaEventoUtc();
    }

    private static boolean vacio(String s) { return s == null || ESPACIOS.matcher(s).replaceAll("").isEmpty(); }
    private static String claseIa(DatosEventoWebhook e) {
        return vacio(e.getClaseErrorIa()) ? "Sin clasificación IA disponible" : e.getClaseErrorIa().trim();
    }
    private static String valor(Properties p, String key, String defecto, boolean permiteVacio) {
        String s = p.getProperty(key, defecto).trim();
        if ((!permiteVacio && s.isEmpty()) || s.length() > 128 || s.matches("(?s).*\\p{Cntrl}.*"))
            throw new IllegalArgumentException("Valor webhook invalido: " + key);
        return s;
    }
}
