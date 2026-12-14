package asm;

import com.google.gson.*;
import java.net.*;
import java.time.*;
import java.util.*;

public final class BetaReportTests {
    static int checks;
    static void check(boolean pass,String label){checks++;if(!pass)throw new AssertionError(label);}
    static JsonObject source(String tour,String robot){JsonObject s=new JsonObject();if(tour!=null)s.addProperty("nombreTest",tour);if(robot!=null)s.addProperty("nombreRobot",robot);return s;}
    static JsonObject hit(int n,int error,int tour,int step,String name,String robot) {
        JsonObject hit=ElasticReportTests.hit(n,error),s=hit.getAsJsonObject("_source");s.addProperty("idTest",tour);s.addProperty("idPaso",step);
        s.addProperty("nombreTest",name);s.addProperty("nombreRobot",robot);s.addProperty("nombrePaso","Paso <script>alert(1)</script>");
        s.addProperty("errorMsg","Error <img src=x onerror=alert(1)>");s.addProperty("aiErrorReason","Texto IA <script>sin ejecutar</script>");return hit;
    }
    static Properties properties() {
        Properties p=new Properties();p.setProperty("elastic.nodes","https://localhost:9200");p.setProperty("report.hours","24");p.setProperty("report.untilUtc","2026-12-10T12:00:00Z");
        p.setProperty("query.technology","MASM");p.setProperty("query.betaOnly","true");p.setProperty("query.resultOnly","true");p.setProperty("query.minimalSource","true");
        p.setProperty("technologies","MASM");p.setProperty("report.clientIndices","itnow-asm:1");p.setProperty("report.pageSize","2");p.setProperty("report.includeHistory","true");return p;
    }
    static final class Transport implements ElasticWindowReader.Transport {
        final List<JsonObject> docs=new ArrayList<JsonObject>();int searches,closed;String pit="pit-open";
        Transport() {
            docs.add(hit(1,777,100,3,"BETA_Pago","RobotPRO"));docs.add(hit(2,19,100,3,"BETA_Pago","RobotPRO"));docs.add(hit(3,-5,100,3,"BETA_Pago","RobotPRO"));docs.add(hit(4,0,100,3,"BETA_Pago","RobotPRO"));
            docs.add(hit(5,-3,200,1,"LoginNormal","RobotMasmBeta04"));docs.add(hit(6,24680,200,1,"LoginNormal","ROBOTMASMBETA04"));docs.add(hit(7,0,200,1,"LoginNormal","robotmasmbeta04"));
            docs.add(hit(8,55,300,2,"xBETA_Embedded","RobotPRO"));docs.add(hit(9,0,300,4,"xBETA_Embedded","RobotPRO"));
        }
        public ElasticConnectionTest.Reply request(URL node,String path,String method,JsonObject body) {
            if(path.contains("/_pit?"))return new ElasticConnectionTest.Reply(200,"{\"id\":\"pit-open\",\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}}");
            if(method.equals("DELETE")){closed++;check(body.get("id").getAsString().equals(pit),"Liberar ultimo PIT");return new ElasticConnectionTest.Reply(200,"{\"succeeded\":true}");}
            JsonObject bool=body.getAsJsonObject("query").getAsJsonObject("bool");JsonArray filter=bool.getAsJsonArray("filter");
            check(filter.size()==4,"Tiempo, MASM, BETA y Result en el filtro de todas las paginas");
            JsonObject range=filter.get(0).getAsJsonObject().getAsJsonObject("range").getAsJsonObject("@timestamp");
            check(range.get("gte").getAsString().equals("2026-12-09T12:00:00Z") && range.get("lt").getAsString().equals("2026-12-10T12:00:00Z"),"Ventana fija de 24 horas");
            check(filter.get(1).getAsJsonObject().getAsJsonObject("term").get("technology").getAsString().equals("MASM"),"Tecnologia exacta MASM");
            check(filter.get(2).equals(BetaScope.query()),"Criterio BETA identico al declarado");
            check(filter.get(3).getAsJsonObject().getAsJsonObject("term").get("type").getAsString().equals("Result"),"Solo resultados de pasos");
            check(body.get("_source").isJsonArray() && body.getAsJsonArray("_source").size()==17,"Descargar solo campos necesarios");
            check(body.getAsJsonObject("pit").get("id").getAsString().equals(pit),"PIT actualizado en cada pagina");
            int start=searches*2;JsonArray batch=new JsonArray();for(int i=start;i<Math.min(start+2,docs.size());i++)batch.add(docs.get(i));
            JsonObject r=new JsonObject(),shards=new JsonObject(),data=new JsonObject(),total=new JsonObject();r.addProperty("timed_out",false);
            shards.addProperty("total",1);shards.addProperty("successful",1);shards.addProperty("failed",0);r.add("_shards",shards);
            if(searches==0){total.addProperty("value",docs.size());total.addProperty("relation","eq");data.add("total",total);}data.add("hits",batch);r.add("hits",data);
            pit="pit-search-"+(++searches);r.addProperty("pit_id",pit);return new ElasticConnectionTest.Reply(200,r.toString());
        }
    }
    static JsonObject run(Properties p,Transport t){return ElasticIncidentReport.reconstruct(p,new ElasticWindowReader(p,t));}
    public static void main(String[] args) {
        check(BetaScope.matches(source("BETA_Pago","RobotPRO")),"Seleccion por nombre de tour");
        check(BetaScope.matches(source("xBETA_Pago","RobotPRO")),"Contiene BETA_, no solo prefijo");
        check(BetaScope.matches(source("Normal","RobotMasmBeta04")),"Seleccion alternativa por robot");
        check(BetaScope.matches(source("Normal","ROBOTBETA04")),"Robot sin distinguir mayusculas");
        check(!BetaScope.matches(source("BETAxPago","RobotPRO")),"Guion bajo es literal, no comodin SQL");
        check(!BetaScope.matches(source("beta_Pago","RobotPRO")),"Marca BETA_ del tour conserva mayusculas");
        check(!BetaScope.matches(source(null,null)),"Nombres ausentes no califican por defecto");
        Transport t=new Transport();JsonObject r=run(properties(),t);
        check(r.get("lecturaCompleta").getAsBoolean() && r.get("estadoEjecucion").getAsString().equals("COMPLETADA"),"Reporte 24 horas completo");
        JsonObject summary=r.getAsJsonObject("resumen");
        check(summary.get("resultadosUnicos").getAsInt()==9 && summary.get("incidenciasDetectadas").getAsInt()==3,"Resumen sin listar los resultados sanos");
        check(summary.get("alcanzaronDown").getAsInt()==2 && summary.get("soloWarning").getAsInt()==1 && summary.get("recuperadas").getAsInt()==2 && summary.get("abiertasAlFinal").getAsInt()==1,"DOWN, WARNING, recuperadas y abiertas");
        check(summary.get("cambiosWarning").getAsInt()==3 && summary.get("cambiosDown").getAsInt()==2 && summary.get("cambiosRecuperacion").getAsInt()==2,"Contar transiciones, no solo severidad final");
        JsonObject first=r.getAsJsonArray("incidencias").get(0).getAsJsonObject();JsonArray history=first.getAsJsonArray("historial");
        check(history.size()==4,"Historial incluye fallo repetido y recuperacion");
        check(history.get(2).getAsJsonObject().get("accion").getAsString().equals("FALLO_REPETIDO"),"No omitir avance del contador cuando no cambia estado");
        check(history.get(2).getAsJsonObject().getAsJsonObject("despues").get("contador").getAsInt()==3,"Contador DOWN continua a tres");
        check(history.get(3).getAsJsonObject().getAsJsonObject("antes").get("contador").getAsInt()==3 && history.get(3).getAsJsonObject().getAsJsonObject("despues").get("contador").getAsInt()==1,"Recuperacion reutiliza contador para OK");
        check(summary.get("eventosHistorial").getAsInt()==8,"Solo resultados ligados a incidencias en el historial");
        check(!r.has("registros") && !r.getAsJsonObject("lectura").has("primeraConsulta"),"Sin listado masivo de registros ni consulta completa");
        check(first.get("maxFallosConsecutivos").getAsInt()==3,"Conservar maximo de fallos tras cerrar");
        String html=ElasticIncidentReport.html(r);
        check(html.contains("Marcha blanca MASM BETA") && html.contains("Historial de resultados y contadores") && html.contains("FALLO_REPETIDO"),"HTML muestra alcance e historial");
        check(!html.contains("<script>") && !html.contains("<img src=x"),"Escapar nombres, errores e IA del historial");
        t=new Transport();t.docs.get(0).getAsJsonObject("_source").addProperty("nombreTest","PRO_Normal");r=run(properties(),t);check(!r.get("lecturaCompleta").getAsBoolean() && !r.has("incidencias"),"No procesar documentos fuera de BETA si el servidor los devolviera");
        t=new Transport();t.docs.get(0).getAsJsonObject("_source").addProperty("technology","SELENIUM");check(!run(properties(),t).get("lecturaCompleta").getAsBoolean(),"No aceptar tecnologia fuera del filtro");
        Properties limit=properties();limit.setProperty("report.maxHistoryEvents","2");check(!run(limit,new Transport()).get("lecturaCompleta").getAsBoolean(),"Limite de historial no trunca silenciosamente");
        t=new Transport();String same=t.docs.get(0).getAsJsonObject("_source").get("@timestamp").getAsString();t.docs.get(1).getAsJsonObject("_source").addProperty("@timestamp",same);t.docs.get(1).getAsJsonArray("sort").set(0,new JsonPrimitive(same));
        r=run(properties(),t);check(r.get("estadoEjecucion").getAsString().equals("COMPLETADA_CON_OBSERVACIONES"),"Advertir empates temporales en el reporte de 24 horas");
        JsonObject skipped=r.getAsJsonArray("incidencias").get(0).getAsJsonObject().getAsJsonArray("historial").get(1).getAsJsonObject();
        check(skipped.get("accion").getAsString().equals("AMBIGUO") && !skipped.get("aplicado").getAsBoolean() && skipped.getAsJsonObject("antes").get("contador").equals(skipped.getAsJsonObject("despues").get("contador")),"Historial conserva empate sin sumar contadores");
        check(r.getAsJsonArray("observacionesDeOrden").size()==1,"Identificar documento y seguimiento afectado por empate");
        System.out.println("OK: "+checks+" comprobaciones de reporte MASM BETA 24h e historial.");
    }
}
