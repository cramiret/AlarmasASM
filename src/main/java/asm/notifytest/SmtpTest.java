package asm.notifytest;

import asm.LocalCredentials;
import com.google.gson.*;
import com.sun.mail.smtp.SMTPTransport;
import jakarta.mail.*;
import jakarta.mail.internet.MimeMessage;
import javax.net.ssl.*;
import java.io.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.cert.*;
import java.util.*;

/** Primero negocia TLS sin AUTH/DATA; luego autentica y, solo en send-one, envia. */
final class SmtpTest {
    interface CredentialsSource {Credentials obtain()throws Exception;}
    interface BeforeSend {void begin()throws Exception;}
    static final class Credentials {final String user,password;Credentials(String user,String password){if(user==null || password==null || user.isEmpty() || password.isEmpty())throw new Settings.Problem("CREDENCIALES_SMTP_VACIAS");this.user=user;this.password=password;}}
    static Credentials console(Settings p)throws Exception {
        String[] configured=LocalCredentials.configured(p.values,"smtp");if(configured!=null)return new Credentials(configured[0],configured[1]);
        String user=System.getenv(p.values.getProperty("smtp.userEnv","ASM_SMTP_USER"));String password=System.getenv(p.values.getProperty("smtp.passwordEnv","ASM_SMTP_PASSWORD"));
        if(user==null || password==null){Console console=System.console();if(console==null)throw new Settings.Problem("USAR_CONSOLA_O_VARIABLES_ASM_SMTP_USER_Y_ASM_SMTP_PASSWORD");
            if(user==null){user=console.readLine("Usuario SMTP [%s]: ",p.from);if(user!=null && user.isEmpty())user=p.from;}
            if(password==null){char[] chars=console.readPassword("Password SMTP (oculta): ");if(chars==null)throw new Settings.Problem("ENTRADA_SMTP_CANCELADA");password=new String(chars);Arrays.fill(chars,'\0');}
        }
        return new Credentials(user,password);
    }
    static Properties transportProperties(Settings settings)throws Exception {
        Properties p=new Properties();p.setProperty("mail.smtp.host",settings.host);p.setProperty("mail.smtp.port",Integer.toString(settings.port));
        p.setProperty("mail.smtp.ssl.checkserveridentity","true");p.setProperty("mail.smtp.ssl.protocols","TLSv1.2");
        if("STARTTLS".equals(settings.tls)){p.setProperty("mail.smtp.starttls.enable","true");p.setProperty("mail.smtp.starttls.required","true");}else p.setProperty("mail.smtp.ssl.enable","true");
        for(String suffix:new String[]{"connectiontimeout","timeout","writetimeout"})p.setProperty("mail.smtp."+suffix,Integer.toString(settings.timeout));
        p.setProperty("mail.smtp.quitwait","false");p.setProperty("mail.smtp.sendpartial","false");p.setProperty("mail.smtp.auth.mechanisms","LOGIN PLAIN");p.setProperty("mail.smtp.localhost","alarmas-asm.local");
        String ca=settings.values.getProperty("smtp.caCertificatePath","").trim();
        if(!ca.isEmpty()) {
            KeyStore store=KeyStore.getInstance(KeyStore.getDefaultType());store.load(null,null);Collection<? extends java.security.cert.Certificate> certificates;
            try(InputStream in=Files.newInputStream(Paths.get(ca))){certificates=CertificateFactory.getInstance("X.509").generateCertificates(in);}
            if(certificates.isEmpty())throw new Settings.Problem("CA_SMTP_VACIA");int index=0;for(java.security.cert.Certificate c:certificates)store.setCertificateEntry("smtp-ca-"+(++index),c);
            TrustManagerFactory trust=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());trust.init(store);SSLContext context=SSLContext.getInstance("TLS");context.init(null,trust.getTrustManagers(),null);p.put("mail.smtp.ssl.socketFactory",context.getSocketFactory());
        }
        return p;
    }
    static SMTPTransport transport(Properties p)throws Exception {return (SMTPTransport)Session.getInstance(p).getTransport("smtp");}
    static void close(SMTPTransport transport,TestReport report) {if(transport!=null)try{transport.close();}catch(MessagingException e){report.data.addProperty("notaCierreSmtp","No se confirmo QUIT; el resultado de DATA se conserva por separado");}}
    static void run(Settings p,JsonObject sendEvent,CredentialsSource source,TestReport report)throws Exception {
        run(p,sendEvent,source,report,()->{});
    }
    static void run(Settings p,JsonObject sendEvent,CredentialsSource source,TestReport report,BeforeSend beforeSend)throws Exception {
        Properties properties=transportProperties(p);properties.setProperty("mail.smtp.auth","false");SMTPTransport probe=null;boolean login=false;
        report.data.addProperty("etapa","SMTP_CONEXION_Y_STARTTLS");report.save();
        try {
            probe=transport(properties);probe.connect(p.host,p.port,null,null);
            if(!probe.isSSL())throw new Settings.Problem("SMTP_TLS_NO_ACTIVO");report.data.addProperty("tlsValidado",true);
            String auth=probe.getExtensionParameter("AUTH");JsonArray methods=new JsonArray();
            if(auth!=null)for(String method:auth.toUpperCase(Locale.ROOT).split("\\s+"))if(Arrays.asList("LOGIN","PLAIN","XOAUTH2","NTLM","CRAM-MD5","DIGEST-MD5").contains(method)){methods.add(method);if(method.equals("LOGIN") || method.equals("PLAIN"))login=true;}
            report.data.add("metodosAuthAnunciados",methods);report.data.addProperty("codigoSmtpConexion",probe.getLastReturnCode());report.save();
        }finally{close(probe,report);}
        if(!login)throw new Settings.Problem("SMTP_NO_ANUNCIA_LOGIN_O_PLAIN_REVISAR_ENDPOINT_O_POLITICA_OAUTH");
        report.data.addProperty("etapa","SMTP_AUTENTICACION");report.save();Credentials credentials=source.obtain();properties.setProperty("mail.smtp.auth","true");SMTPTransport smtp=null;
        try {
            smtp=transport(properties);smtp.connect(p.host,p.port,credentials.user,credentials.password);
            report.data.addProperty("autenticacionCorrecta",true);report.save();
            if(sendEvent==null){report.finish("SMTP_CORRECTO_SIN_ENVIO");return;}
            MimeMessage message=MailView.message(p,sendEvent,report.runId);
            if(message.getAllRecipients().length!=1 || !message.getAllRecipients()[0].toString().equalsIgnoreCase(p.to))throw new Settings.Problem("DESTINATARIO_NO_PERMITIDO");
            report.data.addProperty("eventoId",Settings.nonempty(sendEvent,"eventoId"));report.data.addProperty("etapa","ENVIO_UNICO_SMTP");report.data.addProperty("estado","ENVIANDO");report.save();
            // Ningun reintento automatico: un corte despues de DATA puede dejar entrega indeterminada.
            beforeSend.begin();report.data.addProperty("envioIniciado",true);smtp.sendMessage(message,message.getAllRecipients());
            report.data.addProperty("codigoSmtpAceptacion",smtp.getLastReturnCode());report.data.addProperty("mensajesAceptadosSmtp",1);report.data.addProperty("etapa","ACEPTACION_SMTP");report.finish("ACEPTADO_SMTP");
        }finally{close(smtp,report);}
    }
    static String error(Exception e) {
        if(e instanceof LocalCredentials.Failure)return e.getMessage();
        if(e instanceof Settings.Problem)return e.getMessage();
        for(Throwable t=e;t!=null;t=t.getCause()) {
            String msg=t.getMessage()==null?"":t.getMessage().toLowerCase(Locale.ROOT);
            if(msg.contains("pkix") || msg.contains("certification path"))return "CERTIFICADO_SMTP_NO_CONFIABLE: solicitar CA SMTP; la CA de Elastic no se utiliza";
            if(msg.contains("identity") || msg.contains("subject alternative") || msg.contains("no name matching"))return "NOMBRE_CERTIFICADO_SMTP_NO_COINCIDE";
            if(msg.contains("starttls") && msg.contains("required"))return "SERVIDOR_NO_OFRECE_STARTTLS_OBLIGATORIO";
            if(msg.contains("protocol_version") || msg.contains("protocol version") || msg.contains("no appropriate protocol"))return "SMTP_TLS_1_2_NO_COMPATIBLE";
            if(t instanceof java.net.UnknownHostException)return "HOST_SMTP_NO_RESUELTO";
            if(t instanceof java.net.ConnectException)return "NO_SE_PUDO_ABRIR_CONEXION_SMTP";
            if(t instanceof java.net.SocketTimeoutException)return "TIEMPO_DE_ESPERA_AGOTADO";
        }
        if(e instanceof AuthenticationFailedException)return "AUTENTICACION_SMTP_RECHAZADA_REVISAR_CREDENCIALES_Y_POLITICA_SMTP_AUTH";
        if(e instanceof SendFailedException)return "ENVIO_SMTP_RECHAZADO_O_INCOMPLETO";
        return "ERROR_"+e.getClass().getSimpleName()+": revisar etapa y conectividad; no se guardan respuestas ni credenciales SMTP";
    }
}
