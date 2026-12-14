package asm.notifytest;

import com.google.gson.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/** Puente del reporte al transporte, con recibos locales independientes de SQL. */
public final class MailBatchService {
    private MailBatchService() {}
    interface Delivery {void send(Settings settings,JsonObject event,TestReport report,SmtpTest.BeforeSend before)throws Exception;}
    interface Delay {void waitBetween()throws Exception;}
    static final class Journal implements AutoCloseable {
        final Path root;final FileChannel channel;final FileLock lock;
        Journal(Path root)throws Exception {
            this.root=root.toAbsolutePath();Files.createDirectories(this.root);channel=FileChannel.open(this.root.resolve("envios.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
            FileLock reserved;try{reserved=channel.tryLock();}catch(OverlappingFileLockException e){reserved=null;}if(reserved==null){channel.close();throw new Settings.Problem("OTRA_EJECUCION_TIENE_RESERVADOS_LOS_ENVIOS");}lock=reserved;
        }
        Path path(Settings settings,JsonObject event)throws Exception {return root.resolve(hash((settings.from+"\n"+settings.to+"\n"+Settings.nonempty(event,"eventoId")).getBytes(StandardCharsets.UTF_8))+".json");}
        JsonObject get(Settings p,JsonObject event)throws Exception {Path target=path(p,event);return Files.exists(target)?Settings.object(target):null;}
        void put(Settings p,JsonObject event,String state,Path report)throws Exception {JsonObject receipt=new JsonObject();receipt.addProperty("estado",state);receipt.addProperty("eventoId",Settings.nonempty(event,"eventoId"));receipt.addProperty("remitente",p.from);receipt.addProperty("destinatario",p.to);receipt.addProperty("actualizadoUtc",Instant.now().toString());receipt.addProperty("reporteIntento",report.toAbsolutePath().toString());TestReport.write(path(p,event),Settings.JSON.toJson(receipt));}
        public void close()throws Exception{try{lock.release();}finally{channel.close();}}
    }
    public static String hash(byte[] bytes)throws Exception {StringBuilder b=new StringBuilder();for(byte n:MessageDigest.getInstance("SHA-256").digest(bytes))b.append(String.format(Locale.ROOT,"%02x",n&255));return b.toString();}
    public static JsonObject readReport(Path path)throws Exception {
        if(Files.size(path)>64*1024*1024)throw new Settings.Problem("REPORTE_LOCAL_SUPERA_64_MIB");try(java.io.Reader r=Files.newBufferedReader(path,StandardCharsets.UTF_8)){return JsonParser.parseReader(r).getAsJsonObject();}
    }
    public static void remember(Properties p,Path directory)throws Exception {Path report=directory.resolve("incidencias.json");JsonObject pointer=new JsonObject();pointer.addProperty("reporte",report.toAbsolutePath().toString());pointer.addProperty("sha256",hash(Files.readAllBytes(report)));TestReport.write(Paths.get(p.getProperty("report.outputDirectory","resultados-elastic-mail")).resolve("ultimo-reporte.json"),Settings.JSON.toJson(pointer));}
    public static Path latest(Properties p)throws Exception {JsonObject pointer=Settings.object(Paths.get(p.getProperty("report.outputDirectory","resultados-elastic-mail")).resolve("ultimo-reporte.json"));Path report=Paths.get(Settings.nonempty(pointer,"reporte"));if(!hash(Files.readAllBytes(report)).equals(Settings.text(pointer,"sha256")))throw new Settings.Problem("EL_REPORTE_GUARDADO_CAMBIO_NO_SE_REANUDA");return report;}
    public static String safeError(Exception e){return SmtpTest.error(e);}
    public static void prepare(Properties values,JsonObject report,Path directory)throws Exception {
        Settings p=new Settings(values);JsonArray events=DownMailPlan.create(report);JsonObject file=new JsonObject();file.addProperty("enviosReales",0);file.addProperty("modo","PRUEBA_REPRODUCCION");file.add("notificaciones",events);TestReport.write(directory.resolve("notificaciones-down.json"),Settings.JSON.toJson(file));
        long hours=java.time.Duration.between(java.time.Instant.parse(report.get("desdeUtc").getAsString()),java.time.Instant.parse(report.get("hastaUtcExclusiva").getAsString())).toHours();
        Properties local=new Properties();local.putAll(values);local.setProperty("test.reportDirectory",directory.resolve("vistas-previas").toString());TestReport preview=new TestReport(new Settings(local),"down-"+hours+"h");preview.previews(p,events);preview.finish("VISTAS_PREVIAS_SIN_ENVIO");
        JsonObject batch=new JsonObject();batch.addProperty("estado","PREPARADA_SIN_ENVIO");batch.addProperty("horasConsultadas",hours);batch.addProperty("incidenciasDown",events.size());batch.addProperty("accesoSql",false);batch.addProperty("reporteIncidencias","incidencias.html");batch.addProperty("vistasPrevias",directory.relativize(preview.directory.resolve("resumen-notificaciones.html")).toString().replace('\\','/'));batch.add("envios",new JsonArray());save(directory,batch);
    }
    public static boolean send(Properties values,JsonObject report,Path directory)throws Exception {
        final SmtpTest.Credentials[] cached={null};SmtpTest.CredentialsSource source=()->{if(cached[0]==null)cached[0]=SmtpTest.console(new Settings(values));return cached[0];};
        int delay=Settings.number(values,"mail.batchDelayMs",2500,2500,60000);
        return send(values,report,directory,(p,e,r,before)->SmtpTest.run(p,e,source,r,before),()->Thread.sleep(delay));
    }
    static boolean send(Properties values,JsonObject report,Path directory,Delivery delivery,Delay delay)throws Exception {
        JsonArray events=DownMailPlan.create(report);Settings settings=new Settings(values);JsonObject batch=Settings.object(directory.resolve("resumen-envios.json"));JsonArray rows=new JsonArray();batch.add("envios",rows);batch.addProperty("estado","EN_EJECUCION");batch.addProperty("aceptadosEstaEjecucion",0);batch.addProperty("omitidosYaAceptados",0);batch.addProperty("requierenRevision",0);save(directory,batch);
        int accepted=0,skipped=0,review=0;boolean interrupted=false,attempted=false;
        try(Journal journal=new Journal(Paths.get(values.getProperty("mail.journalDirectory","historial-envios-mail")))) {
            for(JsonElement item:events) {
                JsonObject event=item.getAsJsonObject(),row=new JsonObject();row.add("eventoId",event.get("eventoId"));row.add("referenciaIncidenciaPrueba",event.get("referenciaIncidenciaPrueba"));row.add("nombreTest",event.get("nombreTest"));rows.add(row);
                JsonObject prior=journal.get(settings,event);
                if(prior!=null && "ACEPTADO_SMTP".equals(Settings.text(prior,"estado"))){row.addProperty("estado","OMITIDO_YA_ACEPTADO_SMTP");skipped++;}
                else if(prior!=null){row.addProperty("estado","REVISAR_ENVIO_PREVIO_INDETERMINADO");review++;}
                else {
                    if(attempted)delay.waitBetween();attempted=true;Properties local=new Properties();local.putAll(values);local.setProperty("test.reportDirectory",directory.resolve("intentos-smtp").toString());TestReport child=new TestReport(new Settings(local),"incidencia-down");JsonArray one=new JsonArray();one.add(event);child.previews(settings,one);row.addProperty("reporte",directory.relativize(child.directory.resolve("resumen-notificaciones.html")).toString().replace('\\','/'));
                    try{delivery.send(settings,event,child,()->journal.put(settings,event,"EN_CURSO",child.directory.resolve("resumen-notificaciones.json")));
                        if(child.data.get("mensajesAceptadosSmtp").getAsInt()!=1)throw new Settings.Problem("TRANSPORTE_NO_CONFIRMO_ACEPTACION");journal.put(settings,event,"ACEPTADO_SMTP",child.directory.resolve("resumen-notificaciones.json"));row.addProperty("estado","ACEPTADO_SMTP");accepted++;
                    }catch(Exception failure){boolean didAccept=child.data.get("mensajesAceptadosSmtp").getAsInt()==1;child.data.addProperty("error",SmtpTest.error(failure));child.finish(didAccept?"ACEPTADO_SMTP_CON_ERROR_POSTERIOR":child.data.has("envioIniciado")?"ENVIO_NO_CONFIRMADO_REVISAR_BANDEJA_ANTES_DE_REPETIR":"FALLIDA_SIN_ENVIO");
                        if(didAccept){journal.put(settings,event,"ACEPTADO_SMTP",child.directory.resolve("resumen-notificaciones.json"));accepted++;row.addProperty("estado","ACEPTADO_SMTP_CON_OBSERVACIONES");}else {row.addProperty("estado",Settings.text(child.data,"estado"));if(journal.get(settings,event)!=null)review++;}row.addProperty("error",SmtpTest.error(failure));interrupted=true;
                    }
                }
                batch.addProperty("aceptadosEstaEjecucion",accepted);batch.addProperty("omitidosYaAceptados",skipped);batch.addProperty("requierenRevision",review);batch.addProperty("pendientesNoIntentados",events.size()-rows.size());save(directory,batch);if(interrupted)break;
            }
        }
        batch.addProperty("estado",interrupted || review>0?"FINALIZADA_CON_OBSERVACIONES":events.size()==0?"SIN_INCIDENCIAS_DOWN":"COMPLETADA");batch.addProperty("finUtc",Instant.now().toString());batch.addProperty("aceptadosEstaEjecucion",accepted);batch.addProperty("omitidosYaAceptados",skipped);batch.addProperty("requierenRevision",review);batch.addProperty("pendientesNoIntentados",events.size()-rows.size());save(directory,batch);return !interrupted && review==0;
    }
    public static void failed(Path directory,Exception error)throws Exception {JsonObject report=new JsonObject();report.addProperty("estado","BLOQUEADA_SIN_NUEVOS_ENVIOS");report.addProperty("error",SmtpTest.error(error));report.addProperty("accesoSql",false);save(directory,report);}
    static void save(Path directory,JsonObject report)throws Exception {
        TestReport.write(directory.resolve("resumen-envios.json"),Settings.JSON.toJson(report));StringBuilder html=new StringBuilder("<!doctype html><html lang='es'><meta charset='utf-8'><title>Elastic MASM BETA · envíos</title><body style='font:15px Arial;margin:32px'><h1>Prueba histórica MASM BETA</h1><p>Horas consultadas: ");html.append(Settings.escape(Settings.text(report,"horasConsultadas"))).append("</p><p><a href='incidencias.html'>Incidencias e historial</a></p>");
        if(report.has("vistasPrevias"))html.append("<p><a href='").append(Settings.escape(Settings.text(report,"vistasPrevias"))).append("'>Vistas previas de correo</a></p>");
        html.append("<p>Sin escrituras SQL. Un correo por incidencia que alcanzó DOWN, incluidas las recuperadas después dentro del tramo. Los mensajes indican el estado final y la recuperación posterior cuando existe.</p><pre style='white-space:pre-wrap;overflow-wrap:anywhere'>").append(Settings.escape(Settings.JSON.toJson(report))).append("</pre><ul>");JsonArray events=report.getAsJsonArray("envios");if(events!=null)for(JsonElement item:events){JsonObject row=item.getAsJsonObject();if(row.has("reporte"))html.append("<li><a href='").append(Settings.escape(Settings.text(row,"reporte"))).append("'>").append(Settings.escape(Settings.text(row,"nombreTest"))).append("</a></li>");}html.append("</ul></body></html>");TestReport.write(directory.resolve("resumen-envios.html"),html.toString());
    }
}
