package net.nextret.alarmas.asm.ejecucion.sql;
import com.google.gson.*;
import java.time.Instant;
import java.util.*;
import net.nextret.alarmas.asm.dominio.Model;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.procesamiento.Engine;
import net.nextret.alarmas.asm.persistencia.archivos.CodecEstadoLocal;
/** Copia de trabajo del ciclo. La memoria del servicio se sustituye solo despues del COMMIT. */
public final class LoteResultadosSql {
 public final Map<String,Alarm> activas=new LinkedHashMap<String,Alarm>();
 public final Map<String,Instant> ultimas=new HashMap<String,Instant>();
 public final List<JsonObject> registros=new ArrayList<JsonObject>();
 public final List<JsonObject> transiciones=new ArrayList<JsonObject>();
 public long duplicados,yaCerrados;public Instant observado;
 private int siguiente;private long evento=1;private final String fuente;private final Engine motor=new Engine();private final Policy politica;
 public LoteResultadosSql(String fuente,Map<String,Alarm> base,Map<String,Instant> fechas,int siguiente,Policy politica){this.fuente=fuente;this.siguiente=siguiente;this.politica=politica;for(Map.Entry<String,Alarm> p:base.entrySet())activas.put(p.getKey(),p.getValue().copy());ultimas.putAll(fechas);}
 public JsonObject aplicar(Event e,boolean archivoCerrado) {
  if(registros.size()>=250000)throw new IllegalStateException("Demasiados resultados en una ejecucion; reducir las horas iniciales");
  e.key=Model.hex(Model.digest(fuente,e.index,e.documentId));JsonObject t=new JsonObject();t.addProperty("tipo","RESULTADO");t.addProperty("huella",e.key);t.addProperty("indice",e.index);t.addProperty("documentoId",e.documentId);t.addProperty("clave",e.alarmKey());t.addProperty("fechaUtc",e.time.toString());
  Instant previo=ultimas.get(e.alarmKey());
  if(archivoCerrado || previo!=null&&!e.time.isAfter(previo)){t.addProperty("clasificacion",!archivoCerrado&&e.time.equals(previo)?"AMBIGUO":"TARDIO");if(archivoCerrado){yaCerrados++;t.addProperty("motivo","YA_ARCHIVADO_EN_SQL");}}
  else {
   Alarm antes=activas.get(e.alarmKey());Decision d=motor.evaluate(e,antes,politica);t.addProperty("clasificacion",d.alarm==null?"SIN_INCIDENCIA":"APLICADO");t.addProperty("accion",d.event);ultimas.put(e.alarmKey(),e.time);
   if(d.alarm!=null){if(antes==null){d.alarm.id=siguiente;siguiente=Math.addExact(siguiente,1);}JsonObject reg=new JsonObject();reg.add("alarma",CodecEstadoLocal.alarma(d.alarm));t.add("registro",reg);t.addProperty("cerrar",d.close);
    JsonObject ev=new JsonObject();ev.addProperty("eventoId",evento++);ev.addProperty("incidenciaId",d.alarm.id);ev.addProperty("accion",d.event);ev.addProperty("contadorAntes",antes==null?0:antes.counter);ev.addProperty("contadorDespues",d.alarm.counter);ev.addProperty("recuperacionesAntes",antes==null?0:antes.recoveryCounter);ev.addProperty("recuperacionesDespues",d.alarm.recoveryCounter);ev.addProperty("fechaUtc",e.time.toString());ev.add("resultado",CodecEstadoLocal.evento(e));t.add("evento",ev);
    if(d.close){t.addProperty("TipoCierre","RECUPERACION");t.addProperty("MotivoCierre","Recuperacion confirmada por toleranciaUp");t.addProperty("FechaCierraIncidenciaUtc",e.time.toString());activas.remove(e.alarmKey());}else activas.put(e.alarmKey(),d.alarm);
    if(Arrays.asList("WARNING","DOWN","RECUPERACION").contains(d.event))transiciones.add(t.deepCopy());
   }
  }
  registros.add(t);if(observado==null||e.time.isAfter(observado))observado=e.time;return t;
 }
 public static String documento(String indice,String id){return Model.hex(Model.digest("documento",indice,id));}
}
