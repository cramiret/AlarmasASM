package net.nextret.alarmas.asm.exportacion.sql;

import com.google.gson.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.*;

/** Campos de una transaccion APLICADO; no abre BDD ni escribe ficheros o identidades SQL. */
public final class MapeadorIncidenciaSql {
    private final boolean fechaResultado;
    public MapeadorIncidenciaSql(){this(false);}
    public MapeadorIncidenciaSql(boolean fechaResultado){this.fechaResultado=fechaResultado;}
    public static final class Filas {
        private final int incidenciaIdLocal;
        private final long eventoIdLocal;
        private final boolean cierre;
        private final Map<String, Object> resumen, detalle, evento;
        private final List<String> observaciones;
        private Filas(int id, long eventoId, boolean cierre, Map<String, Object> resumen,
                Map<String, Object> detalle, Map<String, Object> evento, List<String> observaciones) {
            this.incidenciaIdLocal = id; this.eventoIdLocal = eventoId; this.cierre = cierre;
            this.resumen = Collections.unmodifiableMap(new LinkedHashMap<String, Object>(resumen));
            this.detalle = Collections.unmodifiableMap(new LinkedHashMap<String, Object>(detalle));
            this.evento = Collections.unmodifiableMap(new LinkedHashMap<String, Object>(evento));
            this.observaciones = Collections.unmodifiableList(new ArrayList<String>(observaciones));
        }
        public int getIncidenciaIdLocal() { return incidenciaIdLocal; }
        public long getEventoIdLocal() { return eventoIdLocal; }
        public boolean esCierre() { return cierre; }
        public Map<String, Object> getResumen() { return resumen; }
        public Map<String, Object> getDetalle() { return detalle; }
        public Map<String, Object> getEvento() { return evento; }
        public List<String> getObservaciones() { return observaciones; }
    }
    private static final Pattern IPHONE = Pattern.compile("(?i)(?<![a-z0-9])iphone[_ -]*(\\d{1,2})(?!\\d)(?:[_ -]*(pro[_ -]*max|pro|plus|mini|max))?(?![a-z0-9])");
    private static final Pattern PIXEL = Pattern.compile("(?i)(?<![a-z0-9])pixel[_ -]*(\\d{1,2})(?!\\d)(a)?(?:[_ -]*(pro(?:[_ -]*xl)?|xl))?(?![a-z0-9])");

