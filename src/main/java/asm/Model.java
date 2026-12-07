package asm;

import com.google.gson.JsonObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

public final class Model {
    private Model() {}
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
    public static final class Policy {
        public final int down, up;
        public final boolean alwaysWarning;
        public Policy(int down, int up, boolean alwaysWarning) {
            if (down < 1 || up < 1) throw new IllegalArgumentException("Tolerancias deben ser >= 1");
            this.down=down; this.up=up; this.alwaysWarning=alwaysWarning;
        }
    }
    public static final class Alarm {
        public int id, counter;
        public boolean recovering;
        public String state;
        public Instant start, last, down, up;
        public Event failure;
        public Alarm copy() {
            Alarm a=new Alarm(); a.id=id; a.counter=counter; a.recovering=recovering;
            a.state=state; a.start=start; a.last=last; a.down=down; a.up=up; a.failure=failure; return a;
        }
    }
    public static final class Decision {
        public final Alarm alarm;
        public final boolean close;
        public final String event;
        Decision(Alarm alarm, boolean close, String event) { this.alarm=alarm; this.close=close; this.event=event; }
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
