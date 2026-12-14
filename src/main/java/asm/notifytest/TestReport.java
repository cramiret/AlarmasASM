package asm.notifytest;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import jakarta.mail.internet.MimeMessage;

final class TestReport {
    final Path directory;final JsonObject data=new JsonObject();final String runId=UUID.randomUUID().toString();
    TestReport(Settings settings,String mode)throws Exception {
        Path root=Paths.get(settings.values.getProperty("test.reportDirectory","resultados-notificaciones")).toAbsolutePath();Files.createDirectories(root);
        directory=Files.createTempDirectory(root,mode+"_"+Instant.now().toString().replaceAll("[^0-9]","")+"_");
        data.addProperty("ejecucionPruebaId",runId);data.addProperty("modo",mode);data.addProperty("inicioUtc",Instant.now().toString());data.addProperty("estado","INICIANDO");
        data.addProperty("zonaLocal",settings.zone.getId());data.addProperty("javaVersion",System.getProperty("java.version"));data.addProperty("sistemaOperativo",System.getProperty("os.name"));
        data.addProperty("accesoSql",false);data.addProperty("accesoElastic",false);data.addProperty("mensajesAceptadosSmtp",0);
        data.addProperty("smtpHost",settings.host);data.addProperty("smtpPort",settings.port);data.addProperty("tlsConfigurado",settings.tls);data.addProperty("remitente",settings.from);data.addProperty("destinatarioUnico",settings.to);save();
    }
    void finish(String state)throws Exception {data.addProperty("estado",state);data.addProperty("finUtc",Instant.now().toString());save();}
    static void write(Path target,String content)throws Exception {
        Files.createDirectories(target.toAbsolutePath().getParent());Path tmp=Files.createTempFile(target.toAbsolutePath().getParent(),"asm-",".tmp");
        try{Files.write(tmp,content.getBytes(StandardCharsets.UTF_8));try{Files.move(tmp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,target,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(tmp);}
    }
    void previews(Settings p,JsonArray events)throws Exception {
        JsonArray links=new JsonArray();int index=0;
        for(JsonElement item:events){JsonObject event=item.getAsJsonObject();String name=String.format(Locale.ROOT,"correo-%02d",++index);MimeMessage msg=MailView.message(p,event,runId);
            try(java.io.OutputStream out=Files.newOutputStream(directory.resolve(name+".eml"))){msg.writeTo(out);}
            write(directory.resolve(name+".html"),MailView.html(p,event));write(directory.resolve(name+".json"),Settings.JSON.toJson(event));JsonObject link=new JsonObject();link.addProperty("archivo",name+".html");link.addProperty("asunto",MailView.subject(event));links.add(link);
        }
        data.add("vistasPrevias",links);save();
    }
    void save()throws Exception {
        write(directory.resolve("resumen-notificaciones.json"),Settings.JSON.toJson(data));
        StringBuilder h=new StringBuilder("<!doctype html><html lang='es'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Prueba de notificaciones ASM</title><body style='font:15px Arial,sans-serif;margin:32px;color:#22344b'><h1>Prueba de notificaciones ASM</h1><p>");
        h.append(Settings.escape(Settings.text(data,"estado"))).append("</p><p>Zona local: ").append(Settings.escape(Settings.text(data,"zonaLocal"))).append(". Sin acceso a SQL ni Elastic.</p>");
        JsonArray links=data.getAsJsonArray("vistasPrevias");if(links!=null){h.append("<h2>Correos de prueba</h2><ul>");for(JsonElement item:links){JsonObject link=item.getAsJsonObject();h.append("<li><a href='").append(Settings.escape(Settings.text(link,"archivo"))).append("'>").append(Settings.escape(Settings.text(link,"asunto"))).append("</a></li>");}h.append("</ul>");}
        h.append("<p>ACEPTADO_SMTP confirma aceptación técnica; la llegada a la bandeja debe comprobarse con el destinatario.</p><pre style='white-space:pre-wrap;overflow-wrap:anywhere;background:#f2f5f9;padding:20px'>").append(Settings.escape(Settings.JSON.toJson(data))).append("</pre></body></html>");write(directory.resolve("resumen-notificaciones.html"),h.toString());
    }
}
