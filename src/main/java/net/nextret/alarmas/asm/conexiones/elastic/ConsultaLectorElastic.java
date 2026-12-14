package net.nextret.alarmas.asm.conexiones.elastic;

import com.google.gson.*;
import java.net.*;
import java.time.Instant;
import java.util.Properties;

/** Consultas y validaciones trasladadas del lector probado; sin acceso a red. */
final class ConsultaLectorElastic {
    private ConsultaLectorElastic() {}
    static JsonObject query(Instant from,Instant until) {
        JsonObject q=new JsonObject(); q.addProperty("size",1); q.addProperty("track_total_hits",false); q.addProperty("_source",false); q.addProperty("timeout","10s");
        JsonObject rangeValue=new JsonObject(); rangeValue.addProperty("gte",from.toString()); rangeValue.addProperty("lt",until.toString());
        JsonObject date=new JsonObject(); date.add("@timestamp",rangeValue); JsonObject range=new JsonObject(); range.add("range",date);
        JsonArray filter=new JsonArray(); filter.add(range); JsonArray exclusions=new JsonArray();
        for(String[] pair:new String[][]{{"type","GroupedResult"},{"onDemand","true"}}) {JsonObject value=new JsonObject(); value.addProperty(pair[0],pair[1]); JsonObject term=new JsonObject();term.add("term",value);exclusions.add(term);}
        JsonObject bool=new JsonObject(); bool.add("filter",filter); bool.add("must_not",exclusions); JsonObject query=new JsonObject(); query.add("bool",bool);q.add("query",query);
        JsonObject sort=new JsonObject();sort.addProperty("@timestamp","desc");JsonArray sorts=new JsonArray();sorts.add(sort);q.add("sort",sorts); return q;
    }
    static URL endpoint(String raw) throws Exception {
        URI uri=new URI(raw);
        if(!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null || uri.getQuery()!=null || uri.getFragment()!=null || (uri.getPath()!=null && !uri.getPath().isEmpty() && !"/".equals(uri.getPath()))) throw new IllegalArgumentException("Cada nodo debe ser una URL HTTPS sin credenciales, rutas ni parametros");
        if(uri.getPort()==0 || uri.getPort()>65535) throw new IllegalArgumentException("Puerto invalido"); return uri.toURL();
    }
    static int positive(Properties p,String key,int value) {int n=Integer.parseInt(p.getProperty(key,Integer.toString(value)));if(n<1 || n>3600000)throw new IllegalArgumentException("Parametro fuera de rango: "+key);return n;}
    static JsonObject beta() {
        JsonArray alternatives=new JsonArray();
        alternatives.add(wildcard("nombreTest","*BETA_*",false));
        alternatives.add(wildcard("nombreRobot","*Beta*",true));
        JsonObject bool=new JsonObject();bool.add("should",alternatives);bool.addProperty("minimum_should_match",1);
        JsonObject filter=new JsonObject();filter.add("bool",bool);return filter;
    }
    private static JsonObject wildcard(String field,String value,boolean ignoreCase) {
        JsonObject pattern=new JsonObject();pattern.addProperty("value",value);pattern.addProperty("case_insensitive",ignoreCase);
        JsonObject fields=new JsonObject();fields.add(field,pattern);JsonObject query=new JsonObject();query.add("wildcard",fields);return query;
    }
    static String required(JsonObject source, String field) {
        JsonElement value = source.get(field);
        if (value == null || value.isJsonNull()) {
            throw new IllegalArgumentException("Falta campo " + field);
        }
        if (!value.isJsonPrimitive()) {
            throw new IllegalArgumentException("Campo no escalar: " + field);
        }
        String text = value.getAsString();
        if (text.trim().isEmpty()) {
            throw new IllegalArgumentException("Falta campo " + field);
        }
        return text;
    }
}
