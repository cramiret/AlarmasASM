package asm;
import com.google.gson.*;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.util.*;

/** SMTP con verificacion de certificado, limites de espera y mensaje UTF-8. */
public final class EmailSender implements NotificationSender {
    private final Properties config;
    public EmailSender(Properties config) {this.config=config;}
    public int send(Notification n) throws Exception {
        JsonObject c=n.settings(); Properties p=new Properties();
        p.setProperty("mail.smtp.host",Notification.header(Notification.required(c,"smtpHost")));
        int port=c.has("smtpPort")?c.get("smtpPort").getAsInt():587;
        if(port<1 || port>65535) throw new Failure("SMTP_PUERTO_INVALIDO",null);
        p.setProperty("mail.smtp.port",Integer.toString(port));
        String tls=Notification.required(c,"tls");
        if("STARTTLS".equals(tls)) {p.setProperty("mail.smtp.starttls.enable","true"); p.setProperty("mail.smtp.starttls.required","true");}
        else if("SSL".equals(tls)) p.setProperty("mail.smtp.ssl.enable","true");
        else if(!"NONE".equals(tls) || !Boolean.parseBoolean(config.getProperty("email.allowPlaintext","false"))) throw new Failure("SMTP_TLS_NO_PERMITIDO",null);
        p.setProperty("mail.smtp.ssl.checkserveridentity","true");
        p.setProperty("mail.smtp.connectiontimeout",Integer.toString(Notification.positive(config,"notifications.connectTimeoutMs",10000)));
        p.setProperty("mail.smtp.timeout",Integer.toString(Notification.positive(config,"notifications.readTimeoutMs",15000)));
        p.setProperty("mail.smtp.writetimeout",Integer.toString(Notification.positive(config,"notifications.writeTimeoutMs",15000)));
        p.setProperty("mail.smtp.sendpartial","false"); p.setProperty("mail.smtp.quitwait","false");
        boolean auth=!c.has("auth") || c.get("auth").getAsBoolean(); p.setProperty("mail.smtp.auth",Boolean.toString(auth));
        String user=null,password=null;
        if(auth) {
            user=System.getenv(Notification.required(c,"usernameEnv")); password=System.getenv(Notification.required(c,"passwordEnv"));
            if(user==null || password==null) throw new Failure("SMTP_CREDENCIALES_AUSENTES",null);
        }
        Session session=Session.getInstance(p); // Sin debug ni logs de conversaciones SMTP.
        MimeMessage msg=new MimeMessage(session) {
            protected void updateMessageID() throws MessagingException {setHeader("Message-ID","<"+n.id+"@alarmas-asm.local>");}
        };
        InternetAddress from=new InternetAddress(Notification.header(Notification.required(c,"from")),true); from.validate(); msg.setFrom(from);
        JsonArray to=c.getAsJsonArray("to"); if(to==null || to.size()==0) throw new Failure("SMTP_SIN_DESTINATARIOS",null);
        List<Address> recipients=new ArrayList<Address>();
        for(JsonElement v:to) {InternetAddress address=new InternetAddress(Notification.header(v.getAsString()),true); address.validate(); recipients.add(address);}
        msg.setRecipients(Message.RecipientType.TO,recipients.toArray(new Address[0]));
        String prefix=OfflineReader.optional(c,"subjectPrefix"); if(prefix==null) prefix="Alarmas ASM";
        if(prefix.length()>100) throw new Failure("SMTP_ASUNTO_EXCESIVO",null);
        msg.setSubject(Notification.header(prefix)+" - "+Notification.header(n.type)+" - Incidencia "+n.incident,"UTF-8");
        msg.setText(new GsonBuilder().setPrettyPrinting().create().toJson(new JsonParser().parse(n.payload)),"UTF-8");
        msg.setSentDate(new Date()); msg.setHeader("X-ASM-Event-ID",Notification.header(n.id)); msg.saveChanges();
        try(Transport transport=session.getTransport("smtp")) {
            transport.connect(p.getProperty("mail.smtp.host"),port,user,password);
            transport.sendMessage(msg,msg.getAllRecipients());
        }
        return 250; // Transport retorna tras la aceptacion SMTP del mensaje.
    }
}
