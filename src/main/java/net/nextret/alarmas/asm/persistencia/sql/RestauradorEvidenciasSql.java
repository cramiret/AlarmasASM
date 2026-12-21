package net.nextret.alarmas.asm.persistencia.sql;

import com.google.gson.JsonObject;
import java.sql.SQLException;
import java.util.Locale;

/** Reconstruye los campos originales de Elastic desde las columnas persistidas. No escribe SQL. */
public final class RestauradorEvidenciasSql {
    public interface Columnas {String obtener(String nombre)throws SQLException;}
    private RestauradorEvidenciasSql(){}
    public static JsonObject restaurar(String tecnologia,Columnas c)throws SQLException {
        JsonObject o=new JsonObject();o.addProperty("pathError",c.obtener("PathCaptura"));o.addProperty("pathVideo",c.obtener("PathVideo"));
        if("MASM".equals(tecnologia)){
            String log=c.obtener("PathLog"),report=c.obtener("PathReport");
            // Compatibilidad de lectura de filas antiguas: nunca deducir otro nombre o extension.
            if(vacio(log)){String viejo=c.obtener("PathHar");if(termina(viejo,".txt",".zip"))log=viejo;}
            if(vacio(report)){String viejo=c.obtener("UrlFailed");if(termina(viejo,".html",".zip"))report=viejo;}
            o.addProperty("harFile",log);o.addProperty("urlFailed",report);
            o.addProperty("pathLog",log);o.addProperty("pathReport",report);o.addProperty("browser",(String)null);
        }else{
            o.addProperty("harFile",c.obtener("PathHar"));o.addProperty("urlFailed",c.obtener("UrlFailed"));o.addProperty("browser",c.obtener("Browser"));
            o.addProperty("pathLog",(String)null);o.addProperty("pathReport",(String)null);
        }
        return o;
    }
    private static boolean vacio(String s){return s==null||s.trim().isEmpty();}
    private static boolean termina(String s,String...exts){if(vacio(s))return false;String q=s.toLowerCase(Locale.ROOT).split("[?#]",2)[0];for(String e:exts)if(q.endsWith(e))return true;return false;}
}
