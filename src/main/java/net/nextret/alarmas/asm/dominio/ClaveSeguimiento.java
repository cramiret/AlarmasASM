package net.nextret.alarmas.asm.dominio;

import java.util.Locale;
import java.util.Objects;

/** Identidad del seguimiento; no cambia al cambiar de robot o de ejecutor. */
public final class ClaveSeguimiento {
    private final int idCliente;
    private final String tecnologia;
    private final int idTest;
    private final int idPaso;

    public ClaveSeguimiento(int idCliente, String tecnologia, int idTest, int idPaso) {
        if (idCliente < 1 || idTest < 1 || idPaso < 1) {
            throw new IllegalArgumentException("Cliente, tour y paso deben ser positivos");
        }
        String normalizada = Objects.requireNonNull(tecnologia, "tecnologia")
                .trim().toUpperCase(Locale.ROOT);
        if (!normalizada.matches("[A-Z][A-Z0-9_]*")) {
            throw new IllegalArgumentException("Tecnologia no valida para un seguimiento");
        }
        this.idCliente = idCliente;
        this.tecnologia = normalizada;
        this.idTest = idTest;
        this.idPaso = idPaso;
    }

    public int getIdCliente() { return idCliente; }
    public String getTecnologia() { return tecnologia; }
    public int getIdTest() { return idTest; }
    public int getIdPaso() { return idPaso; }

    @Override
    public boolean equals(Object otro) {
        if (this == otro) return true;
        if (!(otro instanceof ClaveSeguimiento)) return false;
        ClaveSeguimiento clave = (ClaveSeguimiento) otro;
        return idCliente == clave.idCliente && idTest == clave.idTest
                && idPaso == clave.idPaso && tecnologia.equals(clave.tecnologia);
    }

    @Override
    public int hashCode() {
        return Objects.hash(idCliente, tecnologia, idTest, idPaso);
    }
}
