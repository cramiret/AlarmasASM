package asm;

import com.google.gson.*;
import java.util.Locale;

/** Misma seleccion de marcha blanca en la consulta y en la validacion del resultado. */
public final class BetaScope {
    private BetaScope() {}
    public static JsonObject query() {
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
    public static boolean matches(JsonObject source) {
        String test=OfflineReader.optional(source,"nombreTest"),robot=OfflineReader.optional(source,"nombreRobot");
        return (test!=null && test.contains("BETA_")) || (robot!=null && robot.toLowerCase(Locale.ROOT).contains("beta"));
    }
}
