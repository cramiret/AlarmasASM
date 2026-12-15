package net.nextret.alarmas.asm.notificaciones.webhook;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal;

/** Cola duradera, en orden por incidencia. HTTP 2xx significa aceptacion tecnica. */
public final class DespachadorWebhook {
    public interface Transporte { int enviar(JsonObject aviso) throws Exception; }
    private final Transporte transporte;
    private final int maximo;
    private final int esperaSegundos;
    public DespachadorWebhook(Transporte transporte,int maximo) {
        this(transporte,maximo,0);
    }
    public DespachadorWebhook(Transporte transporte,int maximo,int esperaSegundos) {
        if(esperaSegundos<0 || esperaSegundos>86400)throw new IllegalArgumentException("Espera invalida");
        this.esperaSegundos=esperaSegundos;
        if(maximo<1 || maximo>10000)throw new IllegalArgumentException("Limite de envios invalido");
        this.transporte=Objects.requireNonNull(transporte);this.maximo=maximo;
    }
    public int despachar(AlmacenEstadoLocal almacen)throws Exception {
        Set<String> fallidos=new HashSet<String>();int enviados=0;
        while(enviados<maximo) {
            boolean progreso=false;
            JsonArray candidatos=almacen.pendientes(100);
            Map<String,Instant> siguientes=new HashMap<String,Instant>();
            if(esperaSegundos>0) {
                Set<String> ids=new HashSet<String>();for(JsonElement c:candidatos)ids.add(c.getAsJsonObject().get("id").getAsString());
                almacen.recorrerTransacciones(tx->{if(tx.get("tipo").getAsString().equals("INTENTO") && ids.contains(tx.get("avisoId").getAsString()))
                    siguientes.put(tx.get("avisoId").getAsString(),Instant.parse(tx.get("inicioUtc").getAsString()).plusSeconds(esperaSegundos));});
            }
            for(JsonElement item:candidatos) {
                JsonObject aviso=item.getAsJsonObject();String id=aviso.get("id").getAsString();
                if(fallidos.contains(id) || siguientes.containsKey(id) && Instant.now().isBefore(siguientes.get(id)))continue;
                Instant inicio=Instant.now().truncatedTo(ChronoUnit.MILLIS);long reloj=System.nanoTime();
                int http=0;String codigo="RED_O_TLS";
                try {http=transporte.enviar(aviso);codigo="HTTP_"+http;}catch(Exception e){codigo=codigoFallo(e);if(e instanceof InterruptedException)Thread.currentThread().interrupt();}
                boolean aceptado=http>=200 && http<300;
                almacen.registrarIntento(id,inicio,http,Math.max(0,(System.nanoTime()-reloj)/1000000),aceptado,codigo);
                if(!aceptado)fallidos.add(id);enviados++;progreso=true;
                if(enviados>=maximo || Thread.currentThread().isInterrupted())return enviados;
            }
            if(!progreso)break;
        }
        return enviados;
    }
    public static String codigoFallo(Exception e) {
        if(e instanceof UnknownHostException)return "DNS_NO_RESUELTO";
        if(e instanceof SocketTimeoutException)return "TIEMPO_AGOTADO";
        if(e instanceof ConnectException)return "CONEXION_RECHAZADA";
        if(e instanceof NoRouteToHostException)return "SIN_RUTA";
        if(e instanceof javax.net.ssl.SSLException)return "ERROR_TLS";
        if(e instanceof IllegalArgumentException)return "CONFIG_O_PAYLOAD";
        if(e instanceof InterruptedException || e instanceof InterruptedIOException)return "INTERRUMPIDO";
        return "ERROR_IO";
    }
    public static Transporte http(Properties p) {
        final String destino=p.getProperty("webhook.url","");URI uri=URI.create(destino);
        if(uri.getHost()==null || uri.getUserInfo()!=null || uri.getQuery()!=null || uri.getFragment()!=null
            || !("https".equals(uri.getScheme()) || ("http".equals(uri.getScheme()) && "true".equals(p.getProperty("webhook.allowHttp")))))
            throw new IllegalArgumentException("Webhook requiere HTTPS o autorizacion explicita de HTTP");
        final int conectar=Integer.parseInt(p.getProperty("webhook.connectTimeoutMs","5000"));
        final int leer=Integer.parseInt(p.getProperty("webhook.readTimeoutMs","15000"));
        if(conectar<1 || conectar>300000 || leer<1 || leer>300000)throw new IllegalArgumentException("Timeout webhook invalido");
        return aviso->{
            if(!destino.equals(aviso.get("destino").getAsString()))throw new IllegalArgumentException("Destino de cola distinto del configurado");
            byte[] bytes=aviso.get("cuerpo").toString().getBytes(StandardCharsets.UTF_8);
            if(bytes.length>1024*1024)throw new IOException("PAYLOAD_EXCESIVO");
            HttpURLConnection c=(HttpURLConnection)new URL(destino).openConnection();
            try {
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(conectar);c.setReadTimeout(leer);c.setRequestMethod("POST");c.setDoOutput(true);
                c.setRequestProperty("Content-Type","application/json; charset=UTF-8");c.setRequestProperty("Accept","application/json");
                c.setRequestProperty("Idempotency-Key",aviso.get("id").getAsString());c.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream out=c.getOutputStream()){out.write(bytes);}return c.getResponseCode();
            } finally {c.disconnect();}
        };
    }
}
