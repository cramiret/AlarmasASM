package net.nextret.alarmas.asm.persistencia.archivos;

import com.google.gson.*;
import com.google.gson.stream.JsonWriter;
import java.io.*;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.*;
import net.nextret.alarmas.asm.dominio.ClaveSeguimiento;
import net.nextret.alarmas.asm.dominio.Model;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.notificaciones.webhook.*;
import net.nextret.alarmas.asm.procesamiento.EngineV1;

/**
 * Estado local confirmado antes de devolver exito. No consulta Elastic, no abre SQL
 * y no envia HTTP. El llamador solo entrega ventanas cuya lectura ha completado.
 * Un error durante la confirmacion obliga a cerrar y reabrir para resolver su resultado.
 */
public final class AlmacenEstadoLocal implements AutoCloseable {
    /** Identidad funcional sin credenciales. Los limites operativos pueden aumentarse al reabrir. */
    public static final class Configuracion {
        final String origen, tecnologia, nodo, destino;
        final boolean soloBeta;
        final Map<String, Integer> clientes;
        final Policy politica;
        final Limites limites;
        public Configuracion(String origen, Map<String, Integer> clientes, String tecnologia,
                boolean soloBeta, Policy politica, String nodo, String destino) {
            this(origen, clientes, tecnologia, soloBeta, politica, nodo, destino, new Limites());
        }
        public Configuracion(String origen, Map<String, Integer> clientes, String tecnologia,
                boolean soloBeta, Policy politica, String nodo, String destino, Limites limites) {
            this.origen = obligatorio(origen, "origen");
            if (origen.length() > 128) throw new IllegalArgumentException("Origen demasiado largo");
            this.tecnologia = new ClaveSeguimiento(1, tecnologia, 1, 1).getTecnologia();
            this.clientes = new TreeMap<String, Integer>();
            for (Map.Entry<String, Integer> par : clientes.entrySet()) {
                if (!par.getKey().matches("[a-z0-9][a-z0-9._-]{0,254}") || par.getValue() == null || par.getValue() < 1)
                    throw new IllegalArgumentException("Catalogo de clientes invalido");
                this.clientes.put(par.getKey(), par.getValue());
            }
            if (this.clientes.isEmpty()) throw new IllegalArgumentException("Catalogo vacio");
            this.soloBeta = soloBeta; this.politica = Objects.requireNonNull(politica, "politica");
            this.nodo = obligatorio(nodo, "nodo"); new MapeadorWebhookV1(nodo);
            URI uri = URI.create(destino);
            if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null)
                throw new IllegalArgumentException("Destino webhook invalido o con datos de autenticacion");
            this.destino = destino; this.limites = Objects.requireNonNull(limites, "limites");
        }
        JsonObject identidad() {
            JsonObject j = new JsonObject(), catalogo = new JsonObject();
            j.addProperty("origen", origen); j.addProperty("tecnologia", tecnologia); j.addProperty("soloBeta", soloBeta);
            for (Map.Entry<String, Integer> par : clientes.entrySet()) catalogo.addProperty(par.getKey(), par.getValue());
            j.add("clientes", catalogo); j.addProperty("toleranciaError", politica.down); j.addProperty("toleranciaUp", politica.up);
            j.addProperty("alwaysWarning", politica.alwaysWarning); j.addProperty("nodo", nodo); j.addProperty("destinoWebhook", destino);
            j.addProperty("contratoWebhook", 1); return j;
        }
    }
    public static final class Limites {
        final int activas, seguimientos, pendientes, bytesTransaccion;
        final long bytesDiario, bytesOperativos;
        public Limites() { this(10000, 100000, 10000, 8 * 1024 * 1024, 1024L * 1024 * 1024, 64L * 1024 * 1024); }
        public Limites(int activas, int seguimientos, int pendientes, int bytesTransaccion, long bytesDiario, long bytesOperativos) {
            if (activas < 1 || seguimientos < activas || pendientes < 1 || bytesTransaccion < 1024
                    || bytesTransaccion > 16 * 1024 * 1024 || bytesDiario < bytesTransaccion || bytesOperativos < 1024)
                throw new IllegalArgumentException("Limites de almacenamiento invalidos");
            this.activas = activas; this.seguimientos = seguimientos; this.pendientes = pendientes;
            this.bytesTransaccion = bytesTransaccion; this.bytesDiario = bytesDiario; this.bytesOperativos = bytesOperativos;
        }
    }
    @FunctionalInterface public interface Visitante { void visitar(JsonObject transaccion) throws Exception; }
    private static final Pattern INDICE_FISICO = Pattern.compile("^\\.ds-(.+)-\\d{4}\\.\\d{2}\\.\\d{2}-\\d{6,}$");
    private final Configuracion config;
    private final Path carpeta;
    private final DiarioEstadoLocal diario;
    private final DiarioEstadoLocal.Interrupcion interrupcion;
    private final IndiceRecibos recibos;
    private final EngineV1 motor = new EngineV1();
    private final MapeadorWebhookV1 mapeador;
    private final Map<String, JsonObject> activas = new TreeMap<String, JsonObject>();
    private final Map<String, Instant> ultimos = new TreeMap<String, Instant>();
    private final Map<String, JsonObject> pendientes = new LinkedHashMap<String, JsonObject>();
    private JsonObject carga;
    private String fase = "VACIO";
    private Instant progreso, maximoObservado;
    private long resultados, cerradas, siguienteEvento = 1, memoriaEstimada;
    private int siguienteIncidencia = 1;
    private boolean cerrado, averiado;

    public static AlmacenEstadoLocal abrir(Path carpeta, Configuracion config) throws Exception {
        return new AlmacenEstadoLocal(carpeta, config, DiarioEstadoLocal.SIN_INTERRUPCION);
    }
    // Punto de interrupcion solo visible para las pruebas del paquete.
    AlmacenEstadoLocal(Path carpeta, Configuracion config, DiarioEstadoLocal.Interrupcion interrupcion) throws Exception {
        this.carpeta = carpeta.toAbsolutePath(); this.config = Objects.requireNonNull(config, "configuracion");
        this.interrupcion = interrupcion;
        mapeador = new MapeadorWebhookV1(config.nodo);
        diario = new DiarioEstadoLocal(this.carpeta, config.identidad(), config.limites.bytesDiario,
                config.limites.bytesTransaccion, interrupcion);
        try {
            recibos = new IndiceRecibos(this.carpeta);
            diario.recorrer((posicion, tx) -> restaurar(posicion, tx));
        } catch (Exception | Error e) {
            try { diario.close(); } catch (IOException cierre) { e.addSuppressed(cierre); }
            throw e;
        }
    }

    /** Debe llamarse antes de descargar la primera pagina del modo 00. */
    public synchronized void iniciarCarga(Instant desde, Instant hasta, boolean notificar, boolean generarSql) throws Exception {
        abierto();
        if (!fase.equals("VACIO")) throw new IllegalStateException("00 solo se permite con estado vacio; continuar con 01");
        if (desde == null || hasta == null || !desde.isBefore(hasta) || hasta.isAfter(desde.plusSeconds(240L * 3600)))
            throw new IllegalArgumentException("Rango inicial invalido; maximo 240 horas");
        JsonObject tx = transaccion("INICIO");
        CodecEstadoLocal.fecha(tx, "desdeUtc", desde); CodecEstadoLocal.fecha(tx, "hastaUtc", hasta);
        tx.addProperty("notificar", notificar); tx.addProperty("generarSql", generarSql); confirmar(tx);
    }

    /** Identifica documentos por origen/indice fisico/_id; e.key nunca es la autoridad. */
    public synchronized JsonObject aplicar(Event entrada) throws Exception {
        abierto();
        if (!fase.equals("CARGA_INICIAL") && !fase.equals("CONTINUO"))
            throw new IllegalStateException("Inicializar o completar la sincronizacion antes de procesar");
        Event e = CodecEstadoLocal.evento(CodecEstadoLocal.evento(entrada));
        validar(e);
        e.key = Model.hex(Model.digest(config.origen, e.index, e.documentId));
        long existente = recibos.buscar(e.key);
        if (existente >= 0) {
            JsonObject anterior = diario.leer(existente);
            if (!e.index.equals(anterior.get("indice").getAsString()) || !e.documentId.equals(anterior.get("documentoId").getAsString()))
                throw new IOException("Colision de huellas; no se modificara el estado");
            JsonObject duplicado = new JsonObject(); duplicado.addProperty("clasificacion", "DUPLICADO");
            duplicado.addProperty("huella", e.key); return duplicado;
        }
        String clave = e.alarmKey(); Instant ultima = ultimos.get(clave);
        JsonObject tx = transaccion("RESULTADO");
        tx.addProperty("huella", e.key); tx.addProperty("indice", e.index); tx.addProperty("documentoId", e.documentId);
        tx.addProperty("clave", clave); CodecEstadoLocal.fecha(tx, "fechaUtc", e.time);
        if (ultima != null && !e.time.isAfter(ultima)) {
            tx.addProperty("clasificacion", e.time.equals(ultima) ? "AMBIGUO" : "TARDIO");
            confirmar(tx); return tx.deepCopy();
        }
        JsonObject previa = activas.get(clave);
        Alarm antes = previa == null ? null : CodecEstadoLocal.alarma(previa.getAsJsonObject("alarma"));
        Decision decision = motor.evaluate(e, antes, config.politica);
        tx.addProperty("clasificacion", decision.alarm == null ? "SIN_INCIDENCIA" : "APLICADO");
        tx.addProperty("accion", decision.event);
        if (decision.alarm != null) {
            if (antes == null) { Math.addExact(siguienteIncidencia, 1); decision.alarm.id = siguienteIncidencia; }
            Math.addExact(siguienteEvento, 1);
            JsonObject registro = new JsonObject(); registro.add("alarma", CodecEstadoLocal.alarma(decision.alarm));
            registro.addProperty("avisoProgramadoPRE", previa != null && previa.get("avisoProgramadoPRE").getAsBoolean());
            int fallos = e.ok ? previa.get("ultimoContadorFallos").getAsInt() : decision.alarm.counter;
            registro.addProperty("ultimoContadorFallos", fallos);
            JsonObject evento = new JsonObject(); evento.addProperty("eventoId", siguienteEvento);
            evento.addProperty("incidenciaId", decision.alarm.id); evento.addProperty("accion", decision.event);
            evento.addProperty("contadorAntes", antes == null ? 0 : antes.counter);
            evento.addProperty("contadorDespues", decision.alarm.counter); CodecEstadoLocal.fecha(evento, "fechaUtc", e.time);
            evento.add("resultado", CodecEstadoLocal.evento(e)); tx.add("evento", evento);
            tx.addProperty("cerrar", decision.close); tx.add("registro", registro);
            if (decision.close) {
                tx.addProperty("TipoCierre", "RECUPERACION"); tx.addProperty("MotivoCierre", "Recuperacion confirmada por toleranciaUp");
                CodecEstadoLocal.fecha(tx, "FechaCierraIncidenciaUtc", e.time);
            }
            boolean notificar = fase.equals("CONTINUO") || carga.get("notificar").getAsBoolean();
            TipoEventoWebhook tipo = tipo(decision.event);
            if (notificar && tipo != null && (!decision.close || registro.get("avisoProgramadoPRE").getAsBoolean())) {
                tx.add("aviso", aviso(e, decision.alarm, tipo, siguienteEvento, false));
                registro.addProperty("avisoProgramadoPRE", true);
            }
        }
        capacidad(tx); confirmar(tx); return tx.deepCopy();
    }

    /** El llamador acredita lectura completa, nunca solo la fecha maxima recibida. */
    public synchronized void confirmarVentana(Instant desde, Instant hasta) throws Exception {
        abierto();
        if (!fase.equals("CARGA_INICIAL") && !fase.equals("CONTINUO")) throw new IllegalStateException("Fase no admite progreso");
        Instant esperado = progreso == null ? CodecEstadoLocal.fecha(carga, "desdeUtc") : progreso;
        if (desde == null || hasta == null || !desde.isBefore(hasta) || desde.isAfter(esperado)
                || hasta.isBefore(esperado) || (fase.equals("CARGA_INICIAL") && hasta.isAfter(CodecEstadoLocal.fecha(carga, "hastaUtc"))))
            throw new IllegalArgumentException("La ventana deja un hueco o retrocede el progreso");
        JsonObject tx = transaccion("PROGRESO"); CodecEstadoLocal.fecha(tx, "hastaUtc", hasta); confirmar(tx);
    }

    /** Retorna el tramo que 01 debe terminar antes de entrar en el bucle continuo. */
    public synchronized JsonObject cargaPendiente() {
        abierto(); if (!fase.equals("CARGA_INICIAL")) return null;
        JsonObject copia = carga.deepCopy(); CodecEstadoLocal.fecha(copia, "desdePendienteUtc",
                progreso == null ? CodecEstadoLocal.fecha(carga, "desdeUtc") : progreso); return copia;
    }

    /** Sincroniza solo las activas desconocidas. Cada aviso y su marca se confirman juntos. */
    public synchronized void sincronizarActivas() throws Exception {
        abierto();
        if (fase.equals("CONTINUO")) return;
        if (!fase.equals("SINCRONIZANDO")) throw new IllegalStateException("La carga inicial aun no ha terminado");
        for (String clave : new ArrayList<String>(activas.keySet())) {
            JsonObject registro = activas.get(clave);
            if (registro.get("avisoProgramadoPRE").getAsBoolean()) continue;
            Alarm alarma = CodecEstadoLocal.alarma(registro.getAsJsonObject("alarma"));
            Event fallo = alarma.failure;
            Alarm evidencia = alarma.copy(); evidencia.counter = registro.get("ultimoContadorFallos").getAsInt();
            JsonObject tx = transaccion("SINCRONIZACION"); tx.addProperty("clave", clave);
            Math.addExact(siguienteEvento, 1); tx.addProperty("eventoId", siguienteEvento);
            tx.add("aviso", aviso(fallo, evidencia, TipoEventoWebhook.valueOf(alarma.state), siguienteEvento, true));
            capacidad(tx); confirmar(tx);
        }
        confirmar(transaccion("CONTINUO"));
    }

    /** Solo el primer aviso pendiente de cada seguimiento puede salir, preservando su orden. */
    public synchronized JsonArray pendientes(int limite) {
        abierto(); if (limite < 1 || limite > 100) throw new IllegalArgumentException("Limite de consulta 1..100");
        JsonArray salida = new JsonArray(); Set<String> claves = new HashSet<String>();
        for (JsonObject aviso : pendientes.values()) {
            if (claves.add(aviso.get("clave").getAsString())) salida.add(aviso.deepCopy());
            if (salida.size() == limite) break;
        }
        return salida;
    }

    /** Registra el resultado del transporte; esta clase no realiza el envio. */
    public synchronized void registrarIntento(String avisoId, Instant inicioUtc, int http, long duracionMs,
            boolean aceptado, String resultado) throws Exception {
        abierto(); JsonObject aviso = pendientes.get(avisoId);
        if (aviso == null) throw new IllegalArgumentException("Aviso inexistente o ya confirmado");
        if (inicioUtc == null || http < 0 || http > 599 || duracionMs < 0
                || (aceptado && (http < 200 || http >= 300)) || resultado == null || !resultado.matches("[A-Z0-9_]{1,64}"))
            throw new IllegalArgumentException("Datos de intento invalidos; usar codigos sin texto remoto ni credenciales");
        for (JsonObject previo : pendientes.values()) {
            if (previo.get("id").getAsString().equals(avisoId)) break;
            if (previo.get("clave").equals(aviso.get("clave"))) throw new IllegalStateException("Hay un aviso anterior del mismo seguimiento");
        }
        Math.addExact(aviso.get("intentos").getAsInt(), 1);
        JsonObject tx = transaccion("INTENTO"); tx.addProperty("avisoId", avisoId);
        tx.add("aviso", aviso.deepCopy()); tx.addProperty("http", http); tx.addProperty("duracionMs", duracionMs);
        tx.addProperty("aceptado", aceptado); tx.addProperty("resultado", resultado);
        CodecEstadoLocal.fecha(tx, "inicioUtc", inicioUtc); confirmar(tx);
    }

    /** Identidad funcional sin credenciales, para validar una exportacion del mismo origen. */
    public synchronized JsonObject identidad() {
        abierto(); return config.identidad();
    }
    public synchronized JsonObject estado() {
        abierto(); JsonObject j = new JsonObject(); j.addProperty("estadoId", diario.estadoId());
        j.addProperty("fase", fase); j.addProperty("secuencia", diario.secuencia());
        j.add("cargaInicial", carga == null ? JsonNull.INSTANCE : carga.deepCopy());
        CodecEstadoLocal.fecha(j, "limiteCompletadoUtc", progreso); CodecEstadoLocal.fecha(j, "maximoObservadoUtc", maximoObservado);
        j.addProperty("resultadosProcesados", resultados); j.addProperty("incidenciasActivas", activas.size());
        j.addProperty("incidenciasCerradas", cerradas); j.addProperty("avisosPendientes", pendientes.size());
        j.addProperty("bytesOperativosEstimados", memoriaEstimada); j.addProperty("bytesDiario", diario.longitud()); return j;
    }
    public synchronized JsonArray activas() {
        abierto(); JsonArray salida = new JsonArray();
        for (Map.Entry<String, JsonObject> par : activas.entrySet()) {
            JsonObject registro = par.getValue().deepCopy(); registro.addProperty("clave", par.getKey()); salida.add(registro);
        }
        return salida;
    }
    public synchronized Instant desdeSiguienteVentana() {
        abierto(); if (fase.equals("VACIO")) throw new IllegalStateException("No hay carga inicial");
        Instant base = progreso == null ? CodecEstadoLocal.fecha(carga, "desdeUtc") : progreso;
        Instant desde = base.minusSeconds(300);
        if (fase.equals("CARGA_INICIAL") && desde.isBefore(CodecEstadoLocal.fecha(carga, "desdeUtc")))
            return CodecEstadoLocal.fecha(carga, "desdeUtc");
        return desde;
    }
    public synchronized boolean generarSql() {
        abierto(); if (carga == null) throw new IllegalStateException("No hay carga inicial");
        return fase.equals("CONTINUO") || carga.get("generarSql").getAsBoolean();
    }
    /** Recorrido acotado en memoria, util para reportes y el futuro exportador SQL. */
    public synchronized void recorrerTransacciones(Visitante visitante) throws Exception {
        abierto(); diario.recorrer((posicion, tx) -> visitante.visitar(tx.deepCopy()));
    }

    /** Manifiesto de generacion, no confirmacion de carga en SQL Server. */
    public synchronized void registrarExportacion(String id, String sha256, String nombreArchivo) throws Exception {
        abierto();
        if (id == null || !id.matches("[A-Za-z0-9_.-]{1,128}") || sha256 == null || !sha256.matches("[0-9a-f]{64}")
                || nombreArchivo == null || !nombreArchivo.matches("[A-Za-z0-9_.-]{1,128}"))
            throw new IllegalArgumentException("Manifiesto de exportacion invalido");
        final boolean[] existe = {false};
        diario.recorrer((posicion, tx) -> {
            if (tx.get("tipo").getAsString().equals("EXPORTACION") && tx.get("id").getAsString().equals(id)) {
                if (!tx.get("sha256").getAsString().equals(sha256) || !tx.get("archivo").getAsString().equals(nombreArchivo))
                    throw new IOException("La identidad de exportacion ya existe con otro contenido");
                existe[0] = true;
            }
        });
        if (!existe[0]) {
            JsonObject tx = transaccion("EXPORTACION"); tx.addProperty("id", id);
            tx.addProperty("sha256", sha256); tx.addProperty("archivo", nombreArchivo); confirmar(tx);
        }
    }

    private JsonObject aviso(Event e, Alarm alarma, TipoEventoWebhook tipo, long eventoId, boolean sincronizacion) {
        DatosEventoWebhook datos = new DatosEventoWebhook(tipo,
                new ClaveSeguimiento(e.client, e.technology, e.test, e.step), e.testName, e.robotName,
                e.stepName, e.errorText, tipo == TipoEventoWebhook.RECUPERACION ? 0 : e.error, alarma.counter, e.time);
        JsonObject j = new JsonObject(); j.addProperty("id", diario.estadoId() + "-" + eventoId);
        j.addProperty("eventoId", eventoId); j.addProperty("incidenciaId", alarma.id); j.addProperty("clave", e.alarmKey());
        j.addProperty("tipo", tipo.name()); j.addProperty("sincronizacion", sincronizacion);
        j.addProperty("destino", config.destino); j.add("cuerpo", mapeador.mapear(datos)); j.addProperty("intentos", 0); return j;
    }
    private static TipoEventoWebhook tipo(String accion) {
        if (accion.equals("WARNING")) return TipoEventoWebhook.WARNING;
        if (accion.equals("DOWN")) return TipoEventoWebhook.DOWN;
        if (accion.equals("RECUPERACION")) return TipoEventoWebhook.RECUPERACION;
        return null;
    }
    private void validar(Event e) {
        obligatorio(e.index, "indice"); obligatorio(e.documentId, "documentoId"); obligatorio(e.resultId, "resultadoId");
        obligatorio(e.testName, "nombreTour"); obligatorio(e.robotName, "nombreRobot");
        new ClaveSeguimiento(e.client, e.technology, e.test, e.step);
        String indice = e.index; Matcher fisico = INDICE_FISICO.matcher(indice); if (fisico.matches()) indice = fisico.group(1);
        Integer cliente = config.clientes.get(indice);
        if (cliente == null || cliente != e.client || !config.tecnologia.equals(e.technology) || e.robot < 1)
            throw new IllegalArgumentException("Resultado fuera del catalogo/tecnologia configurados");
        if (config.soloBeta && !e.testName.contains("BETA_") && !e.robotName.toLowerCase(Locale.ROOT).contains("beta"))
            throw new IllegalArgumentException("Resultado fuera del filtro BETA");
        if (e.time == null || e.time.getNano() % 1000000 != 0 || e.ok != (e.error == 0))
            throw new IllegalArgumentException("Fecha o resultado normalizado invalido");
        if (fase.equals("CARGA_INICIAL") && (e.time.isBefore(CodecEstadoLocal.fecha(carga, "desdeUtc"))
                || !e.time.isBefore(CodecEstadoLocal.fecha(carga, "hastaUtc"))))
            throw new IllegalArgumentException("Resultado fuera de la carga inicial");
    }
    private static String obligatorio(String valor, String campo) {
        if (valor == null || valor.replaceAll("[\\s\\p{Z}]", "").isEmpty()) throw new IllegalArgumentException("Falta " + campo);
        return valor;
    }
    private JsonObject transaccion(String tipo) {
        JsonObject tx = new JsonObject(); tx.addProperty("tipo", tipo); return tx;
    }
    private void confirmar(JsonObject tx) throws Exception {
        tx.addProperty("secuencia", Math.addExact(diario.secuencia(), 1));
        capacidad(tx);
        try {
            long posicion = diario.confirmar(tx);
            restaurar(posicion, tx);
        } catch (Exception e) { averiado = true; throw e; }
        catch (Error e) { averiado = true; throw e; }
    }
    private static long coste(JsonObject j) { return j == null ? 0 : 512L + 4L * j.toString().getBytes(StandardCharsets.UTF_8).length; }
    private long deltaMemoria(JsonObject tx) {
        long delta = 0; String tipo = tx.get("tipo").getAsString();
        if (tipo.equals("RESULTADO") && tx.has("accion")) {
            String clave = tx.get("clave").getAsString();
            if (!ultimos.containsKey(clave)) delta += 512L + clave.length() * 4L;
            if (tx.has("registro")) {
                delta -= coste(activas.get(clave));
                if (!tx.get("cerrar").getAsBoolean()) delta += coste(tx.getAsJsonObject("registro"));
            }
        }
        if ((tipo.equals("RESULTADO") || tipo.equals("SINCRONIZACION")) && tx.has("aviso")) delta += coste(tx.getAsJsonObject("aviso"));
        if (tipo.equals("SINCRONIZACION")) {
            JsonObject previo = activas.get(tx.get("clave").getAsString()), copia = previo.deepCopy();
            copia.addProperty("avisoProgramadoPRE", true); delta += coste(copia) - coste(previo);
        }
        if (tipo.equals("INTENTO")) {
            JsonObject previo = pendientes.get(tx.get("avisoId").getAsString());
            delta -= coste(previo);
            if (!tx.get("aceptado").getAsBoolean()) {
                JsonObject copia = previo.deepCopy(); copia.addProperty("intentos", Math.addExact(previo.get("intentos").getAsInt(), 1));
                delta += coste(copia);
            }
        }
        return delta;
    }
    private void capacidad(JsonObject tx) throws IOException {
        int numeroActivas = activas.size(), numeroSeguimientos = ultimos.size(), numeroPendientes = pendientes.size();
        if (tx.get("tipo").getAsString().equals("RESULTADO") && tx.has("accion")) {
            String clave = tx.get("clave").getAsString();
            if (!ultimos.containsKey(clave)) numeroSeguimientos++;
            if (tx.has("registro")) numeroActivas += tx.get("cerrar").getAsBoolean() ? -1 : activas.containsKey(clave) ? 0 : 1;
        }
        if (tx.has("aviso") && !tx.get("tipo").getAsString().equals("INTENTO")) numeroPendientes++;
        if (numeroActivas > config.limites.activas || numeroSeguimientos > config.limites.seguimientos
                || numeroPendientes > config.limites.pendientes || memoriaEstimada + deltaMemoria(tx) > config.limites.bytesOperativos)
            throw new IOException("Limite operativo alcanzado; no se confirmo el resultado");
    }
    private void restaurar(long posicion, JsonObject tx) throws Exception {
        String tipo = tx.get("tipo").getAsString();
        capacidad(tx); memoriaEstimada += deltaMemoria(tx);
        if (tipo.equals("INICIO")) { carga = tx.deepCopy(); fase = "CARGA_INICIAL"; }
        else if (tipo.equals("RESULTADO")) {
            resultados = Math.addExact(resultados, 1);
            Instant fecha = CodecEstadoLocal.fecha(tx, "fechaUtc");
            if (maximoObservado == null || fecha.isAfter(maximoObservado)) maximoObservado = fecha;
            if (tx.has("accion")) {
                String clave = tx.get("clave").getAsString(); ultimos.put(clave, fecha);
                if (tx.has("registro")) {
                    JsonObject registro = tx.getAsJsonObject("registro");
                    int id = registro.getAsJsonObject("alarma").get("id").getAsInt();
                    siguienteIncidencia = Math.max(siguienteIncidencia, Math.addExact(id, 1));
                    siguienteEvento = Math.max(siguienteEvento, Math.addExact(tx.getAsJsonObject("evento").get("eventoId").getAsLong(), 1));
                    if (tx.get("cerrar").getAsBoolean()) { activas.remove(clave); cerradas = Math.addExact(cerradas, 1); }
                    else activas.put(clave, registro.deepCopy());
                }
            }
            if (tx.has("aviso")) agregarAviso(tx.getAsJsonObject("aviso"));
            recibos.agregar(tx.get("huella").getAsString(), posicion);
        } else if (tipo.equals("PROGRESO")) {
            progreso = CodecEstadoLocal.fecha(tx, "hastaUtc");
            if (fase.equals("CARGA_INICIAL") && progreso.equals(CodecEstadoLocal.fecha(carga, "hastaUtc"))) fase = "SINCRONIZANDO";
        } else if (tipo.equals("SINCRONIZACION")) {
            activas.get(tx.get("clave").getAsString()).addProperty("avisoProgramadoPRE", true);
            siguienteEvento = Math.max(siguienteEvento, Math.addExact(tx.get("eventoId").getAsLong(), 1));
            agregarAviso(tx.getAsJsonObject("aviso"));
        } else if (tipo.equals("CONTINUO")) fase = "CONTINUO";
        else if (tipo.equals("INTENTO")) {
            String id = tx.get("avisoId").getAsString();
            if (tx.get("aceptado").getAsBoolean()) pendientes.remove(id);
            else {
                JsonObject pendiente = pendientes.get(id);
                pendiente.addProperty("intentos", Math.addExact(pendiente.get("intentos").getAsInt(), 1));
            }
        } else if (!tipo.equals("EXPORTACION")) throw new IOException("Tipo de transaccion desconocido");
    }
    private void agregarAviso(JsonObject aviso) throws IOException {
        String id = aviso.get("id").getAsString();
        if (pendientes.containsKey(id)) throw new IOException("ID de aviso duplicado en el diario");
        pendientes.put(id, aviso.deepCopy());
    }
    private void abierto() {
        if (cerrado || averiado) throw new IllegalStateException("Almacen cerrado o averiado; reabrir para recuperar");
    }
    @Override public synchronized void close() throws IOException {
        if (!cerrado) { cerrado = true; diario.close(); }
    }

    /**
     * Publica una generacion coherente de vistas JSON, con manifest de hashes.
     * Son reconstruibles; el arranque siempre verifica y reproduce el diario.
     */
    public synchronized Path generarVistas() throws Exception {
        abierto(); Path raiz = carpeta.resolve("vistas"); Files.createDirectories(raiz);
        String nombre = "generacion-" + UUID.randomUUID(); Path generacion = raiz.resolve(nombre); Files.createDirectory(generacion);
        JsonObject manifiesto = new JsonObject(); manifiesto.addProperty("secuencia", diario.secuencia());
        JsonObject archivos = new JsonObject(); manifiesto.add("archivos", archivos);
        vista(generacion, "AlarmasLecturaProgreso.json", archivos, writer -> new Gson().toJson(estado(), writer));
        vista(generacion, "AlarmasActivasASM.json", archivos, writer -> {
            writer.beginArray();
            for (Map.Entry<String, JsonObject> par : activas.entrySet()) {
                JsonObject copia = par.getValue().deepCopy(); copia.addProperty("clave", par.getKey()); new Gson().toJson(copia, writer);
            }
            writer.endArray();
        });
        vista(generacion, "AlarmasActivasDetalle.json", archivos, writer -> {
            writer.beginArray();
            for (JsonObject registro : activas.values()) {
                JsonObject alarma = registro.getAsJsonObject("alarma"), detalle = new JsonObject();
                detalle.add("incidenciaId", alarma.get("id")); detalle.add("ultimoFallo", alarma.get("failure")); new Gson().toJson(detalle, writer);
            }
            writer.endArray();
        });
        vista(generacion, "AlarmasActivasEventos.json", archivos, writer -> {
            writer.beginArray(); diario.recorrer((posicion, tx) -> {
                if (!tx.has("evento") || !Arrays.asList("WARNING", "DOWN", "RECUPERACION").contains(tx.getAsJsonObject("evento").get("accion").getAsString())) return;
                JsonObject activo = activas.get(tx.get("clave").getAsString());
                if (activo != null && activo.getAsJsonObject("alarma").get("id").equals(tx.getAsJsonObject("evento").get("incidenciaId")))
                    new Gson().toJson(tx.get("evento"), writer);
            }); writer.endArray();
        });
        vista(generacion, "AlarmasCerradasASM.json", archivos, writer -> {
            writer.beginArray(); diario.recorrer((posicion, tx) -> {
                if (tx.has("cerrar") && tx.get("cerrar").getAsBoolean()) {
                    JsonObject cierre = tx.getAsJsonObject("registro").getAsJsonObject("alarma").deepCopy();
                    cierre.add("TipoCierre", tx.get("TipoCierre")); cierre.add("MotivoCierre", tx.get("MotivoCierre"));
                    cierre.add("FechaCierraIncidenciaUtc", tx.get("FechaCierraIncidenciaUtc")); new Gson().toJson(cierre, writer);
                }
            }); writer.endArray();
        });
        vista(generacion, "AlarmasResultadosProcesados.json", archivos, writer -> {
            writer.beginArray(); diario.recorrer((posicion, tx) -> {
                if (!tx.get("tipo").getAsString().equals("RESULTADO")) return;
                JsonObject recibo = new JsonObject();
                for (String campo : new String[]{"secuencia", "huella", "indice", "documentoId", "clave", "fechaUtc", "clasificacion"}) recibo.add(campo, tx.get(campo));
                new Gson().toJson(recibo, writer);
            }); writer.endArray();
        });
        vista(generacion, "WebhooksPendientes.json", archivos, writer -> {
            writer.beginArray(); for (JsonObject aviso : pendientes.values()) new Gson().toJson(aviso, writer); writer.endArray();
        });
        vista(generacion, "IntentosWebhook.json", archivos, writer -> {
            writer.beginArray(); diario.recorrer((posicion, tx) -> {
                if (tx.get("tipo").getAsString().equals("INTENTO")) new Gson().toJson(tx, writer);
            }); writer.endArray();
        });
        vista(generacion, "Exportaciones.json", archivos, writer -> {
            writer.beginArray(); diario.recorrer((posicion, tx) -> {
                if (tx.get("tipo").getAsString().equals("EXPORTACION")) new Gson().toJson(tx, writer);
            }); writer.endArray();
        });
        Path manifest = generacion.resolve("manifest.json"); escribirVista(manifest, manifiesto.toString());
        JsonObject actual = new JsonObject(); actual.addProperty("generacion", nombre);
        actual.addProperty("manifestSha256", hashArchivo(manifest)); actual.addProperty("secuencia", diario.secuencia());
        Path temporal = Files.createTempFile(raiz, "actual-temporal-", ".tmp");
        try {
            escribirVista(temporal, actual.toString());
            Files.move(temporal, raiz.resolve("actual.json"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temporal); }
        // Las generaciones anteriores son vistas derivadas, no el diario ni los recibos.
        try (DirectoryStream<Path> anteriores = Files.newDirectoryStream(raiz, "generacion-*")) {
            for (Path anterior : anteriores) if (!anterior.equals(generacion) && Files.isDirectory(anterior)) {
                try (DirectoryStream<Path> ficheros = Files.newDirectoryStream(anterior)) {
                    for (Path fichero : ficheros) if (Files.isRegularFile(fichero)) Files.delete(fichero);
                }
                Files.delete(anterior);
            }
        }
        return generacion;
    }
    private interface EscrituraVista { void escribir(JsonWriter writer) throws Exception; }
    private void vista(Path carpeta, String nombre, JsonObject archivos, EscrituraVista escritura) throws Exception {
        Path destino = carpeta.resolve(nombre);
        try (JsonWriter writer = new JsonWriter(Files.newBufferedWriter(destino, StandardCharsets.UTF_8))) { escritura.escribir(writer); }
        try (FileChannel canal = FileChannel.open(destino, StandardOpenOption.WRITE)) { canal.force(true); }
        archivos.addProperty(nombre, hashArchivo(destino));
        interrupcion.punto("TRAS_VISTA");
    }
    private static void escribirVista(Path ruta, String contenido) throws IOException {
        try (FileChannel canal = FileChannel.open(ruta, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            DiarioEstadoLocal.escribir(canal, java.nio.ByteBuffer.wrap(contenido.getBytes(StandardCharsets.UTF_8)), 0); canal.force(true);
        }
    }
    private static String hashArchivo(Path ruta) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        try (InputStream entrada = Files.newInputStream(ruta)) {
            byte[] bytes = new byte[8192]; int cantidad;
            while ((cantidad = entrada.read(bytes)) != -1) digest.update(bytes, 0, cantidad);
        }
        return Model.hex(digest.digest());
    }
}
