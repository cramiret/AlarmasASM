package asm;

import com.google.gson.*;
import java.net.URL;
import java.time.Instant;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import javax.net.ssl.SSLContext;

/** Compatibilidad de los prototipos anteriores; la lectura reside en el paquete nuevo. */
public final class ElasticWindowReader {
    interface Consumer { void accept(JsonObject hit) throws Exception; }
    interface Transport {
        ElasticConnectionTest.Reply request(URL node, String path, String method, JsonObject body) throws Exception;
    }

    private final net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader delegate;

    public ElasticWindowReader(Properties p, String user, String password, SSLContext ssl) {
        this(p, (node, path, method, body) -> ElasticConnectionTest.request(new URL(node, path), method,
                body == null ? null : new Gson().toJson(body), user, password, ssl,
                ElasticConnectionTest.positive(p, "connect.timeoutMs", 5000),
                ElasticConnectionTest.positive(p, "read.timeoutMs", 60000), 16 * 1024 * 1024));
    }

    ElasticWindowReader(Properties p, Transport transport) {
        delegate = new net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader(p,
                (node, path, method, body) -> {
                    ElasticConnectionTest.Reply reply = transport.request(node, path, method, body);
                    if (reply.status != 200) {
                        throw new IllegalArgumentException("ELASTIC_HTTP_" + reply.status
                                + " en " + method + " " + path.split("\\?")[0]);
                    }
                    return ElasticConnectionTest.object(reply.body);
                });
    }

    JsonObject stats() { return delegate.stats(); }

    public static final class Stopped extends IllegalArgumentException {
        Stopped() { super("Duracion de la prueba finalizada; ventana no confirmada"); }
    }

    public void read(Instant from, Instant until, Consumer consumer) throws Exception {
        read(from, until, consumer, () -> true);
    }

    public void read(Instant from, Instant until, Consumer consumer, BooleanSupplier running) throws Exception {
        try {
            delegate.read(from, until, consumer::accept, running);
        } catch (net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader.Stopped stopped) {
            throw new Stopped();
        }
    }

    static String safe(Exception e) {
        return net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader.safe(e);
    }
}
