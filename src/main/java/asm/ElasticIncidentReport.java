package asm;

import net.nextret.alarmas.asm.dominio.Model.*;
import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javax.net.ssl.SSLContext;

/** Prueba aislada de reconstruccion: JSON + HTML, sin dependencias de envio o SQL. */
public final class ElasticIncidentReport {
    private ElasticIncidentReport() {}
    public static void main(String[] args) {
        try {
            if(args.length!=1)throw new IllegalArgumentException("Uso: java -jar reporte-incidencias.jar config/reporte.local.properties");
            Properties p=new Properties();try(Reader in=Files.newBufferedReader(Paths.get(args[0]),StandardCharsets.UTF_8)){p.load(in);}
            String[] credentials=ElasticConnectionTest.credentials(p);
            SSLContext ssl=ElasticConnectionTest.context(p,System.getenv(p.getProperty("tls.trustStorePasswordEnv","ASM_ELASTIC_TRUSTSTORE_PASSWORD")));
            System.out.println("Consultando ventana de resultados. No se conecta a SQL ni se envian notificaciones.");
            JsonObject result=reconstruct(p,new ElasticWindowReader(p,credentials[0],credentials[1],ssl));
            Path dir=save(p,result);
            System.out.println("Estado: "+result.get("estadoEjecucion").getAsString());System.out.println("Reporte: "+dir.resolve("incidencias.html"));
            if(result.has("error"))System.out.println(result.get("error").getAsString());
            if(!result.get("lecturaCompleta").getAsBoolean())System.exit(2);
            if(!result.get("aplicacionSinAmbiguedades").getAsBoolean())System.exit(3);
        } catch(Exception error) {System.err.println("No se genero un reporte valido: "+ElasticWindowReader.safe(error));System.exit(1);}
    }
    static JsonObject reconstruct(Properties p,ElasticWindowReader window) {
        JsonObject result=new JsonObject();result.addProperty("estadoEjecucion","FALLIDA");result.addProperty("lecturaCompleta",false);
        result.addProperty("generadoUtc",Instant.now().toString());result.addProperty("javaVersion",System.getProperty("java.version"));
        result.addProperty("escriturasSql",false);result.addProperty("notificaciones",false);
        result.addProperty("estadoInicial","SIN_INCIDENCIAS_PREVIAS");
        result.addProperty("alcance","Reconstruccion limitada a la ventana consultada; no acredita inicios ni contadores anteriores a ella. Seguimiento por cliente/entorno/tour/paso, sin correlacion entre pasos.");
        try {
            int maxHours=Math.min(100,ElasticConnectionTest.positive(p,"report.maxHours",24));int hours=ElasticConnectionTest.positive(p,"report.hours",3);if(hours>maxHours)throw new IllegalArgumentException("report.hours debe estar entre 1 y "+maxHours);result.addProperty("horasConsultadas",hours);
            Instant until=p.getProperty("report.untilUtc","").trim().isEmpty()?Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS):Instant.parse(p.getProperty("report.untilUtc").trim());
            Instant from=until.minusSeconds(hours*3600L);
            int down=ElasticConnectionTest.positive(p,"report.toleranciaError",2),up=ElasticConnectionTest.positive(p,"report.toleranciaUp",1);
            boolean onlyDown=Boolean.parseBoolean(p.getProperty("report.onlyDown","false"));
            result.addProperty("desdeUtc",from.toString());result.addProperty("hastaUtcExclusiva",until.toString());
            result.addProperty("zonaVisualizacion",ZoneId.of(p.getProperty("report.displayZone","UTC")).getId());
            result.addProperty("toleranciaError",down);result.addProperty("toleranciaUp",up);result.addProperty("soloDown",onlyDown);
            result.addProperty("indiceLogico",p.getProperty("elastic.dataStream","itnow-asm"));
            boolean betaOnly=Boolean.parseBoolean(p.getProperty("query.betaOnly","false"));
            String technology=p.getProperty("query.technology","");
            result.addProperty("tecnologiaConsultada",technology);result.addProperty("reglaError","ID_ERROR_DISTINTO_DE_CERO");
            if(betaOnly) {
                if(!"MASM".equals(technology))throw new IllegalArgumentException("La prueba BETA requiere query.technology=MASM");
                result.addProperty("seleccionBETA","nombreTest contiene BETA_ (literal) O nombreRobot contiene Beta (sin distinguir mayusculas)");
            }
            Properties mapping=new Properties();mapping.setProperty("preview.clientIndices",p.getProperty("report.clientIndices",""));
            OfflineReader reader=new OfflineReader("reporte:"+p.getProperty("elastic.dataStream","itnow-asm"),p.getProperty("technologies","SELENIUM,MASM"),ClientIndexCatalog.preview(mapping));
            IncidentReport analysis=new IncidentReport(new Policy(down,up,false),onlyDown,ElasticConnectionTest.positive(p,"report.maxIncidents",100000),Boolean.parseBoolean(p.getProperty("report.includeHistory","false")),ElasticConnectionTest.positive(p,"report.maxHistoryEvents",1000000));
            window.read(from,until,hit->{
                JsonObject source=hit.getAsJsonObject("_source");
                if(!technology.isEmpty() && !technology.equals(OfflineReader.required(source,"technology")))throw new IllegalArgumentException("Resultado fuera de la tecnologia filtrada");
                if(betaOnly && !BetaScope.matches(source))throw new IllegalArgumentException("Resultado fuera del filtro BETA; no se evalua como marcha blanca");
                Event event=reader.accept(hit);if(event!=null)analysis.accept(event);
            });
            JsonObject reconstructed=analysis.result();
            for(Map.Entry<String,JsonElement> field:reconstructed.entrySet())result.add(field.getKey(),field.getValue());
            result.getAsJsonObject("resumen").addProperty("excluidosPorLector",reader.excluded);
            result.addProperty("lecturaCompleta",true);result.addProperty("estadoEjecucion",result.get("aplicacionSinAmbiguedades").getAsBoolean()?"COMPLETADA":"COMPLETADA_CON_OBSERVACIONES");
        } catch(Exception error) {
            // Nunca publicar las incidencias parciales como un reporte final de cero alarmas.
            result.addProperty("error",ElasticWindowReader.safe(error));result.addProperty("nota","No usar esta ejecucion para concluir que no hubo incidencias; corregir la causa y repetir la ventana.");
        }
        result.add("lectura",window.stats());return result;
    }
    static Path save(Properties p,JsonObject result) throws Exception {
        Path parent=Paths.get(p.getProperty("report.outputDirectory","reportes")).toAbsolutePath();Files.createDirectories(parent);
        String stamp=DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").withZone(ZoneOffset.UTC).format(Instant.now());
        Path dir=Files.createTempDirectory(parent,"incidencias_"+stamp+"_");
        Files.write(dir.resolve("incidencias.json"),new GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(result).getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("incidencias.html"),html(result).getBytes(StandardCharsets.UTF_8));return dir;
    }
    static String esc(String s){return s==null?"":s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
    private static String value(JsonObject row,String key){JsonElement e=row.get(key);return e==null||e.isJsonNull()?"":e.getAsString();}
    private static String date(JsonObject row,String key,ZoneId zone){String v=value(row,key);return v.isEmpty()?"—":DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS XXX").withZone(zone).format(Instant.parse(v));}
    static String html(JsonObject report) {
        ZoneId zone=ZoneId.of(report.has("zonaVisualizacion")?report.get("zonaVisualizacion").getAsString():"UTC");
        boolean complete=report.get("lecturaCompleta").getAsBoolean();
        StringBuilder h=new StringBuilder("<!doctype html><html lang='es'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Incidencias · AlarmasASM</title><style>");
        h.append("*{box-sizing:border-box}body{margin:0;background:#f3f5f8;color:#15243b;font:15px system-ui,Segoe UI,sans-serif}header{background:#142b4b;color:white;padding:32px 4vw}main{margin:24px 4vw}h1{margin:8px 0;font-size:30px}small{color:#63748b}header small{color:#cad6e5}.note{padding:16px 20px;background:#fff5d6;border-left:4px solid #c58a00;margin:18px 0;line-height:1.6}.cards{display:flex;gap:14px;flex-wrap:wrap}.card{padding:18px 24px;background:white;border:1px solid #d7dfeb;border-radius:8px;min-width:150px}.card b{font-size:28px;display:block}.table{overflow:auto;background:white;border:1px solid #d7dfeb;border-radius:8px}table{border-collapse:collapse;width:100%;font-size:13px}th,td{padding:12px;border-bottom:1px solid #e3e9f0;text-align:left;vertical-align:top;min-width:100px}th{background:#eaf0f7;white-space:nowrap}.state{font-weight:700;padding:4px 8px;display:inline-block;border-radius:4px}.DOWN{color:#a11220;background:#ffe0e4}.WARNING{color:#775200;background:#fff0bf}.RECUPERADA{color:#176343;background:#d8f2e6}pre{white-space:pre-wrap;overflow-wrap:anywhere;font:13px system-ui;min-width:250px;max-width:650px}summary{cursor:pointer}a{color:#205fbb}.error{color:#a11220;font-weight:700}</style>");
        h.append("<header><small>ALARMAS ASM · PRUEBA SIN PERSISTENCIA</small><h1>Incidencias observadas</h1><p>").append(esc(date(report,"desdeUtc",zone))).append(" → ").append(esc(date(report,"hastaUtcExclusiva",zone))).append(" · fin exclusivo</p><small>").append(esc(value(report,"indiceLogico"))).append(" · Zona ").append(esc(zone.getId())).append(" · Error ").append(esc(value(report,"toleranciaError"))).append(" / Recuperación ").append(esc(value(report,"toleranciaUp"))).append("</small></header><main>");
        h.append("<div class='note'>").append(esc(value(report,"alcance"))).append(" WARNING desde el primer fallo; DOWN al alcanzar la tolerancia de error. Los resultados correctos se usan para recuperar incidencias y no se listan individualmente.</div>");
        if(report.has("seleccionBETA"))h.append("<p><strong>Marcha blanca MASM BETA:</strong> ").append(esc(value(report,"seleccionBETA"))).append(". Todo idError distinto de cero cuenta como fallo.</p>");
        if(!complete)h.append("<h2 class='error'>Lectura incompleta</h2><p>").append(esc(value(report,"error"))).append("</p><p>").append(esc(value(report,"nota"))).append("</p>");
        else {
            JsonObject summary=report.getAsJsonObject("resumen");
            if(!report.get("aplicacionSinAmbiguedades").getAsBoolean())h.append("<div class='note'>Hay resultados ambiguos o tardíos que el motor no reevaluó. Revisar el resumen JSON antes de contrastar los contadores.</div>");
            if(report.has("observacionesDeOrden") && report.getAsJsonArray("observacionesDeOrden").size()>0)h.append("<details><summary>Observaciones de orden temporal (máximo 1000)</summary><pre>").append(esc(new GsonBuilder().setPrettyPrinting().create().toJson(report.get("observacionesDeOrden")))).append("</pre></details>");
            h.append("<div class='cards'>");
            for(String[] metric:new String[][]{{"incidenciasReportadas","Incidencias"},{"cambiosWarning","Transiciones WARNING"},{"alcanzaronDown","Alcanzaron DOWN"},{"soloWarning","Solo WARNING"},{"recuperadas","Recuperadas"},{"abiertasAlFinal","Abiertas al final"}})h.append("<div class='card'><b>").append(esc(value(summary,metric[0]))).append("</b>").append(metric[1]).append("</div>");
            h.append("</div><p>").append(esc(value(summary,"resultadosUnicos"))).append(" resultados únicos procesados. ").append(report.get("soloDown").getAsBoolean()?"Filtro: solo incidencias que alcanzaron DOWN.":"Incluye WARNING y DOWN.").append("</p>");
            h.append("<div class='table'><table><thead><tr><th>Ref.</th><th>Inicio observado</th><th>Última observación</th><th>Cierre observado</th><th>Cliente / Entorno</th><th>Tour</th><th>Paso</th><th>Robot del último fallo</th><th>Estado final</th><th>Severidad máxima</th><th>Fallos máximos consecutivos</th><th>Error / IA / Cambios</th></tr></thead><tbody>");
            for(JsonElement item:report.getAsJsonArray("incidencias")) {
                JsonObject row=item.getAsJsonObject();h.append("<tr>");
                for(String text:new String[]{value(row,"referenciaPrueba"),date(row,"fechaInicioObservadaUtc",zone),date(row,"fechaUltimaObservacionUtc",zone),date(row,"fechaCierreObservadaUtc",zone),value(row,"idCliente")+" / "+value(row,"entorno"),value(row,"idTest")+" · "+value(row,"nombreTest"),value(row,"idPaso")+" · "+value(row,"nombrePaso"),value(row,"idRobotUltimoFallo")+" · "+value(row,"nombreRobotUltimoFallo")})h.append("<td>").append(esc(text)).append("</td>");
                String state=value(row,"estadoFinal");h.append("<td><span class='state ").append(esc(state)).append("'>").append(esc(state)).append("</span></td><td>").append(esc(value(row,"severidadMaxima"))).append("</td><td>").append(esc(value(row,"maxFallosConsecutivos"))).append("</td><td><details><summary>Ver detalle</summary><pre>");
                h.append(esc("Código: "+value(row,"idErrorUltimoFallo")+"\nError: "+value(row,"tipoError")+"\nClase IA: "+value(row,"claseErrorIa")+"\nRazón IA: "+value(row,"razonamientoIa"))).append("</pre><ol>");
                for(JsonElement change:row.getAsJsonArray("cambiosEstado")){JsonObject c=change.getAsJsonObject();h.append("<li>").append(esc(date(c,"fechaUtc",zone)+" · "+value(c,"evento"))).append("</li>");}
                h.append("</ol>");
                if(row.has("historial")) {
                    h.append("<details><summary>Historial de resultados y contadores (").append(row.getAsJsonArray("historial").size()).append(")</summary><ol>");
                    for(JsonElement event:row.getAsJsonArray("historial")) {
                        JsonObject e=event.getAsJsonObject(),before=e.getAsJsonObject("antes"),after=e.getAsJsonObject("despues");
                        h.append("<li><strong>").append(esc(date(e,"fechaUtc",zone)+" · "+value(e,"accion"))).append("</strong><pre>");
                        h.append(esc("Resultado: "+value(e,"resultado")+" · idError="+value(e,"idError")+"\nRobot: "+value(e,"idRobot")+" · "+value(e,"nombreRobot")+"\nAntes: "+value(before,"estado")+" / contador="+value(before,"contador")+"\nDespués: "+value(after,"estado")+" / contador="+value(after,"contador")+("true".equals(value(after,"enRecuperacion"))?" (OK consecutivos)":" (fallos consecutivos)")));
                        h.append(esc("\nMotivo: "+value(e,"motivo")+"\nError: "+value(e,"errorOriginal")+"\nClase IA: "+value(e,"claseErrorIa")+"\nRazón IA: "+value(e,"razonamientoIa"))).append("</pre></li>");
                    }
                    h.append("</ol></details>");
                }
                h.append("</details></td></tr>");
            }
            h.append("</tbody></table></div>");
            if(report.getAsJsonArray("incidencias").size()==0)h.append("<p>No se detectaron incidencias que cumplan el filtro dentro de esta reconstrucción.</p>");
        }
        h.append("<p><a href='incidencias.json'>Abrir reporte JSON</a></p><details><summary>Datos de ejecución</summary><pre>").append(esc(new GsonBuilder().setPrettyPrinting().create().toJson(report.get("lectura")))).append("</pre></details>");
        if(report.has("notificacionesEnInformeSeparado") && report.get("notificacionesEnInformeSeparado").getAsBoolean())h.append("<p><a href='resumen-envios.html'>Consultar resultado de envíos SMTP</a>. Este documento describe la reconstrucción, sin escrituras SQL.</p>");
        else h.append("<p><small>Sin escrituras SQL ni notificaciones. Cada ejecución genera una carpeta nueva.</small></p>");
        h.append("</main></html>");
        return h.toString();
    }
}
