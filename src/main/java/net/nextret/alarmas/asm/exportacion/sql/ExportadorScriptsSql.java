package net.nextret.alarmas.asm.exportacion.sql;

import com.google.gson.*;
import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import net.nextret.alarmas.asm.dominio.Model;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal;

/** Genera una carga acumulativa reproducible; nunca establece conexiones SQL. */
public final class ExportadorScriptsSql {
    public enum Modo { APLICAR, PRUEBA_ROLLBACK }
    public static final class Opciones {
        private final String base;
        private final Modo modo;
        private final long maxBytes;
        public Opciones() { this("UserManagement", Modo.APLICAR, 64L * 1024 * 1024); }
        public Opciones(String base, Modo modo, long maxBytes) {
            LiteralesSql.identificador(base);
            if (base.length() > 32 || maxBytes < 1024) throw new IllegalArgumentException("Opciones de exportacion invalidas");
            this.base = base; this.modo = Objects.requireNonNull(modo, "modo"); this.maxBytes = maxBytes;
        }
    }
    public static final class Resultado {
        private final Path archivo, reporte;
        private final JsonObject resumen;
        private Resultado(Path archivo, Path reporte, JsonObject resumen) {
            this.archivo = archivo; this.reporte = reporte; this.resumen = resumen.deepCopy();
        }
        public Path getArchivo() { return archivo; }
        public Path getReporte() { return reporte; }
        public JsonObject getResumen() { return resumen.deepCopy(); }
    }
    private final Opciones opciones;
    public ExportadorScriptsSql() { this(new Opciones()); }
    public ExportadorScriptsSql(Opciones opciones) { this.opciones = Objects.requireNonNull(opciones, "opciones"); }

