package asm;

import net.nextret.alarmas.asm.dominio.Model.Event;
import java.util.*;
import java.util.regex.*;

/** Correspondencias confirmadas; no convierte nombres de archivo en URLs. */
public final class TechnologyDetails {
    private TechnologyDetails() {}
    private static final Pattern IPHONE=Pattern.compile("(?i)(?<![a-z0-9])iphone[_ -]*(\\d{1,2})(?!\\d)(?:[_ -]*(pro[_ -]*max|pro|plus|mini|max))?(?![a-z0-9])");
    private static final Pattern PIXEL=Pattern.compile("(?i)(?<![a-z0-9])pixel[_ -]*(\\d{1,2})(?!\\d)(a)?(?:[_ -]*(pro(?:[_ -]*xl)?|xl))?(?![a-z0-9])");
    public static String mobile(String tour) {
        if(tour==null)return null;Matcher iphone=IPHONE.matcher(tour),pixel=PIXEL.matcher(tour);String a=null,b=null;
        if(iphone.find())a="iPhone"+iphone.group(1)+suffix(iphone.group(2));
        if(pixel.find())b="Pixel"+pixel.group(1)+(pixel.group(2)==null?"":"a")+suffix(pixel.group(3));
        return a!=null && b!=null?null:a!=null?a:b;
    }
    private static String suffix(String raw) {
        if(raw==null)return "";String s=raw.toLowerCase(Locale.ROOT).replaceAll("[_ -]","");
        return "promax".equals(s)?" Pro Max":"proxl".equals(s)?" Pro XL":"xl".equals(s)?" XL":" "+Character.toUpperCase(s.charAt(0))+s.substring(1);
    }
    public static LinkedHashMap<String,Object> map(Event e) {
        LinkedHashMap<String,Object> fields=new LinkedHashMap<String,Object>();
        fields.put("PathCaptura",value(e,"pathError"));fields.put("PathVideo",value(e,"pathVideo"));fields.put("PathHar",value(e,"harFile"));
        boolean masm="MASM".equals(e.technology),selenium="SELENIUM".equals(e.technology);
        fields.put("PathReport",masm?value(e,"pathReport"):null);fields.put("PathLog",masm?value(e,"pathLog"):null);
        fields.put("Movil",masm?OfflineReader.bounded(mobile(e.testName),50,"Movil"):null);
        fields.put("Browser",selenium?OfflineReader.bounded(value(e,"browser"),50,"browser"):null);
        fields.put("UrlFailed",selenium?value(e,"urlFailed"):null);return fields;
    }
    private static String value(Event e,String field){return e.source==null?null:OfflineReader.optional(e.source,field);}
}
