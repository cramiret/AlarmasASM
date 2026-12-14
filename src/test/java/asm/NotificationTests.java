package asm;

import net.nextret.alarmas.asm.dominio.Model;
import net.nextret.alarmas.asm.procesamiento.Engine;
import net.nextret.alarmas.asm.dominio.Model.*;
import com.google.gson.*;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/** Todos los receptores son sockets efimeros de loopback. No se contacta a terceros. */
public final class NotificationTests {
    static int checks;
    static void check(boolean pass,String name) {checks++; if(!pass) throw new AssertionError(name);}
    static String line(InputStream in) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream(); int b;
        while((b=in.read())!=-1 && b!='\n') if(b!='\r') out.write(b);
        return b==-1 && out.size()==0 ? null : new String(out.toByteArray(),StandardCharsets.UTF_8);
    }
    static void reply(OutputStream out,String text) throws IOException {out.write(text.getBytes(StandardCharsets.US_ASCII)); out.flush();}
    static abstract class LocalServer implements AutoCloseable {
        final ServerSocket server; final Thread worker; volatile Throwable failure;
        LocalServer() throws IOException {
            server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1")); server.setSoTimeout(5000);
            worker=new Thread(()->{try(Socket socket=server.accept()) {socket.setSoTimeout(5000); handle(socket);} catch(Throwable t) {failure=t;}},"asm-loopback-test");
            worker.setDaemon(true);
        }
        abstract void handle(Socket socket) throws Exception;
        void start() {worker.start();}
        public void close() throws Exception {worker.join(6000); server.close(); if(worker.isAlive()) throw new AssertionError("Servidor local no termino"); if(failure!=null) throw new AssertionError(failure);}
    }
    static final class Http extends LocalServer {
        String request,body,idempotency; final int status;
        Http(int status) throws IOException {this.status=status;start();}
        void handle(Socket socket) throws Exception {
            InputStream in=socket.getInputStream(); request=line(in); String l; int length=0;
            while((l=line(in))!=null && !l.isEmpty()) {
                int colon=l.indexOf(':'); if(colon<0) continue;
                String name=l.substring(0,colon),value=l.substring(colon+1).trim();
                if("Content-Length".equalsIgnoreCase(name)) length=Integer.parseInt(value);
                if("Idempotency-Key".equalsIgnoreCase(name)) idempotency=value;
            }
            byte[] data=new byte[length]; new DataInputStream(in).readFully(data); body=new String(data,StandardCharsets.UTF_8);
            reply(socket.getOutputStream(),"HTTP/1.1 "+status+" Test\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
        }
    }
    static final class Smtp extends LocalServer {
        String message; int recipients; boolean reject;
        Smtp(boolean reject) throws IOException {this.reject=reject;start();}
        void handle(Socket socket) throws Exception {
            InputStream in=socket.getInputStream(); OutputStream out=socket.getOutputStream(); reply(out,"220 smtp.test ESMTP\r\n");
            String l;
            while((l=line(in))!=null) {
                if(l.startsWith("EHLO") || l.startsWith("HELO")) reply(out,"250-smtp.test\r\n250 8BITMIME\r\n");
                else if(l.startsWith("MAIL FROM")) reply(out,"250 OK\r\n");
                else if(l.startsWith("RCPT TO")) {recipients++; reply(out,reject?"550 Rejected\r\n":"250 OK\r\n");}
                else if(l.equals("DATA")) {
                    reply(out,"354 Data\r\n"); StringBuilder b=new StringBuilder();
                    while((l=line(in))!=null && !l.equals(".")) b.append(l.startsWith("..")?l.substring(1):l).append("\r\n");
                    message=b.toString(); reply(out,"250 Accepted\r\n");
                } else if(l.equals("QUIT")) {reply(out,"221 Bye\r\n");break;}
                else reply(out,"250 OK\r\n");
            }
        }
    }
    static Notification sample() {
        Event e=OfflineTests.event(1,false); e.key=Model.hex(Model.digest("test","idx","doc")); e.testName="Prueba áé 漢字"; e.stepName="Login"; e.robotName="Robot de prueba";
        e.errorText="Texto original"; e.aiClass="Timeout"; e.aiReason="Motivo IA";
        Decision d=new Engine().evaluate(e,null,new Policy(2,2,false));
        return Notification.create(e,d,null,42);
    }
    public static void main(String[] args) throws Exception {
        Notification n=sample(); Notification again=sample();
        check(n.id.equals(again.id),"Identificador estable");
        check("WARNING".equals(n.type),"Primer warning notificable");
        JsonObject payload=new JsonParser().parse(n.payload).getAsJsonObject();
        check("Prueba áé 漢字".equals(payload.get("nombreTest").getAsString()),"Unicode sin perdida");
        Event fail=OfflineTests.event(1,false), ok=OfflineTests.event(2,true); fail.key="fail"; ok.key="ok";
        Engine engine=new Engine(); Policy policy=new Policy(2,2,false);
        Decision warn=engine.evaluate(fail,null,policy), partial=engine.evaluate(ok,warn.alarm,policy);
        check(Notification.eventType(partial)==null,"No notificar recuperacion parcial");
        ok=OfflineTests.event(3,true); ok.key="ok-final";
        Decision close=engine.evaluate(ok,partial.alarm,policy);
        check("UP".equals(Notification.eventType(close)),"Recuperacion genera UP");
        Notification up=Notification.create(ok,close,partial.alarm,42);
        check(new JsonParser().parse(up.payload).getAsJsonObject().get("estadoNuevo").getAsString().equals("RECUPERADA"),"UP distingue estado final");
        check(!up.id.equals(n.id),"Eventos distintos tienen identidades distintas");
        Properties p=new Properties(); p.setProperty("webhook.allowHttp","true"); p.setProperty("email.allowPlaintext","true");
        p.setProperty("notifications.connectTimeoutMs","2000"); p.setProperty("notifications.readTimeoutMs","2000");
        n.channel="WEBHOOK";
        try(Http server=new Http(204)) {
            n.catalog="{\"url\":\"http://127.0.0.1:"+server.server.getLocalPort()+"/test\"}";
            check(new WebhookSender(p).send(n)==204,"Webhook acepta 204"); server.worker.join(3000);
            check(n.payload.equals(server.body),"Payload HTTP exacto UTF-8");
            check(n.id.equals(server.idempotency),"Clave idempotente en HTTP");
            check("POST /test HTTP/1.1".equals(server.request),"Metodo POST");
        }
        try(Http server=new Http(500)) {
            n.catalog="{\"url\":\"http://127.0.0.1:"+server.server.getLocalPort()+"/test\"}";
            boolean failed=false; try {new WebhookSender(p).send(n);} catch(NotificationSender.Failure ex) {failed=ex.response==500;}
            check(failed,"HTTP500 no se marca aceptado");
        }
        try(Http server=new Http(302)) {
            n.catalog="{\"url\":\"http://127.0.0.1:"+server.server.getLocalPort()+"/test\"}";
            boolean failed=false; try {new WebhookSender(p).send(n);} catch(NotificationSender.Failure ex) {failed=ex.response==302;}
            check(failed,"Redireccion no es aceptacion");
        }
        n.catalog="{\"url\":\"http://127.0.0.1:1/test\"}";
        boolean blocked=false; try {new WebhookSender(new Properties()).send(n);} catch(NotificationSender.Failure ex) {blocked=true;}
        check(blocked,"HTTP sin TLS requiere habilitacion explicita");
        try(Smtp server=new Smtp(false)) {
            n.channel="EMAIL"; n.catalog="{\"smtpHost\":\"127.0.0.1\",\"smtpPort\":"+server.server.getLocalPort()+",\"tls\":\"NONE\",\"auth\":false,\"from\":\"asm@example.invalid\",\"to\":[\"test@example.invalid\"]}";
            check(new EmailSender(p).send(n)==250,"SMTP acepta correo"); server.worker.join(3000);
            MimeMessage msg=new MimeMessage(Session.getInstance(new Properties()),new ByteArrayInputStream(server.message.getBytes(StandardCharsets.UTF_8)));
            check(msg.getSubject().contains("WARNING"),"Asunto indica evento");
            check(msg.getContent().toString().contains("Prueba áé 漢字"),"Cuerpo MIME conserva Unicode");
            check(("<"+n.id+"@alarmas-asm.local>").equals(msg.getMessageID()),"Message-ID estable");
            check(server.recipients==1,"Un destinatario de prueba");
        }
        try(Smtp server=new Smtp(true)) {
            n.catalog="{\"smtpHost\":\"127.0.0.1\",\"smtpPort\":"+server.server.getLocalPort()+",\"tls\":\"NONE\",\"auth\":false,\"from\":\"asm@example.invalid\",\"to\":[\"test@example.invalid\"]}";
            boolean failed=false; try {new EmailSender(p).send(n);} catch(MessagingException ex) {failed=true;}
            check(failed,"SMTP rechaza destinatario sin marcar exito"); server.worker.join(3000);
            check(server.message==null,"No enviar DATA tras rechazo");
        }
        blocked=false; try {new EmailSender(new Properties()).send(n);} catch(NotificationSender.Failure ex) {blocked=true;}
        check(blocked,"SMTP plano requiere habilitacion explicita");
        NotificationDispatcher dispatcher=new NotificationDispatcher(p);
        check(dispatcher.sender("WEBHOOK") instanceof WebhookSender,"Seleccion de webhook");
        check(dispatcher.sender("EMAIL") instanceof EmailSender,"Seleccion de email");
        blocked=false; try {dispatcher.sender("TIVOLI");} catch(NotificationSender.Failure ex) {blocked=true;}
        check(blocked,"Tivoli no ejecuta scripts ni usa otro canal");
        check(dispatcher.retrySeconds(1)==30 && dispatcher.retrySeconds(4)==900,"Esperas de reintento");
        System.out.println("OK: "+checks+" comprobaciones de notificaciones, solo receptores locales. SQL y TLS real pendientes.");
    }
}
