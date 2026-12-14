package asm;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javax.net.ssl.SSLContext;

/** Primero descarga y muestra los registros MASM; despues reconstruye y explica decisiones. */
public final class MasmTraceReport {
    private MasmTraceReport() {}
    public static void main(String[] args) {
        try {
            if(args.length!=1)throw new IllegalArgumentException("Uso: java -jar traza-masm.jar config/traza-masm.local.properties");
            Properties p=new Properties();try(Reader in=Files.newBufferedReader(Paths.get(args[0]),StandardCharsets.UTF_8)){p.load(in);}
            String[] credentials=ElasticConnectionTest.credentials(p);SSLContext ssl=ElasticConnectionTest.context(p,System.getenv(p.getProperty("tls.trustStorePasswordEnv","ASM_ELASTIC_TRUSTSTORE_PASSWORD")));
            System.out.println("Leyendo ventana corta MASM; despues se aplicara el motor sin SQL ni notificaciones.");
            JsonObject result=reconstruct(p,new ElasticWindowReader(p,credentials[0],credentials[1],ssl));Path directory=save(p,result);
            System.out.println("Estado: "+result.get("estadoEjecucion").getAsString());System.out.println("HTML: "+directory.resolve("traza-masm.html"));
            if(result.has("errorLectura"))System.out.println(result.get("errorLectura").getAsString());
            if(!result.get("lecturaCompleta").getAsBoolean())System.exit(2);
            if(!result.get("procesamientoCompleto").getAsBoolean() || !result.get("aplicacionSinAmbiguedades").getAsBoolean())System.exit(3);
        }catch(Exception e){System.err.println("No se pudo generar la traza: "+ElasticWindowReader.safe(e));System.exit(1);}
    }
    static JsonObject reconstruct(Properties p,ElasticWindowReader window) {
        p.setProperty("query.technology","MASM");p.setProperty("query.includeExcluded","true");p.setProperty("query.trace","true");
        p.setProperty("query.strictSourceTimestamp","false");
        JsonObject result=new JsonObject();result.addProperty("estadoEjecucion","LECTURA_INCOMPLETA");result.addProperty("lecturaCompleta",false);
        result.addProperty("procesamientoCompleto",false);result.addProperty("aplicacionSinAmbiguedades",false);result.addProperty("escriturasSql",false);result.addProperty("notificaciones",false);
        result.addProperty("generadoUtc",Instant.now().toString());result.addProperty("javaVersion",System.getProperty("java.version"));
        result.addProperty("tecnologiaConsultada","MASM");result.addProperty("estadoInicial","SIN_INCIDENCIAS_PREVIAS");
        JsonArray collected=new JsonArray();
        try {
            if(!"itnow-asm".equals(p.getProperty("elastic.dataStream","itnow-asm")))throw new IllegalArgumentException("Esta prueba requiere elastic.dataStream=itnow-asm");
            int minutes=ElasticConnectionTest.positive(p,"trace.minutes",3);if(minutes>180)throw new IllegalArgumentException("trace.minutes no puede superar 180");
            Instant until=p.getProperty("report.untilUtc","").trim().isEmpty()?Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS):Instant.parse(p.getProperty("report.untilUtc").trim());
            Instant from=until.minusSeconds(minutes*60L);result.addProperty("desdeUtc",from.toString());result.addProperty("hastaUtcExclusiva",until.toString());
            result.addProperty("indiceLogico","itnow-asm");result.addProperty("toleranciaError",ElasticConnectionTest.positive(p,"report.toleranciaError",2));result.addProperty("toleranciaUp",ElasticConnectionTest.positive(p,"report.toleranciaUp",1));
            result.addProperty("zonaVisualizacion",ZoneId.of(p.getProperty("report.displayZone","UTC")).getId());
            result.addProperty("codigosFalloAdmitidos","TODOS_LOS_ENTEROS_DISTINTOS_DE_CERO");
            TraceProcessor processor=new TraceProcessor(p);
            // Separar la lectura del procesamiento: un error de catalogo no oculta el listado recibido.
            window.read(from,until,hit->collected.add(hit.deepCopy()));result.addProperty("lecturaCompleta",true);
            for(JsonElement item:collected)processor.accept(item.getAsJsonObject());
            JsonObject evaluated=processor.result();for(Map.Entry<String,JsonElement> field:evaluated.entrySet())result.add(field.getKey(),field.getValue());
            result.addProperty("estadoEjecucion",!result.get("procesamientoCompleto").getAsBoolean()?"PROCESAMIENTO_INCOMPLETO":result.get("aplicacionSinAmbiguedades").getAsBoolean()?"COMPLETADA":"COMPLETADA_CON_OBSERVACIONES");
        }catch(Exception e) {
            result.addProperty("errorLectura",ElasticWindowReader.safe(e));JsonArray rows=new JsonArray();
            for(JsonElement item:collected){JsonObject row=new JsonObject(),decision=new JsonObject();row.addProperty("orden",rows.size()+1);row.add("documentoElastic",item);
                decision.addProperty("accion","NO_PROCESADO_LECTURA_INCOMPLETA");decision.addProperty("motivo","Primero debe completarse la descarga; este listado parcial no se uso para inferir incidencias.");row.add("procesamiento",decision);rows.add(row);}
            result.add("registros",rows);
        }
        result.add("lectura",window.stats());return result;
    }
    static Path save(Properties p,JsonObject result) throws Exception {
        Path root=Paths.get(p.getProperty("report.outputDirectory","reportes-traza")).toAbsolutePath();Files.createDirectories(root);
        String stamp=DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").withZone(ZoneOffset.UTC).format(Instant.now());Path dir=Files.createTempDirectory(root,"masm_"+stamp+"_");
        Files.write(dir.resolve("traza-masm.json"),new GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(result).getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("traza-masm.html"),html(result).getBytes(StandardCharsets.UTF_8));return dir;
    }
    private static String val(JsonObject object,String key){if(object==null)return "";JsonElement e=object.get(key);return e==null||e.isJsonNull()?"":e.isJsonPrimitive()?e.getAsString():e.toString();}
    private static String esc(String s){return ElasticIncidentReport.esc(s);}
    private static String snapshot(JsonObject d,String key){JsonObject s=d.getAsJsonObject(key);return s==null?"—":val(s,"estado")+" / "+val(s,"contador")+("true".equals(val(s,"enRecuperacion"))?" (OK consecutivos)":" (fallos consecutivos)");}
    private static String date(String s,ZoneId zone){if(s.isEmpty())return "—";try{return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS XXX").withZone(zone).format(OffsetDateTime.parse(s).toInstant());}catch(Exception e){return s;}}
    static String html(JsonObject result) {
        ZoneId zone=ZoneId.of(val(result,"zonaVisualizacion").isEmpty()?"UTC":val(result,"zonaVisualizacion"));
        StringBuilder h=new StringBuilder("<!doctype html><html lang='es'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Traza MASM · AlarmasASM</title><style>");
        h.append("*{box-sizing:border-box}body{margin:0;background:#f3f5f8;color:#172940;font:15px system-ui,Segoe UI,sans-serif}header{background:#142b4b;color:white;padding:30px 4vw}main{margin:24px 4vw}h1{margin:8px 0;font-size:30px}.note{background:#fff1cb;border-left:4px solid #b5810b;padding:16px;line-height:1.6}.metrics{display:flex;gap:16px;flex-wrap:wrap;margin:20px 0}.metric{padding:16px 22px;border:1px solid #d9e2ef;background:white;border-radius:8px}.metric b{display:block;font-size:26px}.table{overflow:auto;background:white;border:1px solid #d9e2ef}table{width:100%;border-collapse:collapse;font-size:13px}th,td{padding:11px;border-bottom:1px solid #e2e8f0;text-align:left;vertical-align:top;min-width:100px}th{background:#e7eef7;white-space:nowrap}pre{white-space:pre-wrap;overflow-wrap:anywhere;max-width:900px;font:13px ui-monospace,Consolas,monospace}.error{color:#a31625}.WARNING{background:#fff4d6}.DOWN{background:#ffe4e8}.RECUPERACION{background:#e2f3e9}details{margin:6px 0}summary{cursor:pointer}a{color:#245ba8}code{overflow-wrap:anywhere}</style>");
        h.append("<header><small>ALARMAS ASM · LECTURA Y PROCESAMIENTO</small><h1>Traza de registros MASM</h1><p>itnow-asm · ").append(esc(date(val(result,"desdeUtc"),zone))).append(" → ").append(esc(date(val(result,"hastaUtcExclusiva"),zone))).append(" · fin exclusivo</p><p>").append(esc(val(result,"estadoEjecucion"))).append("</p></header><main>");
        h.append("<div class='note'>El listado contiene todos los registros devueltos por el filtro de fecha y technology=MASM. GroupedResult y onDemand se muestran, pero se excluyen al procesar. Seguimiento por cliente/entorno/tour/paso; robot es evidencia. Se parte sin estado anterior: WARNING con el primer fallo, DOWN con ").append(esc(val(result,"toleranciaError"))).append(" fallos consecutivos y recuperación con ").append(esc(val(result,"toleranciaUp"))).append(" OK del mismo paso. Tres minutos también pueden contener un DOWN: depende de la secuencia, no de una hora fija.</div>");
        if(!result.get("lecturaCompleta").getAsBoolean())h.append("<h2 class='error'>Lectura incompleta: no se aplicó el motor</h2><p>").append(esc(val(result,"errorLectura"))).append("</p>");
        else if(!result.get("procesamientoCompleto").getAsBoolean())h.append("<h2 class='error'>Listado completo; procesamiento con errores</h2><p>Los pasos afectados quedan bloqueados para no unir fallos separados por un resultado inválido. Revisar sus filas; sus estados no son concluyentes.</p>");
        else if(!result.get("aplicacionSinAmbiguedades").getAsBoolean())h.append("<div class='note'>Hay empates de timestamp o resultados tardíos: se muestran sin reevaluar los contadores, conforme a la política actual.</div>");
        JsonObject reading=result.getAsJsonObject("lectura"),summary=result.getAsJsonObject("resumen");
        h.append("<div class='metrics'>");for(String[] pair:new String[][]{{"Registros recibidos",val(reading,"documentosRecibidos")},{"Total esperado",val(reading,"totalEsperado")},{"Incidencias observadas",val(summary,"incidenciasDetectadas")},{"Errores de validación",val(summary,"erroresValidacion")}})h.append("<div class='metric'><b>").append(esc(pair[1].isEmpty()?"—":pair[1])).append("</b>").append(pair[0]).append("</div>");h.append("</div>");
        h.append("<h2>1. Consulta y ventana</h2><p>Índice lógico: itnow-asm · tecnología exacta: MASM · zona visual: ").append(esc(zone.getId())).append(". Código 0 = OK; códigos de fallo admitidos: ").append(esc(val(result,"codigosFalloAdmitidos"))).append(".</p><details open><summary>Consulta enviada a Elastic</summary><pre>POST /itnow-asm/_pit?keep_alive=2m&amp;allow_partial_search_results=false\n\nPOST /_search?allow_partial_search_results=false\n").append(esc(new GsonBuilder().setPrettyPrinting().create().toJson(reading==null?JsonNull.INSTANCE:reading.get("primeraConsulta")))).append("</pre></details><p>El ID temporal del PIT se sustituye por una etiqueta en este reporte. Las siguientes páginas usan el último sort como search_after y el PIT actualizado.</p>");
        h.append("<h2>2. Registros recibidos y decisión del motor</h2><div class='table'><table><thead><tr><th>Orden</th><th>Fecha</th><th>Tipo / onDemand</th><th>Tour</th><th>Paso</th><th>Robot</th><th>idError</th><th>Antes: estado / contador</th><th>Decisión</th><th>Después: estado / contador</th><th>Motivo / documento original</th></tr></thead><tbody>");
        for(JsonElement item:result.getAsJsonArray("registros")) {
            JsonObject row=item.getAsJsonObject(),hit=row.getAsJsonObject("documentoElastic"),s=hit.getAsJsonObject("_source"),d=row.getAsJsonObject("procesamiento");String action=val(d,"accion");
            h.append("<tr class='").append(action.equals("WARNING")||action.equals("DOWN")||action.equals("RECUPERACION")?action:"").append("'>");
            for(String text:new String[]{val(row,"orden"),date(val(s,"@timestamp"),zone),val(s,"type")+" / "+val(s,"onDemand"),val(s,"idTest")+" · "+val(s,"nombreTest"),val(s,"idPaso")+" · "+val(s,"nombrePaso"),val(s,"idRobot")+" · "+val(s,"nombreRobot"),val(s,"idError"),snapshot(d,"antes"),action,snapshot(d,"despues")})h.append("<td>").append(esc(text)).append("</td>");
            h.append("<td>").append(esc(val(d,"motivo"))).append("<p><code>").append(esc(val(d,"claveSeguimiento"))).append("</code></p><details><summary>Ver registro completo</summary><pre>").append(esc(new GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(hit))).append("</pre></details></td></tr>");
        }
        h.append("</tbody></table></div><h2>3. Incidencias reconstruidas</h2>");
        if(result.has("incidencias")) {
            if(result.getAsJsonArray("incidencias").size()==0)h.append("<p>No hay incidencias entre los registros evaluados. Esto no acredita el estado anterior a la ventana ni resultados con errores de validación.</p>");
            for(JsonElement item:result.getAsJsonArray("incidencias")){JsonObject row=item.getAsJsonObject();h.append("<details><summary>Ref. ").append(esc(val(row,"referenciaPrueba"))).append(" · ").append(esc(val(row,"idTest")+" / "+val(row,"idPaso")+" · "+val(row,"estadoFinal"))).append("</summary><pre>").append(esc(new GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(row))).append("</pre></details>");}
        }else h.append("<p>No se reconstruyeron incidencias: primero debe completarse la lectura.</p>");
        h.append("<h2>4. Resumen y páginas</h2><details><summary>Ver contadores y paginación</summary><pre>").append(esc(new GsonBuilder().setPrettyPrinting().create().toJson(summary))).append("\n").append(esc(new GsonBuilder().setPrettyPrinting().create().toJson(reading))).append("</pre></details><p><a href='traza-masm.json'>Abrir JSON con registros y decisiones</a></p><p>Sin SQL ni notificaciones. Cada ejecución conserva sus propios archivos.</p></main></html>");return h.toString();
    }
}
