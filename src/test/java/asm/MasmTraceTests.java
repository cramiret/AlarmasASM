package asm;

import com.google.gson.*;
import java.net.*;
import java.time.*;
import java.util.*;
import java.nio.file.*;

public final class MasmTraceTests {
    static int checks;
    static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    static JsonObject hit(int n,int error,int test,int step,String type,boolean demand) {
        JsonObject h=ElasticReportTests.hit(n,error),s=h.getAsJsonObject("_source");
        String time=Instant.parse("2026-12-10T12:00:00Z").plusSeconds(n*5).toString();s.addProperty("@timestamp",time);h.getAsJsonArray("sort").set(0,new JsonPrimitive(time));
        s.addProperty("idTest",test);s.addProperty("idPaso",step);s.addProperty("type",type);s.addProperty("onDemand",demand);
        s.addProperty("nombreTest","Tour <script>alert(1)</script>");s.addProperty("errorMsg","Error <img src=x onerror=alert(1)>");return h;
    }
    static Properties properties() {
        Properties p=new Properties();p.setProperty("elastic.nodes","https://localhost:9200");p.setProperty("report.untilUtc","2026-12-10T12:03:00Z");
        p.setProperty("report.pageSize","2");return p;
    }
    static final class Transport implements ElasticWindowReader.Transport {
        final List<JsonObject> docs=new ArrayList<JsonObject>();int searches,closed;int failOnSearch=-1;String pit="pit-open";JsonObject first;
        Transport(){docs.add(hit(1,0,100,3,"Result",false));docs.add(hit(2,19,100,3,"Result",false));docs.add(hit(3,19,100,3,"GroupedResult",false));docs.add(hit(4,0,100,3,"Result",true));docs.add(hit(5,1,100,3,"Result",false));docs.add(hit(6,0,100,4,"Result",false));docs.add(hit(7,0,100,3,"Result",false));JsonObject invalid=hit(8,777,200,3,"Result",false);invalid.getAsJsonObject("_source").addProperty("idError","no-numerico");docs.add(invalid);docs.add(hit(9,19,200,3,"Result",false));docs.add(hit(10,19,201,3,"Result",false));}
        public ElasticConnectionTest.Reply request(URL node,String path,String method,JsonObject body) {
            if(path.contains("/_pit?"))return new ElasticConnectionTest.Reply(200,"{\"id\":\"pit-open\",\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}}");
            if(method.equals("DELETE")){closed++;check(body.get("id").getAsString().equals(pit),"Liberar ultimo PIT");return new ElasticConnectionTest.Reply(200,"{\"succeeded\":true}");}
            if(searches==failOnSearch)return new ElasticConnectionTest.Reply(503,"");
            if(first==null)first=body.deepCopy();
            JsonObject bool=body.getAsJsonObject("query").getAsJsonObject("bool");
            check(!bool.has("must_not") && bool.getAsJsonArray("filter").size()==2,"Consultar solo por ventana y MASM, sin ocultar excluidos");
            check(bool.getAsJsonArray("filter").get(1).getAsJsonObject().getAsJsonObject("term").get("technology").getAsString().equals("MASM"),"Filtro exacto MASM en cada pagina");
            JsonObject range=bool.getAsJsonArray("filter").get(0).getAsJsonObject().getAsJsonObject("range").getAsJsonObject("@timestamp");
            check(range.get("gte").getAsString().equals("2026-12-10T12:00:00Z") && range.get("lt").getAsString().equals("2026-12-10T12:03:00Z"),"Ventana fija de tres minutos");
            check(body.getAsJsonObject("pit").get("id").getAsString().equals(pit),"Paginacion conserva PIT vigente");
            int start=searches*2;JsonArray batch=new JsonArray();for(int i=start;i<Math.min(start+2,docs.size());i++)batch.add(docs.get(i));
            if(searches>0)check(body.getAsJsonArray("search_after").equals(docs.get(Math.min(start,docs.size())-1).getAsJsonArray("sort")),"Cursor de pagina correcto");
            JsonObject r=new JsonObject(),shards=new JsonObject(),hits=new JsonObject(),total=new JsonObject();r.addProperty("timed_out",false);
            shards.addProperty("total",1);shards.addProperty("successful",1);shards.addProperty("failed",0);r.add("_shards",shards);
            if(searches==0){total.addProperty("value",docs.size());total.addProperty("relation","eq");hits.add("total",total);}hits.add("hits",batch);r.add("hits",hits);
            pit="pit-page-"+(++searches);r.addProperty("pit_id",pit);return new ElasticConnectionTest.Reply(200,r.toString());
        }
    }
    static JsonObject run(Properties p,Transport t){return MasmTraceReport.reconstruct(p,new ElasticWindowReader(p,t));}
    static JsonObject trace(JsonObject r,int position){return r.getAsJsonArray("registros").get(position-1).getAsJsonObject().getAsJsonObject("procesamiento");}
    static String action(JsonObject r,int position){return trace(r,position).get("accion").getAsString();}
    public static void main(String[] args) throws Exception {
        Properties p=properties();Transport t=new Transport();JsonObject r=run(p,t);
        check(r.get("lecturaCompleta").getAsBoolean() && r.getAsJsonArray("registros").size()==10,"Conservar todos los registros aunque haya errores de procesamiento");
        check(action(r,1).equals("OK_SIN_INCIDENCIA"),"Registrar OK sin abrir incidencia");
        check(action(r,2).equals("WARNING"),"19 confirmado produce WARNING");
        check(trace(r,2).getAsJsonObject("antes").get("contador").getAsInt()==0 && trace(r,2).getAsJsonObject("despues").get("contador").getAsInt()==1,"Contador antes/despues del primer fallo");
        check(action(r,3).equals("EXCLUIDO") && action(r,4).equals("EXCLUIDO"),"GroupedResult y onDemand visibles, sin afectar motor");
        check(action(r,5).equals("DOWN") && trace(r,5).getAsJsonObject("despues").get("contador").getAsInt()==2,"Dos fallos pueden producir DOWN dentro de tres minutos");
        check(action(r,6).equals("OK_SIN_INCIDENCIA") && action(r,7).equals("RECUPERACION"),"Solo el OK del mismo paso recupera");
        check(action(r,8).equals("ERROR_VALIDACION") && action(r,9).equals("BLOQUEADO_POR_ERROR_PREVIO"),"Codigo no numerico no permite continuidad falsa");
        check(action(r,10).equals("WARNING"),"Otros tours pueden seguir evaluandose con trazabilidad");
        check(!r.get("procesamientoCompleto").getAsBoolean() && r.get("estadoEjecucion").getAsString().equals("PROCESAMIENTO_INCOMPLETO"),"Distinguir lectura completa de evaluacion incompleta");
        check(r.getAsJsonArray("incidencias").size()==2,"Una incidencia recuperada y otra warning");
        check(!r.toString().contains("pit-page-") && !r.toString().contains("pit-open"),"No guardar identificadores PIT reales en el reporte");
        check(r.getAsJsonObject("lectura").getAsJsonObject("primeraConsulta").getAsJsonObject("pit").get("id").getAsString().equals("<PIT_TEMPORAL>"),"Consulta registrada con PIT anonimizado");
        String html=MasmTraceReport.html(r);
        check(html.contains("Registros recibidos") && html.contains("ERROR_VALIDACION") && html.contains("Ver registro completo"),"HTML incluye listado, errores y fuente");
        check(!html.contains("<script>") && !html.contains("<img src=x"),"Escapar todos los textos de Elastic");
        t=new Transport();t.docs.remove(9);t.docs.remove(8);t.docs.remove(7);r=run(properties(),t);
        check(r.get("estadoEjecucion").getAsString().equals("COMPLETADA"),"Ventana valida con 19 completa sin errores");
        t=new Transport();t.docs.get(1).getAsJsonObject("_source").addProperty("@timestamp","fecha-invalida");r=run(properties(),t);
        check(r.get("lecturaCompleta").getAsBoolean() && action(r,2).equals("ERROR_VALIDACION"),"Registro con fecha fuente invalida no desaparece del listado");
        t=new Transport();t.docs.get(0).getAsJsonObject("_source").remove("idTest");r=run(properties(),t);
        check(action(r,1).equals("ERROR_VALIDACION") && action(r,2).equals("BLOQUEADO_POR_ERROR_PREVIO"),"Sin clave confiable se evita evaluar continuidad global");
        t=new Transport();t.failOnSearch=1;r=run(properties(),t);
        check(!r.get("lecturaCompleta").getAsBoolean() && r.getAsJsonArray("registros").size()==2,"Conservar listado parcial marcado tras fallo de pagina");
        check(action(r,1).equals("NO_PROCESADO_LECTURA_INCOMPLETA") && !r.has("incidencias"),"No aplicar motor sobre lectura parcial");
        check(t.closed==1,"Liberar PIT tras fallo de lectura");
        Path dir=Files.createTempDirectory("asm-traza-");try {
            p.setProperty("report.outputDirectory",dir.toString());Path out=MasmTraceReport.save(p,r);
            check(Files.exists(out.resolve("traza-masm.html")) && Files.exists(out.resolve("traza-masm.json")),"Guardar ambos formatos de trazabilidad");
        }finally{try(java.util.stream.Stream<Path> files=Files.walk(dir)){for(Path file:(Iterable<Path>)files.sorted(Comparator.reverseOrder())::iterator)Files.delete(file);}}
        System.out.println("OK: "+checks+" comprobaciones de traza MASM de tres minutos.");
    }
}
