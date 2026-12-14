package net.nextret.alarmas.asm.ejecucion;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.time.*;
import java.util.*;
import javax.net.ssl.*;
import net.nextret.alarmas.asm.conexiones.elastic.*;
import net.nextret.alarmas.asm.notificaciones.webhook.DespachadorWebhook;

/** Receptores exclusivamente loopback; certificado efimero de pruebas, sin secretos reales. */
public final class TransportesLocalesTests {
    static int checks;
    static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
    public static void main(String[] args)throws Exception {
        Path p12=Paths.get(args[0]),ca=Paths.get(args[1]);KeyStore ks=KeyStore.getInstance("PKCS12");
        try(InputStream in=Files.newInputStream(p12)){ks.load(in,"local-test-only".toCharArray());}
        KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(ks,"local-test-only".toCharArray());SSLContext ssl=SSLContext.getInstance("TLSv1.2");ssl.init(km.getKeyManagers(),null,null);
        HttpsServer elastic=HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);elastic.setHttpsConfigurator(new HttpsConfigurator(ssl));
        List<String> autorizaciones=new ArrayList<String>();
        elastic.createContext("/",exchange->{
            autorizaciones.add(exchange.getRequestHeaders().getFirst("Authorization"));
            String ruta=exchange.getRequestURI().getPath(),json;
            if(ruta.endsWith("/_pit") && !exchange.getRequestMethod().equals("DELETE"))json="{\"id\":\"local-pit\",\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}}";
            else if(ruta.equals("/_pit"))json="{\"succeeded\":true}";
            else json="{\"timed_out\":false,\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0},\"hits\":{\"total\":{\"value\":0,\"relation\":\"eq\"},\"hits\":[]}}";
            try(InputStream in=exchange.getRequestBody()){byte[] b=new byte[4096];while(in.read(b)!=-1){}}
            byte[] b=json.getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(200,b.length);try(OutputStream out=exchange.getResponseBody()){out.write(b);}exchange.close();
        });
        HttpServer webhook=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);List<String> capturas=new ArrayList<String>();
        webhook.createContext("/",ex->{ByteArrayOutputStream b=new ByteArrayOutputStream();try(InputStream in=ex.getRequestBody()){byte[] v=new byte[4096];int n;while((n=in.read(v))!=-1)b.write(v,0,n);}capturas.add(ex.getRequestHeaders().getFirst("Idempotency-Key"));capturas.add(new String(b.toByteArray(),StandardCharsets.UTF_8));ex.sendResponseHeaders(ex.getRequestURI().getPath().equals("/redirect")?302:202,-1);ex.close();});
        elastic.start();webhook.start();
        try {
            Properties p=new Properties();p.setProperty("elastic.nodes","https://localhost:"+elastic.getAddress().getPort());p.setProperty("tls.caCertificatePath",ca.toString());
            ElasticWindowReader lector=new ElasticWindowReader(p,new ClienteElasticHttps(p,"usuario-local","clave-local"));lector.read(Instant.parse("2026-12-14T00:00:00Z"),Instant.parse("2026-12-14T01:00:00Z"),h->{throw new AssertionError("Sin documentos");});
            check(lector.stats().get("lecturaCompleta").getAsBoolean(),"HTTPS CA y lectura");check(lector.stats().get("pitLiberado").getAsBoolean(),"PIT liberado");check(autorizaciones.size()==3,"3 peticiones");
            String esperado="Basic "+Base64.getEncoder().encodeToString("usuario-local:clave-local".getBytes(StandardCharsets.UTF_8));for(String auth:autorizaciones)check(esperado.equals(auth),"Autenticacion Basic HTTPS");
            Properties sinCa=new Properties();sinCa.setProperty("elastic.nodes",p.getProperty("elastic.nodes"));boolean rechazo=false;
            try{new ClienteElasticHttps(sinCa,"usuario-local","clave-local").request(new URL(p.getProperty("elastic.nodes")),"/","GET",null);}catch(SSLException e){rechazo=true;}check(rechazo,"Rechaza CA no confiable");
            p.setProperty("webhook.url","http://localhost:"+webhook.getAddress().getPort()+"/");p.setProperty("webhook.allowHttp","true");JsonObject aviso=new JsonObject();aviso.addProperty("id","evento-local-1");aviso.addProperty("destino",p.getProperty("webhook.url"));JsonObject cuerpo=new JsonObject();cuerpo.addProperty("Summary","Prueba áé 漢字");aviso.add("cuerpo",cuerpo);
            check(DespachadorWebhook.http(p).enviar(aviso)==202,"POST 202");check(capturas.get(0).equals("evento-local-1"),"Idempotencia");check(capturas.get(1).equals(cuerpo.toString()),"JSON UTF8 exacto");check(autorizaciones.size()==3,"No comparte auth Elastic con webhook");
            p.setProperty("webhook.url",p.getProperty("webhook.url")+"redirect");aviso.addProperty("destino",p.getProperty("webhook.url"));check(DespachadorWebhook.http(p).enviar(aviso)==302,"No sigue redireccion");
            p.remove("webhook.allowHttp");rechazo=false;try{DespachadorWebhook.http(p);}catch(IllegalArgumentException e){rechazo=true;}check(rechazo,"HTTP requiere configuracion explicita");
            System.out.println("TransportesLocalesTests OK: "+checks+" comprobaciones, solo localhost");
        } finally {elastic.stop(0);webhook.stop(0);}
    }
}
