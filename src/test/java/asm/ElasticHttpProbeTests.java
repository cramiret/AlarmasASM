package asm;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.net.*;
import java.io.*;
import java.util.*;

/** Verifica ausencia de credenciales y redirecciones exclusivamente en localhost. */
public final class ElasticHttpProbeTests {
    static int checks;
    static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    static JsonObject node(JsonObject report){return report.getAsJsonArray("nodes").get(0).getAsJsonObject();}
    public static void main(String[] args) throws Exception {
        final int[] status={401},calls={0},redirects={0},credentials={0};
        final boolean[] queryOk={false};
        HttpServer server=HttpServer.create(new InetSocketAddress(InetAddress.getByName("localhost"),0),0);
        server.createContext("/itnow-asm/_search",x->{
            calls[0]++;
            if(x.getRequestHeaders().getFirst("Authorization")!=null || x.getRequestHeaders().getFirst("Cookie")!=null)credentials[0]++;
            ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[1024];int len;
            while((len=x.getRequestBody().read(buf))!=-1)b.write(buf,0,len);
            JsonObject q=new JsonParser().parse(new String(b.toByteArray(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            queryOk[0]=x.getRequestMethod().equals("POST") && q.get("size").getAsInt()==1 && !q.get("_source").getAsBoolean();
            if(status[0]==401)x.getResponseHeaders().set("WWW-Authenticate","Basic realm=localhost");
            if(status[0]==302)x.getResponseHeaders().set("Location","http://localhost:"+server.getAddress().getPort()+"/redirect-target");
            x.sendResponseHeaders(status[0],-1);x.close();
        });
        server.createContext("/redirect-target",x->{redirects[0]++;x.sendResponseHeaders(200,-1);x.close();});
        server.start();
        Properties p=new Properties();p.setProperty("elastic.nodes","https://localhost:"+server.getAddress().getPort());
        p.setProperty("connect.timeoutMs","1000");p.setProperty("read.timeoutMs","1000");
        try {
            JsonObject report=ElasticHttpProbe.run(p);
            check(node(report).get("result").getAsString().equals("HTTP_AUTHENTICATION_REQUIRED"),"401 identifica servicio HTTP sin autenticar");
            check(report.get("authentication").getAsString().equals("NOT_TESTED") && report.get("indexAccess").getAsString().equals("NOT_VERIFIED"),"No afirmar validacion de credenciales o indice");
            check(node(report).get("authenticationChallengePresent").getAsBoolean(),"Identificar solicitud de autenticacion");
            check(queryOk[0],"Consulta de lectura minima");
            status[0]=302;report=ElasticHttpProbe.run(p);
            check(node(report).get("result").getAsString().equals("HTTP_REDIRECT_NOT_FOLLOWED") && redirects[0]==0,"No seguir redirecciones");
            status[0]=200;report=ElasticHttpProbe.run(p);
            check(node(report).get("result").getAsString().equals("HTTP_RESPONSE_ONLY"),"200 sin leer JSON no afirma acceso a indice");
            status[0]=400;report=ElasticHttpProbe.run(p);
            check(node(report).get("httpStatus").getAsInt()==400,"400 no se confunde con rechazo de credenciales");
            check(credentials[0]==0 && calls[0]==4,"Ninguna llamada envia credenciales/cookies ni reintenta autenticacion");
            p.setProperty("elastic.nodes","https://localhost:"+server.getAddress().getPort()+",https://user:secret@localhost:1");
            boolean rejected=false;try{ElasticHttpProbe.run(p);}catch(IllegalArgumentException e){rejected=true;}
            check(rejected && calls[0]==4,"Validar todos los nodos antes de acceder a red");
        } finally {server.stop(0);}
        try(ServerSocket port=new ServerSocket(0,1,InetAddress.getByName("localhost"))){p.setProperty("elastic.nodes","https://localhost:"+port.getLocalPort());}
        JsonObject failed=node(ElasticHttpProbe.run(p));
        check(failed.get("tcp").getAsString().equals("FAILED") && failed.has("tcpFailure"),"Detalle de fallo TCP");
        check(ElasticConnectionTest.networkFailure(new SocketTimeoutException()).equals("CONNECT_TIMEOUT"),"Timeout distinguible");
        check(ElasticConnectionTest.networkFailure(new NoRouteToHostException()).equals("NO_ROUTE_TO_HOST"),"Ruta distinguible");
        System.out.println("OK: "+checks+" comprobaciones HTTP sin credenciales, solo localhost.");
    }
}
