package asm;
import com.google.gson.*;
import com.sun.net.httpserver.*;
import javax.net.ssl.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;

/** Solo localhost con certificado generado para la prueba, sin trust-all. */
public final class ElasticConnectionTestTests {
    static int checks;
    static void check(boolean value,String name) {checks++;if(!value)throw new AssertionError(name);}
    static final class Server implements AutoCloseable {
        final HttpsServer server; int searchStatus=200,authStatus=200,rootStatus=200,searches,authenticated; String cluster="cluster-test"; boolean partial=false; String body;
        Server(Path file) throws Exception {
            KeyStore ks=KeyStore.getInstance("JKS");try(InputStream in=Files.newInputStream(file)){ks.load(in,"test-local-only".toCharArray());}
            KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(ks,"test-local-only".toCharArray());
            SSLContext ctx=SSLContext.getInstance("TLSv1.2");ctx.init(km.getKeyManagers(),null,null);
            server=HttpsServer.create(new InetSocketAddress(InetAddress.getByName("localhost"),0),0);
            server.setHttpsConfigurator(new HttpsConfigurator(ctx));
            server.createContext("/",this::handle);server.start();
        }
        String url(){return "https://localhost:"+server.getAddress().getPort();}
        void handle(HttpExchange x) throws IOException {
            String auth=x.getRequestHeaders().getFirst("Authorization");
            if(("Basic "+Base64.getEncoder().encodeToString("test-user:test-password".getBytes(StandardCharsets.UTF_8))).equals(auth)) authenticated++;
            String path=x.getRequestURI().getPath(),data;int status;
            if(path.equals("/_security/_authenticate")){status=authStatus;data="{\"username\":\"test-user\"}";}
            else if(path.equals("/itnow-asm/_search")){
                searches++;status=searchStatus;
                ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[1024];int n;while((n=x.getRequestBody().read(buf))!=-1)b.write(buf,0,n);body=new String(b.toByteArray(),StandardCharsets.UTF_8);
                data="{\"timed_out\":"+partial+",\"_shards\":{\"failed\":0},\"hits\":{\"hits\":[]}}";
            }else{status=rootStatus;data="{\"cluster_uuid\":\""+cluster+"\",\"version\":{\"number\":\"8.test\"}}";}
            byte[] bytes=data.getBytes(StandardCharsets.UTF_8);x.getResponseHeaders().set("Content-Type","application/json");x.sendResponseHeaders(status,bytes.length);
            try(OutputStream out=x.getResponseBody()){out.write(bytes);}x.close();
        }
        public void close(){server.stop(0);}
    }
    static JsonObject node(JsonObject report){return report.getAsJsonArray("nodes").get(0).getAsJsonObject();}
    static boolean result(JsonObject report,String value){return node(report).get("result").getAsString().equals(value);}
    public static void main(String[] args) throws Exception {
        if(args.length!=1)throw new IllegalArgumentException("Indicar truststore localhost generado para estas pruebas");
        Path cert=Paths.get(args[0]);Properties p=new Properties();p.setProperty("tls.trustStorePath",cert.toString());p.setProperty("connect.timeoutMs","2000");p.setProperty("read.timeoutMs","3000");
        SSLContext ssl=ElasticConnectionTest.context(p,"test-local-only");
        try(Server s=new Server(cert)){
            p.setProperty("elastic.nodes",s.url());
            JsonObject report=ElasticConnectionTest.run(p,"test-user","test-password",ssl);
            check(result(report,"OK"),"HTTPS con CA explicita y nombre correcto");
            check(report.get("allNodesPassed").getAsBoolean(),"Acceso completo");
            check(node(report).get("returnedDocuments").getAsInt()==0,"Cero documentos no es error");
            check(s.authenticated==3,"Basic Auth en tres llamadas de lectura");
            check(!report.toString().contains("test-password") && !report.toString().contains("Authorization"),"Informe sin password/cabecera");
            JsonObject query=new JsonParser().parse(s.body).getAsJsonObject();
            check(query.get("size").getAsInt()==1 && !query.get("_source").getAsBoolean(),"Consulta pequena sin contenido de documentos");
            check(query.getAsJsonObject("query").getAsJsonObject("bool").getAsJsonArray("must_not").size()==2,"Excluye onDemand y GroupedResult");
            // La CA de localhost se usa solo como fixture efimero, nunca se entrega.
            Path dir=Files.createTempDirectory("asm-ca-file-");
            try {
                KeyStore ks=KeyStore.getInstance("JKS");try(InputStream in=Files.newInputStream(cert)){ks.load(in,"test-local-only".toCharArray());}
                java.security.cert.X509Certificate ca=(java.security.cert.X509Certificate)ks.getCertificate("localhost-test");
                Path der=dir.resolve("ca.crt");Files.write(der,ca.getEncoded());
                String pem="-----BEGIN CERTIFICATE-----\n"+Base64.getMimeEncoder(64,new byte[]{'\n'}).encodeToString(ca.getEncoded())+"\n-----END CERTIFICATE-----\n";
                Path pemFile=dir.resolve("ca.pem");Files.write(pemFile,pem.getBytes(StandardCharsets.US_ASCII));
                Properties direct=new Properties();direct.putAll(p);direct.remove("tls.trustStorePath");direct.setProperty("tls.caCertificatePath",der.toString());
                check(result(ElasticConnectionTest.run(direct,"test-user","test-password",ElasticConnectionTest.context(direct,null)),"OK"),"CA DER directa sin password");
                direct.setProperty("tls.caCertificatePath",pemFile.toString());
                SSLContext directSsl=ElasticConnectionTest.context(direct,null);
                check(result(ElasticConnectionTest.run(direct,"test-user","test-password",directSsl),"OK"),"CA PEM directa sin password");
                int authenticatedBefore=s.authenticated;
                direct.setProperty("elastic.nodes",s.url().replace("localhost","127.0.0.1"));
                check(result(ElasticConnectionTest.run(direct,"test-user","test-password",directSsl),"TLS_HOSTNAME_OR_IP_MISMATCH"),"CA directa sigue validando nombre/IP");
                check(s.authenticated==authenticatedBefore,"CA directa no envia credenciales con nombre incorrecto");
                direct.setProperty("tls.trustStorePath",cert.toString());boolean rejected=false;
                try{ElasticConnectionTest.context(direct,"test-local-only");}catch(IllegalArgumentException e){rejected=true;}
                check(rejected,"No mezclar CA directa y truststore");direct.remove("tls.trustStorePath");
                Path empty=dir.resolve("vacio.crt");Files.write(empty,new byte[0]);direct.setProperty("tls.caCertificatePath",empty.toString());rejected=false;
                try{ElasticConnectionTest.context(direct,null);}catch(Exception e){rejected=true;}
                check(rejected,"CA vacia no habilita conexion sin validacion");
                direct.setProperty("tls.caCertificatePath",dir.resolve("no-existe.crt").toString());rejected=false;
                try{ElasticConnectionTest.context(direct,null);}catch(IOException e){rejected=true;}
                check(rejected,"CA ausente no cae a confianza global");
                Files.delete(empty);Files.delete(pemFile);Files.delete(der);
            } finally {try(java.util.stream.Stream<Path> files=Files.list(dir)){for(Path file:(Iterable<Path>)files::iterator)Files.deleteIfExists(file);}Files.delete(dir);}
            s.rootStatus=403;report=ElasticConnectionTest.run(p,"test-user","test-password",ssl);
            check(result(report,"OK") && report.get("sameCluster").getAsString().startsWith("NOT_CONFIRMED"),"Falta cluster:monitor/main no impide lectura");
            s.authStatus=403;report=ElasticConnectionTest.run(p,"test-user","test-password",ssl);
            check(result(report,"OK") && !node(report).get("authentication").getAsString().equals("OK"),"Autenticacion auxiliar 403 no impide search200");
            s.authStatus=401;s.searchStatus=401;check(result(ElasticConnectionTest.run(p,"test-user","test-password",ssl),"AUTH_FAILED"),"401 identificado");
            s.authStatus=200;s.searchStatus=403;check(result(ElasticConnectionTest.run(p,"test-user","test-password",ssl),"INDEX_ACCESS_FORBIDDEN"),"403 indice identificado");
            s.searchStatus=404;check(result(ElasticConnectionTest.run(p,"test-user","test-password",ssl),"INDEX_OR_ENDPOINT_NOT_FOUND"),"404 identificado");
            s.searchStatus=200;s.partial=true;check(result(ElasticConnectionTest.run(p,"test-user","test-password",ssl),"SEARCH_INCOMPLETE"),"Rechazo de timeout parcial");s.partial=false;
            int before=s.authenticated;
            report=ElasticConnectionTest.run(p,"test-user","test-password",SSLContext.getDefault());
            check(!report.get("allNodesPassed").getAsBoolean() && node(report).get("tls").getAsString().equals("FAILED"),"Certificado no confiable rechazado");
            check(before==s.authenticated,"No enviar credenciales si falla la confianza TLS");
            p.setProperty("elastic.nodes",s.url().replace("localhost","127.0.0.1"));
            report=ElasticConnectionTest.run(p,"test-user","test-password",ssl);
            check(result(report,"TLS_HOSTNAME_OR_IP_MISMATCH"),"CA confiable no omite validacion de IP/SAN");
            check(before==s.authenticated,"No enviar credenciales si falla nombre TLS");
            try(Server other=new Server(cert)){
                other.cluster="another-cluster";s.rootStatus=200;p.setProperty("elastic.nodes",s.url()+","+other.url());
                report=ElasticConnectionTest.run(p,"test-user","test-password",ssl);
                check(!report.get("allNodesPassed").getAsBoolean() && report.get("sameCluster").getAsString().equals("MISMATCH"),"Clusters distintos detectados");
            }
        }
        try(ServerSocket unused=new ServerSocket(0,1,InetAddress.getByName("localhost"))){p.setProperty("elastic.nodes","https://localhost:"+unused.getLocalPort());}
        check(result(ElasticConnectionTest.run(p,"test-user","test-password",ssl),"TCP_FAILED"),"Puerto cerrado identificado");
        for(String url:Arrays.asList("http://localhost:9200","https://u:password@localhost:9200","https://localhost:9200/path","https://localhost:9200?secret=x")){
            boolean fail=false;try{ElasticConnectionTest.endpoint(url);}catch(Exception e){fail=true;}check(fail,"URL insegura/no raiz rechazada");
        }
        check(ElasticConnectionTest.query(Instant.EPOCH,Instant.EPOCH.plusSeconds(60)).getAsJsonObject("query").getAsJsonObject("bool").getAsJsonArray("filter").size()==1,"Ventana explicita UTC");
        System.out.println("OK: "+checks+" comprobaciones HTTPS/consulta, todas sobre localhost. Nodos reales no probados.");
    }
}
