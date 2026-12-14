package asm;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

/** Reporte incremental: solo resultados confirmados, contadores por ciclo y errores saneados. */
public final class PollRunReport {
    final JsonObject data=new JsonObject();final JsonArray cycles=new JsonArray();final Path directory;
    PollRunReport(Path parent,Instant start) throws Exception {
        Files.createDirectories(parent);directory=Files.createTempDirectory(parent,"masm-beta_"+start.toString().replaceAll("[^0-9]","")+"_");
        data.addProperty("inicioProgramaUtc",start.toString());data.addProperty("estado","INICIANDO");data.addProperty("notificaciones",false);
        data.addProperty("javaVersion",System.getProperty("java.version"));data.addProperty("sistemaOperativo",System.getProperty("os.name"));
        data.addProperty("alcance","itnow-asm / MASM / tour contiene BETA_ o robot contiene Beta");data.addProperty("sourceKey",PeriodicMasmApp.SOURCE);
        data.addProperty("duracionMinutos",120);data.addProperty("intervaloSegundos",120);data.addProperty("solapamientoMinutos",4);data.add("ciclos",cycles);
    }
    void cycle(JsonObject cycle) {cycle.addProperty("numero",cycles.size()+1);cycles.add(cycle);}
    void finish(String state){data.addProperty("estado",state);data.addProperty("finProgramaUtc",Instant.now().toString());}
    void save() throws Exception {
        JsonObject total=new JsonObject();long downloaded=0;int complete=0,observed=0;
        for(JsonElement item:cycles){JsonObject c=item.getAsJsonObject();if(value(c,"estado").startsWith("COMPLETADA"))complete++;if(!"COMPLETADA".equals(value(c,"estado")))observed++;
            JsonObject counts=c.getAsJsonObject("contadores");if(counts!=null)for(Map.Entry<String,JsonElement> e:counts.entrySet())total.addProperty(e.getKey(),(total.has(e.getKey())?total.get(e.getKey()).getAsLong():0)+e.getValue().getAsLong());
            JsonObject reading=c.getAsJsonObject("lectura");if(reading!=null && reading.has("documentosRecibidos"))downloaded+=reading.get("documentosRecibidos").getAsLong();}
        total.addProperty("recibidos",downloaded);total.addProperty("nuevosProcesados",count(total,"APLICADO")+count(total,"SIN_INCIDENCIA"));total.addProperty("ciclosCompletos",complete);total.addProperty("ciclosConObservacionesOFallos",observed);data.add("totales",total);
        data.add("incidenciasObservadas",incidences(cycles));
        atomic(directory.resolve("resumen-ejecucion.json"),new GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(data));
        atomic(directory.resolve("resumen-ejecucion.html"),html(data));
    }
    private static void atomic(Path target,String text) throws Exception {
        Path temporary=Files.createTempFile(target.getParent(),"resumen-",".tmp");
        try {Files.write(temporary,text.getBytes(StandardCharsets.UTF_8));try{Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING);}}
        finally{Files.deleteIfExists(temporary);}
    }
    static String error(Exception e) {
        for(Throwable t=e;t!=null;t=t.getCause()) {
            String msg=t.getMessage()==null?"":t.getMessage().toLowerCase(Locale.ROOT);
            if(msg.contains("pkix") || msg.contains("certification path"))return "CERTIFICADO_NO_CONFIABLE: revisar la CA del servicio que fallo; la CA de Elastic no configura SQL Server.";
            if(msg.contains("protocol version") || msg.contains("selected protocol") || msg.contains("no appropriate protocol"))return "TLS_NO_COMPATIBLE: revisar soporte TLS 1.2 del SQL Server y Java. No se desactiva TLS automaticamente.";
        }
        if(e instanceof SQLException) {
            SQLException s=(SQLException)e;String message=s.getMessage()==null?"":s.getMessage();
            for(String prefix:new String[]{"Esquema incompatible:","IDENTITY ","Falta trigger","Trigger adicional","Otra ejecucion","itnow-asm debe","Hay historico/estado","Faltan nombres","No se pudo reservar","El indice cambio","Colision de huella"})if(message.startsWith(prefix))return message;
            return "ERROR_SQL: SQLState="+s.getSQLState()+"; codigo="+s.getErrorCode()+". Revisar conexion, credenciales, TLS, permisos o esquema; no se registra la password.";
        }
        return ElasticWindowReader.safe(e);
    }
    static String value(JsonObject row,String key){if(row==null)return "";JsonElement v=row.get(key);return v==null||v.isJsonNull()?"":v.getAsString();}
    static String esc(String value){return value==null?"":value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
    static long count(JsonObject c,String key){return c!=null && c.has(key)?c.get(key).getAsLong():0;}
    static JsonArray incidences(JsonArray cycles) {
        Map<String,JsonObject> rows=new LinkedHashMap<String,JsonObject>();
        for(JsonElement cycle:cycles){JsonArray events=cycle.getAsJsonObject().getAsJsonArray("eventos");if(events==null)continue;
            for(JsonElement item:events){JsonObject event=item.getAsJsonObject();String id=value(event,"incidenciaId");JsonObject row=rows.get(id);
                if(row==null){row=new JsonObject();for(String key:new String[]{"incidenciaId","idCliente","idTest","idPaso","nombreTest","nombrePaso"})row.add(key,event.get(key));row.add("primerResultadoObservadoUtc",event.get("fechaResultadoUtc"));rows.put(id,row);}
                row.addProperty("resultadosEnEnsayo",count(row,"resultadosEnEnsayo")+1);
                for(String[] pair:new String[][]{{"nombreRobot","nombreRobot"},{"estadoPosterior","ultimoEstadoObservado"},{"contadorPosterior","ultimoContadorObservado"},{"enRecuperacionPosterior","enRecuperacion"},{"fechaResultadoUtc","ultimoResultadoObservadoUtc"}})row.add(pair[1],event.get(pair[0]));
                if(event.has("incidenciaCerrada") && event.get("incidenciaCerrada").getAsBoolean())row.addProperty("recuperadaEnEnsayo",true);
            }
        }
        JsonArray result=new JsonArray();for(JsonObject row:rows.values())result.add(row);return result;
    }
    static String html(JsonObject report) {
        StringBuilder h=new StringBuilder("<!doctype html><html lang='es'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Ensayo MASM BETA SQL</title><style>");
        h.append("body{margin:0;background:#f3f5f8;color:#182b44;font:15px system-ui,Segoe UI,sans-serif}header{padding:28px 4vw;background:#142b4b;color:white}main{margin:24px 4vw}.table{overflow:auto;background:white}table{border-collapse:collapse;width:100%;font-size:13px}td,th{padding:12px;border-bottom:1px solid #dce4ef;text-align:left;vertical-align:top}th{background:#e7eef7;white-space:nowrap}pre{white-space:pre-wrap;overflow-wrap:anywhere}details{margin:8px 0}summary{cursor:pointer}.note{padding:16px;background:#fff0c5}.cards{display:flex;flex-wrap:wrap;gap:16px}.card{padding:18px;background:white;border:1px solid #dce4ef;border-radius:8px}.card b{display:block;font-size:26px}</style>");
        h.append("<header><h1>Ensayo MASM BETA con SQL Server</h1><p>").append(esc(value(report,"estado"))).append(" · Inicio UTC: ").append(esc(value(report,"inicioProgramaUtc"))).append("</p></header><main><p class='note'>Dos horas desde el arranque del programa; cada dos minutos, sin lecturas simultáneas. Solapamiento real de cuatro minutos desde el checkpoint. Los duplicados no vuelven a cambiar contadores. No se envían notificaciones. Actualiza esta página para ver el avance.</p>");
        if(report.has("error"))h.append("<h2>Diagnóstico</h2><pre>").append(esc(value(report,"error"))).append("</pre>");
        JsonObject total=report.getAsJsonObject("totales");h.append("<div class='cards'>");
        for(String[] p:new String[][]{{"recibidos","Recibidos, incluidas relecturas"},{"nuevosProcesados","Nuevos procesados"},{"DUPLICADO","Duplicados omitidos"},{"INCIDENCIA_NUEVA","Incidencias abiertas"},{"DOWN","Transiciones DOWN"},{"INCIDENCIA_CERRADA","Recuperaciones"}})h.append("<div class='card'><b>").append(count(total,p[0])).append("</b>").append(p[1]).append("</div>");
        h.append("</div><h2>Incidencias observadas en este ensayo</h2><p>Último estado observado por este proceso. Incluye incidencias previas solo si recibieron resultados nuevos durante el ensayo.</p><div class='table'><table><thead><tr><th>ID / tour / paso</th><th>Robot</th><th>Último estado / contador</th><th>Primer / último resultado observado UTC</th><th>Resultados del ensayo</th></tr></thead><tbody>");
        JsonArray incidents=report.getAsJsonArray("incidenciasObservadas");if(incidents!=null)for(JsonElement item:incidents){JsonObject row=item.getAsJsonObject();h.append("<tr><td>").append(esc(value(row,"incidenciaId"))).append(" · ").append(esc(value(row,"nombreTest"))).append("<br>").append(esc(value(row,"nombrePaso"))).append("</td><td>").append(esc(value(row,"nombreRobot"))).append("</td><td>").append(esc(value(row,"ultimoEstadoObservado"))).append(" / ").append(esc(value(row,"ultimoContadorObservado"))).append("</td><td>").append(esc(value(row,"primerResultadoObservadoUtc"))).append("<br>").append(esc(value(row,"ultimoResultadoObservadoUtc"))).append("</td><td>").append(count(row,"resultadosEnEnsayo")).append("</td></tr>");}
        h.append("</tbody></table></div><h2>Lecturas realizadas</h2><div class='table'><table><thead><tr><th>N.º / inicio UTC</th><th>Ventana UTC</th><th>Estado / checkpoint</th><th>Recibidos</th><th>Nuevos</th><th>Duplicados</th><th>WARNING / DOWN / UP</th><th>Tardíos / ambiguos</th><th>Eventos e incidencias</th></tr></thead><tbody>");
        for(JsonElement item:report.getAsJsonArray("ciclos")) {
            JsonObject c=item.getAsJsonObject(),counts=c.getAsJsonObject("contadores"),reading=c.getAsJsonObject("lectura");
            h.append("<tr><td>").append(esc(value(c,"numero"))).append("<br>").append(esc(value(c,"inicioUtc"))).append("</td><td>").append(esc(value(c,"desdeUtc"))).append("<br>→ ").append(esc(value(c,"hastaUtcExclusiva"))).append("</td><td>").append(esc(value(c,"estado"))).append("<br>").append(esc(value(c,"checkpointConfirmadoUtc"))).append("</td><td>").append(count(reading,"documentosRecibidos")).append("</td><td>").append(count(counts,"APLICADO")+count(counts,"SIN_INCIDENCIA")).append("</td><td>").append(count(counts,"DUPLICADO")).append("</td><td>").append(count(counts,"WARNING")).append(" / ").append(count(counts,"DOWN")).append(" / ").append(count(counts,"RECUPERACION")).append("</td><td>").append(count(counts,"TARDIO")).append(" / ").append(count(counts,"AMBIGUO")).append("</td><td>");
            if(c.has("error"))h.append("<pre>").append(esc(value(c,"error"))).append("</pre>");
            JsonArray events=c.getAsJsonArray("eventos");if(events!=null && events.size()>0) {
                h.append("<details><summary>Ver ").append(events.size()).append(" resultados que afectaron incidencias</summary><ol>");
                for(JsonElement event:events){JsonObject e=event.getAsJsonObject();h.append("<li>Incidencia ").append(esc(value(e,"incidenciaId"))).append(" · ").append(esc(value(e,"evento"))).append(" · Tour/paso ").append(esc(value(e,"idTest")+"/"+value(e,"idPaso"))).append(" · ").append(esc(value(e,"nombreTest"))).append("<br>").append(esc(value(e,"nombrePaso"))).append(" · Robot: ").append(esc(value(e,"nombreRobot"))).append("<br>").append(esc(value(e,"estadoAnterior")+" / "+value(e,"contadorAnterior")+" → "+value(e,"estadoPosterior")+" / "+value(e,"contadorPosterior"))).append(" · ").append(esc(value(e,"fechaResultadoUtc"))).append("<br>Error ").append(esc(value(e,"idError"))).append(": ").append(esc(value(e,"errorOriginal"))).append("<br>IA: ").append(esc(value(e,"claseErrorIa"))).append(" · ").append(esc(value(e,"razonamientoIa"))).append("</li>");}
                h.append("</ol></details>");
            }
            h.append("</td></tr>");
        }
        h.append("</tbody></table></div><p>Los nuevos resultados se consolidan por documento. Una ventana fallida puede conservar resultados previos ya confirmados, pero no avanza su checkpoint; se deduplican al reintentar. Los eventos/detalles SQL solo permanecen mientras la incidencia esté activa, conforme al trigger acordado; este HTML conserva la actividad del ensayo.</p><p><a href='resumen-ejecucion.json'>Abrir JSON del ensayo</a></p><details><summary>Validación inicial y configuración</summary><pre>").append(esc(new GsonBuilder().setPrettyPrinting().create().toJson(report.get("validacionSql")))).append("</pre></details></main></html>");return h.toString();
    }
}
