package net.nextret.alarmas.asm.ejecucion.sql;
import com.google.gson.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.configuracion.*;
import net.nextret.alarmas.asm.procesamiento.NormalizadorResultado;
import net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader;
import net.nextret.alarmas.asm.persistencia.sql.*;
import net.nextret.alarmas.asm.notificaciones.webhook.*;
import net.nextret.alarmas.asm.reportes.sql.ReporteEjecucionSql;
import net.nextret.alarmas.asm.logs.LogErroresAcotado;

/** Consulta ventanas acotadas, procesa en una copia y confirma al final del ciclo. */
public final class ServicioAlarmasSql {
 private final Properties p;private final FiltroResultados filtro;private final AlmacenAlarmasSql db;private final ElasticWindowReader.Transport elastic;private final ColaWebhookSql cola;private final ReporteEjecucionSql reporte;private final LogErroresAcotado log;private final BooleanSupplier activo;private final boolean notificar;
 private Map<String,Alarm> memoria=new LinkedHashMap<String,Alarm>();private Map<String,Instant> ultimas=new HashMap<String,Instant>();private boolean reconciliar;
 public ServicioAlarmasSql(Properties p,AlmacenAlarmasSql db,ElasticWindowReader.Transport elastic,ColaWebhookSql cola,ReporteEjecucionSql reporte,LogErroresAcotado log,BooleanSupplier activo,boolean notificar){this.p=p;this.filtro=new FiltroResultados(p);this.filtro.aplicar(p);this.db=db;this.elastic=elastic;this.cola=cola;this.reporte=reporte;this.log=log;this.activo=activo;this.notificar=notificar;}
 public void iniciar(boolean cargar)throws Exception {
  reporte.datos.add("filtrosEfectivos",filtro.descripcion());boolean recuperado=recuperar();if(cargar||recuperado)hidratar();else ultimas=db.ultimosResultados();reporte.datos.addProperty("cargarActivasSolicitado",cargar);reporte.datos.addProperty("activasCargadas",memoria.size());int seleccionadas=0;for(Alarm a:memoria.values())if(filtro.acepta(a.failure))seleccionadas++;reporte.datos.addProperty("activasCargadasDentroDelFiltro",seleccionadas);reporte.datos.addProperty("webhookHabilitado",notificar);reporte.datos.add("conexionSql",db.contexto());
  if(notificar&&(cargar||recuperado))cola.sincronizar(db.cargarActivas(),p,p.getProperty("state.source"));actualizarReporte();
 }
 private boolean recuperar()throws Exception{boolean r=cola.recuperar(db);if(r)reporte.cierres(cola.transicionesRecuperadas(),db.resolverIds(cola.transicionesRecuperadas()));return r;}
 private void hidratar()throws Exception{memoria=db.cargarContextoActivas();ultimas=db.ultimosResultados();for(Map.Entry<String,Alarm> e:memoria.entrySet()){Instant anterior=ultimas.get(e.getKey());if(anterior==null||e.getValue().last.isAfter(anterior))ultimas.put(e.getKey(),e.getValue().last);}}
 public void inicial(int horas,Instant hasta)throws Exception{if(horas<0||horas>240)throw new IllegalArgumentException("Horas 0..240");hasta=hasta.truncatedTo(ChronoUnit.MILLIS);ejecutar(hasta.minusSeconds(horas==0?120:horas*3600L),hasta);}
 public void continuo(Instant hasta)throws Exception {Instant progreso=db.progreso();hasta=hasta.truncatedTo(ChronoUnit.MILLIS);Instant desde=progreso==null?hasta.minusSeconds(120):progreso.minusSeconds(300);if(!desde.isBefore(hasta))throw new IllegalStateException("Reloj local anterior al progreso SQL");ejecutar(desde,hasta);}
 public void ejecutar(Instant desde,Instant hasta)throws Exception {
  JsonObject ciclo=new JsonObject();ciclo.addProperty("inicioUtc",Instant.now().toString());ciclo.addProperty("desdeUtc",desde.toString());ciclo.addProperty("hastaUtc",hasta.toString());ciclo.addProperty("persistido",false);Exception fallo=null;LoteResultadosSql lote=null;long[] recibidos={0};
  try {
   boolean recuperado=recuperar();if(recuperado||reconciliar){hidratar();reconciliar=false;}
   Set<String> vistos=db.recibos(desde,hasta);List<RepositorioAlarmasSql.Intervalo> cerradas=db.cerradas(desde,hasta);
   final LoteResultadosSql trabajo=new LoteResultadosSql(p.getProperty("state.source"),memoria,ultimas,db.siguienteId(),new Policy(Integer.parseInt(p.getProperty("toleranciaError","2")),Integer.parseInt(p.getProperty("toleranciaUp","1")),false));lote=trabajo;
   NormalizadorResultado normalizar=new NormalizadorResultado(p.getProperty("state.source"),filtro.tecnologiasCsv(),new CatalogoIndices(catalogo(p)));
   Instant inicio=desde;int minutos=Integer.parseInt(p.getProperty("read.chunkMinutes","60"));if(minutos<1||minutos>1440)throw new IllegalArgumentException("read.chunkMinutes invalido");
   while(inicio.isBefore(hasta)){
    Instant fin=inicio.plusSeconds(minutos*60L);if(fin.isAfter(hasta))fin=hasta;ElasticWindowReader lector=new ElasticWindowReader(p,elastic);
    lector.read(inicio,fin,hit->{recibidos[0]++;net.nextret.alarmas.asm.dominio.Model.Event e=normalizar.accept(hit);if(e==null)return;if(!filtro.acepta(e))throw new IllegalArgumentException("Documento fuera de los filtros configurados");String key=LoteResultadosSql.documento(e.index,e.documentId);if(!vistos.add(key)){trabajo.duplicados++;return;}
     boolean archivado=false;for(RepositorioAlarmasSql.Intervalo i:cerradas)if(i.clave.equals(e.alarmKey())&&!e.time.isBefore(i.desde)&&!e.time.isAfter(i.hasta)){archivado=true;break;}trabajo.aplicar(e,archivado);
    },activo);ciclo.add("ultimaLecturaElastic",lector.stats());inicio=fin;
   }
   if(!activo.getAsBoolean())throw new InterruptedException("Ejecucion detenida antes del COMMIT");
   cola.preparar(trabajo.registros,trabajo.transiciones,notificar,p,p.getProperty("state.source"));
   try{db.guardar(trabajo.registros,hasta,trabajo.observado,false);}catch(Exception e){if(!db.commitIncierto())cola.descartarPreparado();else reconciliar=true;throw e;}
   memoria=trabajo.activas;ultimas=trabajo.ultimas;ciclo.addProperty("persistido",true);Map<Integer,Integer> ids=db.resolverIds(trabajo.transiciones);reporte.cierres(trabajo.transiciones,ids);cola.activar(db);
   if(notificar)ciclo.addProperty("intentosWebhook",cola.despachar(db,DespachadorWebhook.http(p),Integer.parseInt(p.getProperty("webhook.maxPerCycle","100")),Integer.parseInt(p.getProperty("webhook.retrySeconds","30"))));
  } catch(Exception e){fallo=e;ciclo.addProperty("error",e.getClass().getSimpleName());log.error(ciclo.get("persistido").getAsBoolean()?"POST_COMMIT_O_WEBHOOK":"LECTURA_O_PERSISTENCIA_SQL",e);}
  ciclo.addProperty("finUtc",Instant.now().toString());ciclo.addProperty("registrosRecibidos",recibidos[0]);if(lote!=null){ciclo.addProperty("resultadosNuevos",lote.registros.size());ciclo.addProperty("duplicadosOmitidos",lote.duplicados);ciclo.addProperty("yaArchivados",lote.yaCerrados);JsonObject clases=new JsonObject();for(JsonObject t:lote.registros){String k=t.get("clasificacion").getAsString();clases.addProperty(k,clases.has(k)?clases.get(k).getAsInt()+1:1);}ciclo.add("clasificaciones",clases);ciclo.addProperty("resultadosConfirmados",ciclo.get("persistido").getAsBoolean()?lote.registros.size():0);JsonObject acciones=new JsonObject();for(JsonObject t:lote.registros)if(t.has("accion")){String k=t.get("accion").getAsString();acciones.addProperty(k,acciones.has(k)?acciones.get(k).getAsInt()+1:1);}ciclo.add("acciones",acciones);}
  try{reporte.ciclo(ciclo);actualizarReporte();}catch(Exception e){log.error("REPORTE_O_CONSULTA_SQL",e);if(fallo==null)fallo=e;}
  if(fallo!=null)throw fallo;
 }
 private void actualizarReporte()throws Exception{
  Map<String,Alarm> confirmadas=db.cargarActivas();
  for(Map.Entry<String,Alarm> e:confirmadas.entrySet()){Alarm local=memoria.get(e.getKey()),sql=e.getValue();
   if(local!=null&&Objects.equals(local.start,sql.start)&&Objects.equals(local.last,sql.last)&&local.counter==sql.counter&&local.recovering==sql.recovering)sql.recoveryCounter=local.recoveryCounter;
  }
  reporte.estado(confirmadas,db.conteos(),cola.resumen());
 }
 public static Map<String,Integer> catalogo(Properties p){Map<String,Integer> m=new TreeMap<String,Integer>();for(String par:p.getProperty("client.indices","itnow-asm:1").split(",")){String[] a=par.split(":");if(a.length!=2||m.put(a[0],Integer.valueOf(a[1]))!=null)throw new IllegalArgumentException("Catalogo de clientes invalido");}new CatalogoIndices(m);return m;}
}
