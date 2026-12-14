package net.nextret.alarmas.asm.persistencia.archivos;

import com.google.gson.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal.*;

/** Pruebas en carpetas temporales. Sin Elastic, SQL, SMTP ni destinos HTTP. */
public final class AlmacenEstadoLocalTests {
    private static int comprobaciones;
    private static final Instant BASE = Instant.parse("2026-12-10T00:00:00Z"), HASTA = BASE.plusSeconds(86400);
    interface Tarea { void ejecutar() throws Exception; }
    static void comprobar(boolean condicion, String texto) {
        comprobaciones++; if (!condicion) throw new AssertionError(texto);
    }
    static void falla(Tarea tarea, String texto) throws Exception {
        boolean fallo = false; try { tarea.ejecutar(); } catch (Exception e) { fallo = true; }
        comprobar(fallo, texto);
    }
    static Configuracion config(int up) {
        return new Configuracion("prueba-estable", Collections.singletonMap("itnow-asm", 1), "MASM", true,
                new Policy(2, up, false), "ISMSQLSRV1", "http://localhost:18888/");
    }
    static Event evento(int id, int error) {
        Event e = new Event(); e.index = ".ds-itnow-asm-2026.12.09-000001"; e.documentId = "doc-" + id;
        e.resultId = "resultado-" + id; e.technology = "MASM"; e.client = 1; e.test = 100031; e.step = 5;
        e.robot = 4; e.error = error; e.ok = error == 0; e.group = 999;
        e.testName = "BETA_Prueba_Pixel9"; e.robotName = "RobotMasmBeta04"; e.stepName = null;
        e.errorText = error == 0 ? null : "Fallo original " + error; e.aiClass = "Timeout"; e.aiReason = "Razon original";
        e.time = BASE.plusSeconds(id); e.source = new JsonObject(); e.source.addProperty("pathReport", "informe.html");
        e.source.addProperty("pathLog", "ejecucion.log"); e.key = "clave externa no fiable"; return e;
    }
    static JsonObject primera(AlmacenEstadoLocal almacen) { return almacen.activas().get(0).getAsJsonObject().getAsJsonObject("alarma"); }
    static long numero(JsonObject j, String campo) { return j.get(campo).getAsLong(); }
    static JsonArray archivo(Path carpeta, String nombre) throws Exception {
        return JsonParser.parseString(new String(Files.readAllBytes(carpeta.resolve(nombre)), StandardCharsets.UTF_8)).getAsJsonArray();
    }
    static void flujo(Path carpeta) throws Exception {
        Configuracion config = config(1); String idSincronizacion;
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config)) {
            comprobar(a.estado().get("fase").getAsString().equals("VACIO"), "Carpeta nueva vacia");
            falla(() -> a.iniciarCarga(BASE, BASE.plusSeconds(241L * 3600), false, false), "Maximo 240 horas");
            a.iniciarCarga(BASE, HASTA, false, false);
            comprobar(!a.generarSql(), "Conserva opcion SQL de 00");
            falla(() -> a.iniciarCarga(BASE, HASTA, true, true), "00 no sobrescribe un estado existente");
            comprobar(a.aplicar(evento(1, 0)).get("clasificacion").getAsString().equals("SIN_INCIDENCIA"), "OK no abre alarma");
            a.aplicar(evento(2, 19)); comprobar(numero(primera(a), "counter") == 1, "WARNING con error 19");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config)) {
            comprobar(numero(primera(a), "counter") == 1 && primera(a).get("state").getAsString().equals("WARNING"), "Reinicio conserva WARNING");
            long secuencia = numero(a.estado(), "secuencia");
            comprobar(a.aplicar(evento(2, 19)).get("clasificacion").getAsString().equals("DUPLICADO"), "Relectura omitida tras reinicio");
            comprobar(numero(a.estado(), "secuencia") == secuencia, "Duplicado no modifica diario ni contador");
            a.aplicar(evento(3, -777)); a.aplicar(evento(4, 123456));
            comprobar(numero(primera(a), "counter") == 3 && primera(a).get("state").getAsString().equals("DOWN"), "Errores no cero y repetidos conservados");
            comprobar(primera(a).getAsJsonObject("failure").get("group").getAsInt() == 999, "idGrupTest preservado");
            comprobar(primera(a).getAsJsonObject("failure").getAsJsonObject("source").get("pathReport").getAsString().equals("informe.html"), "Evidencia tecnologica preservada");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config)) {
            comprobar(numero(primera(a), "counter") == 3, "Reinicio conserva DOWN y su contador");
            a.aplicar(evento(5, 0)); comprobar(a.activas().size() == 0 && numero(a.estado(), "incidenciasCerradas") == 1, "Recuperacion cierra");
            Path vistas = a.generarVistas();
            comprobar(archivo(vistas, "AlarmasActivasDetalle.json").size() == 0 && archivo(vistas, "AlarmasActivasEventos.json").size() == 0, "No quedan detalles/eventos activos tras cierre");
            JsonObject cierre = archivo(vistas, "AlarmasCerradasASM.json").get(0).getAsJsonObject();
            comprobar(cierre.get("TipoCierre").getAsString().equals("RECUPERACION") && cierre.has("FechaCierraIncidenciaUtc"), "Cerrada conserva tipo y fecha");
            comprobar(a.aplicar(evento(2, 19)).get("clasificacion").getAsString().equals("DUPLICADO"), "Fallo anterior no reabre una cerrada");
            a.aplicar(evento(6, 1)); comprobar(numero(primera(a), "id") == 2, "Siguiente incidencia mantiene secuencia");
            comprobar(a.pendientes(100).size() == 0, "00 con N no encola historia");
            a.confirmarVentana(BASE, HASTA);
            comprobar(a.estado().get("fase").getAsString().equals("SINCRONIZANDO"), "Carga completa requiere sincronizacion");
            comprobar(!a.generarSql(), "Finalizar 00 no cambia su opcion SQL antes de entrar en 01");
            falla(() -> a.aplicar(evento(7, 1)), "No aplicar nuevos resultados antes de sincronizar");
            a.sincronizarActivas();
            idSincronizacion = a.pendientes(100).get(0).getAsJsonObject().get("id").getAsString();
            comprobar(numero(a.estado(), "avisosPendientes") == 1 && a.generarSql(), "Sincroniza solo activa y 01 siempre genera SQL");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config)) {
            a.sincronizarActivas();
            JsonObject aviso = a.pendientes(100).get(0).getAsJsonObject();
            comprobar(aviso.get("id").getAsString().equals(idSincronizacion) && numero(a.estado(), "avisosPendientes") == 1, "Reinicio reutiliza sincronizacion");
            aviso.getAsJsonObject("cuerpo").addProperty("Severity", "5");
            comprobar(a.pendientes(1).get(0).getAsJsonObject().getAsJsonObject("cuerpo").get("Severity").getAsString().equals("2"), "Consultas devuelven copias");
            Event siguiente = evento(7, 1); siguiente.time = HASTA.plusSeconds(7); a.aplicar(siguiente);
            comprobar(numero(a.estado(), "avisosPendientes") == 2 && a.pendientes(100).size() == 1, "WARNING precede a DOWN en la cola");
            final String[] downId = {null}; a.recorrerTransacciones(tx -> {
                if (tx.has("aviso") && tx.getAsJsonObject("aviso").get("tipo").getAsString().equals("DOWN")) downId[0] = tx.getAsJsonObject("aviso").get("id").getAsString();
            });
            falla(() -> a.registrarIntento(downId[0], HASTA, 200, 10, true, "ACEPTADO"), "No confirmar DOWN antes de WARNING pendiente");
            a.registrarIntento(idSincronizacion, HASTA, 503, 10, false, "HTTP_RECHAZADO");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config)) {
            JsonObject aviso = a.pendientes(1).get(0).getAsJsonObject();
            comprobar(aviso.get("id").getAsString().equals(idSincronizacion) && numero(aviso, "intentos") == 1, "Reintento conserva identidad y contador");
            a.registrarIntento(idSincronizacion, HASTA, 200, 10, true, "ACEPTADO");
            String down = a.pendientes(1).get(0).getAsJsonObject().get("id").getAsString();
            Event ok = evento(8, 0); ok.time = HASTA.plusSeconds(8); a.aplicar(ok);
            comprobar(numero(a.estado(), "avisosPendientes") == 2, "Recuperacion queda detras de DOWN pendiente");
            a.registrarIntento(down, HASTA, 200, 10, true, "ACEPTADO");
            JsonObject up = a.pendientes(1).get(0).getAsJsonObject();
            comprobar(up.getAsJsonObject("cuerpo").get("Severity").getAsString().equals("0"), "Recuperacion Severity 0");
            comprobar(up.getAsJsonObject("cuerpo").get("Identifier").getAsString().equals("ASM_1_MASM_100031_5"), "Identifier estable");
            a.registrarIntento(up.get("id").getAsString(), HASTA, 200, 10, true, "ACEPTADO");
            falla(() -> a.confirmarVentana(HASTA.plusSeconds(1), HASTA.plusSeconds(600)), "No adelantar progreso dejando un hueco");
            a.confirmarVentana(HASTA.minusSeconds(300), HASTA.plusSeconds(7200));
            comprobar(a.desdeSiguienteVentana().equals(HASTA.plusSeconds(6900)), "Solapamiento desde limite completo, no desde ultimo documento");
            comprobar(a.estado().get("maximoObservadoUtc").getAsString().equals(ok.time.toString()), "Maximo observado separado del progreso");
            String sha = String.join("", Collections.nCopies(64, "a")); a.registrarExportacion("exp-1", sha, "carga-1.sql");
            long secuencia = numero(a.estado(), "secuencia"); a.registrarExportacion("exp-1", sha, "carga-1.sql");
            comprobar(numero(a.estado(), "secuencia") == secuencia, "Manifiesto de exportacion idempotente");
            falla(() -> a.registrarExportacion("exp-1", String.join("", Collections.nCopies(64, "b")), "carga-1.sql"), "Mismo ID de exportacion no cambia contenido");
            Path vistas = a.generarVistas();
            comprobar(archivo(vistas, "IntentosWebhook.json").size() == 4, "Registro de los cuatro intentos disponible");
            comprobar(archivo(vistas, "AlarmasResultadosProcesados.json").size() == 8, "Recibos no desaparecen al cerrar");
            comprobar(archivo(vistas, "WebhooksPendientes.json").size() == 0, "Sin avisos aceptados en pendientes");
            JsonObject manifest = JsonParser.parseString(new String(Files.readAllBytes(vistas.resolve("manifest.json")), StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> par : manifest.getAsJsonObject("archivos").entrySet()) {
                byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(vistas.resolve(par.getKey())));
                comprobar(net.nextret.alarmas.asm.dominio.Model.hex(digest).equals(par.getValue().getAsString()), "Hash de vista " + par.getKey());
            }
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config)) {
            comprobar(numero(a.estado(), "avisosPendientes") == 0 && numero(a.estado(), "incidenciasCerradas") == 2, "Aceptaciones y cierres sobreviven otro reinicio");
        }
    }
    static void recuperacionParcial(Path carpeta) throws Exception {
        Configuracion c = config(2);
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, c)) {
            a.iniciarCarga(BASE, HASTA, false, false); a.aplicar(evento(1, 1)); a.aplicar(evento(2, 1)); a.aplicar(evento(3, 0));
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, c)) {
            JsonObject alarma = primera(a);
            comprobar(numero(alarma, "counter") == 1 && alarma.get("recovering").getAsBoolean() && alarma.get("state").getAsString().equals("DOWN"), "Reinicio durante recuperacion parcial");
            a.aplicar(evento(4, 19)); alarma = primera(a);
            comprobar(numero(alarma, "counter") == 1 && !alarma.get("recovering").getAsBoolean() && alarma.get("state").getAsString().equals("DOWN"), "Fallo interrumpe recuperacion sin bajar DOWN");
            a.aplicar(evento(5, 0));
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, c)) {
            a.aplicar(evento(6, 0)); comprobar(a.activas().size() == 0 && numero(a.estado(), "incidenciasCerradas") == 1, "Segundo OK recupera tras reinicio");
        }
    }
    static void cargaInterrumpida(Path carpeta) throws Exception {
        Configuracion c = config(1);
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, c)) { a.iniciarCarga(BASE, HASTA, false, true); }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, c)) {
            comprobar(a.cargaPendiente().get("desdePendienteUtc").getAsString().equals(BASE.toString()), "00 interrumpido antes de primera pagina conserva rango");
            a.aplicar(evento(10, 1)); a.confirmarVentana(BASE, BASE.plusSeconds(1200));
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, c)) {
            JsonObject pendiente = a.cargaPendiente();
            comprobar(pendiente.get("hastaUtc").getAsString().equals(HASTA.toString()) && !pendiente.get("notificar").getAsBoolean(), "Reinicio conserva hasta y opcion N");
            comprobar(a.desdeSiguienteVentana().equals(BASE.plusSeconds(900)), "Carga pendiente solapa desde su checkpoint");
            comprobar(a.aplicar(evento(10, 1)).get("clasificacion").getAsString().equals("DUPLICADO"), "Prefijo confirmado no se recuenta");
            a.confirmarVentana(BASE.plusSeconds(900), HASTA); a.sincronizarActivas();
            comprobar(numero(a.estado(), "avisosPendientes") == 1 && a.cargaPendiente() == null, "Termina historia y sincroniza solo la activa");
        }
    }
    static final class Fallo implements DiarioEstadoLocal.Interrupcion {
        String punto;
        @Override public void punto(String nombre) throws IOException { if (nombre.equals(punto)) throw new IOException("Interrupcion inyectada"); }
    }
    static void interrupciones(Path base) throws Exception {
        for (String punto : new String[]{"TRAS_CABECERA", "TRAS_CONTENIDO", "TRAS_DIARIO", "ANTES_CONTROL", "TRAS_CONTROL"}) {
            Path carpeta = base.resolve(punto); Fallo fallo = new Fallo();
            try (AlmacenEstadoLocal a = new AlmacenEstadoLocal(carpeta, config(1), fallo)) {
                a.iniciarCarga(BASE, HASTA, true, true); fallo.punto = punto;
                falla(() -> a.aplicar(evento(1, 1)), "Interrupcion en " + punto);
                falla(() -> a.aplicar(evento(2, 1)), "Almacen con resultado incierto exige reapertura");
            }
            try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
                boolean confirmado = punto.equals("TRAS_CONTROL");
                comprobar(numero(a.estado(), "resultadosProcesados") == (confirmado ? 1 : 0), "Solo confirmado sobrevive en " + punto);
                String clase = a.aplicar(evento(1, 1)).get("clasificacion").getAsString();
                comprobar(clase.equals(confirmado ? "DUPLICADO" : "APLICADO"), "Reanudacion correcta en " + punto);
                comprobar(numero(primera(a), "counter") == 1 && numero(a.estado(), "avisosPendientes") == 1, "Recibo, contador y cola inseparables en " + punto);
            }
        }
    }
    static void progresoYSincronizacionInterrumpidos(Path base) throws Exception {
        Fallo fallo = new Fallo(); Path carpeta = base.resolve("progreso");
        try (AlmacenEstadoLocal a = new AlmacenEstadoLocal(carpeta, config(1), fallo)) {
            a.iniciarCarga(BASE, HASTA, false, false); a.aplicar(evento(1, 1));
            fallo.punto = "ANTES_CONTROL";
            falla(() -> a.confirmarVentana(BASE, HASTA), "Fallo al confirmar limite temporal");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
            comprobar(a.estado().get("limiteCompletadoUtc").isJsonNull(), "Progreso no avanza con confirmacion fallida");
            comprobar(a.aplicar(evento(1, 1)).get("clasificacion").getAsString().equals("DUPLICADO"), "Prefijo confirmado independiente del progreso");
        }
        Path sincronizacion = base.resolve("sincronizacion"); Fallo corte = new Fallo();
        try (AlmacenEstadoLocal a = new AlmacenEstadoLocal(sincronizacion, config(1), corte)) {
            a.iniciarCarga(BASE, HASTA, false, false); a.aplicar(evento(1, 1));
            Event segundo = evento(2, 1); segundo.test = 100033; a.aplicar(segundo); a.confirmarVentana(BASE, HASTA);
            corte.punto = "TRAS_CONTROL";
            falla(a::sincronizarActivas, "Interrupcion tras confirmar primera sincronizacion");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(sincronizacion, config(1))) {
            comprobar(numero(a.estado(), "avisosPendientes") == 1, "Primera sincronizacion confirmada antes de caer");
            String id = a.pendientes(1).get(0).getAsJsonObject().get("id").getAsString();
            a.sincronizarActivas();
            comprobar(numero(a.estado(), "avisosPendientes") == 2 && a.pendientes(100).size() == 2, "Reanuda solo la activa restante");
            comprobar(a.pendientes(1).get(0).getAsJsonObject().get("id").getAsString().equals(id), "No cambia identidad de sincronizacion confirmada");
        }
        Path parcial = base.resolve("parcial");
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(parcial, config(2))) {
            a.iniciarCarga(BASE, HASTA, false, false); a.aplicar(evento(1, 1)); a.aplicar(evento(2, 1)); a.aplicar(evento(3, 0));
            a.confirmarVentana(BASE, HASTA); a.sincronizarActivas();
            JsonObject cuerpo = a.pendientes(1).get(0).getAsJsonObject().getAsJsonObject("cuerpo");
            comprobar(cuerpo.get("Severity").getAsString().equals("5") && cuerpo.get("Summary").getAsString().contains("fallos consecutivos: 2"), "Sincronizacion parcial usa contador de fallos, no de OK");
        }
    }
    static void errorFatal(Path carpeta) throws Exception {
        Path apertura = carpeta.resolveSibling("apertura-fatal"); boolean constructorFallo = false;
        try (AlmacenEstadoLocal a = new AlmacenEstadoLocal(apertura, config(1), punto -> {
            if (punto.equals("ANTES_CONTROL")) throw new OutOfMemoryError("Fallo fatal simulado al abrir");
        })) {} catch (OutOfMemoryError e) { constructorFallo = true; }
        comprobar(constructorFallo, "Error fatal de constructor propagado");
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(apertura, config(1))) {
            comprobar(a.estado().get("fase").getAsString().equals("VACIO"), "Error fatal al abrir libera el bloqueo sin inventar una carga");
        }
        final boolean[] armado = {false};
        try (AlmacenEstadoLocal a = new AlmacenEstadoLocal(carpeta, config(1), punto -> {
            if (armado[0] && punto.equals("TRAS_DIARIO")) throw new OutOfMemoryError("Fallo fatal simulado; no se agota realmente el heap");
        })) {
            a.iniciarCarga(BASE, HASTA, true, true); armado[0] = true;
            boolean fallo = false; try { a.aplicar(evento(1, 1)); } catch (OutOfMemoryError e) { fallo = true; }
            comprobar(fallo, "Error fatal propagado al llamador");
            falla(() -> a.aplicar(evento(2, 1)), "Error fatal durante confirmacion impide continuar en memoria");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
            comprobar(numero(a.estado(), "resultadosProcesados") == 0, "Error fatal no confirma transaccion parcial");
            a.aplicar(evento(1, 1)); comprobar(numero(primera(a), "counter") == 1, "Reapertura tras error fatal permite repetir una vez");
        }
    }
    static void corrupcionYBloqueo(Path base) throws Exception {
        Path vacia = base.resolve("solo-config"); Files.createDirectories(vacia);
        Files.write(vacia.resolve("config.properties"), "# Configuracion ajena al estado confirmado\n".getBytes(StandardCharsets.UTF_8));
        Files.createFile(vacia.resolve(".gitkeep"));
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(vacia, config(1))) {
            comprobar(a.estado().get("fase").getAsString().equals("VACIO"), "Configuracion y reserva no simulan una carga inicial");
            a.iniciarCarga(BASE, HASTA, false, false);
        }
        Path carpeta = base.resolve("bloqueo");
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
            falla(() -> { try (AlmacenEstadoLocal otro = AlmacenEstadoLocal.abrir(carpeta, config(1))) {} }, "Segundo escritor rechazado");
            a.iniciarCarga(BASE, HASTA, false, false); a.aplicar(evento(1, 1));
        }
        falla(() -> { try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(2))) {} }, "Tolerancia distinta no mezcla estado");
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) { comprobar(a.activas().size() == 1, "Rechazo no borra estado"); }
        Path diario = carpeta.resolve("transacciones.bin");
        Files.write(diario, new byte[]{1, 2, 3}, StandardOpenOption.APPEND);
        long confirmado = Files.size(diario) - 3;
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
            comprobar(Files.size(diario) == confirmado && a.activas().size() == 1, "Solo cola posterior al control se descarta");
        }
        byte[] original = Files.readAllBytes(diario); byte[] roto = original.clone(); roto[25] ^= 1; Files.write(diario, roto);
        falla(() -> { try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {} }, "Corrupcion de transaccion confirmada detiene arranque");
        comprobar(Arrays.equals(roto, Files.readAllBytes(diario)), "Corrupcion no provoca truncado ni borrado");
        Files.write(diario, original);
        byte[] control = Files.readAllBytes(carpeta.resolve("control.json")); Files.write(carpeta.resolve("control.json"), new byte[]{'{'});
        falla(() -> { try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {} }, "Control corrupto no se trata como vacio");
        Files.write(carpeta.resolve("control.json"), control); Files.delete(carpeta.resolve("control.json"));
        falla(() -> { try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {} }, "Control ausente con diario no inicializa otro estado");
        Files.write(carpeta.resolve("control.json"), control);
        try (FileChannel canal = FileChannel.open(diario, StandardOpenOption.WRITE)) { canal.truncate(original.length - 1); }
        falla(() -> { try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {} }, "Truncado de datos confirmados se rechaza");
    }
    static void ordenYLimites(Path carpeta) throws Exception {
        Configuracion c = config(1);
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, c)) {
            a.iniciarCarga(BASE, HASTA, false, false); a.aplicar(evento(10, 1));
            Event empate = evento(11, 1); empate.time = BASE.plusSeconds(10);
            comprobar(a.aplicar(empate).get("clasificacion").getAsString().equals("AMBIGUO"), "Empate no inventa orden funcional");
            comprobar(a.aplicar(evento(9, 1)).get("clasificacion").getAsString().equals("TARDIO"), "Tardio no incrementa");
            comprobar(numero(primera(a), "counter") == 1, "Ignorados conservan contador");
            Event ajeno = evento(12, 1); ajeno.client = 2; falla(() -> a.aplicar(ajeno), "Cliente no coincide con indice");
            ajeno.client = 1; ajeno.error = 0; falla(() -> a.aplicar(ajeno), "OK e idError incoherentes rechazados");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, c)) {
            comprobar(a.aplicar(evento(9, 1)).get("clasificacion").getAsString().equals("DUPLICADO"), "Recibos tardios sobreviven reinicio");
        }
        Path limitada = carpeta.resolveSibling("capacidad");
        Configuracion pequena = new Configuracion("prueba-estable", Collections.singletonMap("itnow-asm", 1), "MASM", true,
                new Policy(2, 1, false), "ISMSQLSRV1", "http://localhost:18888/", new Limites(1, 2, 1, 8192, 1024 * 1024, 1024 * 1024));
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(limitada, pequena)) {
            a.iniciarCarga(BASE, HASTA, true, true); a.aplicar(evento(1, 1));
            Event otro = evento(2, 1); otro.test = 999;
            falla(() -> a.aplicar(otro), "Limite de activas/cola rechaza antes de confirmar");
            comprobar(numero(a.estado(), "resultadosProcesados") == 1 && numero(primera(a), "counter") == 1, "Capacidad no deja cambios parciales");
        }
        Path memoria = carpeta.resolveSibling("memoria");
        Configuracion minimo = new Configuracion("prueba-estable", Collections.singletonMap("itnow-asm", 1), "MASM", true,
                new Policy(2, 1, false), "ISMSQLSRV1", "http://localhost:18888/", new Limites(10, 10, 10, 8192, 1024 * 1024, 1024));
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(memoria, minimo)) {
            a.iniciarCarga(BASE, HASTA, true, true);
            falla(() -> a.aplicar(evento(1, 1)), "Presupuesto operativo detiene antes de confirmar");
            comprobar(numero(a.estado(), "resultadosProcesados") == 0 && a.activas().size() == 0, "Presupuesto no deja un recibo sin alarma");
        }
    }
    static void recibosEnDisco(Path carpeta) throws Exception {
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
            a.iniciarCarga(BASE, HASTA, false, false); a.aplicar(evento(1, 0));
            long inicial = numero(a.estado(), "bytesOperativosEstimados");
            for (int i = 2; i <= 1200; i++) a.aplicar(evento(i, 0));
            comprobar(numero(a.estado(), "resultadosProcesados") == 1200, "Lectura de 1200 recibos");
            comprobar(numero(a.estado(), "bytesOperativosEstimados") == inicial, "Recibos no aumentan el estado operativo en memoria");
            String huella = net.nextret.alarmas.asm.dominio.Model.hex(net.nextret.alarmas.asm.dominio.Model.digest(
                    "prueba-estable", evento(1, 0).index, evento(1, 0).documentId));
            Path particion = carpeta.resolve("indice-recibos").resolve(huella.substring(0, 2) + ".idx"), copia = carpeta.resolve("particion-copia.idx");
            Files.move(particion, copia);
            falla(() -> a.aplicar(evento(1, 0)), "Particion desaparecida no convierte un recibo existente en nuevo");
            comprobar(numero(a.estado(), "resultadosProcesados") == 1200, "Fallo de indice no modifica el estado");
            Files.move(copia, particion);
            comprobar(a.aplicar(evento(1, 0)).get("clasificacion").getAsString().equals("DUPLICADO"), "Busca en disco un recibo expulsado de cache");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
            comprobar(numero(a.estado(), "resultadosProcesados") == 1200 && a.aplicar(evento(800, 0)).get("clasificacion").getAsString().equals("DUPLICADO"), "Indice reconstruido desde diario");
        }
    }
    static final class Paginas implements ElasticWindowReader.Transport {
        boolean fallar; int pagina;
        Paginas(boolean fallar) { this.fallar = fallar; }
        @Override public JsonObject request(java.net.URL nodo, String ruta, String metodo, JsonObject cuerpo) throws Exception {
            if (metodo.equals("DELETE")) return JsonParser.parseString("{\"succeeded\":true}").getAsJsonObject();
            JsonObject respuesta = JsonParser.parseString("{\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}}").getAsJsonObject();
            if (ruta.contains("/_pit?")) { respuesta.addProperty("id", "pit-prueba"); return respuesta; }
            if (fallar && pagina == 1) throw new IOException("Fallo de pagina simulado");
            respuesta.addProperty("timed_out", false); JsonObject hits = new JsonObject(); JsonArray lote = new JsonArray();
            if (pagina == 0) hits.add("total", JsonParser.parseString("{\"value\":3,\"relation\":\"eq\"}"));
            int primero = pagina++ * 2 + 1;
            for (int id = primero; id <= Math.min(3, primero + 1); id++) {
                JsonObject hit = new JsonObject(), source = new JsonObject(); hit.addProperty("_id", "doc-" + id);
                source.addProperty("@timestamp", BASE.plusSeconds(id).toString()); hit.add("_source", source);
                JsonArray orden = new JsonArray(); orden.add(BASE.plusSeconds(id).toString()); orden.add(id); hit.add("sort", orden); lote.add(hit);
            }
            hits.add("hits", lote); respuesta.add("hits", hits); return respuesta;
        }
    }
    static void paginaFallida(Path carpeta) throws Exception {
        Properties p = new Properties(); p.setProperty("elastic.nodes", "https://localhost:9200"); p.setProperty("report.pageSize", "2");
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
            a.iniciarCarga(BASE, HASTA, false, false);
            falla(() -> {
                new ElasticWindowReader(p, new Paginas(true)).read(BASE, HASTA, hit -> {
                    int id = Integer.parseInt(hit.get("_id").getAsString().substring(4)); a.aplicar(evento(id, id == 3 ? 0 : 1));
                });
                a.confirmarVentana(BASE, HASTA);
            }, "Lectura de pagina fallida no confirma ventana");
            comprobar(numero(a.estado(), "resultadosProcesados") == 2 && a.estado().get("limiteCompletadoUtc").isJsonNull(), "Prefijo durable sin adelantar progreso");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
            final int[] duplicados = {0};
            new ElasticWindowReader(p, new Paginas(false)).read(BASE, HASTA, hit -> {
                int id = Integer.parseInt(hit.get("_id").getAsString().substring(4));
                if (a.aplicar(evento(id, id == 3 ? 0 : 1)).get("clasificacion").getAsString().equals("DUPLICADO")) duplicados[0]++;
            });
            a.confirmarVentana(BASE, HASTA);
            comprobar(duplicados[0] == 2 && numero(a.estado(), "resultadosProcesados") == 3, "Reintento omite prefijo confirmado");
            comprobar(numero(a.estado(), "incidenciasCerradas") == 1 && a.activas().size() == 0, "Sufijo pendiente recupera sin duplicar contador");
        }
    }
    static void diarioLleno(Path carpeta) throws Exception {
        Configuracion pequena = new Configuracion("prueba-estable", Collections.singletonMap("itnow-asm", 1), "MASM", true,
                new Policy(2, 1, false), "ISMSQLSRV1", "http://localhost:18888/", new Limites(10, 10, 10, 4096, 4096, 1024 * 1024));
        int pendiente = 0;
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, pequena)) {
            a.iniciarCarga(BASE, HASTA, false, false);
            for (int i = 1; i <= 100; i++) {
                try { a.aplicar(evento(i, 0)); } catch (IOException e) { pendiente = i; break; }
            }
            comprobar(pendiente > 1, "Limite de disco detiene la lectura");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
            comprobar(numero(a.estado(), "resultadosProcesados") == pendiente - 1, "Limite no deja recibo sin confirmar");
            a.aplicar(evento(pendiente, 0)); comprobar(numero(a.estado(), "resultadosProcesados") == pendiente, "Permite aumentar limites sin cambiar identidad funcional");
        }
    }
    static void procesoHijo(String[] args) throws Exception {
        Path carpeta = Paths.get(args[1]); String punto = args[2];
        try (AlmacenEstadoLocal a = new AlmacenEstadoLocal(carpeta, config(1), nombre -> {
            if (nombre.equals(punto)) Runtime.getRuntime().halt(73);
        })) { a.aplicar(evento(1, 1)); if (punto.equals("TRAS_VISTA")) a.generarVistas(); }
        throw new AssertionError("El hijo debio interrumpirse");
    }
    static void cierreAbrupto(Path base) throws Exception {
        for (String punto : new String[]{"TRAS_DIARIO", "TRAS_CONTROL", "TRAS_VISTA"}) {
            Path carpeta = base.resolve(punto);
            try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
                a.iniciarCarga(BASE, HASTA, true, true); if (punto.equals("TRAS_VISTA")) a.generarVistas();
            }
            String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
            Process proceso = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                    AlmacenEstadoLocalTests.class.getName(), "hijo", carpeta.toString(), punto).redirectErrorStream(true).start();
            if (!proceso.waitFor(20, TimeUnit.SECONDS)) { proceso.destroyForcibly(); throw new AssertionError("Hijo no finalizo"); }
            byte[] salida = leer(proceso.getInputStream());
            comprobar(proceso.exitValue() == 73, "Cierre abrupto real en " + punto + " " + new String(salida, StandardCharsets.UTF_8));
            try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
                comprobar(numero(a.estado(), "resultadosProcesados") == (punto.equals("TRAS_DIARIO") ? 0 : 1), "Reapertura libera bloqueo de proceso muerto");
                a.aplicar(evento(1, 1)); comprobar(numero(primera(a), "counter") == 1 && numero(a.estado(), "avisosPendientes") == 1, "Reintento tras halt no duplica contador/aviso");
                if (punto.equals("TRAS_VISTA")) {
                    Path vistas = a.generarVistas();
                    comprobar(archivo(vistas, "AlarmasActivasASM.json").size() == 1, "Vistas incompletas se reconstruyen desde el diario");
                }
            }
        }
    }
    static byte[] leer(InputStream entrada) throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream(); byte[] bytes = new byte[4096]; int n;
        while ((n = entrada.read(bytes)) != -1) salida.write(bytes, 0, n); return salida.toByteArray();
    }
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("hijo")) { procesoHijo(args); return; }
        Path temporal = Files.createTempDirectory("asm-almacen-test-");
        try {
            flujo(temporal.resolve("flujo")); recuperacionParcial(temporal.resolve("recuperacion"));
            cargaInterrumpida(temporal.resolve("carga")); interrupciones(temporal.resolve("interrupciones"));
            progresoYSincronizacionInterrumpidos(temporal.resolve("progreso-sync"));
            errorFatal(temporal.resolve("fatal"));
            corrupcionYBloqueo(temporal.resolve("corrupcion")); ordenYLimites(temporal.resolve("orden"));
            recibosEnDisco(temporal.resolve("recibos")); cierreAbrupto(temporal.resolve("procesos"));
            paginaFallida(temporal.resolve("paginas")); diarioLleno(temporal.resolve("disco"));
            System.out.println("OK: " + comprobaciones + " comprobaciones de almacenamiento, reinicio e interrupciones. Sin servicios externos.");
        } finally {
            try (java.util.stream.Stream<Path> rutas = Files.walk(temporal)) {
                for (Path ruta : (Iterable<Path>) rutas.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(ruta);
            }
        }
    }
}
