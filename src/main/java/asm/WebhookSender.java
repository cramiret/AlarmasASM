package asm;
import com.google.gson.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

public final class WebhookSender implements NotificationSender {
    private final Properties p;
    public WebhookSender(Properties p) {this.p=p;}
    public int send(Notification n) throws Exception {
        JsonObject c=n.settings(); URL url=new URL(Notification.required(c,"url"));
        boolean http="http".equals(url.getProtocol());
        if((!http && !"https".equals(url.getProtocol())) || (http && !Boolean.parseBoolean(p.getProperty("webhook.allowHttp","false"))) || url.getUserInfo()!=null)
            throw new Failure("WEBHOOK_URL_NO_PERMITIDA",null);
        byte[] data=n.payload.getBytes(StandardCharsets.UTF_8);
        if(data.length>Notification.positive(p,"webhook.maxPayloadBytes",1048576)) throw new Failure("WEBHOOK_PAYLOAD_EXCESIVO",null);
        HttpURLConnection connection=(HttpURLConnection)url.openConnection();
        try {
            connection.setConnectTimeout(Notification.positive(p,"notifications.connectTimeoutMs",10000));
            connection.setReadTimeout(Notification.positive(p,"notifications.readTimeoutMs",15000));
            connection.setInstanceFollowRedirects(false); connection.setRequestMethod("POST"); connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type","application/json; charset=UTF-8");
            connection.setRequestProperty("Idempotency-Key",Notification.header(n.id));
            String authEnv=OfflineReader.optional(c,"authorizationEnv");
            if(authEnv!=null) {
                String secret=System.getenv(authEnv);
                if(secret==null || secret.isEmpty()) throw new Failure("WEBHOOK_CREDENCIAL_AUSENTE",null);
                connection.setRequestProperty("Authorization",Notification.header(secret));
            }
            connection.setFixedLengthStreamingMode(data.length);
            try(OutputStream out=connection.getOutputStream()) {out.write(data);}
            int status=connection.getResponseCode();
            if(status<200 || status>=300) throw new Failure("WEBHOOK_HTTP_RECHAZADO",status);
            return status;
        } finally {connection.disconnect();}
    }
}
