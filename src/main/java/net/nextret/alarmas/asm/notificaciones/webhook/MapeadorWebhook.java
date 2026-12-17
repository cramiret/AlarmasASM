package net.nextret.alarmas.asm.notificaciones.webhook;

import com.google.gson.JsonObject;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;
import net.nextret.alarmas.asm.dominio.ClaveSeguimiento;

/** Contrato del cliente aprobado el 17/12/2026. No realiza conexiones ni modifica el motor. */
public final class MapeadorWebhook {
    public static final String CONTRATO = "cliente-20261217";
    private static final Pattern ESPACIOS = Pattern.compile("[\\s\\p{Z}]+");
    private final String escenario, source, application, applicationType;

    public MapeadorWebhook(Properties p) {
        Objects.requireNonNull(p, "configuracion");
        escenario = valor(p, "webhook.escenario", "PRE").toUpperCase(Locale.ROOT);
        if (!Arrays.asList("PRE", "PREPRODUCCION", "PRODUCCION").contains(escenario))
            throw new IllegalArgumentException("webhook.escenario debe ser PRE, PREPRODUCCION o PRODUCCION");
        source = valor(p, "webhook.source", "kapacitor");
        application = valor(p, "webhook.application", "RBISM");
        applicationType = valor(p, "webhook.applicationType", "PCLD");
        String destino = p.getProperty("webhook.url", "").trim();
        if (!destino.isEmpty()) {
            String host = URI.create(destino).getHost();
            if ("wbhongpr.lacaixa.es".equalsIgnoreCase(host) && escenario.equals("PRODUCCION"))
                throw new IllegalArgumentException("El endpoint PRE requiere escenario PRE o PREPRODUCCION");
            if ("wbhongps.lacaixa.es".equalsIgnoreCase(host) && !escenario.equals("PRODUCCION"))
                throw new IllegalArgumentException("El endpoint PRO requiere escenario PRODUCCION");
        }
    }

    /** Identidad del contrato para impedir mezclar silenciosamente colas con cuerpos distintos. */
    public JsonObject configuracion() {
        JsonObject j = new JsonObject();
        j.addProperty("contrato", CONTRATO);
        j.addProperty("EventType", "ROBOTS");
        j.addProperty("Source", source);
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
        json.addProperty("EventType", "ROBOTS");
        json.addProperty("AlertName", tour);
        json.addProperty("AlertDescription", descripcion(evento));
        json.addProperty("Node", tour);
        json.addProperty("InstanceId", "Paso " + clave.getIdPaso());
        json.addProperty("Severity", evento.getTipo().getSeveridad());
        json.addProperty("Source", source);
        json.addProperty("ComponentType", clave.getTecnologia());
        json.addProperty("Component", evento.getNombreRobot());
        json.addProperty("SubComponent", "");
        json.addProperty("Componente", tour);
        json.addProperty("Instancia", evento.getNombreRobot());
        json.addProperty("Identifier", "ASM_" + clave.getIdCliente() + "_" + clave.getTecnologia()
                + "_" + clave.getIdTest() + "_" + clave.getIdPaso());
        json.addProperty("Summary", resumen(evento));
        json.addProperty("InstructionID", "");
        json.addProperty("escenario", escenario);
        json.addProperty("Application", application);
        json.addProperty("ApplicationType", applicationType);
        return json;
    }

    private static String descripcion(DatosEventoWebhook e) {
        if (e.getTipo() == TipoEventoWebhook.RECUPERACION)
            return "Recuperacion confirmada del tour " + e.getNombreTour()
                    + " en el paso " + e.getSeguimiento().getIdPaso() + ".";
        String clase = e.getClaseErrorIa();
        if (vacio(clase)) clase = "Sin clasificación IA disponible";
        return "El tour " + e.getNombreTour() + " ha generado un error clasificado por la IA como: " + clase.trim();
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
            texto = "El tour " + e.getNombreTour() + " ha generado un error en el " + paso + ": " + error;
        }
        return texto + " | " + e.getTipo().name() + " | Robot " + e.getNombreRobot()
                + " | " + (up ? "OK consecutivos" : "fallos consecutivos") + ": " + e.getEjecucionesConsecutivas()
                + " | UTC " + e.getFechaEventoUtc();
    }

    private static boolean vacio(String s) { return s == null || ESPACIOS.matcher(s).replaceAll("").isEmpty(); }
    private static String valor(Properties p, String key, String defecto) {
        String s = p.getProperty(key, defecto).trim();
        if (s.isEmpty() || s.length() > 128) throw new IllegalArgumentException("Valor webhook invalido: " + key);
        return s;
    }
}
