package asm.notifytest;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/** Capturador de pruebas: bind IPv4 de loopback, sin reenvio a SMTP ni a terceros. */
final class LocalWebhook implements AutoCloseable {
    final HttpServer server;final ExecutorService executor;final Path root;final Settings settings;
    final JsonArray requests=new JsonArray();int unique,duplicates;
    LocalWebhook(Settings p,int port,Path directory)throws Exception {
        settings=p;root=directory.toAbsolutePath();Files.createDirectories(root.resolve("eventos"));
        server=HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),port),0);
        executor=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(8),new ThreadPoolExecutor.CallerRunsPolicy());server.setExecutor(executor);
        server.createContext("/alertas",this::handle);server.createContext("/salud",exchange->{if(!exchange.getRequestURI().toString().equals("/salud") || !exchange.getRequestMethod().equals("GET")){respond(exchange,404,error("RUTA_NO_ADMITIDA"));return;}JsonObject status=new JsonObject();status.addProperty("estado","RECEPTOR_LOCAL_ACTIVO");respond(exchange,200,status);});
        try{save();}catch(Exception e){server.stop(0);executor.shutdownNow();throw e;}
    }
    void start(){server.start();}
    int port(){return server.getAddress().getPort();}
    synchronized void handle(HttpExchange exchange)throws IOException {
        try {
            if(!exchange.getRemoteAddress().getAddress().isLoopbackAddress()){respond(exchange,403,error("SOLO_LOOPBACK"));return;}
            if(!exchange.getRequestURI().toString().equals("/alertas")){respond(exchange,404,error("RUTA_NO_ADMITIDA"));return;}
            if(!exchange.getRequestMethod().equals("POST")){respond(exchange,405,error("USAR_POST"));return;}
            String type=exchange.getRequestHeaders().getFirst("Content-Type");if(type==null || !type.split(";",2)[0].trim().equalsIgnoreCase("application/json")){respond(exchange,415,error("USAR_APPLICATION_JSON"));return;}
            byte[] bytes;try(InputStream input=exchange.getRequestBody()){ByteArrayOutputStream buffer=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=input.read(b))!=-1){if(buffer.size()+n>65536){respond(exchange,413,error("CUERPO_EXCESIVO"));return;}buffer.write(b,0,n);}bytes=buffer.toByteArray();}
            JsonObject payload;String id;
            try{payload=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();Settings.validateEvent(payload);id=Settings.nonempty(payload,"eventoId");String key=exchange.getRequestHeaders().getFirst("Idempotency-Key");if(key!=null && !key.equals(id))throw new Settings.Problem("IDEMPOTENCY_KEY_NO_COINCIDE");}
            catch(RuntimeException invalid){respond(exchange,400,error("EVENTO_DE_PRUEBA_INVALIDO"));return;}
            Path target=root.resolve("eventos").resolve(id+".json");boolean duplicate=Files.exists(target);
            if(duplicate && !Settings.object(target).get("evento").equals(payload)){respond(exchange,409,error("EVENTO_ID_REUTILIZADO_CON_OTRO_CONTENIDO"));return;}
            Instant now=Instant.now();JsonObject receipt=new JsonObject();receipt.addProperty("fechaRecepcionUtc",now.toString());receipt.addProperty("fechaRecepcionLocal",MailView.date(now.toString(),settings.zone));receipt.addProperty("eventoId",id);receipt.addProperty("duplicado",duplicate);
            if(!duplicate){JsonObject stored=receipt.deepCopy();stored.add("evento",payload.deepCopy());TestReport.write(target,Settings.JSON.toJson(stored));unique++;}else duplicates++;
            requests.add(receipt);Files.write(root.resolve("recepciones.jsonl"),(new Gson().toJson(receipt)+"\n").getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE,StandardOpenOption.APPEND);save();
            JsonObject reply=new JsonObject();reply.addProperty("estado","RECIBIDO");reply.addProperty("eventoId",id);reply.addProperty("duplicado",duplicate);respond(exchange,200,reply);
        }catch(Exception failure){respond(exchange,500,error("NO_SE_PUDO_CONFIRMAR_PERSISTENCIA_LOCAL"));}
    }
    static JsonObject error(String code){JsonObject e=new JsonObject();e.addProperty("error",code);return e;}
    static void respond(HttpExchange exchange,int code,JsonObject object)throws IOException {
        byte[] bytes=Settings.JSON.toJson(object).getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json; charset=UTF-8");exchange.getResponseHeaders().set("Cache-Control","no-store");exchange.sendResponseHeaders(code,bytes.length);try(OutputStream out=exchange.getResponseBody()){out.write(bytes);}finally{exchange.close();}
    }
    synchronized void save()throws Exception {
        JsonObject data=new JsonObject();data.addProperty("estado","RECEPTOR_LOCAL");data.addProperty("zonaLocal",settings.zone.getId());data.addProperty("eventosNuevosEstaSesion",unique);data.addProperty("duplicadosEstaSesion",duplicates);data.add("recepcionesEstaSesion",requests);
        TestReport.write(root.resolve("resumen-webhook.json"),Settings.JSON.toJson(data));TestReport.write(root.resolve("resumen-webhook.html"),"<!doctype html><html lang='es'><meta charset='utf-8'><title>Webhook local ASM</title><body style='font:15px Arial;margin:32px'><h1>Webhook local de pruebas</h1><p>Eventos guardados en eventos/. El receptor no envia correos.</p><pre style='white-space:pre-wrap'>"+Settings.escape(Settings.JSON.toJson(data))+"</pre></body></html>");
    }
    public void close(){server.stop(0);executor.shutdownNow();}
    static JsonObject post(int port,JsonObject payload,int timeout)throws Exception {
        URL url=new URL("http://127.0.0.1:"+port+"/alertas");HttpURLConnection connection=(HttpURLConnection)url.openConnection();
        try{connection.setConnectTimeout(timeout);connection.setReadTimeout(timeout);connection.setInstanceFollowRedirects(false);connection.setRequestMethod("POST");connection.setDoOutput(true);connection.setRequestProperty("Content-Type","application/json; charset=UTF-8");connection.setRequestProperty("Idempotency-Key",Settings.nonempty(payload,"eventoId"));byte[] bytes=Settings.JSON.toJson(payload).getBytes(StandardCharsets.UTF_8);connection.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=connection.getOutputStream()){out.write(bytes);}if(connection.getResponseCode()!=200)throw new Settings.Problem("WEBHOOK_LOCAL_HTTP_"+connection.getResponseCode());
            try(InputStream in=connection.getInputStream()){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] part=new byte[1024];int n;while((n=in.read(part))!=-1){if(b.size()+n>65536)throw new Settings.Problem("RESPUESTA_WEBHOOK_EXCESIVA");b.write(part,0,n);}JsonObject response=JsonParser.parseString(new String(b.toByteArray(),StandardCharsets.UTF_8)).getAsJsonObject();if(!Settings.text(response,"estado").equals("RECIBIDO") || !Settings.text(response,"eventoId").equals(Settings.text(payload,"eventoId")) || !response.has("duplicado") || !response.get("duplicado").isJsonPrimitive() || !response.getAsJsonPrimitive("duplicado").isBoolean())throw new Settings.Problem("RESPUESTA_WEBHOOK_NO_COINCIDE");return response;}
        }finally{connection.disconnect();}
    }
}
