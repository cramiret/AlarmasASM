package asm;

import com.google.gson.*;
import java.net.*;
import java.time.*;
import java.util.*;
import java.nio.file.*;
import javax.net.ssl.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.security.*;
import java.nio.charset.StandardCharsets;

public final class ElasticReportTests {
    static int checks;
    static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    static JsonObject hit(int n,int error) {
        JsonObject h=new JsonObject(),s=new JsonObject();h.addProperty("_index",".ds-itnow-asm-2026.12.09-000001");h.addProperty("_id","doc-"+n);
        s.addProperty("id","resultado-"+n);s.addProperty("type","Result");s.addProperty("idTest",100);s.addProperty("idPaso",3);s.addProperty("idRobot",9);s.addProperty("idError",error);s.addProperty("technology","MASM");
        String time=Instant.parse("2026-12-09T12:00:00Z").plusSeconds(n*60).toString();s.addProperty("@timestamp",time);h.add("_source",s);
        JsonArray sort=new JsonArray();sort.add(time);sort.add(n);h.add("sort",sort);return h;
    }
    static Properties properties(){Properties p=new Properties();p.setProperty("elastic.nodes","https://localhost:9200");p.setProperty("report.clientIndices","itnow-asm:1");p.setProperty("report.untilUtc","2026-12-09T15:00:00Z");p.setProperty("report.pageSize","2");return p;}
    static final class Fake implements ElasticWindowReader.Transport {
        int searches,closes;boolean timeout,failedShard,repeat,shortPage,closeFails,badCode;int openStatus=200,unknown=0;
        String pit="pit-open",closed;final List<JsonObject> docs=new ArrayList<JsonObject>(Arrays.asList(hit(1,1),hit(2,1),hit(3,0)));
        public ElasticConnectionTest.Reply request(URL node,String path,String method,JsonObject body) {
            if(path.contains("/_pit?") && method.equals("POST"))return new ElasticConnectionTest.Reply(openStatus,"{\"id\":\"pit-open\",\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}}");
            if(method.equals("DELETE")){closes++;closed=body.get("id").getAsString();if(closeFails)throw new IllegalArgumentException("Cierre simulado");return new ElasticConnectionTest.Reply(200,"{\"succeeded\":true}");}
            check(method.equals("POST") && path.startsWith("/_search?"),"Busqueda PIT sin indice en URL");
            check(body.getAsJsonObject("pit").get("id").getAsString().equals(pit),"Usar ultimo PIT recibido");
            check(body.get("track_total_hits").getAsBoolean()==(searches==0) && body.get("_source").getAsBoolean(),"Contar total exacto solo en la primera pagina y traer fuentes");
            JsonObject range=body.getAsJsonObject("query").getAsJsonObject("bool").getAsJsonArray("filter").get(0).getAsJsonObject().getAsJsonObject("range").getAsJsonObject("@timestamp");
            check(range.get("gte").getAsString().equals("2026-12-09T12:00:00Z") && range.get("lt").getAsString().equals("2026-12-09T15:00:00Z"),"Ventana fija de tres horas");
            if(searches>0 && !repeat)check(body.getAsJsonArray("search_after").equals(docs.get(Math.min(searches*2,docs.size())-1).getAsJsonArray("sort")),"search_after conserva orden de desempate");
            int start=repeat?0:searches*2;JsonArray hits=new JsonArray();
            if(!shortPage || searches==0)for(int i=start;i<Math.min(start+2,docs.size());i++)hits.add(docs.get(i));
            if(unknown!=0 && hits.size()>0)hits.get(0).getAsJsonObject().getAsJsonObject("_source").addProperty("idError",unknown);
            if(badCode && hits.size()>0)hits.get(0).getAsJsonObject().getAsJsonObject("_source").addProperty("idError","no-numerico");
            searches++;pit="pit-search-"+searches;
            JsonObject response=new JsonObject();response.addProperty("pit_id",pit);response.addProperty("timed_out",timeout);
            JsonObject shards=new JsonObject();shards.addProperty("failed",failedShard?1:0);shards.addProperty("total",1);shards.addProperty("successful",failedShard?0:1);response.add("_shards",shards);
            JsonObject data=new JsonObject(),total=new JsonObject();total.addProperty("value",docs.size());total.addProperty("relation","eq");if(body.get("track_total_hits").getAsBoolean())data.add("total",total);data.add("hits",hits);response.add("hits",data);
            return new ElasticConnectionTest.Reply(200,response.toString());
        }
    }
    static JsonObject run(Properties p,Fake fake){return ElasticIncidentReport.reconstruct(p,new ElasticWindowReader(p,fake));}
    static void incomplete(JsonObject result,String label){check(!result.get("lecturaCompleta").getAsBoolean() && !result.has("incidencias"),label);}
    public static void main(String[] args) throws Exception {
        Properties p=properties();Fake f=new Fake();JsonObject r=run(p,f);
        check(r.get("lecturaCompleta").getAsBoolean(),"Paginacion completa");
        check(f.searches==3 && f.closes==1 && f.closed.equals(f.pit),"Cerrar ultimo PIT incluso tras pagina vacia");
        check(r.getAsJsonObject("resumen").get("recuperadas").getAsInt()==1 && r.getAsJsonObject("resumen").get("alcanzaronDown").getAsInt()==1,"Ciclo cruza paginas y recupera con UP=1");
        check(r.getAsJsonObject("lectura").get("documentosRecibidos").getAsInt()==3,"No limitar a primeros diez documentos");
        f=new Fake();f.timeout=true;incomplete(run(p,f),"Timeout no publica incidencias parciales");check(f.closes==1,"Cerrar PIT tras timeout");
        f=new Fake();f.failedShard=true;incomplete(run(p,f),"Shards fallidos invalidan resultado");
        f=new Fake();f.repeat=true;incomplete(run(p,f),"Cursor repetido no produce bucle infinito");
        f=new Fake();f.shortPage=true;incomplete(run(p,f),"Pagina vacia prematura invalida total");
        f=new Fake();f.openStatus=403;incomplete(run(p,f),"Permiso PIT insuficiente no cae a paginacion insegura");check(f.searches==0,"No buscar sin PIT");
        f=new Fake();f.unknown=999;check(run(p,f).get("lecturaCompleta").getAsBoolean(),"Codigo entero no cero se admite como fallo sin catalogo");
        f=new Fake();f.badCode=true;incomplete(run(p,f),"Codigo no numerico no se inventa como OK");check(f.closes==1,"Cerrar PIT tras fallo de normalizacion");
        f=new Fake();f.closeFails=true;r=run(p,f);check(r.get("lecturaCompleta").getAsBoolean() && !r.getAsJsonObject("lectura").get("pitLiberado").getAsBoolean(),"Fallo al liberar PIT no inventa datos incompletos");
        Properties limit=properties();limit.setProperty("report.maxDocuments","2");incomplete(run(limit,new Fake()),"Limite de documentos no trunca silenciosamente");
        f=new Fake();f.docs.clear();r=run(p,f);check(r.get("lecturaCompleta").getAsBoolean() && r.getAsJsonArray("incidencias").size()==0,"Ventana vacia completa es valida");
        f=new Fake();JsonObject same=hit(2,1);same.getAsJsonObject("_source").addProperty("@timestamp",hit(1,1).getAsJsonObject("_source").get("@timestamp").getAsString());same.getAsJsonArray("sort").set(0,hit(1,1).getAsJsonArray("sort").get(0));f.docs.set(1,same);r=run(p,f);
        check(r.get("estadoEjecucion").getAsString().equals("COMPLETADA_CON_OBSERVACIONES"),"Empates conservan lectura y señalan contadores ambiguos");
        Path dir=Files.createTempDirectory("asm-report-save-");try {
            p.setProperty("report.outputDirectory",dir.toString());Path one=ElasticIncidentReport.save(p,r),two=ElasticIncidentReport.save(p,r);
            check(!one.equals(two) && Files.exists(one.resolve("incidencias.json")) && Files.exists(one.resolve("incidencias.html")),"Cada ejecucion conserva sus reportes");
            JsonObject error=new JsonObject();error.addProperty("lecturaCompleta",false);error.addProperty("error","fallo <script>");
            check(ElasticIncidentReport.html(error).contains("Lectura incompleta") && !ElasticIncidentReport.html(error).contains("<script>"),"HTML de error no parece reporte sin incidencias");
        } finally {try(java.util.stream.Stream<Path> files=Files.walk(dir)){for(Path file:(Iterable<Path>)files.sorted(Comparator.reverseOrder())::iterator)Files.delete(file);}}
        if(args.length==1)realHttps(Paths.get(args[0]));
        System.out.println("OK: "+checks+" comprobaciones de paginacion/reporte. Sin nodos reales ni SQL.");
    }
    static void realHttps(Path keyStore) throws Exception {
        KeyStore ks=KeyStore.getInstance("JKS");try(InputStream in=Files.newInputStream(keyStore)){ks.load(in,"test-local-only".toCharArray());}
        KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(ks,"test-local-only".toCharArray());SSLContext context=SSLContext.getInstance("TLSv1.2");context.init(km.getKeyManagers(),null,null);
        HttpsServer server=HttpsServer.create(new InetSocketAddress(InetAddress.getByName("localhost"),0),0);server.setHttpsConfigurator(new HttpsConfigurator(context));Fake fake=new Fake();
        server.createContext("/",x->{try {
            String expected="Basic "+Base64.getEncoder().encodeToString("test-user:test-password".getBytes(StandardCharsets.UTF_8));
            if(!expected.equals(x.getRequestHeaders().getFirst("Authorization")))throw new AssertionError("Falta autenticacion HTTPS");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[2048];int n;while((n=x.getRequestBody().read(buffer))!=-1)bytes.write(buffer,0,n);
            JsonObject body=bytes.size()==0?null:new JsonParser().parse(new String(bytes.toByteArray(),StandardCharsets.UTF_8)).getAsJsonObject();
            ElasticConnectionTest.Reply reply=fake.request(new URL("https://localhost"),x.getRequestURI().toString(),x.getRequestMethod(),body);byte[] out=reply.body.getBytes(StandardCharsets.UTF_8);x.sendResponseHeaders(reply.status,out.length);try(OutputStream stream=x.getResponseBody()){stream.write(out);}
        }catch(Exception error){x.sendResponseHeaders(500,-1);}finally{x.close();}});server.start();
        try {
            Properties p=properties();p.setProperty("elastic.nodes","https://localhost:"+server.getAddress().getPort());p.setProperty("tls.trustStorePath",keyStore.toString());
            JsonObject r=ElasticIncidentReport.reconstruct(p,new ElasticWindowReader(p,"test-user","test-password",ElasticConnectionTest.context(p,"test-local-only")));
            check(r.get("lecturaCompleta").getAsBoolean() && fake.closes==1,"Integracion HTTPS real local, Basic Auth, PIT y paginas");
            check(!r.toString().contains("test-password") && !r.toString().contains("Authorization"),"Reporte sin password/cabecera HTTP");
        }finally{server.stop(0);}
    }
}