    public Filas mapear(JsonObject transaccion) {
        if (!"RESULTADO".equals(texto(transaccion, "tipo", true, 50))
                || !"APLICADO".equals(texto(transaccion, "clasificacion", true, 20)))
            throw new IllegalArgumentException("Se requiere una transaccion RESULTADO/APLICADO");
        JsonObject alarma = objeto(objeto(transaccion, "registro"), "alarma");
        JsonObject fallo = objeto(alarma, "failure"), evento = objeto(transaccion, "evento"), actual = objeto(evento, "resultado");
        List<String> observaciones = new ArrayList<String>();
        Map<String, Object> resumen = comunes(fallo, observaciones);
        int idLocal = positivo(alarma, "id"), idPaso = (Integer) resumen.get("idPaso");
        long eventoLocal = enteroLargo(evento, "eventoId");
        if (eventoLocal < 1 || positivo(evento, "incidenciaId") != idLocal) throw new IllegalArgumentException("Identidad local de evento incompatible");
        for (String campo : new String[]{"client", "test", "step"})
            if (entero(fallo, campo) != entero(actual, campo)) throw new IllegalArgumentException("La evidencia no es del mismo seguimiento");
        if (!Objects.equals(texto(fallo, "technology", true, 50), texto(actual, "technology", true, 50)))
            throw new IllegalArgumentException("Tecnologia de evidencia incompatible");
        String clave = resumen.get("idCliente") + ":" + resumen.get("Entorno") + ":" + resumen.get("idTest") + ":" + idPaso;
        if (!clave.equals(texto(transaccion, "clave", true, 512))) throw new IllegalArgumentException("Clave local incompatible");
        boolean cierre = booleano(transaccion, "cerrar"), ok = booleano(actual, "ok");
        if (ok != (entero(actual, "error") == 0) || (cierre && !ok)) throw new IllegalArgumentException("Resultado o cierre incoherentes");
        String accion = texto(evento, "accion", true, 50);
        if (!Arrays.asList("WARNING", "DOWN", "FALLO_REPETIDO", "RECUPERACION", "RECUPERACION_PARCIAL").contains(accion)
                || cierre != accion.equals("RECUPERACION")) throw new IllegalArgumentException("Accion de evento incompatible");
        String estado = texto(alarma, "state", true, 50);
        if (!estado.equals("WARNING") && !estado.equals("DOWN")) throw new IllegalArgumentException("Estado de alarma no admitido");
        Instant inicio = fecha(alarma, "start", true), ultima = fecha(alarma, "last", true), down = fecha(alarma, "down", false), up = fecha(alarma, "up", false);
        Instant momento = fecha(actual, "time", true);
        if (!ultima.equals(momento) || ultima.isBefore(inicio) || (down != null && (down.isBefore(inicio) || down.isAfter(ultima))))
            throw new IllegalArgumentException("Fechas de la alarma incompatibles");
        Instant fin = cierre ? fecha(transaccion, "FechaCierraIncidenciaUtc", true) : null;
        if ((cierre && (up == null || !fin.equals(up) || !fin.equals(ultima))) || (!cierre && up != null))
            throw new IllegalArgumentException("Fecha de recuperacion/cierre incompatible");
        resumen.put("NameIdentificador", texto(actual, "resultId", true, 256));
        resumen.put("FechaInicioIncidenciaUtc", inicio);
        resumen.put("FechaLastUpdateUtc", fechaResultado ? ultima : LiteralesSql.Expresion.AHORA_UTC);
        resumen.put("FechaFinIncidenciaUtc", fin); resumen.put("FechaDownUtc", down); resumen.put("FechaUpUtc", up);
        resumen.put("Estado", estado); resumen.put("EjecucionesConsecutivas", positivo(alarma, "counter"));
        resumen.put("EnRecuperacion", booleano(alarma, "recovering"));
        String tipoCierre = cierre ? texto(transaccion, "TipoCierre", true, 30) : null;
        if (cierre && !"RECUPERACION".equals(tipoCierre)) throw new IllegalArgumentException("El motor actual solo exporta cierre por recuperacion");
        resumen.put("TipoCierre", tipoCierre); resumen.put("MotivoCierre", cierre ? texto(transaccion, "MotivoCierre", true, -1) : null);
        Map<String, Object> detalle = new LinkedHashMap<String, Object>();
        if (!ok && !cierre) {
            detalle.putAll(comunes(fallo, new ArrayList<String>()));
            detalle.put("FechaResultadoUtc", fecha(fallo, "time", true));
            JsonObject origen = !fallo.has("source") || fallo.get("source").isJsonNull() ? new JsonObject() : objeto(fallo, "source");
            detalle.put("PathCaptura", texto(origen, "pathError", false, -1)); detalle.put("PathVideo", texto(origen, "pathVideo", false, -1));
            boolean masm = "MASM".equals(resumen.get("Entorno")), selenium = "SELENIUM".equals(resumen.get("Entorno"));
            detalle.put("PathHar", masm ? null : texto(origen, "harFile", false, -1));
            detalle.put("PathReport", masm ? texto(origen, "urlFailed", false, -1) : null);
            detalle.put("PathLog", masm ? texto(origen, "harFile", false, -1) : null);
            detalle.put("Movil", masm ? movil((String) resumen.get("NameTest")) : null);
            detalle.put("Browser", selenium ? texto(origen, "browser", false, 50) : null);
            detalle.put("UrlFailed", selenium ? texto(origen, "urlFailed", false, -1) : null);
        }
        Map<String, Object> filaEvento = new LinkedHashMap<String, Object>();
        if (Arrays.asList("WARNING", "DOWN", "RECUPERACION").contains(accion)) {
            filaEvento.put("FechaEventoUtc", momento); filaEvento.put("NameEvento", accion.equals("RECUPERACION") ? "UP" : accion); filaEvento.put("DescEvento", evento.toString());
        }
        // Las fechas de envio se exportaran desde intentos aceptados. Omitirlas aqui
        // evita borrar valores previamente cargados cuando se actualiza el resumen.
        return new Filas(idLocal, eventoLocal, cierre, resumen, detalle, filaEvento, observaciones);
    }

