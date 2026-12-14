package asm.notifytest;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** HTTPS Elastic y SMTP locales; ejecuta el JAR final sin contactar datos reales. */
public final class IntegratedMailTests {
    static int checks;static Path root,jar;static void check(boolean pass,String message){checks++;if(!pass)throw new AssertionError(message);}
    static final class Elastic implements AutoCloseable {
        final HttpsServer server;final ExecutorService executor=Executors.newFixedThreadPool(2);final JsonArray docs=new JsonArray();String pit="pit-0",until;int queries,closed;boolean partial;volatile Throwable failure;
        Elastic()throws Exception {
            server=HttpsServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),0),0);server.setHttpsConfigurator(new HttpsConfigurator(TransportTests.serverContext));server.setExecutor(executor);
            Instant base=Instant.now().minusSeconds(600).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);for(int i=1;i<=6;i++) {
                JsonObject source=new JsonObject();source.addProperty("id","r-"+i);source.addProperty("idTest",i<=3?100:i<=5?200:300);source.addProperty("idPaso",3);source.addProperty("idRobot",2);source.addProperty("idGrupTest",500);source.addProperty("idError",i==3?0:999);source.addProperty("technology","MASM");source.addProperty("type","Result");source.addProperty("nombreTest",i<=3?"BETA_Pixel9":i<=5?"BETA_iPhone17":"BETA_Warning");source.addProperty("nombrePaso","Login");source.addProperty("nombreRobot","RobotBeta");source.addProperty("errorMsg",i==3?"":"Fallo local");String time=base.plusSeconds(i).toString();source.addProperty("@timestamp",time);JsonObject hit=new JsonObject();hit.addProperty("_index",".ds-itnow-asm-2026.12.01-000001");hit.addProperty("_id","doc-"+i);hit.add("_source",source);JsonArray sort=new JsonArray();sort.add(time);sort.add(i);hit.add("sort",sort);docs.add(hit);
            }
            server.createContext("/",exchange->{try {
                String auth=exchange.getRequestHeaders().getFirst("Authorization");check(("Basic "+Base64.getEncoder().encodeToString("unit-elastic:elastic-password".getBytes(StandardCharsets.UTF_8))).equals(auth),"Autenticacion Elastic de test");
                String path=exchange.getRequestURI().getPath();JsonObject response=new JsonObject();
                if(path.equals("/itnow-asm/_pit")){response.addProperty("id",pit);response.add("_shards",shards());}
                else if(path.equals("/_pit") && exchange.getRequestMethod().equals("DELETE")){closed++;response.addProperty("succeeded",true);}
                else if(path.equals("/_search")) {
                    JsonObject query=JsonParser.parseReader(new InputStreamReader(exchange.getRequestBody(),StandardCharsets.UTF_8)).getAsJsonObject();
                    JsonArray filter=query.getAsJsonObject("query").getAsJsonObject("bool").getAsJsonArray("filter");
                    check(filter.size()==4,"Todas las paginas filtran tiempo/MASM/BETA/Result");
                    check(filter.get(1).getAsJsonObject().getAsJsonObject("term").get("technology").getAsString().equals("MASM"),"Filtro MASM");
                    check(filter.get(2).toString().contains("*BETA_*") && filter.get(2).toString().contains("*Beta*"),"Ambas alternativas BETA");
                    JsonObject range=filter.get(0).getAsJsonObject().getAsJsonObject("range").getAsJsonObject("@timestamp");String end=range.get("lt").getAsString();
                    check(Duration.between(Instant.parse(range.get("gte").getAsString()),Instant.parse(end)).equals(Duration.ofHours(48)),"Ventana configurable de 48h exactas");
                    if(until==null)until=end;check(until.equals(end),"No mover ventana durante paginacion");queries++;
                    if(partial && queries==2){LocalWebhook.respond(exchange,503,LocalWebhook.error("test"));return;}
                    int offset=query.has("search_after")?query.getAsJsonArray("search_after").get(1).getAsInt():0;int size=query.get("size").getAsInt();JsonArray page=new JsonArray();for(int i=offset;i<Math.min(offset+size,docs.size());i++)page.add(docs.get(i));JsonObject hits=new JsonObject(),total=new JsonObject();total.addProperty("value",docs.size());total.addProperty("relation","eq");if(offset==0)hits.add("total",total);hits.add("hits",page);response.add("hits",hits);response.addProperty("timed_out",false);response.add("_shards",shards());response.addProperty("pit_id",pit="pit-"+queries);
                }else throw new AssertionError("Ruta no prevista");LocalWebhook.respond(exchange,200,response);
            }catch(Throwable t){failure=t;try{LocalWebhook.respond(exchange,500,LocalWebhook.error("test"));}catch(IOException ignored){}}});server.start();
        }
        static JsonObject shards(){JsonObject s=new JsonObject();s.addProperty("total",1);s.addProperty("successful",1);s.addProperty("failed",0);return s;}
        public void close(){server.stop(0);executor.shutdownNow();if(failure!=null)throw new AssertionError(failure);}
    }
    static Path config(Elastic elastic,int smtpPort,String name)throws Exception {
        Properties p=TransportTests.properties(smtpPort);p.setProperty("elastic.nodes","https://localhost:"+elastic.server.getAddress().getPort());p.setProperty("tls.caCertificatePath",TransportTests.ca.toString());p.setProperty("report.pageSize","2");p.setProperty("report.outputDirectory",root.resolve(name).toString());p.setProperty("mail.journalDirectory",root.resolve(name+"-recibos").toString());p.setProperty("mail.batchDelayMs","2500");p.setProperty("auth.elastic.username","unit-elastic");p.setProperty("auth.elastic.password","elastic-password");p.setProperty("auth.smtp.username","unit-user");p.setProperty("auth.smtp.password","unit-password");Path file=root.resolve(name+".properties");try(Writer out=Files.newBufferedWriter(file,StandardCharsets.UTF_8)){p.store(out,"SOLO SERVICIOS SIMULADOS");}return file;
    }
    static int run(String mode,Path configuration)throws Exception {
        return run(mode,configuration,mode.equals("query-send")?"48":null);
    }
    static int run(String mode,Path configuration,String hours)throws Exception {
        List<String> command=new ArrayList<String>(Arrays.asList(Paths.get(System.getProperty("java.home"),"bin","java").toString(),"-jar",jar.toString(),mode,configuration.toString()));if(hours!=null)command.add(hours);
        ProcessBuilder pb=new ProcessBuilder(command);pb.environment().put("ASM_SMTP_USER","ignored-env");pb.environment().put("ASM_SMTP_PASSWORD","ignored-env-password");pb.environment().put("ASM_ELASTIC_USER","ignored-env");pb.environment().put("ASM_ELASTIC_PASSWORD","ignored-env-password");pb.redirectErrorStream(true);Process child=pb.start();if(!child.waitFor(35,TimeUnit.SECONDS)){child.destroyForcibly();throw new AssertionError("JAR no termino");}ByteArrayOutputStream log=new ByteArrayOutputStream();byte[] b=new byte[1024];int n;while((n=child.getInputStream().read(b))!=-1)log.write(b,0,n);String text=new String(log.toByteArray(),StandardCharsets.UTF_8);check(!text.contains("unit-password") && !text.contains("elastic-password") && !text.contains("ignored-env-password"),"Sin passwords en consola");if(child.exitValue()!=0 && mode.equals("resume-send"))throw new AssertionError(text);return child.exitValue();
    }
    public static void main(String[] args)throws Exception {
        jar=Paths.get(args[0]).toAbsolutePath();root=Files.createTempDirectory("asm-elastic-smtp-");TransportTests.temporary=root;TransportTests.ca=Paths.get(args[2]).toAbsolutePath();KeyStore keys=KeyStore.getInstance("JKS");try(InputStream in=Files.newInputStream(Paths.get(args[1]))){keys.load(in,"test-local-only".toCharArray());}KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(keys,"test-local-only".toCharArray());TransportTests.serverContext=SSLContext.getInstance("TLS");TransportTests.serverContext.init(km.getKeyManagers(),null,null);
        try {
            Path configuration;try(Elastic elastic=new Elastic();TransportTests.Smtp smtp=new TransportTests.Smtp(4)){smtp.start();configuration=config(elastic,smtp.listener.getLocalPort(),"correcta");check(run("query-send",configuration,"101")==1 && elastic.queries==0 && smtp.dataCount==0,"Rechazar 101 horas antes de conectar a servicios");check(run("query-send",configuration)==0,"Consulta y envio integrados completan");smtp.worker.join(5000);check(elastic.queries==4 && elastic.closed==1,"Todas las paginas y liberacion de PIT");check(smtp.dataCount==2 && smtp.recipientCount==2,"Un correo por cada uno de los dos DOWN, no por WARNING ni UP");MimeMessage first=new MimeMessage(Session.getInstance(new Properties()),new ByteArrayInputStream(smtp.messages.get(0).getBytes(StandardCharsets.UTF_8)));MimeMultipart parts=(MimeMultipart)first.getContent();check(parts.getBodyPart(0).getContent().toString().contains("Recuperación posterior UTC"),"DOWN historico aclara recuperacion posterior");}
            Properties p=new Properties();try(Reader in=Files.newBufferedReader(configuration,StandardCharsets.UTF_8)){p.load(in);}Path reportFile=MailBatchService.latest(p);JsonObject report=MailBatchService.readReport(reportFile);check(report.getAsJsonObject("resumen").get("alcanzaronDown").getAsInt()==2 && report.getAsJsonObject("resumen").get("soloWarning").getAsInt()==1 && report.getAsJsonObject("resumen").get("recuperadas").getAsInt()==1,"Contadores y estados del reporte coinciden con correos");check(run("resume-send",configuration)==0,"Reanudar no requiere Elastic ni SMTP disponibles");JsonObject summary=Settings.object(reportFile.getParent().resolve("resumen-envios.json"));check(summary.get("omitidosYaAceptados").getAsInt()==2 && summary.get("aceptadosEstaEjecucion").getAsInt()==0,"Recibos evitan duplicados tras reinicio");
            try(Elastic broken=new Elastic()){broken.partial=true;Path fail=config(broken,1,"fallida");check(run("query-send",fail)==1,"Pagina fallida bloquea envios");Properties cfg=new Properties();try(Reader in=Files.newBufferedReader(fail,StandardCharsets.UTF_8)){cfg.load(in);}JsonObject incomplete=MailBatchService.readReport(MailBatchService.latest(cfg));check(!incomplete.get("lecturaCompleta").getAsBoolean() && !Files.exists(root.resolve("fallida-recibos")),"No crear recibos SMTP con lectura incompleta");}
            try(java.util.stream.Stream<Path> files=Files.walk(root)){for(Path f:(Iterable<Path>)files::iterator)if(f.toString().endsWith(".json") || f.toString().endsWith(".html")){String text=new String(Files.readAllBytes(f),StandardCharsets.UTF_8);check(!text.contains("unit-password") && !text.contains("elastic-password"),"Credenciales de config ausentes de reportes");}}
            System.out.println("OK: "+checks+" comprobaciones del JAR integrado: 48h, bloqueo de 101h, credenciales desde config, recuperacion y reanudacion sin duplicar. Solo servicios locales, sin SQL.");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root)){for(Path path:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(path);}}
    }
}
