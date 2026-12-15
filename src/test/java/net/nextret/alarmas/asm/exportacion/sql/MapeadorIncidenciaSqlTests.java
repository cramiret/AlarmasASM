package net.nextret.alarmas.asm.exportacion.sql;

import com.google.gson.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.*;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal.Configuracion;

/** Prueba mapeo de transacciones reales del almacen; no ejecuta SQL. */
public final class MapeadorIncidenciaSqlTests {
    private static int comprobaciones;
    private static final Instant BASE = Instant.parse("2026-12-14T00:00:00Z");
    interface Tarea { void ejecutar() throws Exception; }
    private static void comprobar(boolean condicion, String texto) {
        comprobaciones++; if (!condicion) throw new AssertionError(texto);
    }
    private static void falla(Tarea tarea, String texto) throws Exception {
        boolean fallo = false; try { tarea.ejecutar(); } catch (Exception e) { fallo = true; } comprobar(fallo, texto);
    }
    private static Event evento(int n, int error) {
        Event e = new Event(); e.index = ".ds-itnow-asm-2026.12.09-000001"; e.documentId = "doc-" + n; e.resultId = "resultado-" + n;
        e.client = 1; e.test = 100031; e.step = 5; e.robot = 4; e.group = 575; e.technology = "MASM";
        e.testName = "BETA_Prueba_Pixel9_Pro_XL"; e.stepName = null; e.robotName = "RobotBeta04";
        e.time = BASE.plusSeconds(n); e.error = error; e.ok = error == 0;
        e.errorText = error == 0 ? null : "O'Hara: error " + error + "\r\nGO\nTexto completo 漢字";
        e.aiClass = "Timeout"; e.aiReason = "Razon completa " + String.join("", Collections.nCopies(5000, "á"));
        e.source = new JsonObject(); e.source.addProperty("pathReport", "informe.html"); e.source.addProperty("pathLog", "registro.log");
        e.source.addProperty("pathError", "captura.png"); e.source.addProperty("pathVideo", "video.mp4"); e.source.addProperty("harFile", "traza.har");
        e.source.addProperty("urlFailed", "resultado.zip"); e.source.addProperty("browser", "NO_USAR_EN_MASM"); return e;
    }
    private static Configuracion config(int up) {
        return new Configuracion("origen-prueba-sql", Collections.singletonMap("itnow-asm", 1), "MASM", true,
                new Policy(2, up, false), "NODO_PRUEBA", "http://localhost:18888/");
    }
    private static JsonObject fallo(JsonObject tx) { return tx.getAsJsonObject("registro").getAsJsonObject("alarma").getAsJsonObject("failure"); }
    private static void mapeo(Path carpeta) throws Exception {
        MapeadorIncidenciaSql m = new MapeadorIncidenciaSql(); JsonObject warning, down, repetido, recuperacion;
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(1))) {
            a.iniciarCarga(BASE, BASE.plusSeconds(3600), false, true);
            warning = a.aplicar(evento(1, 19)); down = a.aplicar(evento(2, -777));
            repetido = a.aplicar(evento(3, 123456)); recuperacion = a.aplicar(evento(4, 0));
        }
        MapeadorIncidenciaSql.Filas w = m.mapear(warning), d = m.mapear(down), r = m.mapear(recuperacion);
        Map<String, Object> resumen = w.getResumen(), detalle = w.getDetalle();
        comprobar(resumen.get("NamePaso").equals("Paso 5 - Undefined") && detalle.get("NamePaso").equals("Paso 5 - Undefined"), "Marcador exacto autorizado para paso ausente");
        comprobar(w.getObservaciones().size() == 1, "Marcador queda declarado en observaciones");
        comprobar(resumen.get("Estado").equals("WARNING") && resumen.get("EjecucionesConsecutivas").equals(1), "Primer fallo conserva WARNING/1");
        comprobar(d.getResumen().get("Estado").equals("DOWN") && d.getResumen().get("EjecucionesConsecutivas").equals(2), "Segundo fallo conserva DOWN/2");
        comprobar(d.getResumen().get("idError").equals(-777), "Codigo negativo no cero conserva su valor");
        comprobar(resumen.get("FechaInicioIncidenciaUtc").equals(BASE.plusSeconds(1)) && d.getResumen().get("FechaDownUtc").equals(BASE.plusSeconds(2)), "Fechas operativas del origen");
        comprobar(resumen.get("FechaLastUpdateUtc") == LiteralesSql.Expresion.AHORA_UTC, "Ultima modificacion SQL corresponde a la escritura");
        comprobar(!resumen.containsKey("FechaEnvioDownUtc") && !resumen.containsKey("FechaEnvioUpUtc"), "El mapeo de resultado no borra fechas de envio");
        comprobar(resumen.get("idGrupTest").equals(575), "Grupo real conservado");
        comprobar(detalle.get("PathReport").equals("informe.html") && detalle.get("PathLog").equals("registro.log"), "Rutas MASM literales");
        comprobar(detalle.get("PathCaptura").equals("captura.png") && detalle.get("PathVideo").equals("video.mp4") && detalle.get("PathHar").equals("traza.har"), "Rutas de evidencia comunes");
        comprobar(detalle.get("Movil").equals("Pixel9 Pro XL") && detalle.get("Browser") == null && detalle.get("UrlFailed") == null, "Campos especificos MASM separados de Selenium");
        comprobar(!resumen.containsKey("IncidenciaId") && !detalle.containsKey("IncidenciaId") && !w.getEvento().containsKey("EventoId"), "IDs locales no se insertan en IDENTITY SQL");
        comprobar(w.getIncidenciaIdLocal() == 1 && w.getEventoIdLocal() == 1 && !w.esCierre(), "Identidades locales quedan como metadatos");
        comprobar(r.esCierre() && r.getDetalle().isEmpty(), "Cierre no conserva detalle activo nuevo");
        comprobar(r.getResumen().get("idError").equals(123456) && r.getResumen().get("TipoError").equals(evento(3, 123456).errorText), "Cierre mantiene ultimo fallo");
        comprobar(r.getResumen().get("NameIdentificador").equals("resultado-4") && r.getResumen().get("FechaFinIncidenciaUtc").equals(BASE.plusSeconds(4)), "Identificador y fin corresponden al OK actual");
        comprobar(r.getResumen().get("FechaUpUtc").equals(r.getResumen().get("FechaFinIncidenciaUtc")) && r.getResumen().get("TipoCierre").equals("RECUPERACION"), "Datos exigidos por el trigger de cierre");
        comprobar(r.getResumen().get("EjecucionesConsecutivas").equals(1) && r.getResumen().get("EnRecuperacion").equals(true), "Cierre reutiliza contador para OK");
        comprobar(r.getResumen().get("DescErrorIa").equals(evento(3, 123456).aiReason), "Texto IA largo sin truncar");
        comprobar(m.mapear(repetido).getEvento().isEmpty(), "Fallo repetido no genera evento SQL");
        comprobar(r.getEvento().get("NameEvento").equals("UP"), "Recuperacion exportada como UP");
        JsonObject desc = JsonParser.parseString((String) w.getEvento().get("DescEvento")).getAsJsonObject();
        comprobar(desc.get("eventoId").getAsLong() == w.getEventoIdLocal() && desc.getAsJsonObject("resultado").get("documentId").getAsString().equals("doc-1"), "Descripcion del evento permite trazabilidad al documento");
        falla(() -> w.getResumen().put("NamePaso", "modificado"), "Filas devueltas inmutables");
        JsonObject conNombre = warning.deepCopy(); fallo(conNombre).addProperty("stepName", "Login real");
        comprobar(m.mapear(conNombre).getResumen().get("NamePaso").equals("Login real") && m.mapear(conNombre).getObservaciones().isEmpty(), "Nombre real tiene prioridad");
        JsonObject sinGrupo = warning.deepCopy(); fallo(sinGrupo).add("group", JsonNull.INSTANCE);
        falla(() -> m.mapear(sinGrupo), "No inventa idGrupTest para un NOT NULL");
        JsonObject largo = warning.deepCopy(); fallo(largo).addProperty("testName", String.join("", Collections.nCopies(513, "x")));
        falla(() -> m.mapear(largo), "Nombre largo se rechaza, no se trunca");
        JsonObject grupoDecimal = warning.deepCopy(); fallo(grupoDecimal).addProperty("group", 1.5);
        falla(() -> m.mapear(grupoDecimal), "No trunca IDs decimales");
        JsonObject nanosegundos = warning.deepCopy(); nanosegundos.getAsJsonObject("registro").getAsJsonObject("alarma").addProperty("start", "2026-12-14T00:00:01.000001Z");
        falla(() -> m.mapear(nanosegundos), "Fechas submilisegundo no pierden precision silenciosamente");
        JsonObject sinRuta = warning.deepCopy(); fallo(sinRuta).getAsJsonObject("source").remove("pathReport");
        comprobar(m.mapear(sinRuta).getDetalle().get("PathReport") == null, "No deduce pathReport desde urlFailed ZIP");
        JsonObject iphone = warning.deepCopy(); fallo(iphone).addProperty("testName", "BETA_Prueba_Iphone_14_Pro_Max");
        comprobar(m.mapear(iphone).getDetalle().get("Movil").equals("iPhone14 Pro Max"), "Modelo iPhone reconocible");
        fallo(iphone).addProperty("testName", "BETA_iPhone17_Pixel9");
        comprobar(m.mapear(iphone).getDetalle().get("Movil") == null, "No elige modelo ambiguo");
        for (Map<String, Object> fila : Arrays.asList(w.getResumen(), w.getDetalle(), w.getEvento(), r.getResumen()))
            for (Object valor : fila.values()) comprobar(LiteralesSql.valor(valor) != null, "Todos los valores tienen representacion SQL");
    }
    private static void parcial(Path carpeta) throws Exception {
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(carpeta, config(2))) {
            a.iniciarCarga(BASE, BASE.plusSeconds(3600), false, true);
            a.aplicar(evento(1, 1)); a.aplicar(evento(2, 1)); JsonObject parcial = a.aplicar(evento(3, 0));
            MapeadorIncidenciaSql.Filas f = new MapeadorIncidenciaSql().mapear(parcial);
            comprobar(!f.esCierre() && f.getDetalle().isEmpty() && f.getResumen().get("FechaUpUtc") == null, "Recuperacion parcial no cierra ni reemplaza el fallo");
            comprobar(f.getResumen().get("Estado").equals("DOWN") && f.getResumen().get("EnRecuperacion").equals(true), "Recuperacion parcial conserva DOWN");
        }
    }
    private static String decodificar(String sql) {
        Matcher m = Pattern.compile("N'((?:[^']|'')*)'|NCHAR\\((\\d+)\\)").matcher(sql); StringBuilder texto = new StringBuilder();
        while (m.find()) { if (m.group(1) != null) texto.append(m.group(1).replace("''", "'")); else texto.append((char) Integer.parseInt(m.group(2))); }
        return texto.toString();
    }
    private static void literales() throws Exception {
        comprobar(LiteralesSql.valor(null).equals("NULL") && LiteralesSql.valor(true).equals("1") && LiteralesSql.valor(false).equals("0"), "NULL y bit");
        comprobar(LiteralesSql.valor(-19).equals("-19") && LiteralesSql.valor(50L).equals("50"), "Enteros tipados");
        comprobar(LiteralesSql.valor("O'Hara").equals("N'O''Hara'"), "Apostrofos escapados con Unicode");
        String adverso = "O'Hara\r\nGO\n'; DELETE FROM dbo.Clientes; --\t漢字\u0000";
        String sql = LiteralesSql.valor(adverso);
        comprobar(decodificar(sql).equals(adverso) && !sql.contains("\n") && !sql.contains("\r") && !sql.contains("\u0000"), "Texto con GO y controles permanece como datos en una linea");
        String largo = String.join("", Collections.nCopies(1999, "á")) + "😀" + String.join("", Collections.nCopies(6500, "字"));
        String expresion = LiteralesSql.valor(largo);
        comprobar(expresion.startsWith("CAST(N'' AS nvarchar(max))") && decodificar(expresion).equals(largo), "Texto MAX y par de sustitutos completo");
        comprobar(LiteralesSql.valor(BASE.plusMillis(123)).equals("CONVERT(datetime2(3),N'2026-12-14T00:00:00.123',126)"), "Fecha UTC con tres decimales");
        comprobar(LiteralesSql.valor(Instant.parse("0001-01-01T00:00:00Z")).contains("0001-01-01"), "Limite inferior datetime2");
        falla(() -> LiteralesSql.valor(BASE.plusNanos(1)), "No redondea fechas");
        falla(() -> LiteralesSql.valor(Instant.parse("+10000-01-01T00:00:00Z")), "Fecha fuera de rango SQL rechazada");
        falla(() -> LiteralesSql.valor(new Object()), "Objetos arbitrarios no se interpretan como SQL");
        falla(() -> LiteralesSql.identificador("x];DROP TABLE x"), "Identificador arbitrario rechazado");
        comprobar(LiteralesSql.identificador("NamePaso").equals("[NamePaso]"), "Columna delimitada");
        String hash = String.join("", Collections.nCopies(64, "A"));
        comprobar(LiteralesSql.sha256(hash).equals("0x" + hash.toLowerCase(Locale.ROOT)), "SHA-256 hexadecimal sin conversion a texto");
        falla(() -> LiteralesSql.sha256("0; DROP TABLE x"), "Huella no valida rechazada");
    }
    public static void main(String[] args) throws Exception {
        Path carpeta = Files.createTempDirectory("asm-mapeo-sql-");
        try {
            mapeo(carpeta.resolve("principal")); parcial(carpeta.resolve("parcial")); literales();
            System.out.println("OK: " + comprobaciones + " comprobaciones de mapeo y literales SQL. No se ejecuto SQL Server.");
        } finally {
            try (java.util.stream.Stream<Path> rutas = Files.walk(carpeta)) {
                for (Path ruta : (Iterable<Path>) rutas.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(ruta);
            }
        }
    }
}