    private static Map<String, Object> comunes(JsonObject fallo, List<String> observaciones) {
        Map<String, Object> fila = new LinkedHashMap<String, Object>();
        fila.put("idRobot", positivo(fallo, "robot")); fila.put("idTest", positivo(fallo, "test"));
        int paso = positivo(fallo, "step"); fila.put("idPaso", paso);
        int error = entero(fallo, "error"); if (error == 0) throw new IllegalArgumentException("Falta evidencia de fallo");
        fila.put("idError", error); fila.put("idCliente", positivo(fallo, "client"));
        fila.put("idGrupTest", entero(fallo, "group"));
        fila.put("NameTest", texto(fallo, "testName", true, 512));
        String nombrePaso = texto(fallo, "stepName", false, 512);
        if (nombrePaso == null || nombrePaso.replaceAll("[\\s\\p{Z}]", "").isEmpty()) {
            nombrePaso = "Paso " + paso + " - Undefined";
            observaciones.add("NamePaso ausente: se utiliza " + nombrePaso + " (marcador autorizado, no nombre real)");
        }
        fila.put("NamePaso", nombrePaso); fila.put("NameRobot", texto(fallo, "robotName", true, 512));
        fila.put("NameIdentificador", texto(fallo, "resultId", true, 256)); fila.put("Entorno", texto(fallo, "technology", true, 50));
        fila.put("TipoError", texto(fallo, "errorText", false, -1)); fila.put("ClaseErrorIa", texto(fallo, "aiClass", false, 512));
        fila.put("DescErrorIa", texto(fallo, "aiReason", false, -1)); return fila;
    }
    private static String movil(String tour) {
        Matcher iphone = IPHONE.matcher(tour), pixel = PIXEL.matcher(tour); String a = null, b = null;
        if (iphone.find()) a = "iPhone" + iphone.group(1) + sufijo(iphone.group(2));
        if (pixel.find()) b = "Pixel" + pixel.group(1) + (pixel.group(2) == null ? "" : "a") + sufijo(pixel.group(3));
        return a != null && b != null ? null : a != null ? a : b;
    }
    private static String sufijo(String raw) {
        if (raw == null) return ""; String s = raw.toLowerCase(Locale.ROOT).replaceAll("[_ -]", "");
        return s.equals("promax") ? " Pro Max" : s.equals("proxl") ? " Pro XL" : s.equals("xl") ? " XL" : " " + Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
    private static JsonObject objeto(JsonObject j, String campo) {
        if (!j.has(campo) || !j.get(campo).isJsonObject()) throw new IllegalArgumentException("Falta objeto " + campo);
        return j.getAsJsonObject(campo);
    }
    private static String texto(JsonObject j, String campo, boolean requerido, int maximo) {
        JsonElement valor = j.get(campo);
        if (valor == null || valor.isJsonNull()) {
            if (requerido) throw new IllegalArgumentException("Falta campo SQL obligatorio " + campo); return null;
        }
        if (!valor.isJsonPrimitive() || !valor.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("Texto invalido en " + campo);
        String texto = valor.getAsString();
        if ((requerido && texto.replaceAll("[\\s\\p{Z}]", "").isEmpty()) || (maximo >= 0 && texto.length() > maximo))
            throw new IllegalArgumentException("Texto vacio o demasiado largo en " + campo + "; no se trunca");
        return texto;
    }
    private static int entero(JsonObject j, String campo) {
        String valor = numero(j, campo); try { return new java.math.BigDecimal(valor).intValueExact(); }
        catch (ArithmeticException | NumberFormatException e) { throw new IllegalArgumentException("Entero SQL invalido en " + campo); }
    }
    private static long enteroLargo(JsonObject j, String campo) {
        String valor = numero(j, campo); try { return new java.math.BigDecimal(valor).longValueExact(); }
        catch (ArithmeticException | NumberFormatException e) { throw new IllegalArgumentException("Entero local invalido en " + campo); }
    }
    private static String numero(JsonObject j, String campo) {
        JsonElement valor = j.get(campo);
        if (valor == null || valor.isJsonNull() || !valor.isJsonPrimitive() || !valor.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Falta numero obligatorio " + campo);
        return valor.getAsString();
    }
    private static int positivo(JsonObject j, String campo) { int valor = entero(j, campo); if (valor < 1) throw new IllegalArgumentException("ID/contador no positivo en " + campo); return valor; }
    private static boolean booleano(JsonObject j, String campo) {
        JsonElement valor = j.get(campo);
        if (valor == null || !valor.isJsonPrimitive() || !valor.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("Booleano invalido en " + campo);
        return valor.getAsBoolean();
    }
    private static Instant fecha(JsonObject j, String campo, boolean requerida) {
        String valor = texto(j, campo, requerida, -1); if (valor == null) return null;
        Instant fecha = Instant.parse(valor); LiteralesSql.valor(fecha); return fecha;
    }
}
