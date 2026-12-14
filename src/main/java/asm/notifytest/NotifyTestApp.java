package asm.notifytest;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Ejecutable separado: un correo por send-one, sin lector Elastic ni JDBC. */
public final class NotifyTestApp {
    private NotifyTestApp() {}
    public static void main(String[] args) {
        TestReport report=null;int code=0;
        try {
            if(args.length!=2 || !Arrays.asList("preview","smtp-check","send-one","webhook-receive","webhook-send").contains(args[0]))throw new Settings.Problem("Uso: java -jar alarmas-asm-notificaciones.jar preview|smtp-check|send-one|webhook-receive|webhook-send config/notificaciones.local.properties");
            Settings p=Settings.load(Paths.get(args[1]));String mode=args[0];
            if(mode.equals("webhook-receive")){receive(p);return;}
            report=new TestReport(p,mode);System.out.println("Reporte: "+report.directory.resolve("resumen-notificaciones.html"));System.out.println("Zona local: "+p.zone.getId());
            JsonArray events=p.samples();report.previews(p,events);JsonObject first=events.get(0).getAsJsonObject();
            if(mode.equals("preview")){report.finish("VISTAS_PREVIAS_SIN_ENVIO");}
            else if(mode.equals("webhook-send")){
                int port=Settings.number(p.values,"webhook.port",8787,1,65535);JsonArray replies=new JsonArray();report.data.add("respuestasWebhook",replies);
                for(int i=0;i<2;i++){replies.add(LocalWebhook.post(port,first,p.timeout));report.save();}
                if(!replies.get(1).getAsJsonObject().get("duplicado").getAsBoolean())throw new Settings.Problem("RECEPTOR_NO_DEDUPLICO_EL_SEGUNDO_EVENTO");report.finish("WEBHOOK_LOCAL_VALIDADO");
            }else {
                if(mode.equals("send-one")){System.out.println("Se enviara UN correo historico DOWN a "+p.to+" desde "+p.from+". Sin reintentos automaticos.");if(!Settings.text(first,"tipoEvento").equals("DOWN"))throw new Settings.Problem("LA_PRIMERA_MUESTRA_DEBE_SER_DOWN");}
                SmtpTest.run(p,mode.equals("send-one")?first:null,()->SmtpTest.console(p),report);
            }
            report.save();System.out.println("Resultado: "+Settings.text(report.data,"estado"));
        }catch(Exception e){code=1;String error=SmtpTest.error(e);System.err.println(error);
            if(report!=null)try{report.data.addProperty("error",error);boolean sending=report.data.has("envioIniciado") && report.data.get("envioIniciado").getAsBoolean();boolean accepted=report.data.get("mensajesAceptadosSmtp").getAsInt()==1;report.finish(accepted?"ACEPTADO_SMTP_CON_ERROR_DE_REPORTE":sending?"ENVIO_NO_CONFIRMADO_REVISAR_BANDEJA_ANTES_DE_REPETIR":"FALLIDA_SIN_ENVIO");}catch(Exception ignored){System.err.println("No se pudo guardar el diagnostico; revisar permisos de la carpeta.");}
        }
        if(code!=0)System.exit(code);
    }
    static void receive(Settings p)throws Exception {
        int port=Settings.number(p.values,"webhook.port",8787,1,65535);Path root=Paths.get(p.values.getProperty("webhook.storageDirectory","resultados-webhook"));
        try(LocalWebhook server=new LocalWebhook(p,port,root)) {
            Thread hook=new Thread(server::close,"asm-cierre-webhook");Runtime.getRuntime().addShutdownHook(hook);server.start();
            System.out.println("Receptor local: http://127.0.0.1:"+server.port()+"/alertas");System.out.println("Reporte: "+root.toAbsolutePath().resolve("resumen-webhook.html"));System.out.println("Ctrl+C para terminar. Este receptor no envia correos.");
            try{int minutes=Settings.number(p.values,"webhook.durationMinutes",0,0,1440);if(minutes==0)new CountDownLatch(1).await();else new CountDownLatch(1).await(minutes,TimeUnit.MINUTES);}finally{try{Runtime.getRuntime().removeShutdownHook(hook);}catch(IllegalStateException shutdown){}}
        }
    }
}
