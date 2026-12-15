package net.nextret.alarmas.asm.ejecucion;

import com.google.gson.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.nextret.alarmas.asm.configuracion.*;
import net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader;
import net.nextret.alarmas.asm.dominio.Model.Event;
import net.nextret.alarmas.asm.exportacion.sql.ExportadorScriptsSql;
import net.nextret.alarmas.asm.notificaciones.webhook.DespachadorWebhook;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal;
import net.nextret.alarmas.asm.procesamiento.NormalizadorResultado;
import net.nextret.alarmas.asm.reportes.ReporteServicio;

/** Orquestacion secuencial. Solo confirma progreso tras leer una ventana completa. */
public final class ServicioAlarmas {
    private final ConfiguracionServicio config;
    private final AlmacenEstadoLocal almacen;
    private final ElasticWindowReader.Transport transporte;
    private final DespachadorWebhook webhook;
    private final ReporteServicio reporte;
    private final NormalizadorResultado normalizador;
    private final BooleanSupplier activo;
    public ServicioAlarmas(ConfiguracionServicio config,AlmacenEstadoLocal almacen,ElasticWindowReader.Transport transporte,DespachadorWebhook webhook,ReporteServicio reporte,BooleanSupplier activo) {
        this.config=config;this.almacen=almacen;this.transporte=transporte;this.webhook=webhook;this.reporte=reporte;this.activo=activo;
        normalizador=new NormalizadorResultado(config.propiedades.getProperty("state.source","ASM_MASM_BETA_PRE_V01"),"MASM",new CatalogoIndices(config.clientes));
    }
    public void inicial(int horas,boolean notificar,boolean sql,Instant hasta)throws Exception {
        if(horas<0 || horas>240)throw new IllegalArgumentException("Horas: 0..240");
        hasta=hasta.truncatedTo(ChronoUnit.MILLIS);almacen.iniciarCarga(hasta.minusSeconds(horas==0?120:horas*3600L),hasta,notificar,sql);terminarCarga();
    }
    public void terminarCarga()throws Exception {
        JsonObject pendiente;
        while(activo.getAsBoolean() && (pendiente=almacen.cargaPendiente())!=null) {
            Instant desde=Instant.parse(pendiente.get("desdePendienteUtc").getAsString()),hasta=Instant.parse(pendiente.get("hastaUtc").getAsString());
            Instant fin=desde.plusSeconds(config.minutosBloque*60L);if(fin.isAfter(hasta))fin=hasta;
            ventana(desde,fin,pendiente.get("notificar").getAsBoolean(),fin.equals(hasta));
        }
    }
    public void prepararContinuo()throws Exception {
        if(almacen.estado().get("fase").getAsString().equals("VACIO"))throw new IllegalStateException("Ejecutar primero 00 con estado vacio");
        if(almacen.estado().get("fase").getAsString().equals("CONTINUO"))return;
        terminarCarga();if(!activo.getAsBoolean())return;
        almacen.sincronizarActivas();webhook.despachar(almacen);salidas(new JsonObject(),false);
    }
    public void continuo(Instant ahora)throws Exception {
        Instant desde=almacen.desdeSiguienteVentana(),hasta=ahora.truncatedTo(ChronoUnit.MILLIS);
        while(activo.getAsBoolean() && desde.isBefore(hasta)) {
            Instant fin=desde.plusSeconds(config.minutosBloque*60L);if(fin.isAfter(hasta))fin=hasta;
            // La primera subventana tras una caida debe alcanzar el checkpoint previo.
            JsonElement limite=almacen.estado().get("limiteCompletadoUtc");
            if(!limite.isJsonNull() && fin.isBefore(Instant.parse(limite.getAsString())))fin=Instant.parse(limite.getAsString());
            ventana(desde,fin,true,fin.equals(hasta));desde=fin;
        }
    }
    private void ventana(Instant desde,Instant hasta,boolean enviar,boolean exportarSql)throws Exception {
        JsonObject ciclo=new JsonObject();ciclo.addProperty("inicioUtc",Instant.now().toString());ciclo.addProperty("desdeUtc",desde.toString());ciclo.addProperty("hastaUtc",hasta.toString());
        final long[] recibidos={0},nuevos={0},duplicados={0};JsonObject acciones=new JsonObject(),clases=new JsonObject();
        ElasticWindowReader lector=new ElasticWindowReader(config.propiedades,transporte);Exception fallo=null;
        try {
            lector.read(desde,hasta,hit->{
                recibidos[0]++;Event ev=normalizador.accept(hit);if(ev==null)return;
                if(!"MASM".equals(ev.technology) || !(ev.testName!=null && ev.testName.contains("BETA_") || ev.robotName!=null && ev.robotName.toLowerCase(Locale.ROOT).contains("beta")))throw new IllegalArgumentException("Resultado fuera del alcance MASM BETA");
                JsonObject tx=almacen.aplicar(ev);String clase=tx.get("clasificacion").getAsString();incrementar(clases,clase);
                if(clase.equals("DUPLICADO"))duplicados[0]++;else nuevos[0]++;
                if(tx.has("accion"))incrementar(acciones,tx.get("accion").getAsString());
                // Drenaje acotado durante cargas largas para no agotar la cola.
                if(enviar && nuevos[0]%100==0 && nuevos[0]>0)webhook.despachar(almacen);
            },activo);
            almacen.confirmarVentana(desde,hasta);ciclo.addProperty("completa",true);
        } catch(Exception e){ciclo.addProperty("completa",false);ciclo.addProperty("error",e.getClass().getSimpleName());fallo=e;}
        ciclo.addProperty("recibidos",recibidos[0]);ciclo.addProperty("nuevos",nuevos[0]);ciclo.addProperty("duplicados",duplicados[0]);ciclo.add("acciones",acciones);ciclo.add("clasificaciones",clases);ciclo.add("lectura",lector.stats());
        try {if(enviar)ciclo.addProperty("intentosWebhook",webhook.despachar(almacen));salidas(ciclo,exportarSql && fallo==null);}catch(Exception e){if(fallo==null)fallo=e;else fallo.addSuppressed(e);}
        if(fallo!=null)throw fallo;
        System.out.println("Ventana "+desde+" -> "+hasta+": nuevos="+nuevos[0]+", duplicados="+duplicados[0]+", eventos="+acciones);
    }
    private void salidas(JsonObject ciclo,boolean exportarSql)throws Exception {
        almacen.generarVistas();
        if(exportarSql && almacen.generarSql()) {
            try {ExportadorScriptsSql.Resultado resultado=new ExportadorScriptsSql().exportar(almacen,config.sql);ciclo.addProperty("sql",resultado.getArchivo().getFileName().toString());}
            catch(Exception e){ciclo.addProperty("sqlError",e.getClass().getSimpleName());System.err.println("SQL no generado ("+e.getClass().getSimpleName()+"); el estado local permanece guardado. Revisar metadatos en las vistas locales.");}
        }
        ciclo.add("estado",almacen.estado());reporte.ciclo(ciclo);reporte.generar(almacen);
    }
    private static void incrementar(JsonObject j,String clave){j.addProperty(clave,j.has(clave)?Math.addExact(j.get(clave).getAsLong(),1):1);}
}
