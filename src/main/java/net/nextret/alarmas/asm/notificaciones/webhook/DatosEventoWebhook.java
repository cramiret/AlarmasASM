package net.nextret.alarmas.asm.notificaciones.webhook;

import java.time.Instant;
import java.util.Objects;
import net.nextret.alarmas.asm.dominio.ClaveSeguimiento;

/**
 * Datos normalizados de una transicion, independientes de Elastic y de HTTP.
 * El codigo de error es el del resultado actual: cero para recuperacion.
 * La cola asignara la identidad tecnica del envio; no es el Identifier del cliente.
 */
public final class DatosEventoWebhook {
    private final TipoEventoWebhook tipo;
    private final ClaveSeguimiento seguimiento;
    private final String nombreTour;
    private final String nombreRobot;
    private final String nombrePaso;
    private final String descripcionError;
    private final String claseErrorIa;
    private final int idErrorResultado;
    private final int ejecucionesConsecutivas;
    private final Instant fechaEventoUtc;

    public DatosEventoWebhook(TipoEventoWebhook tipo, ClaveSeguimiento seguimiento,
            String nombreTour, String nombreRobot, String nombrePaso,
            String descripcionError, int idErrorResultado,
            int ejecucionesConsecutivas, Instant fechaEventoUtc) {
        this(tipo, seguimiento, nombreTour, nombreRobot, nombrePaso, descripcionError, null,
                idErrorResultado, ejecucionesConsecutivas, fechaEventoUtc);
    }

    public DatosEventoWebhook(TipoEventoWebhook tipo, ClaveSeguimiento seguimiento,
            String nombreTour, String nombreRobot, String nombrePaso,
            String descripcionError, String claseErrorIa, int idErrorResultado,
            int ejecucionesConsecutivas, Instant fechaEventoUtc) {
        this.tipo = Objects.requireNonNull(tipo, "tipo");
        this.seguimiento = Objects.requireNonNull(seguimiento, "seguimiento");
        this.nombreTour = obligatorio(nombreTour, "nombreTour");
        this.nombreRobot = obligatorio(nombreRobot, "nombreRobot");
        this.nombrePaso = nombrePaso;
        this.descripcionError = descripcionError;
        this.claseErrorIa = claseErrorIa;
        this.fechaEventoUtc = Objects.requireNonNull(fechaEventoUtc, "fechaEventoUtc");
        if (ejecucionesConsecutivas < 1) {
            throw new IllegalArgumentException("El contador del evento debe ser positivo");
        }
        boolean recuperacion = tipo == TipoEventoWebhook.RECUPERACION;
        if (recuperacion != (idErrorResultado == 0)) {
            throw new IllegalArgumentException("Tipo de evento y resultado incompatibles");
        }
        this.idErrorResultado = idErrorResultado;
        this.ejecucionesConsecutivas = ejecucionesConsecutivas;
    }

    private static String obligatorio(String valor, String campo) {
        if (valor == null || valor.replaceAll("[\\s\\p{Z}]", "").isEmpty()) {
            throw new IllegalArgumentException("Falta " + campo);
        }
        return valor;
    }

    public TipoEventoWebhook getTipo() { return tipo; }
    public ClaveSeguimiento getSeguimiento() { return seguimiento; }
    public String getNombreTour() { return nombreTour; }
    public String getNombreRobot() { return nombreRobot; }
    public String getNombrePaso() { return nombrePaso; }
    public String getDescripcionError() { return descripcionError; }
    public String getClaseErrorIa() { return claseErrorIa; }
    public int getIdErrorResultado() { return idErrorResultado; }
    public int getEjecucionesConsecutivas() { return ejecucionesConsecutivas; }
    public Instant getFechaEventoUtc() { return fechaEventoUtc; }
}
