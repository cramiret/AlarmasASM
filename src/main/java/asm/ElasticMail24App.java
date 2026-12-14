package asm;

import asm.notifytest.MailBatchService;
import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Properties;

/** Una lectura historica configurable seguida de correos DOWN; sin SQL ni bucle. */
public final class ElasticMail24App {
    private ElasticMail24App() {}
    public static void main(String[] args) {
        Path directory=null;int exit=0;
        try {
            if(args.length<2 || args.length>3 || !(args[0].equals("query-send") || args[0].equals("resume-send") || args[0].equals("configure-credentials")) || (args.length==3 && !args[0].equals("query-send")))throw new IllegalArgumentException("Uso: java -jar alarmas-asm-elastic-mail.jar query-send|resume-send|configure-credentials config/elastic-mail.local.properties [horas de 1 a 100]");
            if(args[0].equals("configure-credentials")){LocalCredentials.configure(Paths.get(args[1]));return;}
            Properties p=new Properties();try(Reader in=Files.newBufferedReader(Paths.get(args[1]),StandardCharsets.UTF_8)){p.load(in);}JsonObject report;
            if(args[0].equals("query-send")) {
                int hours=LookbackHours.prompt(p,args.length==3?args[2]:null);p.setProperty("report.hours",Integer.toString(hours));
                System.out.println("Consultando Last "+hours+"h: itnow-asm, MASM, tour contiene BETA_ o robot contiene Beta. Sin SQL.");
                try{report=ElasticBetaMailSource.read(p);}catch(Exception early){JsonObject fail=new JsonObject();fail.addProperty("estadoEjecucion","FALLIDA");fail.addProperty("lecturaCompleta",false);fail.addProperty("error",MailBatchService.safeError(early));fail.addProperty("nota","No se completaron las comprobaciones previas; no se consultaron incidencias ni se enviaron correos.");directory=ElasticBetaMailSource.save(p,fail);throw early;}
                directory=ElasticBetaMailSource.save(p,report);System.out.println("Incidencias: "+directory.resolve("incidencias.html"));MailBatchService.remember(p,directory);
            }else {Path path=MailBatchService.latest(p);directory=path.getParent();report=MailBatchService.readReport(path);System.out.println("Reanudando SOLO envios del reporte guardado, sin consultar Elastic: "+path);}
            MailBatchService.prepare(p,report,directory);System.out.println("Reporte de envios: "+directory.resolve("resumen-envios.html"));
            System.out.println("Se enviara un correo por incidencia DOWN. Los recibos locales omiten eventos ya aceptados para este remitente/destinatario.");
            if(!MailBatchService.send(p,report,directory))exit=2;
        }catch(Exception e){exit=1;System.err.println(e instanceof LookbackHours.RangeError?e.getMessage():MailBatchService.safeError(e));if(directory!=null)try{MailBatchService.failed(directory,e);}catch(Exception ignored){System.err.println("No se pudo guardar el resumen de fallo; revisar permisos de carpeta.");}}
        if(exit!=0)System.exit(exit);
    }
}
