package asm;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** Detecta respuesta HTTP sin cargar credenciales ni modificar el diagnostico HTTPS. */
public final class ElasticHttpProbe {
    private ElasticHttpProbe() {}
    public static void main(String[] args) {
        try {
            if(args.length!=1) throw new IllegalArgumentException("Indicar archivo de configuracion de nodos HTTPS");
            Properties p=new Properties();
            try(Reader in=Files.newBufferedReader(Paths.get(args[0]),StandardCharsets.UTF_8)){p.load(in);}
            JsonObject report=run(p);
            Path out=Paths.get(p.getProperty("httpProbe.reportPath","diagnosticos/elastic-http-report.json")).toAbsolutePath();
            Files.createDirectories(out.getParent());
            Files.write(out,new GsonBuilder().setPrettyPrinting().create().toJson(report).getBytes(StandardCharsets.UTF_8));
            System.out.println("Informe HTTP: "+out);
            for(JsonElement e:report.getAsJsonArray("nodes")) {
                JsonObject n=e.getAsJsonObject();System.out.println(n.get("node").getAsString()+" -> "+n.get("result").getAsString());
            }
            System.out.println("No se leyeron ni enviaron credenciales. Esta prueba NO valida permisos ni autenticacion.");
            if(!report.get("allNodesRespondedHttp").getAsBoolean()) System.exit(2);
        } catch(Exception error) {
            System.err.println("Prueba HTTP no ejecutada: "+error.getClass().getSimpleName()+". Revisar configuracion y permisos locales.");System.exit(1);
        }
    }
    static JsonObject run(Properties p) throws Exception {
        String stream=p.getProperty("elastic.dataStream","itnow-asm");
        if(!stream.matches("[A-Za-z0-9._-]+")) throw new IllegalArgumentException("Indice invalido");
        String[] nodes=p.getProperty("elastic.nodes","").split(",");
        if(nodes.length<1 || nodes.length>10) throw new IllegalArgumentException("Configurar entre uno y diez nodos");
        List<URL> urls=new ArrayList<URL>();
        // Se conservan las URL HTTPS originales para el diagnostico normal.
        for(String raw:nodes) {
            URL https=ElasticConnectionTest.endpoint(raw.trim());
            urls.add(new URL("http",https.getHost(),ElasticConnectionTest.port(https),"/"));
        }
        int connect=ElasticConnectionTest.positive(p,"connect.timeoutMs",5000);
        int read=ElasticConnectionTest.positive(p,"read.timeoutMs",15000);
        Instant until=Instant.now(),from=until.minusSeconds(ElasticConnectionTest.positive(p,"query.lookbackMinutes",60)*60L);
        byte[] body=new Gson().toJson(ElasticConnectionTest.query(from,until)).getBytes(StandardCharsets.UTF_8);
        JsonObject report=new JsonObject();report.addProperty("javaVersion",System.getProperty("java.version"));
        report.addProperty("os",System.getProperty("os.name"));report.addProperty("mode","HTTP_WITHOUT_CREDENTIALS");
        report.addProperty("authentication","NOT_TESTED");report.addProperty("indexAccess","NOT_VERIFIED");
        JsonArray results=new JsonArray();boolean all=true;
        for(URL url:urls) {
            JsonObject n=new JsonObject();n.addProperty("node",url.toString());n.addProperty("tcp","NOT_TESTED");
            try(Socket tcp=new Socket()) {tcp.connect(new InetSocketAddress(url.getHost(),url.getPort()),connect);n.addProperty("tcp","OK");}
            catch(IOException error) {
                n.addProperty("tcp","FAILED");n.addProperty("tcpFailure",ElasticConnectionTest.networkFailure(error));n.addProperty("result","TCP_FAILED");
                results.add(n);all=false;continue;
            }
            HttpURLConnection c=null;
            try {
                c=(HttpURLConnection)new URL(url,"/"+stream+"/_search?allow_partial_search_results=false").openConnection();
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(connect);c.setReadTimeout(read);c.setRequestMethod("POST");
                c.setRequestProperty("Accept","application/json");c.setRequestProperty("Content-Type","application/json; charset=UTF-8");
                c.setDoOutput(true);c.setFixedLengthStreamingMode(body.length);
                try(OutputStream out=c.getOutputStream()){out.write(body);}
                int status=c.getResponseCode();
                if(status<100) throw new IOException("Respuesta sin estado HTTP");
                n.addProperty("httpStatus",status);n.addProperty("authenticationChallengePresent",c.getHeaderField("WWW-Authenticate")!=null);
                n.addProperty("result",status==401?"HTTP_AUTHENTICATION_REQUIRED":status==403?"HTTP_FORBIDDEN_WITHOUT_CREDENTIALS":status>=300&&status<400?"HTTP_REDIRECT_NOT_FOLLOWED":"HTTP_RESPONSE_ONLY");
                n.addProperty("note","Una respuesta HTTP no demuestra credenciales validas ni acceso al indice. No se guarda el cuerpo remoto.");
            } catch(IOException error) {
                n.addProperty("result","NO_USABLE_HTTP_RESPONSE");n.addProperty("note","Puede ser un puerto exclusivo HTTPS, un intermediario o un fallo de red; no demuestra por si solo la causa.");all=false;
            } finally {if(c!=null)c.disconnect();}
            results.add(n);
        }
        report.add("nodes",results);report.addProperty("allNodesRespondedHttp",all);return report;
    }
}
