package net.nextret.alarmas.asm.exportacion.sql;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Valores SQL Server 2008 R2. Los datos nunca se interpretan como instrucciones SQL. */
public final class LiteralesSql {
    public enum Expresion { AHORA_UTC }
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS", Locale.ROOT).withZone(ZoneOffset.UTC);
    private LiteralesSql() {}

    public static String valor(Object valor) {
        if (valor == null) return "NULL";
        if (valor == Expresion.AHORA_UTC) return "SYSUTCDATETIME()";
        if (valor instanceof String) return texto((String) valor);
        if (valor instanceof Integer || valor instanceof Long) return valor.toString();
        if (valor instanceof Boolean) return (Boolean) valor ? "1" : "0";
        if (valor instanceof Instant) {
            Instant fecha = (Instant) valor;
            int ano = fecha.atOffset(ZoneOffset.UTC).getYear();
            if (ano < 1 || ano > 9999 || fecha.getNano() % 1000000 != 0)
                throw new IllegalArgumentException("Fecha fuera de datetime2(3); no se redondea ni trunca");
            return "CONVERT(datetime2(3),N'" + FECHA.format(fecha) + "',126)";
        }
        throw new IllegalArgumentException("Tipo de literal SQL no admitido");
    }

    /** Longitudes UTF-16 como nvarchar; MAX desde el inicio evita concatenaciones truncadas. */
    private static String texto(String texto) {
        boolean especial = texto.length() > 4000;
        for (int i = 0; i < texto.length(); i++) if (control(texto.charAt(i))) especial = true;
        if (!especial) return "N'" + texto.replace("'", "''") + "'";
        StringBuilder sql = new StringBuilder("CAST(N'' AS nvarchar(max))"), tramo = new StringBuilder();
        for (int i = 0; i < texto.length(); i++) {
            char c = texto.charAt(i);
            if (control(c)) {
                agregarTramo(sql, tramo); sql.append(" + NCHAR(").append((int) c).append(')');
            } else {
                if (tramo.length() >= 2000 && !Character.isLowSurrogate(c)) agregarTramo(sql, tramo);
                tramo.append(c);
            }
        }
        agregarTramo(sql, tramo); return sql.toString();
    }
    private static boolean control(char c) { return Character.isISOControl(c) || c == '\u2028' || c == '\u2029'; }
    private static void agregarTramo(StringBuilder sql, StringBuilder tramo) {
        if (tramo.length() != 0) { sql.append(" + N'").append(tramo.toString().replace("'", "''")).append('\''); tramo.setLength(0); }
    }
    public static String sha256(String hexadecimal) {
        if (hexadecimal == null || !hexadecimal.matches("[0-9a-fA-F]{64}")) throw new IllegalArgumentException("Huella SHA-256 invalida");
        return "0x" + hexadecimal.toLowerCase(Locale.ROOT);
    }
    public static String identificador(String nombre) {
        if (nombre == null || !nombre.matches("[A-Za-z_][A-Za-z0-9_]*")) throw new IllegalArgumentException("Identificador SQL invalido");
        return "[" + nombre + "]";
    }
}
