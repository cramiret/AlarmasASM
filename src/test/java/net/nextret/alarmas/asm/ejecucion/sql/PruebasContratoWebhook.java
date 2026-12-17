package net.nextret.alarmas.asm.ejecucion.sql;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import net.nextret.alarmas.asm.dominio.ClaveSeguimiento;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.notificaciones.webhook.*;
import net.nextret.alarmas.asm.procesamiento.NormalizadorResultado;
import net.nextret.alarmas.asm.configuracion.CatalogoIndices;

/** Contrato externo, procedencia de la IA e integracion de eventos sin conexiones de red. */
public final class PruebasContratoWebhook {
    static int checks;
    static final Instant FECHA=Instant.parse("2026-12-17T09:00:00Z");
    static final Set<String> CAMPOS=new LinkedHashSet<String>(Arrays.asList("EventType","AlertName","AlertDescription","Node","InstanceId","Severity","Source","ComponentType","Component","SubComponent","Componente","Instancia","Identifier","Summary","InstructionID","escenario","Application","ApplicationType"));
    static void check(boolean v,String mensaje){checks++;if(!v)throw new AssertionError(mensaje);}
    interface Caso {void ejecutar()throws Exception;}
    static void rechaza(Caso caso,String m)throws Exception{boolean fallo=false;try{caso.ejecutar();}catch(IllegalArgumentException e){fallo=true;}check(fallo,m);}
    static Properties propiedades(){Properties p=new Properties();p.setProperty("webhook.url","http://pre.example.invalid:84/");p.setProperty("webhook.escenario","PRE");return p;}
    static DatosEventoWebhook datos(TipoEventoWebhook tipo,String ia,int paso,String robot){return new DatosEventoWebhook(tipo,new ClaveSeguimiento(1,"MASM",100031,paso),"BETA Tour demo",robot,paso+" - Login","ERROR_ORIGINAL_de_Elastic",ia,tipo==TipoEventoWebhook.RECUPERACION?0:19,tipo==TipoEventoWebhook.DOWN?2:1,FECHA);}
    static void contrato()throws Exception {
        Properties p=propiedades();p.setProperty("webhook.node","HOST_ANTIGUO");MapeadorWebhook m=new MapeadorWebhook(p);
        JsonObject j=m.mapear(datos(TipoEventoWebhook.WARNING,"Timeout",5,"Robot Beta 1"));
        check(j.keySet().equals(CAMPOS),"Exactamente los 18 campos del contrato, respetando mayusculas");
        for(String key:CAMPOS)check(j.get(key).isJsonPrimitive()&&j.get(key).getAsJsonPrimitive().isString(),"Campo textual: "+key);
        check(j.get("EventType").getAsString().equals("ROBOTS"),"Tipo ROBOTS");
        check(j.get("AlertDescription").getAsString().equals("El tour BETA Tour demo ha generado un error clasificado por la IA como: Timeout"),"AlertDescription usa clasificacion IA");
        check(!j.get("AlertDescription").getAsString().contains("ERROR_ORIGINAL"),"No usa error original como IA");
        check(j.get("Summary").getAsString().contains("ERROR_ORIGINAL_de_Elastic")&&j.get("Summary").getAsString().contains("fallos consecutivos: 1")&&j.get("Summary").getAsString().contains(FECHA.toString()),"Summary conserva error, contador y UTC");
        check(j.get("Node").getAsString().equals("BETA_Tour_demo")&&j.get("Componente").equals(j.get("Node"))&&j.get("AlertName").equals(j.get("Node")),"Node y Componente son el tour normalizado");
        check(j.get("InstanceId").getAsString().equals("Paso 5")&&j.get("Summary").getAsString().contains("paso 5"),"Paso consistente entre InstanceId y Summary");
        check(j.get("Component").getAsString().equals("Robot Beta 1")&&j.get("Instancia").equals(j.get("Component")),"Robot en Component e Instancia");
        check(j.get("Source").getAsString().equals("kapacitor")&&j.get("Application").getAsString().equals("RBISM")&&j.get("ApplicationType").getAsString().equals("PCLD"),"Valores confirmados del cliente");
        check(j.get("ComponentType").getAsString().equals("MASM"),"Tecnologia real, no Selenium del ejemplo");
        check(j.get("Severity").getAsString().equals("2"),"WARNING 2 textual");
        check(j.get("Identifier").getAsString().equals("ASM_1_MASM_100031_5"),"Conserva Identifier aprobado");
        JsonObject down=m.mapear(datos(TipoEventoWebhook.DOWN,"Revisión circuito",5,"Otro robot"));JsonObject up=m.mapear(datos(TipoEventoWebhook.RECUPERACION,"IA_ANTIGUA",5,"Tercer robot"));
        check(down.get("Severity").getAsString().equals("5")&&up.get("Severity").getAsString().equals("0"),"DOWN 5 y UP 0");
        check(down.get("Identifier").equals(j.get("Identifier"))&&up.get("Identifier").equals(j.get("Identifier")),"Identidad estable entre estados y robots");
        check(!m.mapear(datos(TipoEventoWebhook.DOWN,"Timeout",6,"Robot Beta 1")).get("Identifier").equals(j.get("Identifier")),"Pasos distintos conservan identidades distintas");
        check(up.get("AlertDescription").getAsString().startsWith("Recuperacion confirmada")&&!up.get("AlertDescription").getAsString().contains("IA_ANTIGUA")&&!up.get("Summary").getAsString().contains("ERROR_ORIGINAL"),"UP describe recuperacion sin presentar error antiguo como actual");
        check(up.get("Summary").getAsString().contains("OK consecutivos: 1"),"Contador UP cuenta recuperaciones");
        for(String ia:new String[]{null,""," \u00a0 "})check(m.mapear(datos(TipoEventoWebhook.WARNING,ia,5,"Robot")).get("AlertDescription").getAsString().contains("Sin clasificación IA disponible"),"IA ausente no inventa clasificacion");
        check(JsonParser.parseString(j.toString()).equals(j),"JSON valido, caracteres y tipos se conservan");
        String identidad=m.configuracion().toString();p.setProperty("webhook.source","otro-origen");check(!new MapeadorWebhook(p).configuracion().toString().equals(identidad),"Cambiar contrato altera identidad de la cola");check(m.configuracion().get("Source").getAsString().equals("kapacitor"),"Configuracion del mapeador inmutable");
        JsonObject viejo=new MapeadorWebhookV1("ISMSQLSRV1").mapear(datos(TipoEventoWebhook.WARNING,"Timeout",5,"Robot"));check(viejo.size()==20&&viejo.get("EventType").getAsString().equals("application")&&viejo.get("Node").getAsString().equals("ISMSQLSRV1"),"Contrato v0.1 separado conserva diario previo");
    }
    static void escenarios()throws Exception {
        Properties p=propiedades();p.setProperty("webhook.url","http://wbhongpr.lacaixa.es:84/");
        for(String e:new String[]{"PRE","PREPRODUCCION"}){p.setProperty("webhook.escenario",e);check(new MapeadorWebhook(p).configuracion().get("escenario").getAsString().equals(e),"Escenario PRE permitido: "+e);}
        p.setProperty("webhook.escenario","PRODUCCION");rechaza(()->new MapeadorWebhook(p),"Impide etiquetar endpoint PRE como PRODUCCION");
        p.setProperty("webhook.url","http://wbhongps.lacaixa.es:84/");check(new MapeadorWebhook(p).configuracion().get("escenario").getAsString().equals("PRODUCCION"),"Endpoint PRO admite PRODUCCION");
        p.setProperty("webhook.escenario","PRE");rechaza(()->new MapeadorWebhook(p),"Impide endpoint PRO con etiqueta PRE");
        p.setProperty("webhook.escenario","OTRO");rechaza(()->new MapeadorWebhook(p),"Rechaza escenario desconocido");
        final Properties vacio=propiedades();vacio.setProperty("webhook.source","");rechaza(()->new MapeadorWebhook(vacio),"Source confirmado no queda vacio");
    }
    static void integracion()throws Exception {
        Properties p=propiedades();NormalizadorResultado n=new NormalizadorResultado("PRUEBA","MASM",new CatalogoIndices(Collections.singletonMap("itnow-asm",1)));
        LoteResultadosSql lote=new LoteResultadosSql("PRUEBA",Collections.<String,Alarm>emptyMap(),Collections.<String,Instant>emptyMap(),1,new Policy(2,1,false));
        for(int i=1;i<=3;i++){JsonObject h=PruebasSqlV02.hit("contrato-"+i,FECHA.plusSeconds(i),i==3?0:19);h.getAsJsonObject("_source").addProperty("aiErrorClass","CLASE_IA_CONFIRMADA");h.getAsJsonObject("_source").addProperty("aiErrorReason","RAZONAMIENTO_QUE_NO_ES_LA_CLASE");lote.aplicar(n.accept(h),false);}
        check(lote.transiciones.size()==3,"Motor genera WARNING, DOWN y UP");
        for(JsonObject tx:lote.transiciones){JsonObject av=ColaWebhookSql.aviso("PRUEBA",tx,p),j=av.getAsJsonObject("cuerpo");check(j.keySet().equals(CAMPOS),"Cola genera contrato nuevo para "+tx.get("accion"));if(!tx.get("cerrar").getAsBoolean()){check(j.get("AlertDescription").getAsString().contains("CLASE_IA_CONFIRMADA"),"Clasificacion viaja Elastic-normalizador-diario-DTO-webhook");check(!j.toString().contains("RAZONAMIENTO_QUE_NO_ES_LA_CLASE"),"No confunde razonamiento con clasificacion");}}
    }
    public static void main(String[] args)throws Exception{contrato();escenarios();integracion();System.out.println("PruebasContratoWebhook OK: "+checks+" comprobaciones; sin envios ni servicios externos.");}
}