    /** Mantiene el estado estable durante el recorrido; el servicio ejecuta ciclos secuenciales. */
    public Resultado exportar(AlmacenEstadoLocal almacen, Path destino) throws Exception {
        Objects.requireNonNull(almacen, "almacen");
        synchronized (almacen) {
            JsonObject estado = almacen.estado(), identidad = almacen.identidad();
            if (estado.get("cargaInicial").isJsonNull()) throw new IllegalStateException("No existe una carga inicial registrada");
            final long[] corte = {0};
            almacen.recorrerTransacciones(tx -> { if (!tx.get("tipo").getAsString().equals("EXPORTACION")) corte[0] = tx.get("secuencia").getAsLong(); });
            String modo = opciones.modo == Modo.APLICAR ? "carga" : "prueba";
            String estadoId = UUID.fromString(estado.get("estadoId").getAsString()).toString();
            String id = "sql2-" + estadoId + "-" + corte[0] + "-" + modo + "-" + opciones.base;
            String nombre = id + ".sql";
            Path carpeta = destino.toAbsolutePath().normalize(); Files.createDirectories(carpeta);
            try (FileChannel canal = FileChannel.open(carpeta.resolve("exportacion.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                FileLock bloqueo;
                try { bloqueo = canal.tryLock(); } catch (OverlappingFileLockException e) { throw new IOException("Otra exportacion utiliza la carpeta de destino", e); }
                if (bloqueo == null) throw new IOException("Otra exportacion utiliza la carpeta de destino");
                try (FileLock reserva = bloqueo) {
                    return generar(almacen, identidad, estado, corte[0], id, carpeta.resolve(nombre));
                }
            }
        }
    }

    private Resultado generar(AlmacenEstadoLocal almacen, JsonObject identidad, JsonObject estado, long corte,
            String id, Path finalSql) throws Exception {
        Path temporal = Files.createTempFile(finalSql.getParent(), "sql-temporal-", ".tmp");
        Path temporalReporte = null;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        final long[] resultados = {0}, aplicados = {0}, cierres = {0}, aceptados = {0}, observaciones = {0};
        JsonArray primerasObservaciones = new JsonArray(); long bytes;
        try {
            LimiteSalida limite;
            try (FileChannel canal = FileChannel.open(temporal, StandardOpenOption.WRITE)) {
                limite = new LimiteSalida(Channels.newOutputStream(canal), opciones.maxBytes);
                try (Writer writer = new BufferedWriter(new OutputStreamWriter(new DigestOutputStream(limite, digest), StandardCharsets.UTF_16LE))) {
                    writer.write('\uFEFF');
                    EsquemaCargaSql.Salida exterior = sql -> { writer.write(sql); writer.write("\r\n"); };
                    cabecera(exterior, corte);
                    EsquemaCargaSql.escribir(exterior);
                    exterior.linea("DECLARE @Carga nvarchar(max); SET @Carga=CAST(N'' AS nvarchar(max));");
                    // Compila el DML a un nivel inferior al TRY para poder capturar tambien
                    // errores de resolucion de nombres despues de validar los metadatos.
                    EsquemaCargaSql.Salida interior = sql -> exterior.linea("SET @Carga=@Carga+" + LiteralesSql.valor(sql + "\r\n") + ";");
                    GuionCargaSql guion = new GuionCargaSql(interior, identidad, aviso -> {
                        observaciones[0]++;
                        if (primerasObservaciones.size() < 100) primerasObservaciones.add(aviso);
                    });
                    guion.iniciar();
                    almacen.recorrerTransacciones(tx -> {
                        if (tx.get("secuencia").getAsLong() > corte) return;
                        String tipo = tx.get("tipo").getAsString();
                        if (tipo.equals("RESULTADO")) {
                            guion.resultado(tx); resultados[0]++;
                            if (tx.get("clasificacion").getAsString().equals("APLICADO")) {
                                aplicados[0]++; if (tx.get("cerrar").getAsBoolean()) cierres[0]++;
                            }
                        } else if (tipo.equals("INTENTO")) {
                            guion.intento(tx); if (tx.get("aceptado").getAsBoolean()) aceptados[0]++;
                        } else if (!Arrays.asList("INICIO", "PROGRESO", "SINCRONIZACION", "CONTINUO", "EXPORTACION").contains(tipo)) {
                            throw new IllegalArgumentException("Transaccion no soportada por el formato SQL 2");
                        }
                    });
                    if (resultados[0] != estado.get("resultadosProcesados").getAsLong()) throw new IOException("El estado y los recibos no coinciden");
                    guion.terminar(estado, resultados[0]);
                    exterior.linea("EXEC sys.sp_executesql @Carga;");
                    exterior.linea("IF @ConfirmarCarga=1 BEGIN COMMIT TRANSACTION; SELECT N'APLICADA' AS ResultadoCarga; END ELSE BEGIN ROLLBACK TRANSACTION; SELECT N'REVERTIDA_PRUEBA' AS ResultadoCarga; END;");
                    exterior.linea("END TRY");
                    exterior.linea("BEGIN CATCH");
                    exterior.linea(" DECLARE @Mensaje nvarchar(4000); SET @Mensaje=ERROR_MESSAGE();");
                    exterior.linea(" IF XACT_STATE()<>0 ROLLBACK TRANSACTION;");
                    exterior.linea(" RAISERROR(N'%s',16,1,@Mensaje);");
                    exterior.linea("END CATCH;");
                    writer.flush(); canal.force(true);
                }
                bytes = limite.cantidad;
            }
            String hash = Model.hex(digest.digest());
            JsonObject reporte = new JsonObject();
            reporte.addProperty("formato", 2); reporte.addProperty("exportacionId", id); reporte.addProperty("estadoId", estado.get("estadoId").getAsString());
            reporte.addProperty("hastaSecuencia", corte); reporte.addProperty("base", opciones.base); reporte.addProperty("modo", opciones.modo.name());
            reporte.addProperty("sqlEjecutadoPorJava", false); reporte.addProperty("archivoSql", finalSql.getFileName().toString());
            reporte.addProperty("codificacion", "UTF-16LE con BOM"); reporte.addProperty("sha256", hash); reporte.addProperty("bytes", bytes);
            reporte.addProperty("resultadosIncluidos", resultados[0]); reporte.addProperty("cambiosIncidenciaIncluidos", aplicados[0]);
            reporte.addProperty("cierresIncluidos", cierres[0]); reporte.addProperty("intentosAceptadosIncluidos", aceptados[0]);
            reporte.addProperty("observacionesTotal", observaciones[0]); reporte.add("primerasObservaciones", primerasObservaciones);
            reporte.addProperty("observacionesLimitadas", observaciones[0] > primerasObservaciones.size());
            Path finalReporte = finalSql.resolveSibling(finalSql.getFileName().toString().replace(".sql", ".reporte.json"));
            temporalReporte = Files.createTempFile(finalSql.getParent(), "reporte-sql-temporal-", ".tmp");
            byte[] contenido = new GsonBuilder().setPrettyPrinting().create().toJson(reporte).getBytes(StandardCharsets.UTF_8);
            try (FileChannel canal = FileChannel.open(temporalReporte, StandardOpenOption.WRITE)) {
                java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(contenido); while (buffer.hasRemaining()) canal.write(buffer); canal.force(true);
            }
            publicar(temporal, finalSql, hash);
            publicar(temporalReporte, finalReporte, hashArchivo(temporalReporte));
            almacen.registrarExportacion(id, hash, finalSql.getFileName().toString());
            return new Resultado(finalSql, finalReporte, reporte);
        } finally {
            Files.deleteIfExists(temporal); if (temporalReporte != null) Files.deleteIfExists(temporalReporte);
        }
    }
    private void cabecera(EsquemaCargaSql.Salida s, long corte) throws IOException {
        s.linea("-- AlarmasASM: carga acumulativa SQL Server 2008 R2. Formato 2; hasta secuencia " + corte + ".");
        s.linea("-- Ejecutar completo en SSMS como lote independiente. No modifica el esquema ni los perfiles.");
        s.linea("-- @ConfirmarCarga=0 prueba y revierte filas; los contadores IDENTITY pueden avanzar.");
        s.linea("USE " + LiteralesSql.identificador(opciones.base) + ";"); s.linea("GO");
        s.linea("IF DB_NAME() COLLATE Latin1_General_BIN2<>" + LiteralesSql.valor(opciones.base) + " COLLATE Latin1_General_BIN2 BEGIN RAISERROR(N'La base actual no coincide con el destino del archivo.',16,1); RETURN; END;");
        s.linea("SET NOCOUNT ON; SET XACT_ABORT ON; SET IMPLICIT_TRANSACTIONS OFF;");
        s.linea("IF @@TRANCOUNT<>0 BEGIN RAISERROR(N'Ejecutar sin otra transaccion abierta.',16,1); RETURN; END;");
        s.linea("DECLARE @ConfirmarCarga bit; SET @ConfirmarCarga=" + (opciones.modo == Modo.APLICAR ? 1 : 0) + ";");
        s.linea("BEGIN TRY"); s.linea("BEGIN TRANSACTION;");
    }
    private static void publicar(Path temporal, Path destino, String esperado) throws Exception {
        if (Files.exists(destino)) {
            if (!Files.isRegularFile(destino) || !esperado.equals(hashArchivo(destino))) throw new IOException("El archivo de exportacion existente tiene otro contenido; no se sobrescribira");
            Files.delete(temporal);
        } else Files.move(temporal, destino, StandardCopyOption.ATOMIC_MOVE);
    }
    private static String hashArchivo(Path archivo) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream entrada = Files.newInputStream(archivo)) {
            byte[] bytes = new byte[8192]; int n; while ((n = entrada.read(bytes)) != -1) digest.update(bytes, 0, n);
        }
        return Model.hex(digest.digest());
    }
    private static final class LimiteSalida extends FilterOutputStream {
        final long maximo; long cantidad;
        LimiteSalida(OutputStream salida, long maximo) { super(salida); this.maximo = maximo; }
        @Override public void write(int valor) throws IOException {
            if (cantidad >= maximo) throw new IOException("El script supera el limite de bytes; no se publicara parcialmente");
            out.write(valor); cantidad++;
        }
        @Override public void write(byte[] bytes, int desde, int cuantos) throws IOException {
            if (cuantos > maximo - cantidad) throw new IOException("El script supera el limite de bytes; no se publicara parcialmente");
            out.write(bytes, desde, cuantos); cantidad += cuantos;
        }
    }
}
