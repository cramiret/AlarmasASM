package net.nextret.alarmas.asm.notificaciones.webhook;

/**
 * Transiciones aprobadas para notificar al receptor PRE.
 * El contrato recibido representa Severity como texto: "0", "2" o "5".
 * Los fallos repetidos siguen en el reporte, sin un nuevo aviso por cada fallo.
 */
public enum TipoEventoWebhook {
    WARNING("2"),
    DOWN("5"),
    RECUPERACION("0");

    private final String severidad;

    TipoEventoWebhook(String severidad) {
        this.severidad = severidad;
    }

    public String getSeveridad() {
        return severidad;
    }
}
