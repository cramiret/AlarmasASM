package net.nextret.alarmas.asm.notificaciones.webhook;

import com.google.gson.JsonObject;
import java.util.Objects;
import java.util.regex.Pattern;
import net.nextret.alarmas.asm.dominio.ClaveSeguimiento;

/**
 * Contrato historico v0.1; conserva los cuerpos del diario ya confirmado.
 * No envia, no persiste y no consulta servicios. Endpoint y autenticacion
 * corresponden al transporte, que se revisara por separado.
 */
public final class MapeadorWebhookV1 {
    private static final Pattern ESPACIOS = Pattern.compile("[\\s\\p{Z}]+");
    private final String nodoLogico;

    /** El valor configurado para esta entrega sera ISMSQLSRV1. */
    public MapeadorWebhookV1(String nodoLogico) {
        if (nodoLogico == null || !nodoLogico.matches("[A-Za-z0-9_.-]+")) {
            throw new IllegalArgumentException("Nodo logico no valido");
        }
        this.nodoLogico = nodoLogico;
    }

    public JsonObject mapear(DatosEventoWebhook evento) {
        Objects.requireNonNull(evento, "evento");
        ClaveSeguimiento clave = evento.getSeguimiento();
        String tour = sinEspacios(evento.getNombreTour());
        String robot = sinEspacios(evento.getNombreRobot());
        String descripcion = descripcion(evento);

        JsonObject json = new JsonObject();
        json.addProperty("EventType", "application");
        json.addProperty("AlertName", tour);
        json.addProperty("AlertDescription", descripcion);
        json.addProperty("Node", nodoLogico);
        json.addProperty("Severity", evento.getTipo().getSeveridad());
        json.addProperty("Source", "");
        json.addProperty("ComponentType", clave.getTecnologia());
        json.addProperty("Component", evento.getNombreRobot());
        json.addProperty("SubComponent", "");
        json.addProperty("Componente", robot + "_" + tour);
        json.addProperty("Instancia", evento.getNombreRobot());
        json.addProperty("Identifier", identifier(clave));
        json.addProperty("Summary", resumen(evento, descripcion));
        json.addProperty("InstructionID", "");
        json.addProperty("Sistema", "");
        json.addProperty("Owner", "");
        json.addProperty("escenario", "PRE");
        json.addProperty("Application", "");
        json.addProperty("ApplicationType", "");
        json.addProperty("URL", "");
        return json;
    }

    private static String identifier(ClaveSeguimiento clave) {
        return "ASM_" + clave.getIdCliente() + "_" + clave.getTecnologia()
                + "_" + clave.getIdTest() + "_" + clave.getIdPaso();
    }

    private static String sinEspacios(String nombre) {
        return ESPACIOS.matcher(nombre.trim()).replaceAll("_");
    }

    private static String descripcion(DatosEventoWebhook evento) {
        if (evento.getTipo() == TipoEventoWebhook.RECUPERACION) {
            return "Recuperacion confirmada del tour " + evento.getNombreTour()
                    + " en el paso " + evento.getSeguimiento().getIdPaso() + ".";
        }
        String error = evento.getDescripcionError();
        return error == null || error.trim().isEmpty()
                ? "Fallo detectado con idError=" + evento.getIdErrorResultado() + "."
                : error;
    }

    private static String resumen(DatosEventoWebhook evento, String descripcion) {
        String paso = "paso " + evento.getSeguimiento().getIdPaso();
        String nombrePaso = evento.getNombrePaso();
        if (nombrePaso != null && !nombrePaso.trim().isEmpty()) {
            paso += " (" + nombrePaso + ")";
        }
        String contador = evento.getTipo() == TipoEventoWebhook.RECUPERACION
                ? "OK consecutivos" : "fallos consecutivos";
        return evento.getTipo().name() + " | " + evento.getNombreTour()
                + " | " + paso + " | Robot " + evento.getNombreRobot()
                + " | " + contador + ": " + evento.getEjecucionesConsecutivas()
                + " | UTC " + evento.getFechaEventoUtc() + " | " + descripcion;
    }
}
