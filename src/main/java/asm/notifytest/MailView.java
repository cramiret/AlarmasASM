package asm.notifytest;

import com.google.gson.*;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** La identidad tecnica queda en JSON/cabeceras, fuera del contenido visible. */
public final class MailView {
    private MailView() {}
    static String date(String raw,ZoneId zone) {
        Instant instant=Instant.parse(raw);ZonedDateTime local=instant.atZone(zone);
        return raw+" ("+DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(local)+" Local Time; "+zone.getId()+" "+local.getOffset()+")";
    }
    static LinkedHashMap<String,String> fields(Settings p,JsonObject event) {
        LinkedHashMap<String,String> rows=new LinkedHashMap<String,String>();
        rows.put("Remitente",p.from);rows.put("Destinatario",p.to);
        rows.put("Referencia de prueba",Settings.text(event,"referenciaIncidenciaPrueba")+" (sin ID de incidencia SQL)");
        rows.put("Cliente / entorno",Settings.text(event,"idCliente")+" / "+Settings.text(event,"entorno"));
        rows.put("Tour",Settings.text(event,"idTest")+" — "+Settings.text(event,"nombreTest"));
        String step=Settings.text(event,"nombrePaso");rows.put("Paso",Settings.text(event,"idPaso")+" — "+(step.isEmpty()?"Nombre no disponible en el reporte":step));
        rows.put("Robot",Settings.text(event,"idRobot")+" — "+Settings.text(event,"nombreRobot"));
        rows.put("Cambio de estado",Settings.text(event,"estadoAnterior")+" → "+Settings.text(event,"estadoNuevo"));
        rows.put("Inicio de incidencia UTC",date(Settings.nonempty(event,"fechaInicioIncidenciaUtc"),p.zone));
        rows.put("Fecha del "+Settings.text(event,"tipoEvento")+" UTC",date(Settings.nonempty(event,"fechaResultadoUtc"),p.zone));
        rows.put("Ejecuciones consecutivas al evento",Settings.text(event,"ejecucionesConsecutivas"));
        JsonObject context=event.getAsJsonObject("contextoReporte");if(context!=null){rows.put("Estado / contador al final del reporte",Settings.text(context,"estadoFinal")+" / "+Settings.text(context,"contadorFinal"));String closed=Settings.text(context,"fechaCierreObservadaUtc");if(!closed.isEmpty())rows.put("Recuperación posterior UTC",date(closed,p.zone));String until=Settings.text(context,"hastaUtcExclusiva");if(!until.isEmpty())rows.put("Fin de ventana del reporte UTC",date(until,p.zone));}
        rows.put("Código de error",Settings.text(event,"codigoError"));
        String ai=Settings.text(event,"claseErrorIA");rows.put("Clase IA",ai.isEmpty()?"No disponible":ai);
        return rows;
    }
    static String subject(JsonObject event){return Settings.header("[PRUEBA ASM]["+Settings.text(event,"tipoEvento")+"] "+Settings.nonempty(event,"nombreTest"));}
    static String plain(Settings p,JsonObject event) {
        StringBuilder b=new StringBuilder("PRUEBA — Reproducción de resultados históricos. No representa una incidencia nueva.\n\n");
        for(Map.Entry<String,String> row:fields(p,event).entrySet())b.append(row.getKey()).append(": ").append(row.getValue()).append('\n');
        return b.append("\nError al evento:\n").append(Settings.text(event,"errorOriginal")).append("\n\nRazonamiento IA:\n").append(Settings.text(event,"razonamientoIA")).append("\n\nEl contador al evento y el contador final corresponden a momentos distintos.\n").toString();
    }
    static String html(Settings p,JsonObject event) {
        StringBuilder b=new StringBuilder("<!doctype html><html lang='es'><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Correo ASM de prueba</title></head><body style='background:#f2f5f9;color:#22344b;font:15px Arial,sans-serif;margin:24px'><article style='background:white;max-width:1000px;margin:auto;border:1px solid #d8e0eb'><header style='padding:20px;background:#173251;color:white'><h2 style='font-size:19px;margin:0'>");
        b.append(Settings.escape(subject(event))).append("</h2></header><section style='padding:24px'><p style='background:#fff0c2;padding:16px'>PRUEBA: reproducción de resultados históricos. Las fechas originales y locales se muestran juntas.</p><table style='border-collapse:collapse;width:100%'>");
        for(Map.Entry<String,String> row:fields(p,event).entrySet())b.append("<tr><th style='padding:10px;text-align:left;vertical-align:top;border-bottom:1px solid #e4eaf2'>").append(Settings.escape(row.getKey())).append("</th><td style='padding:10px;border-bottom:1px solid #e4eaf2'>").append(Settings.escape(row.getValue())).append("</td></tr>");
        b.append("</table>");
        for(String[] row:new String[][]{{"Error al evento","errorOriginal"},{"Razonamiento IA","razonamientoIA"}})b.append("<h3>").append(row[0]).append("</h3><pre style='white-space:pre-wrap;overflow-wrap:anywhere;background:#f5f7fa;padding:16px'>").append(Settings.escape(Settings.text(event,row[1]))).append("</pre>");
        return b.append("<p>El contador al evento y el contador final corresponden a momentos distintos.</p></section></article></body></html>").toString();
    }
    static MimeMessage message(Settings p,JsonObject event,String runId)throws Exception {
        MimeMessage msg=new MimeMessage(Session.getInstance(new Properties()));
        msg.setFrom(new InternetAddress(p.from,true));msg.setRecipient(Message.RecipientType.TO,new InternetAddress(p.to,true));msg.setSubject(subject(event),"UTF-8");
        MimeBodyPart plain=new MimeBodyPart();plain.setText(plain(p,event),"UTF-8");MimeBodyPart html=new MimeBodyPart();html.setContent(html(p,event),"text/html; charset=UTF-8");
        MimeMultipart alternatives=new MimeMultipart("alternative");alternatives.addBodyPart(plain);alternatives.addBodyPart(html);msg.setContent(alternatives);
        msg.setSentDate(new Date());msg.saveChanges();msg.setHeader("Message-ID","<"+Settings.nonempty(event,"eventoId")+"."+UUID.fromString(runId)+"@alarmas-asm.local>");
        msg.setHeader("X-ASM-Event-ID",Settings.nonempty(event,"eventoId"));msg.setHeader("X-ASM-Test","historical-replay");return msg;
    }
}
