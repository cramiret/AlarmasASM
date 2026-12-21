package net.nextret.alarmas.asm.configuracion;

import com.google.gson.*;
import java.util.*;
import net.nextret.alarmas.asm.dominio.Model.Event;

/** Seleccion inmutable compartida por Elastic, motor, SQL y sincronizacion de activas. */
public final class FiltroResultados {
    private final Set<String> tecnologias;
    private final String tour,robot,operador;
    private final boolean ignorarTour,ignorarRobot;

    public FiltroResultados(Properties p) {
        String lista=p.getProperty("query.technologies",p.getProperty("query.technology","MASM"));
        TreeSet<String> ts=new TreeSet<String>();
        for(String raw:lista.split(",",-1)) {
            String t=raw.trim().toUpperCase(Locale.ROOT);
            if(!Arrays.asList("MASM","SELENIUM").contains(t))throw new IllegalArgumentException("Tecnologia sin mapeo admitido: "+t);
            if(!ts.add(t))throw new IllegalArgumentException("Tecnologia repetida: "+t);
        }
        if(p.containsKey("query.technologies")&&p.containsKey("query.technology")) {
            TreeSet<String> anterior=new TreeSet<String>();for(String t:p.getProperty("query.technology").split(","))anterior.add(t.trim().toUpperCase(Locale.ROOT));
            if(!anterior.equals(ts))throw new IllegalArgumentException("query.technology y query.technologies se contradicen; conservar la clave plural");
        }
        tecnologias=Collections.unmodifiableSet(ts);
        boolean beta=booleano(p,"query.betaOnly",true);
        tour=texto(p,"query.testName.contains",beta?"BETA_":"");
        robot=texto(p,"query.robotName.contains",beta?"Beta":"");
        ignorarTour=booleano(p,"query.testName.ignoreCase",false);
        ignorarRobot=booleano(p,"query.robotName.ignoreCase",true);
        operador=p.getProperty("query.names.operator","OR").trim().toUpperCase(Locale.ROOT);
        if(!operador.equals("OR")&&!operador.equals("AND"))throw new IllegalArgumentException("query.names.operator debe ser OR o AND");
    }
    public static boolean configurado(Properties p) {
        for(String k:Arrays.asList("query.technologies","query.testName.contains","query.robotName.contains","query.names.operator","query.testName.ignoreCase","query.robotName.ignoreCase"))if(p.containsKey(k))return true;
        return false;
    }
    public String tecnologiasCsv(){return String.join(",",tecnologias);}
    public JsonArray tecnologiasJson(){JsonArray a=new JsonArray();for(String t:tecnologias)a.add(t);return a;}
    /** Solo constantes validadas, nunca texto libre del properties dentro del SQL. */
    public String tecnologiasSql(){StringJoiner j=new StringJoiner(",");for(String t:tecnologias)j.add("N'"+t+"'");return j.toString();}
    public boolean acepta(Event e){return acepta(e.technology,e.testName,e.robotName);}
    public boolean acepta(String tecnologia,String nombreTour,String nombreRobot){
        if(!tecnologias.contains(tecnologia))return false;
        boolean hayTour=!tour.isEmpty(),hayRobot=!robot.isEmpty();
        if(!hayTour&&!hayRobot)return true;
        boolean a=contiene(nombreTour,tour,ignorarTour),b=contiene(nombreRobot,robot,ignorarRobot);
        return operador.equals("AND")?(!hayTour||a)&&(!hayRobot||b):(hayTour&&a)||(hayRobot&&b);
    }
    private static boolean contiene(String dato,String buscado,boolean ignorar){
        if(dato==null)return false;
        // Mismo plegado ASCII que wildcard case_insensitive de Elastic; conserva los demas caracteres.
        return ignorar?ascii(dato).contains(ascii(buscado)):dato.contains(buscado);
    }
    private static String ascii(String s){StringBuilder b=new StringBuilder(s.length());for(char c:s.toCharArray())b.append(c>='A'&&c<='Z'?(char)(c+32):c);return b.toString();}
    public void aplicarElastic(JsonArray filtros){
        JsonObject q=new JsonObject(),valores=new JsonObject();
        if(tecnologias.size()==1){valores.addProperty("technology",tecnologias.iterator().next());q.add("term",valores);}
        else{valores.add("technology",tecnologiasJson());q.add("terms",valores);}filtros.add(q);
        JsonArray nombres=new JsonArray();
        if(!tour.isEmpty())nombres.add(wildcard("nombreTest",tour,ignorarTour));
        if(!robot.isEmpty())nombres.add(wildcard("nombreRobot",robot,ignorarRobot));
        if(nombres.size()==0)return;
        JsonObject b=new JsonObject(),n=new JsonObject();
        if(operador.equals("OR")){b.add("should",nombres);b.addProperty("minimum_should_match",1);}else b.add("filter",nombres);
        n.add("bool",b);filtros.add(n);
    }
    private static JsonObject wildcard(String campo,String contenido,boolean ignorar){
        String literal=contenido.replace("\\","\\\\").replace("*","\\*").replace("?","\\?");
        JsonObject detalle=new JsonObject(),campos=new JsonObject(),q=new JsonObject();detalle.addProperty("value","*"+literal+"*");detalle.addProperty("case_insensitive",ignorar);campos.add(campo,detalle);q.add("wildcard",campos);return q;
    }
    public JsonObject descripcion(){
        JsonObject o=new JsonObject();o.add("tecnologias",tecnologiasJson());o.addProperty("tourContiene",tour);o.addProperty("tourIgnoraMayusculas",ignorarTour);o.addProperty("robotContiene",robot);o.addProperty("robotIgnoraMayusculas",ignorarRobot);o.addProperty("operadorNombres",operador);o.addProperty("sinFiltroPorNombre",tour.isEmpty()&&robot.isEmpty());return o;
    }
    /** Materializa defaults y migra las dos claves antiguas para que el lector use la misma regla. */
    public void aplicar(Properties p){
        p.setProperty("query.technologies",tecnologiasCsv());p.setProperty("query.testName.contains",tour);p.setProperty("query.robotName.contains",robot);p.setProperty("query.names.operator",operador);p.setProperty("query.testName.ignoreCase",Boolean.toString(ignorarTour));p.setProperty("query.robotName.ignoreCase",Boolean.toString(ignorarRobot));p.remove("query.technology");p.remove("query.betaOnly");
    }
    private static String texto(Properties p,String k,String defecto){String v=p.getProperty(k,defecto);if(v.length()>256)throw new IllegalArgumentException("Filtro de nombre demasiado largo: "+k);return v;}
    private static boolean booleano(Properties p,String k,boolean defecto){String v=p.getProperty(k,Boolean.toString(defecto)).trim();if(!v.equalsIgnoreCase("true")&&!v.equalsIgnoreCase("false"))throw new IllegalArgumentException("Booleano invalido: "+k);return Boolean.parseBoolean(v);}
}
