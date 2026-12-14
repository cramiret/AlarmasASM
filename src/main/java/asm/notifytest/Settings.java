package asm.notifytest;

import com.google.gson.*;
import jakarta.mail.internet.InternetAddress;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Configuracion exclusiva del comprobador: no tiene conexiones SQL ni Elastic. */
public final class Settings {
    static final Gson JSON=new GsonBuilder().serializeNulls().setPrettyPrinting().create();
    final Properties values;
    final ZoneId zone;
    final String from,to,host,tls;
    final int port,timeout;
    Settings(Properties p) throws Exception {
        values=new Properties();values.putAll(p);
        String z=p.getProperty("mail.timeZone","SYSTEM").trim();zone="SYSTEM".equals(z)?ZoneId.systemDefault():ZoneId.of(z);
        from=address(required(p,"mail.from"));to=address(required(p,"mail.to"));
        if(!to.equalsIgnoreCase(address(required(p,"mail.allowedRecipient"))))throw new Problem("DESTINATARIO_NO_PERMITIDO");
        host=required(p,"smtp.host");if(!host.matches("[A-Za-z0-9.-]+"))throw new Problem("HOST_SMTP_INVALIDO");
        port=number(p,"smtp.port",25,1,65535);timeout=number(p,"smtp.timeoutMs",15000,100,120000);
        tls=p.getProperty("smtp.tls","STARTTLS");if(!"STARTTLS".equals(tls) && !"SSL".equals(tls))throw new Problem("SMTP_REQUIERE_TLS");
        if(p.containsKey("smtp.password") || p.containsKey("smtp.user"))throw new Problem("USAR_CREDENCIALES_LOCALES_EN_CONSOLA_O_VARIABLES");
    }
    static Settings load(Path file) throws Exception {Properties p=new Properties();try(Reader r=Files.newBufferedReader(file,StandardCharsets.UTF_8)){p.load(r);}return new Settings(p);}
    static String required(Properties p,String key){String v=p.getProperty(key);if(v==null || v.trim().isEmpty())throw new Problem("FALTA_CONFIGURACION_"+key);return header(v.trim());}
    static String header(String s){if(s==null || s.indexOf('\r')>=0 || s.indexOf('\n')>=0)throw new Problem("CABECERA_INVALIDA");return s;}
    static String address(String raw)throws Exception {InternetAddress a=new InternetAddress(header(raw),true);a.validate();if(a.isGroup() || !a.getAddress().equals(raw))throw new Problem("DIRECCION_SIMPLE_REQUERIDA");return a.getAddress();}
    static int number(Properties p,String key,int fallback,int min,int max){int value;try{value=Integer.parseInt(p.getProperty(key,Integer.toString(fallback)));}catch(NumberFormatException e){throw new Problem("NUMERO_INVALIDO_"+key);}if(value<min || value>max)throw new Problem("NUMERO_FUERA_DE_RANGO_"+key);return value;}
    static String text(JsonObject o,String key){JsonElement e=o.get(key);return e==null || e.isJsonNull()?"":e.getAsString();}
    static String nonempty(JsonObject o,String key){String s=text(o,key);if(s.isEmpty())throw new Problem("FALTA_DATO_"+key);return s;}
    static String escape(String s){return s==null?"":s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
    static JsonObject object(Path path)throws Exception {
        if(Files.size(path)>8*1024*1024)throw new Problem("ARCHIVO_JSON_EXCESIVO");
        try(Reader r=Files.newBufferedReader(path,StandardCharsets.UTF_8)){return JsonParser.parseReader(r).getAsJsonObject();}
    }
    JsonArray samples()throws Exception {
        JsonArray rows=object(Paths.get(required(values,"test.samplesPath"))).getAsJsonArray("notificaciones");
        if(rows==null || rows.size()==0 || rows.size()>1000)throw new Problem("MUESTRAS_INVALIDAS");
        for(JsonElement item:rows){JsonObject e=item.getAsJsonObject();validateEvent(e);Instant.parse(nonempty(e,"fechaInicioIncidenciaUtc"));Instant.parse(nonempty(e,"fechaResultadoUtc"));}
        return rows;
    }
    static void validateEvent(JsonObject e) {
        if(!"PRUEBA_REPRODUCCION".equals(text(e,"modo")))throw new Problem("SOLO_SE_ADMITEN_EVENTOS_DE_PRUEBA");
        String id=nonempty(e,"eventoId");if(!UUID.fromString(id).toString().equals(id))throw new Problem("EVENTO_ID_INVALIDO");
        if(!Arrays.asList("WARNING","DOWN","UP").contains(text(e,"tipoEvento")))throw new Problem("TIPO_EVENTO_INVALIDO");
        nonempty(e,"nombreTest");
    }
    static final class Problem extends IllegalArgumentException {Problem(String message){super(message);}}
}
