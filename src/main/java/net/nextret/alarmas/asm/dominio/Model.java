package net.nextret.alarmas.asm.dominio;

import com.google.gson.JsonObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

/** Tipos del motor aprobado; conservan los campos y la identidad de los prototipos. */
public final class Model {
    private Model() {}
    /** Resultado normalizado de un paso y evidencia original recibida. */
    public static final class Event {
        public String index, documentId, resultId, technology, testName, stepName, robotName;
        public String errorText, aiClass, aiReason, key;
        public int client, test, step, robot, error;
        public Integer group;
        public Instant time;
        public boolean ok;
        public JsonObject source;
        public String alarmKey() { return client + ":" + technology + ":" + test + ":" + step; }
    }
    /** Umbrales de fallo y recuperacion; inmutables durante una evaluacion. */
    public static final class Policy {
        public final int down, up;
        public final boolean alwaysWarning;
        public Policy(int down, int up, boolean alwaysWarning) {
            if (down < 1 || up < 1) throw new IllegalArgumentException("Tolerancias deben ser >= 1");
            this.down=down; this.up=up; this.alwaysWarning=alwaysWarning;
        }
    }
    /** Estado de incidencia que el motor copia antes de actualizar sus contadores. */
    public static final class Alarm {
        public int id, counter;
        /** UP consecutivos solo en memoria; no corresponde a ninguna columna SQL. */
        public transient int recoveryCounter;
        public boolean recovering;
        public String state;
        public Instant start, last, down, up;
        public Event failure;
        public Alarm copy() {
            Alarm a=new Alarm(); a.id=id; a.counter=counter; a.recovering=recovering; a.recoveryCounter=recoveryCounter;
            a.state=state; a.start=start; a.last=last; a.down=down; a.up=up; a.failure=failure; return a;
        }
    }
    /** Salida del motor; el almacenamiento aplica la actualizacion o el cierre. */
    public static final class Decision {
        public final Alarm alarm;
        public final boolean close;
        public final String event;
        public Decision(Alarm alarm, boolean close, String event) { this.alarm=alarm; this.close=close; this.event=event; }
    }
    public static byte[] digest(String... values) {
        try {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(bytes);
            for (String v:values) { byte[] b=v.getBytes(StandardCharsets.UTF_8); out.writeInt(b.length); out.write(b); }
            return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    public static String hex(byte[] bytes) {
        StringBuilder s=new StringBuilder(); for(byte b:bytes) s.append(String.format("%02x", b & 255)); return s.toString();
    }
}
