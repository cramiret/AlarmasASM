package net.nextret.alarmas.asm.persistencia.archivos;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.zip.CRC32;

/** Indice derivado reconstruible: 256 particiones, sin mantener todos los recibos en RAM. */
final class IndiceRecibos {
    private static final int REGISTRO = 44;
    private final Path carpeta;
    private final long[] longitudes = new long[256];
    private final Map<String, Long> cache = new LinkedHashMap<String, Long>(128, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Long> entrada) { return size() > 1024; }
    };
    IndiceRecibos(Path estado) throws IOException {
        carpeta = estado.resolve("indice-recibos"); Files.createDirectories(carpeta);
        try (DirectoryStream<Path> entradas = Files.newDirectoryStream(carpeta)) {
            for (Path ruta : entradas) {
                if (!ruta.getFileName().toString().matches("[0-9a-f]{2}\\.idx") || !Files.isRegularFile(ruta))
                    throw new IOException("Archivo ajeno en el indice derivado");
                Files.delete(ruta);
            }
        }
    }
    private static byte[] bytes(String clave) {
        if (clave == null || !clave.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Huella de recibo invalida");
        byte[] bytes = new byte[32];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) Integer.parseInt(clave.substring(i * 2, i * 2 + 2), 16);
        return bytes;
    }
    long buscar(String clave) throws IOException {
        Long anterior = cache.get(clave); if (anterior != null) return anterior;
        byte[] buscado = bytes(clave); Path ruta = carpeta.resolve(clave.substring(0, 2) + ".idx");
        long esperado = longitudes[buscado[0] & 255];
        if (!Files.exists(ruta)) {
            if (esperado != 0) throw new IOException("Falta una particion de recibos; reabrir para reconstruir");
            return -1;
        }
        try (FileChannel canal = FileChannel.open(ruta, StandardOpenOption.READ)) {
            if (canal.size() != esperado || canal.size() % REGISTRO != 0) throw new IOException("Indice derivado incompleto; reabrir el almacen");
            ByteBuffer lote = ByteBuffer.allocate(REGISTRO * 256);
            for (long posicion = 0; posicion < canal.size();) {
                lote.clear(); lote.limit((int) Math.min(lote.capacity(), canal.size() - posicion));
                DiarioEstadoLocal.leerCompleto(canal, lote, posicion); lote.flip();
                while (lote.hasRemaining()) {
                    int inicio = lote.position(); byte[] huella = new byte[32]; lote.get(huella);
                    long registro = lote.getLong(); int checksum = lote.getInt();
                    CRC32 crc = new CRC32(); crc.update(lote.array(), inicio, 40);
                    if (checksum != (int) crc.getValue()) throw new IOException("Indice derivado corrupto; reabrir el almacen");
                    if (Arrays.equals(huella, buscado)) { cache.put(clave, registro); return registro; }
                }
                posicion += lote.limit();
            }
        }
        return -1;
    }
    void agregar(String clave, long posicion) throws IOException {
        ByteBuffer registro = ByteBuffer.allocate(REGISTRO); registro.put(bytes(clave)).putLong(posicion);
        CRC32 crc = new CRC32(); crc.update(registro.array(), 0, 40); registro.putInt((int) crc.getValue()); registro.flip();
        Path ruta = carpeta.resolve(clave.substring(0, 2) + ".idx");
        try (FileChannel canal = FileChannel.open(ruta, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            int particion = Integer.parseInt(clave.substring(0, 2), 16);
            if (canal.size() != longitudes[particion]) throw new IOException("Indice derivado alterado; reabrir el almacen");
            DiarioEstadoLocal.escribir(canal, registro, canal.size());
            longitudes[particion] += REGISTRO;
        }
        cache.put(clave, posicion);
    }
    int elementosEnCache() { return cache.size(); }
}
