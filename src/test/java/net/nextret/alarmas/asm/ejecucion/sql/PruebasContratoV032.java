package net.nextret.alarmas.asm.ejecucion.sql;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import net.nextret.alarmas.asm.dominio.ClaveSeguimiento;
import net.nextret.alarmas.asm.notificaciones.webhook.*;

/** Ejemplo cliente, propiedades y aislamiento de colas; sin conexiones ni envios. */
public final class PruebasContratoV032 {
    private static int checks;
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    private interface Caso { void ejecutar() throws Exception; }
    private static void rechaza(Caso c, String message) throws Exception {
        boolean fallo = false;
        try { c.ejecutar(); } catch (IllegalArgumentException e) { fallo = true; }
        check(fallo, message);
    }
    private static Properties propiedades() {
        Properties p = new Properties();
        p.setProperty("webhook.url", "http://wbhongpr.lacaixa.es:84/");
        return p;
    }
    private static DatosEventoWebhook evento(TipoEventoWebhook tipo, String clase, String error) {
        return new DatosEventoWebhook(tipo, new ClaveSeguimiento(1, "MASM", 100184, 3),
                "LANPROVA_BETA_MOB_AQX_MASM4_Empreses_Android_A35_r1", "RobotMasmBeta06",
                "3 - Click en la cuenta", error, clase,
                tipo == TipoEventoWebhook.RECUPERACION ? 0 : 1,
                tipo == TipoEventoWebhook.DOWN ? 2 : 1, Instant.parse("2026-12-15T10:18:55Z"));
    }
    private static void contratoCliente() throws Exception {
        String error = "El elemento '//*[@text='Cuenta *1207']' no se encontró en el tiempo de espera asignado (15s.).";
        MapeadorWebhook m = new MapeadorWebhook(propiedades());
        JsonObject down = m.mapear(evento(TipoEventoWebhook.DOWN, "Revisión circuito", error));
        JsonElement esperado = JsonParser.parseString(new String(Files.readAllBytes(
                Paths.get("src/test/resources/webhook-v032/02_down_cliente.json")), StandardCharsets.UTF_8));
        check(down.equals(esperado), "Los 18 campos coinciden exactamente con el JSON acordado");
        check(JsonParser.parseString(JSON.toJson(down)).equals(esperado), "Serializacion conserva Unicode y XPath");
        check(down.size() == 18, "No se agregan ni se omiten campos");
        check(down.get("escenario").getAsString().equals("Preproduccio"), "Conserva texto y mayusculas del escenario");
        for (String k : Arrays.asList("Application", "ApplicationType")) {
            check(down.has(k) && down.get(k).isJsonPrimitive() && down.get(k).getAsString().isEmpty(),
                    k + " viaja como cadena vacia, no como null ni ausente");
        }
        for (TipoEventoWebhook t : TipoEventoWebhook.values()) {
            JsonObject j = m.mapear(evento(t, "Revisión circuito", error));
            check(j.get("Identifier").equals(down.get("Identifier")), "Identifier estable: " + t);
            check(j.get("Severity").getAsString().equals(t.getSeveridad()), "Severidad: " + t);
            check(j.get("Source").getAsString().equals("ROBOTS_ASM") &&
                    j.get("InstructionID").getAsString().equals("Webhook_ROBOTS_ASM") &&
                    j.get("SubComponent").getAsString().equals("Externo / Nextret"), "Constantes: " + t);
            if (t == TipoEventoWebhook.RECUPERACION) {
                check(!j.get("Summary").getAsString().contains(error) &&
                        !j.get("Summary").getAsString().contains("Revisión circuito"),
                        "UP no presenta el error anterior como fallo actual");
                check(j.get("Summary").getAsString().contains("OK consecutivos: 1"), "UP usa recuperaciones");
            } else {
                check(j.get("Summary").getAsString().contains("clasificado por la IA como: Revisión circuito | " + error),
                        "Summary contiene clase IA y error original: " + t);
            }
        }
        for (String ia : new String[] {null, "", " \u00a0 "}) {
            JsonObject j = m.mapear(evento(TipoEventoWebhook.WARNING, ia, null));
            check(j.get("Summary").getAsString().contains("Sin clasificación IA disponible | Fallo detectado con idError=1."),
                    "Ausencia de clase/error explicita sin inventar valores");
        }
    }
    private static void configurables() throws Exception {
        String[] keys = {"webhook.eventType", "webhook.source", "webhook.subComponent",
                "webhook.instructionId", "webhook.escenario", "webhook.application", "webhook.applicationType"};
        String[] fields = {"EventType", "Source", "SubComponent", "InstructionID", "escenario", "Application", "ApplicationType"};
        MapeadorWebhook original = new MapeadorWebhook(propiedades());
        String huella = original.configuracion().toString();
        for (int i = 0; i < keys.length; i++) {
            Properties p = propiedades();
            String valor = keys[i].equals("webhook.escenario") ? "PRE" : "Valor configurado " + i;
            p.setProperty(keys[i], valor);
            MapeadorWebhook m = new MapeadorWebhook(p);
            check(m.mapear(evento(TipoEventoWebhook.DOWN, "IA", "Error")).get(fields[i]).getAsString().equals(valor),
                    "Propiedad aplicada: " + keys[i]);
            check(!m.configuracion().toString().equals(huella), "Cambiar campo modifica identidad de cola: " + keys[i]);
            p.setProperty(keys[i], "Mutado");
            check(m.configuracion().get(fields[i]).getAsString().equals(valor), "Configuracion inmutable: " + keys[i]);
        }
        Properties plantilla = new Properties();
        try (java.io.Reader r = Files.newBufferedReader(Paths.get("config/asm-v032.properties"), StandardCharsets.UTF_8)) {
            plantilla.load(r);
        }
        check(new MapeadorWebhook(plantilla).configuracion().equals(original.configuracion()), "Plantilla entrega el contrato acordado");
        check(plantilla.getProperty("state.source").equals("ASM_MASM_BETA_SQL_V02"), "Conserva progreso y recibos SQL");
        check(plantilla.getProperty("state.directory").equals("estado-sql-v032"), "Aisla nueva cola de contratos anteriores");
        for (String k : Arrays.asList("webhook.eventType", "webhook.source", "webhook.escenario")) {
            Properties p = propiedades(); p.setProperty(k, "");
            rechaza(() -> new MapeadorWebhook(p), "Campo obligatorio: " + k);
        }
        for (String k : Arrays.asList("webhook.subComponent", "webhook.instructionId", "webhook.application", "webhook.applicationType")) {
            Properties p = propiedades(); p.setProperty(k, "");
            check(new MapeadorWebhook(p).mapear(evento(TipoEventoWebhook.DOWN, "IA", "Error")).has(
                    fields[Arrays.asList(keys).indexOf(k)]), "Campo opcional vacio permanece: " + k);
        }
        Properties p = propiedades();p.setProperty("webhook.subComponent", "Linea\ninyectada");
        rechaza(() -> new MapeadorWebhook(p), "Rechaza controles internos en configuracion");
    }
    private static void escenarios() throws Exception {
        Properties p = propiedades();
        for (String e : Arrays.asList("Preproduccio", "PRE", "PREPRODUCCION", "preproduccio")) {
            p.setProperty("webhook.escenario", e);
            check(new MapeadorWebhook(p).configuracion().get("escenario").getAsString().equals(e), "Escenario literal PRE: " + e);
        }
        for (String e : Arrays.asList("Produccio", "PRODUCCION")) {
            p.setProperty("webhook.escenario", e);
            rechaza(() -> new MapeadorWebhook(p), "PRE no admite produccion: " + e);
            p.setProperty("webhook.url", "http://wbhongps.lacaixa.es:84/");
            check(new MapeadorWebhook(p).configuracion().get("escenario").getAsString().equals(e), "PRO conserva: " + e);
            p.setProperty("webhook.escenario", "Preproduccio");
            rechaza(() -> new MapeadorWebhook(p), "PRO no admite Preproduccio");
            p.setProperty("webhook.url", "http://wbhongpr.lacaixa.es:84/");
        }
    }
    private static void cola() throws Exception {
        Path dir = Files.createTempDirectory("asm-contrato-v032-");
        try {
            try (ColaWebhookSql c = new ColaWebhookSql(dir, "contrato-anterior")) {
                check(c.resumen().get("pendientes").getAsInt() == 0, "Cola anterior creada");
            }
            byte[] antes = Files.readAllBytes(dir.resolve("cola-webhook.json"));
            boolean rechazo = false;
            try (ColaWebhookSql c = new ColaWebhookSql(dir, "cliente-v032")) {
                throw new AssertionError("No debe mezclar contratos");
            } catch (java.io.IOException e) { rechazo = true; }
            check(rechazo, "No envia cuerpos de contratos anteriores como si fueran v032");
            check(Arrays.equals(antes, Files.readAllBytes(dir.resolve("cola-webhook.json"))), "Conserva cola anterior intacta");
            try (ColaWebhookSql c = new ColaWebhookSql(dir, "contrato-anterior")) {
                check(c.resumen().get("pendientes").getAsInt() == 0, "Libera bloqueo tras rechazar contrato");
            }
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(dir)) {
                for (Path f : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.delete(f);
            }
        }
    }
    public static void main(String[] args) throws Exception {
        contratoCliente(); configurables(); escenarios(); cola();
        System.out.println("PruebasContratoV032 OK: " + checks + " comprobaciones; sin SQL/Elastic/PRE reales.");
    }
}
