package net.nextret.alarmas.asm.exportacion.sql;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.regex.*;
import net.nextret.alarmas.asm.dominio.Model;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal.Configuracion;
import net.nextret.alarmas.asm.exportacion.sql.ExportadorScriptsSql.*;

/** Generacion y publicacion reales en disco; las comprobaciones TSQL nativas se entregan aparte. */
public final class ExportadorScriptsSqlTests {
    static final Instant BASE = Instant.parse("2026-12-14T00:00:00Z");
    static final String FUENTE = "asm-validacion-exportador-v1";
    static final int TOUR_A = 2000000101, TOUR_B = 2000000102, TOUR_SANO = 2000000103;
    static int comprobaciones;
    interface Tarea { void ejecutar() throws Exception; }
    static void check(boolean condicion, String texto) { comprobaciones++; if (!condicion) throw new AssertionError(texto); }
    static void falla(Tarea tarea, String texto) throws Exception {
        boolean fallo = false; try { tarea.ejecutar(); } catch (Exception e) { fallo = true; } check(fallo, texto);
    }
    static Configuracion config() {
        return new Configuracion(FUENTE, Collections.singletonMap("itnow-asm", 1), "MASM", true,
                new Policy(2, 1, false), "NODO_PRUEBA", "http://localhost:18888/");
    }
    static Event evento(int n, int error, int tour) {
        Event e = new Event(); e.index = ".ds-itnow-asm-2026.12.09-000001"; e.documentId = "exportador-doc-" + n;
        e.resultId = "resultado-exportador-" + n; e.client = 1; e.test = tour; e.step = 5; e.robot = 999; e.group = 575;
        e.technology = "MASM"; e.testName = "BETA_Prueba_Exportador_Pixel9"; e.robotName = "RobotBetaPrueba";
        e.time = BASE.plusSeconds(n < 3 ? n : n + 598); e.error = error; e.ok = error == 0; e.stepName = null;
        e.errorText = error == 0 ? null : "Error O'Hara\r\nGO\nTexto completo 漢字";
        e.aiClass = "Timeout"; e.aiReason = "Texto IA completo"; e.source = new JsonObject();
        e.source.addProperty("pathReport", "informe.html"); e.source.addProperty("pathLog", "registro.log"); return e;
    }
    static String contenido(Path archivo) throws IOException { return new String(Files.readAllBytes(archivo), StandardCharsets.UTF_16).replaceFirst("^\\uFEFF", ""); }
    static String hash(Path archivo) throws Exception { return Model.hex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(archivo))); }
    static String decodificar(String expresion) {
        Matcher m = Pattern.compile("N'((?:[^']|'')*)'|NCHAR\\((\\d+)\\)").matcher(expresion); StringBuilder texto = new StringBuilder();
        while (m.find()) { if (m.group(1) != null) texto.append(m.group(1).replace("''", "'")); else texto.append((char) Integer.parseInt(m.group(2))); }
        return texto.toString();
    }
    static String cuerpo(String sql) {
        StringBuilder cuerpo = new StringBuilder();
        for (String linea : sql.split("\\r?\\n")) if (linea.startsWith("SET @Carga=@Carga+")) cuerpo.append(decodificar(linea.substring("SET @Carga=@Carga+".length())));
        return cuerpo.toString();
    }
    static String sinDatos(String sql) {
        StringBuilder salida = new StringBuilder(); boolean cadena = false, comentario = false;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (comentario) { if (c == '\n') { comentario = false; salida.append('\n'); } continue; }
            if (cadena) {
                if (c == '\'') { if (i + 1 < sql.length() && sql.charAt(i + 1) == '\'') i++; else cadena = false; }
                salida.append(' '); continue;
            }
            if (c == '\'') { cadena = true; salida.append(' '); }
            else if (c == '-' && i + 1 < sql.length() && sql.charAt(i + 1) == '-') { comentario = true; i++; }
            else salida.append(c);
        }
        check(!cadena, "Literales SQL balanceados"); return salida.toString();
    }
    static void comprobarEsquema(String cuerpo) throws Exception {
        Map<String, Set<String>> tablas = new HashMap<String, Set<String>>();
        String ddl = new String(Files.readAllBytes(Paths.get("sql/scriptAlarmasASM.sql")), StandardCharsets.UTF_8).replace("\r", "");
        Matcher tabla = Pattern.compile("CREATE TABLE \\[dbo\\]\\.\\[(\\w+)\\]\\((.*?)\\nGO", Pattern.DOTALL).matcher(ddl);
        while (tabla.find()) {
            Set<String> columnas = new HashSet<String>(); Matcher col = Pattern.compile("(?m)^\\s*\\[(\\w+)\\] \\[\\w+\\]").matcher(tabla.group(2));
            while (col.find()) columnas.add(col.group(1)); tablas.put(tabla.group(1), columnas);
        }
        String progreso = new String(Files.readAllBytes(Paths.get("sql/01_progreso_y_deduplicacion.sql")), StandardCharsets.UTF_8);
        Matcher extra = Pattern.compile("CREATE TABLE dbo\\.(\\w+) \\((.*?)\\n\\);", Pattern.DOTALL).matcher(progreso);
        while (extra.find()) {
            Set<String> columnas = new HashSet<String>(); Matcher col = Pattern.compile("(?m)^    (\\w+) (?:nvarchar|varchar|int|binary|datetime2)").matcher(extra.group(2));
            while (col.find()) columnas.add(col.group(1)); tablas.put(extra.group(1), columnas);
        }
        Matcher insert = Pattern.compile("INSERT INTO dbo\\.\\[?(\\w+)\\]?\\(([^)]+)\\)").matcher(sinDatos(cuerpo)); int filas = 0;
        while (insert.find()) {
            check(tablas.containsKey(insert.group(1)), "INSERT corresponde a una tabla del esquema");
            for (String campo : insert.group(2).replace("[", "").replace("]", "").split(","))
                check(tablas.get(insert.group(1)).contains(campo.trim()), "Columna INSERT existe en DDL: " + campo);
            filas++;
        }
        check(filas > 5, "Se verificaron inserts de resumen, detalle, eventos, recibos y progreso");
        Matcher dml = Pattern.compile("(?:INSERT INTO|UPDATE|DELETE FROM) dbo\\.\\[?(\\w+)\\]?").matcher(sinDatos(cuerpo));
        Set<String> permitidas = new HashSet<String>(Arrays.asList("AlarmasActivasASM", "AlarmasActivasDetalle", "AlarmasActivasEventos", "AlarmasCerradasASM", "AlarmasResultadosProcesados", "AlarmasLecturaProgreso"));
        while (dml.find()) check(permitidas.contains(dml.group(1)), "No escribe tablas ajenas a las seis autorizadas");
        Matcher alias = Pattern.compile("UPDATE \\w+ SET[^\\r\\n]+? FROM dbo\\.\\[?(\\w+)\\]?").matcher(sinDatos(cuerpo));
        while (alias.find()) check(permitidas.contains(alias.group(1)), "Actualizacion por alias limitada a tablas autorizadas");
        check(!Pattern.compile("(?i)\\b(DROP|ALTER|TRUNCATE|THROW|MERGE|IDENTITY_INSERT|DISABLE)\\b").matcher(sinDatos(cuerpo)).find(), "Sin cambios de esquema ni sintaxis exclusiva posterior a SQL 2008");
    }
    static void aceptar(AlmacenEstadoLocal a, int segundo) throws Exception {
        String id = a.pendientes(1).get(0).getAsJsonObject().get("id").getAsString();
        a.registrarIntento(id, BASE.plusSeconds(segundo), 200, 5, true, "ACEPTADO_SIMULADO");
    }
    static void flujo(Path raiz, Path ejemplos) throws Exception {
        ExportadorScriptsSql exportador = new ExportadorScriptsSql(new Opciones("UserManagement", Modo.PRUEBA_ROLLBACK, 64L * 1024 * 1024));
        Resultado inicial, continuacion; Path estado = raiz.resolve("estado"), salida = raiz.resolve("salida");
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(estado, config())) {
            falla(() -> exportador.exportar(a, salida), "Sin inicializacion no se exporta estado vacio");
            JsonObject identidad = a.identidad(); identidad.addProperty("origen", "modificado");
            check(a.identidad().get("origen").getAsString().equals(FUENTE), "Identidad de solo lectura devuelve copia");
            a.iniciarCarga(BASE, BASE.plusSeconds(3600), true, true);
            a.aplicar(evento(1, 19, TOUR_A)); a.aplicar(evento(2, -777, TOUR_A)); a.confirmarVentana(BASE, BASE.plusSeconds(600));
            aceptar(a, 601); aceptar(a, 602); inicial = exportador.exportar(a, salida);
            byte[] bytes = Files.readAllBytes(inicial.getArchivo()); check((bytes[0] & 255) == 255 && (bytes[1] & 255) == 254, "UTF-16LE con BOM para SSMS");
            check(hash(inicial.getArchivo()).equals(inicial.getResumen().get("sha256").getAsString()), "Hash del archivo publicado verificable");
            check(inicial.getResumen().get("resultadosIncluidos").getAsLong() == 2 && !inicial.getResumen().get("sqlEjecutadoPorJava").getAsBoolean(), "Reporte de generacion sin afirmar carga SQL");
            check(inicial.getResumen().get("observacionesTotal").getAsLong() == 2, "Undefined queda registrado");
            FileTime fecha = FileTime.fromMillis(1000000); Files.setLastModifiedTime(inicial.getArchivo(), fecha);
            long secuencia = a.estado().get("secuencia").getAsLong(); Resultado repetida = exportador.exportar(a, salida);
            check(repetida.getArchivo().equals(inicial.getArchivo()) && Arrays.equals(bytes, Files.readAllBytes(repetida.getArchivo())), "Repetir generacion produce mismo archivo y contenido");
            check(Files.getLastModifiedTime(repetida.getArchivo()).equals(fecha), "Archivo existente valido no se sobrescribe");
            check(a.estado().get("secuencia").getAsLong() == secuencia, "No genera manifiestos infinitos por exportar otra vez");
            a.aplicar(evento(3, 0, TOUR_A)); aceptar(a, 603); a.aplicar(evento(4, 1, TOUR_B));
            a.aplicar(evento(5, 0, TOUR_SANO));
            Event tardio = evento(6, 1, TOUR_B); tardio.time = BASE.plusSeconds(601); a.aplicar(tardio);
            Event empate = evento(7, 1, TOUR_B); empate.time = BASE.plusSeconds(602); a.aplicar(empate);
            a.confirmarVentana(BASE.plusSeconds(300), BASE.plusSeconds(3600)); a.sincronizarActivas();
            continuacion = exportador.exportar(a, salida);
            check(continuacion.getResumen().get("resultadosIncluidos").getAsLong() == 7 && continuacion.getResumen().get("cierresIncluidos").getAsLong() == 1, "Continuacion acumulativa incluye cierre, nueva incidencia y recibos sin alarma");
            check(continuacion.getResumen().get("cambiosIncidenciaIncluidos").getAsLong() == 4, "Sanos, tardios y ambiguos no agregan cambios de alarma");
            check(!continuacion.getArchivo().equals(inicial.getArchivo()), "Nuevo progreso crea nueva version");
            String sql = contenido(continuacion.getArchivo()), body = cuerpo(sql);
            check(sql.indexOf("IF DB_NAME() COLLATE") >= 0 && sql.indexOf("IF DB_NAME() COLLATE") < sql.indexOf("BEGIN TRANSACTION"), "Valida base actual antes de abrir transaccion, aunque USE no haya funcionado");
            check(body.contains("SYSUTCDATETIME()") && body.contains("Paso 5 - Undefined"), "Lote conserva expresiones de escritura y marcador autorizado");
            check(body.contains("FechaEnvioDownUtc") && body.contains("FechaEnvioUpUtc"), "Aceptaciones simuladas mapean ambas fechas de envio");
            check(body.contains("DELETE FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@IdSql") && !body.contains("INSERT INTO dbo.[AlarmasCerradasASM]"), "El cierre pasa por el trigger; no inserta otra cerrada");
            check(sql.contains("EXEC sys.sp_executesql @Carga") && sql.contains("SET @ConfirmarCarga=0"), "Lote anidado capturable y modo de prueba");
            Matcher go = Pattern.compile("(?m)^GO\\r?$").matcher(sql); int lotes = 0; while (go.find()) lotes++;
            check(lotes == 1, "GO de los datos no crea otro lote");
            comprobarEsquema(body);
            if (ejemplos != null) {
                EjemplosPruebaExportadorSql.escribir(ejemplos, inicial, continuacion);
                verificarPruebaNativa(ejemplos.resolve("scriptTestingExportador.sql"), inicial, continuacion);
            }
            ExportadorScriptsSql aplicar = new ExportadorScriptsSql(); Resultado carga = aplicar.exportar(a, salida);
            check(contenido(carga.getArchivo()).contains("SET @ConfirmarCarga=1") && !carga.getArchivo().equals(continuacion.getArchivo()), "Modo aplicar genera una identidad independiente");
            long corte = continuacion.getResumen().get("hastaSecuencia").getAsLong();
            try (java.util.stream.Stream<Path> ficheros = Files.list(salida)) { check(ficheros.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")), "No deja temporales tras publicar"); }
            check(corte < a.estado().get("secuencia").getAsLong(), "El corte funcional excluye los manifiestos posteriores");
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(estado, config())) {
            Resultado repetida = exportador.exportar(a, salida);
            check(repetida.getArchivo().equals(continuacion.getArchivo()) && hash(repetida.getArchivo()).equals(continuacion.getResumen().get("sha256").getAsString()), "Reinicio conserva identidad y bytes de la exportacion");
            byte[] correcto = Files.readAllBytes(repetida.getArchivo()); Files.write(repetida.getArchivo(), new byte[]{1, 2, 3});
            falla(() -> exportador.exportar(a, salida), "No reemplaza una exportacion existente modificada");
            check(Files.size(repetida.getArchivo()) == 3, "Conserva evidencia del archivo modificado"); Files.write(repetida.getArchivo(), correcto);
        }
    }
    static void contadores(Path raiz,Path ejemplos) throws Exception {
        Path salida=raiz.resolve("sql");
        try(AlmacenEstadoLocal a=AlmacenEstadoLocal.abrir(raiz.resolve("estado"),config())) {
            a.iniciarCarga(BASE,BASE.plusSeconds(3600),false,true);
            for(int n=1;n<=4;n++)a.aplicar(evento(n,19,TOUR_A));
            ExportadorScriptsSql exp=new ExportadorScriptsSql();Resultado corte=exp.exportar(a,salida);
            String body=cuerpo(contenido(corte.getArchivo()));
            check(body.split("INSERT INTO dbo.\\[AlarmasActivasEventos\\]",-1).length-1==2,"Solo WARNING y DOWN, sin dos eventos repetidos");
            check(body.split("Contador consolidado:",-1).length-1==1,"Un solo volcado de contador por tramo de repeticiones");
            check(body.contains("[EjecucionesConsecutivas]=4"),"Contador final conserva cuatro fallos");
            check(!body.contains("FALLO_REPETIDO"),"Script no persiste accion FALLO_REPETIDO ni su descripcion");
            check(body.contains("@Contadores") && body.contains("El contador SQL no coincide"),"Contador condicionado a recibos nuevos y estado previo");
            check(corte.getResumen().get("resultadosIncluidos").getAsInt()==4,"Recibos de deduplicacion conservados");
            a.aplicar(evento(5,0,TOUR_A));Resultado cierre=exp.exportar(a,salida);body=cuerpo(contenido(cierre.getArchivo()));
            check(body.split("INSERT INTO dbo.\\[AlarmasActivasEventos\\]",-1).length-1==3,"Cierre agrega solo UP");
            check(body.contains("N'UP'") && !body.contains("FALLO_REPETIDO"),"Tres clases de evento SQL");
            check(body.indexOf("Contador consolidado:")<body.indexOf("DELETE FROM dbo.AlarmasActivasASM"),"Consolida antes de cerrar por trigger");
            if(ejemplos!=null)PruebaContadoresSql.escribir(ejemplos,corte,cierre);
            Resultado repetida=exp.exportar(a,salida);check(repetida.getArchivo().equals(cierre.getArchivo()),"Repetir exportacion conserva identidad de formato 2");
        }
        try(AlmacenEstadoLocal a=AlmacenEstadoLocal.abrir(raiz.resolve("estado"),config())) {
            Resultado r=new ExportadorScriptsSql().exportar(a,salida);check(!cuerpo(contenido(r.getArchivo())).contains("FALLO_REPETIDO"),"Reinicio conserva filtro de eventos");
        }
    }
    static void errores(Path raiz) throws Exception {
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(raiz.resolve("estado"), config())) {
            a.iniciarCarga(BASE, BASE.plusSeconds(3600), false, true); Event e = evento(1, 1, TOUR_A); e.group = null; a.aplicar(e);
            long antes = a.estado().get("secuencia").getAsLong();
            falla(() -> new ExportadorScriptsSql().exportar(a, raiz.resolve("invalido")), "Grupo obligatorio ausente impide publicar un script parcial");
            check(a.estado().get("secuencia").getAsLong() == antes, "Error de validacion no registra una generacion");
            try (java.util.stream.Stream<Path> f = Files.list(raiz.resolve("invalido"))) {
                check(f.allMatch(p -> p.getFileName().toString().equals("exportacion.lock")), "Sin SQL ni temporales en exportacion fallida");
            }
        }
        try (AlmacenEstadoLocal a = AlmacenEstadoLocal.abrir(raiz.resolve("limite-estado"), config())) {
            a.iniciarCarga(BASE, BASE.plusSeconds(3600), false, true); a.aplicar(evento(1, 1, TOUR_A));
            ExportadorScriptsSql limitado = new ExportadorScriptsSql(new Opciones("UserManagement", Modo.APLICAR, 1024));
            falla(() -> limitado.exportar(a, raiz.resolve("limitado")), "Limite de bytes se aplica a la salida real codificada");
            try (java.util.stream.Stream<Path> f = Files.list(raiz.resolve("limitado"))) { check(f.noneMatch(p -> p.getFileName().toString().endsWith(".sql") || p.getFileName().toString().endsWith(".tmp")), "Limite no deja un SQL incompleto"); }
        }
    }
    static void verificarPruebaNativa(Path prueba, Resultado inicial, Resultado continuacion) throws Exception {
        String sql = contenido(prueba); StringBuilder programa = new StringBuilder();
        for (String linea : sql.split("\\r?\\n")) if (linea.startsWith("SET @Prueba=@Prueba+"))
            programa.append(decodificar(linea.substring("SET @Prueba=@Prueba+".length())));
        check(sql.contains("EXEC sys.sp_executesql @Prueba"), "Programa de prueba anidado para capturar errores de compilacion");
        check(sql.indexOf("IF DB_NAME() COLLATE") >= 0 && sql.indexOf("IF DB_NAME() COLLATE") < sql.indexOf("DECLARE @Prueba"), "La prueba rechaza una base distinta antes de compilar el programa");
        String cuerpoPrueba = programa.toString();
        String a = cuerpo(contenido(inicial.getArchivo())), b = cuerpo(contenido(continuacion.getArchivo()));
        check(cuerpo(cuerpoPrueba).equals(a + a + b + b + a), "Prueba nativa contiene exactamente las cinco cargas reales, sin perder datos al anidarlas");
        Matcher cargas = Pattern.compile("(?m)^EXEC sys\\.sp_executesql @Carga;\\r?$").matcher(cuerpoPrueba);
        int numero = 0; while (cargas.find()) numero++;
        check(numero == 5, "Ejecuta inicial dos veces, continuacion dos veces y antigua al final");
        String logica = sinDatos(cuerpoPrueba);
        check(!Pattern.compile("(?i)\\bCOMMIT\\b").matcher(logica).find() && logica.contains("ROLLBACK TRANSACTION"), "Programa de prueba nunca confirma filas");
        check(!Pattern.compile("(?im)^GO\\r?$").matcher(cuerpoPrueba).find(), "No incluye separadores GO dentro del lote anidado");
        check(sql.contains("TransaccionesAbiertasEsperado0"), "Devuelve control final de transacciones abiertas");
        check(cuerpoPrueba.contains("06_REVERTIR_Y_COMPROBAR") && cuerpoPrueba.contains("Fallo: quedaron filas despues del ROLLBACK"), "Verifica reversion despues de las cargas");
        check(cuerpoPrueba.contains("AlarmasLecturaProgreso WHERE FuenteClave") && cuerpoPrueba.contains("AlarmasActivasEventos WHERE IncidenciaId IN (@IdA,@IdB)"), "Comprueba tambien progreso y eventos tras el rollback");
    }
    public static void main(String[] args) throws Exception {
        Path temporal = Files.createTempDirectory("asm-exportador-test-");
        try {
            contadores(temporal.resolve("contadores"),args.length==1?Paths.get(args[0]):null);
            flujo(temporal.resolve("flujo"), args.length == 1 ? Paths.get(args[0]) : null); errores(temporal.resolve("errores"));
            System.out.println("OK: " + comprobaciones + " comprobaciones de generacion y publicacion SQL. Ejecucion nativa pendiente.");
        } finally {
            try (java.util.stream.Stream<Path> rutas = Files.walk(temporal)) {
                for (Path ruta : (Iterable<Path>) rutas.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(ruta);
            }
        }
    }
}
