package net.nextret.alarmas.asm.persistencia.archivos;

import com.google.gson.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.CRC32;
import net.nextret.alarmas.asm.dominio.Model;

/** Diario confirmado por un control atomico. Solo para uso de AlmacenEstadoLocal. */
final class DiarioEstadoLocal implements AutoCloseable {
    interface Visitante { void visitar(long posicion, JsonObject transaccion) throws Exception; }
    interface Interrupcion { void punto(String nombre) throws IOException; }
    static final Interrupcion SIN_INTERRUPCION = nombre -> {};
    private static final int MAGIC = 0x41534d31, CABECERA = 20;
    private static final long FIN = 0x434f4d4d49545445L;
    private final Path carpeta, control;
    private final FileChannel bloqueoCanal, archivo;
    private final FileLock bloqueo;
    private final long maxBytes;
    private final int maxTransaccion;
    private final Interrupcion interrupcion;
    private JsonObject datos;
    private boolean averiado;

    DiarioEstadoLocal(Path carpeta, JsonObject identidad, long maxBytes, int maxTransaccion,
                      Interrupcion interrupcion) throws Exception {
        this.carpeta = carpeta.toAbsolutePath();
        this.control = this.carpeta.resolve("control.json");
        this.maxBytes = maxBytes;
        this.maxTransaccion = maxTransaccion;
        this.interrupcion = interrupcion;
        Files.createDirectories(this.carpeta);
        FileChannel canal = FileChannel.open(this.carpeta.resolve("estado.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock reserva;
        try {
            reserva = canal.tryLock();
            if (reserva == null) throw new IOException("La carpeta de estado ya esta en uso");
        } catch (Exception | Error e) {
            try { canal.close(); } catch (IOException cierre) { e.addSuppressed(cierre); }
            if (e instanceof Error) throw (Error) e;
            throw new IOException("La carpeta de estado ya esta en uso", e);
        }
        bloqueoCanal = canal;
        bloqueo = reserva;
        FileChannel diario = null;
        try {
            Path ruta = this.carpeta.resolve("transacciones.bin");
            if (Files.exists(control)) {
                datos = leerControl(control);
                if (datos.get("version").getAsInt() != 1 || !identidad.equals(datos.getAsJsonObject("identidad")))
                    throw new IOException("Formato u origen/filtros/tolerancias/destino incompatibles");
                if (!Files.isRegularFile(ruta)) throw new IOException("Falta el diario de un estado existente");
            } else {
                // No confundir un estado perdido/corrupto con una carpeta nueva.
                try (DirectoryStream<Path> entradas = Files.newDirectoryStream(this.carpeta)) {
                    for (Path entrada : entradas) {
                        String nombre = entrada.getFileName().toString();
                        if (nombre.equals("estado.lock") || nombre.equals(".gitkeep") || nombre.equals("config.properties")
                                || nombre.startsWith("control-temporal-")) continue;
                        if (nombre.equals("transacciones.bin") && Files.size(entrada) == 0) continue;
                        throw new IOException("Carpeta no vacia sin control valido; no se reiniciara el estado");
                    }
                }
                datos = new JsonObject();
                datos.addProperty("version", 1);
                datos.addProperty("estadoId", UUID.randomUUID().toString());
                datos.add("identidad", identidad.deepCopy());
                datos.addProperty("secuencia", 0);
                datos.addProperty("longitud", 0);
                datos.addProperty("ultimoHash", "");
            }
            diario = FileChannel.open(ruta, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
            archivo = diario;
            if (!Files.exists(control)) { archivo.force(true); guardarControl(datos); }
            verificar();
            // Solo se descarta la cola situada DESPUES del limite confirmado y verificado.
            if (archivo.size() > longitud()) { archivo.truncate(longitud()); archivo.force(true); }
        } catch (Exception | Error e) {
            if (diario != null) try { diario.close(); } catch (IOException cierre) { e.addSuppressed(cierre); }
            try { reserva.release(); } catch (IOException cierre) { e.addSuppressed(cierre); }
            try { canal.close(); } catch (IOException cierre) { e.addSuppressed(cierre); }
            throw e;
        }
    }

    String estadoId() { return datos.get("estadoId").getAsString(); }
    long secuencia() { return datos.get("secuencia").getAsLong(); }
    long longitud() { return datos.get("longitud").getAsLong(); }

    private static byte[] hash(byte[] bytes) throws IOException {
        try { return MessageDigest.getInstance("SHA-256").digest(bytes); }
        catch (Exception e) { throw new IOException("SHA-256 no disponible", e); }
    }

    private static JsonObject leerControl(Path ruta) throws IOException {
        if (Files.size(ruta) > 65536) throw new IOException("Control demasiado grande");
        try {
            JsonObject envoltura = JsonParser.parseString(new String(Files.readAllBytes(ruta), StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject cuerpo = envoltura.getAsJsonObject("datos");
            String esperado = Model.hex(hash(cuerpo.toString().getBytes(StandardCharsets.UTF_8)));
            if (!esperado.equals(envoltura.get("sha256").getAsString())) throw new IOException("Control corrupto");
            if (cuerpo.get("longitud").getAsLong() < 0 || cuerpo.get("secuencia").getAsLong() < 0)
                throw new IOException("Limites de control invalidos");
            return cuerpo;
        } catch (RuntimeException e) { throw new IOException("Control corrupto o incompleto", e); }
    }

    private void guardarControl(JsonObject cuerpo) throws IOException {
        JsonObject envoltura = new JsonObject();
        envoltura.add("datos", cuerpo);
        envoltura.addProperty("sha256", Model.hex(hash(cuerpo.toString().getBytes(StandardCharsets.UTF_8))));
        byte[] contenido = envoltura.toString().getBytes(StandardCharsets.UTF_8);
        if (contenido.length > 65536) throw new IOException("Identidad de estado demasiado grande para el control");
        Path temporal = Files.createTempFile(carpeta, "control-temporal-", ".tmp");
        try {
            try (FileChannel canal = FileChannel.open(temporal, StandardOpenOption.WRITE)) {
                escribir(canal, ByteBuffer.wrap(contenido), 0);
                canal.force(true);
            }
            interrupcion.punto("ANTES_CONTROL");
            Files.move(temporal, control, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            // Java 8 no ofrece fsync de directorio portable para Windows. Se intenta donde existe.
            try (FileChannel directorio = FileChannel.open(carpeta, StandardOpenOption.READ)) { directorio.force(true); }
            catch (AccessDeniedException | UnsupportedOperationException e) { /* NTFS/Windows: depende del SO. */ }
        } finally { Files.deleteIfExists(temporal); }
    }

    long confirmar(JsonObject transaccion) throws IOException {
        if (averiado) throw new IOException("Almacen averiado: cerrar y abrir para recuperar");
        byte[] bytes = transaccion.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxTransaccion) throw new IOException("Transaccion supera el limite configurado");
        long inicio = longitud(), secuencia = Math.addExact(secuencia(), 1);
        long finalArchivo = Math.addExact(inicio, CABECERA + (long) bytes.length + 40);
        if (finalArchivo > maxBytes) throw new IOException("Diario alcanzo su limite; detener y archivar/migrar con el proceso parado");
        ByteBuffer cabecera = ByteBuffer.allocate(CABECERA);
        cabecera.putInt(MAGIC).putLong(secuencia).putInt(bytes.length);
        CRC32 crc = new CRC32(); crc.update(cabecera.array(), 0, 16); cabecera.putInt((int) crc.getValue()); cabecera.flip();
        byte[] sha = hash(bytes);
        try {
            escribir(archivo, cabecera, inicio);
            interrupcion.punto("TRAS_CABECERA");
            escribir(archivo, ByteBuffer.wrap(bytes), inicio + CABECERA);
            interrupcion.punto("TRAS_CONTENIDO");
            ByteBuffer pie = ByteBuffer.allocate(40).put(sha).putLong(FIN); pie.flip();
            escribir(archivo, pie, inicio + CABECERA + bytes.length);
            archivo.force(true);
            interrupcion.punto("TRAS_DIARIO");
            JsonObject nuevo = datos.deepCopy();
            nuevo.addProperty("secuencia", secuencia); nuevo.addProperty("longitud", finalArchivo);
            nuevo.addProperty("ultimoHash", Model.hex(sha));
            guardarControl(nuevo);
            datos = nuevo;
            interrupcion.punto("TRAS_CONTROL");
            return inicio;
        } catch (IOException | RuntimeException e) { averiado = true; throw e; }
        catch (Error e) { averiado = true; throw e; }
    }

    private void verificar() throws Exception {
        if (archivo.size() < longitud()) throw new IOException("Diario confirmado truncado; no se borrara nada");
        final long[] numero = {0}; final String[] ultimo = {""};
        recorrer((posicion, tx) -> { numero[0]++; ultimo[0] = Model.hex(hash(tx.toString().getBytes(StandardCharsets.UTF_8))); });
        if (numero[0] != secuencia() || !ultimo[0].equals(datos.get("ultimoHash").getAsString()))
            throw new IOException("Control y diario no coinciden");
    }

    void recorrer(Visitante visitante) throws Exception {
        long limite = longitud(), posicion = 0, numero = 0;
        while (posicion < limite) {
            Registro registro = leer(posicion, limite, ++numero);
            visitante.visitar(posicion, registro.datos);
            posicion = registro.siguiente;
        }
        if (posicion != limite) throw new IOException("Limite confirmado no coincide con una transaccion");
    }

    JsonObject leer(long posicion) throws IOException { return leer(posicion, longitud(), -1).datos; }

    private Registro leer(long posicion, long limite, long esperado) throws IOException {
        if (posicion < 0 || limite - posicion < CABECERA) throw new IOException("Cabecera confirmada incompleta");
        ByteBuffer cabecera = ByteBuffer.allocate(CABECERA); leerCompleto(archivo, cabecera, posicion); cabecera.flip();
        int magic = cabecera.getInt(); long numero = cabecera.getLong(); int cantidad = cabecera.getInt(); int checksum = cabecera.getInt();
        CRC32 crc = new CRC32(); crc.update(cabecera.array(), 0, 16);
        if (magic != MAGIC || checksum != (int) crc.getValue() || numero < 1 || (esperado > 0 && numero != esperado))
            throw new IOException("Cabecera/secuencia confirmada corrupta");
        if (cantidad < 2 || cantidad > maxTransaccion || limite - posicion - CABECERA - 40 < cantidad)
            throw new IOException("Contenido confirmado incompleto o fuera de limite");
        ByteBuffer contenido = ByteBuffer.allocate(cantidad); leerCompleto(archivo, contenido, posicion + CABECERA);
        ByteBuffer pie = ByteBuffer.allocate(40); leerCompleto(archivo, pie, posicion + CABECERA + cantidad); pie.flip();
        byte[] sha = new byte[32]; pie.get(sha);
        if (!Arrays.equals(sha, hash(contenido.array())) || pie.getLong() != FIN) throw new IOException("Transaccion confirmada corrupta");
        try {
            JsonObject tx = JsonParser.parseString(new String(contenido.array(), StandardCharsets.UTF_8)).getAsJsonObject();
            return new Registro(tx, posicion + CABECERA + cantidad + 40L);
        } catch (RuntimeException e) { throw new IOException("JSON confirmado invalido", e); }
    }

    private static final class Registro {
        final JsonObject datos; final long siguiente;
        Registro(JsonObject datos, long siguiente) { this.datos = datos; this.siguiente = siguiente; }
    }
    static void escribir(FileChannel canal, ByteBuffer bytes, long posicion) throws IOException {
        while (bytes.hasRemaining()) { int n = canal.write(bytes, posicion); if (n <= 0) throw new IOException("Escritura sin progreso"); posicion += n; }
    }
    static void leerCompleto(FileChannel canal, ByteBuffer bytes, long posicion) throws IOException {
        while (bytes.hasRemaining()) { int n = canal.read(bytes, posicion); if (n <= 0) throw new EOFException("Lectura incompleta"); posicion += n; }
    }
    @Override public void close() throws IOException {
        try { archivo.close(); } finally { try { bloqueo.release(); } finally { bloqueoCanal.close(); } }
    }
}
