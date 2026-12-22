package net.nextret.alarmas.asm.notificaciones.webhook;
import com.google.gson.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.nio.channels.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import net.nextret.alarmas.asm.dominio.Model;
import net.nextret.alarmas.asm.dominio.Model.*;
import net.nextret.alarmas.asm.dominio.ClaveSeguimiento;
import net.nextret.alarmas.asm.persistencia.sql.AlmacenAlarmasSql;
import net.nextret.alarmas.asm.persistencia.archivos.CodecEstadoLocal;

/** Cola local asociada al COMMIT SQL. Los lotes preparados se verifican contra recibos al reiniciar. */
public final class ColaWebhookSql implements AutoCloseable {
 private final Path carpeta,archivo,preparado;private final FileChannel canal;private final FileLock bloqueo;private final String identidad;private JsonObject datos;private List<JsonObject> recuperadas=Collections.emptyList();
 public ColaWebhookSql(Path carpeta,String identidad)throws Exception {
  this.carpeta=carpeta;this.identidad=identidad;Files.createDirectories(carpeta);archivo=carpeta.resolve("cola-webhook.json");preparado=carpeta.resolve("lote-pendiente.json");canal=FileChannel.open(carpeta.resolve("servicio.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);FileLock b;
  try{b=canal.tryLock();if(b==null)throw new java.io.IOException("Carpeta de servicio ya en uso");}catch(Exception e){canal.close();throw e;}bloqueo=b;
  try{if(Files.exists(archivo)){if(Files.size(archivo)>128*1024*1024)throw new java.io.IOException("Cola local excesiva");datos=JsonParser.parseString(new String(Files.readAllBytes(archivo),StandardCharsets.UTF_8)).getAsJsonObject();if(!identidad.equals(datos.get("identidad").getAsString()))throw new java.io.IOException("Cola de otra base/origen/destino/contrato; conservar los archivos y revisar antes de continuar");}
  else{datos=new JsonObject();datos.addProperty("identidad",identidad);datos.add("pendientes",new JsonArray());datos.add("entregados",new JsonArray());datos.add("auditoria",new JsonArray());datos.add("conocidas",new JsonObject());guardar();}
  }catch(Exception e){try{close();}catch(Exception cierre){e.addSuppressed(cierre);}throw e;}
 }
 private static String correlacion(JsonObject a){return a.get("clave").getAsString()+"|"+a.get("inicioIncidencia").getAsString();}
 private JsonObject conocidas(){if(!datos.has("conocidas"))datos.add("conocidas",new JsonObject());return datos.getAsJsonObject("conocidas");}
 public static JsonObject aviso(String fuente,JsonObject tx,Properties p) {
  JsonObject a=tx.getAsJsonObject("registro").getAsJsonObject("alarma");Event e=CodecEstadoLocal.evento(tx.getAsJsonObject("evento").getAsJsonObject("resultado"));String tipo=tx.get("accion").getAsString();TipoEventoWebhook t=TipoEventoWebhook.valueOf(tipo);
  JsonObject j=new JsonObject();j.addProperty("id",Model.hex(Model.digest(fuente,e.index,e.documentId,tipo)));j.addProperty("clave",e.alarmKey());j.addProperty("inicioIncidencia",a.get("start").getAsString());j.addProperty("idLocal",a.get("id").getAsInt());j.addProperty("tipo",tipo);j.addProperty("destino",p.getProperty("webhook.url"));j.addProperty("intentos",0);
  DatosEventoWebhook ev=new DatosEventoWebhook(t,new ClaveSeguimiento(e.client,e.technology,e.test,e.step),e.testName,e.robotName,e.stepName,e.errorText,e.aiClass,e.error,t==TipoEventoWebhook.RECUPERACION&&a.has("recoveryCounter")?a.get("recoveryCounter").getAsInt():a.get("counter").getAsInt(),e.time);j.add("cuerpo",new MapeadorWebhook(p).mapear(ev));return j;
 }
 public void preparar(List<JsonObject> registros,List<JsonObject> transiciones,boolean enviar,Properties p,String fuente)throws Exception {
  if(Files.exists(preparado))throw new java.io.IOException("Existe lote SQL pendiente de resolver");JsonObject l=new JsonObject();l.addProperty("identidad",identidad);JsonArray hashes=new JsonArray();for(JsonObject t:registros)hashes.add(t.get("huella"));l.add("huellas",hashes);JsonArray txs=new JsonArray(),avisos=new JsonArray();
  for(JsonObject t:transiciones){txs.add(t.deepCopy());JsonObject a=aviso(fuente,t,p);if(enviar || t.get("accion").getAsString().equals("RECUPERACION")&&conocidas().has(correlacion(a)))avisos.add(a);}
  if(datos.getAsJsonArray("pendientes").size()+avisos.size()>10000)throw new java.io.IOException("Limite de 10000 avisos pendientes; resolver PRE o iniciar con webhook N");l.add("transiciones",txs);l.add("avisos",avisos);escribir(preparado,l);
 }
 public boolean recuperar(AlmacenAlarmasSql repo)throws Exception {
  recuperadas=Collections.emptyList();if(!Files.exists(preparado))return false;JsonObject lote=leerPreparado();List<String> hashes=new ArrayList<String>();for(JsonElement e:lote.getAsJsonArray("huellas"))hashes.add(e.getAsString());int encontrados=repo.recibosConfirmados(hashes);
  if(encontrados==hashes.size()){activar(repo);List<JsonObject> txs=new ArrayList<JsonObject>();for(JsonElement t:lote.getAsJsonArray("transiciones"))txs.add(t.getAsJsonObject().deepCopy());recuperadas=txs;return true;}if(encontrados==0){Files.delete(preparado);return false;}throw new java.io.IOException("Lote pendiente con recibos SQL parciales: revisar restauracion antes de continuar");
 }
 private JsonObject leerPreparado()throws Exception {if(Files.size(preparado)>128*1024*1024)throw new java.io.IOException("Lote local excesivo");JsonObject l=JsonParser.parseString(new String(Files.readAllBytes(preparado),StandardCharsets.UTF_8)).getAsJsonObject();if(!identidad.equals(l.get("identidad").getAsString()))throw new java.io.IOException("Lote preparado de otro origen");return l;}
 public void activar(AlmacenAlarmasSql repo)throws Exception {
  if(!Files.exists(preparado))return;JsonObject lote=leerPreparado();List<JsonObject> txs=new ArrayList<JsonObject>();for(JsonElement e:lote.getAsJsonArray("transiciones"))txs.add(e.getAsJsonObject());Map<Integer,Integer> ids=repo.resolverIds(txs);
  for(JsonElement e:lote.getAsJsonArray("avisos")){JsonObject a=e.getAsJsonObject();a.addProperty("idSql",ids.get(a.get("idLocal").getAsInt()));encolar(a);}
  guardar();Files.delete(preparado);
 }
 public List<JsonObject> transicionesRecuperadas(){return recuperadas;}
 public void descartarPreparado()throws Exception{Files.deleteIfExists(preparado);}
 private void encolar(JsonObject a){String id=a.get("id").getAsString();for(JsonElement e:datos.getAsJsonArray("entregados"))if(id.equals(e.getAsString()))return;for(JsonElement e:datos.getAsJsonArray("pendientes"))if(id.equals(e.getAsJsonObject().get("id").getAsString()))return;datos.getAsJsonArray("pendientes").add(a.deepCopy());conocidas().addProperty(correlacion(a),a.get("tipo").getAsString());}
 public void sincronizar(Map<String,Alarm> activas,Properties p,String fuente)throws Exception {
  for(Alarm alarma:activas.values()) {
   boolean conocido=false;for(JsonElement e:datos.getAsJsonArray("pendientes")){JsonObject a=e.getAsJsonObject();if(a.get("clave").getAsString().equals(alarma.failure.alarmKey())&&a.get("inicioIncidencia").getAsString().equals(alarma.start.toString())&&a.get("tipo").getAsString().equals(alarma.state)){conocido=true;break;}}
   String correlacion=alarma.failure.alarmKey()+"|"+alarma.start.toString();if(conocidas().has(correlacion)&&conocidas().get(correlacion).getAsString().equals(alarma.state))conocido=true;
   if(conocido)continue;JsonObject tx=new JsonObject(),r=new JsonObject(),ev=new JsonObject();r.add("alarma",CodecEstadoLocal.alarma(alarma));tx.add("registro",r);tx.addProperty("accion",alarma.state);ev.add("resultado",CodecEstadoLocal.evento(alarma.failure));tx.add("evento",ev);JsonObject a=aviso(fuente,tx,p);a.addProperty("id",Model.hex(Model.digest(fuente,"sync",alarma.failure.alarmKey(),alarma.start.toString(),alarma.state)));a.addProperty("idSql",alarma.id);encolar(a);
  }guardar();
 }
 public int despachar(AlmacenAlarmasSql repo,DespachadorWebhook.Transporte transporte,int limite,int esperaSeg)throws Exception {
  Set<String> bloqueados=new HashSet<String>();int hechos=0;
  while(hechos<limite){JsonObject elegido=null;Set<String> vistas=new HashSet<String>();
   for(JsonElement e:datos.getAsJsonArray("pendientes")){JsonObject a=e.getAsJsonObject();String clave=a.get("clave").getAsString();if(!vistas.add(clave)||bloqueados.contains(clave))continue;
    if(!a.has("aceptadoPendienteBd")&&a.has("ultimoIntentoUtc")&&Instant.now().isBefore(Instant.parse(a.get("ultimoIntentoUtc").getAsString()).plusSeconds(esperaSeg)))continue;elegido=a;break;}
   if(elegido==null)break;JsonObject a=elegido;Instant inicio=Instant.now().truncatedTo(ChronoUnit.MILLIS);int http=0;String codigo="PENDIENTE_BD";long reloj=System.nanoTime();boolean aceptado=a.has("aceptadoPendienteBd");
   if(aceptado){http=a.get("httpAceptado").getAsInt();inicio=Instant.parse(a.get("ultimoIntentoUtc").getAsString());}
   else{
    try{http=transporte.enviar(a);codigo="HTTP_"+http;}catch(Exception e){codigo=DespachadorWebhook.codigoFallo(e);}aceptado=http>=200&&http<300;
    a.addProperty("ultimoIntentoUtc",inicio.toString());a.addProperty("intentos",Math.addExact(a.get("intentos").getAsInt(),1));
    if(aceptado){a.addProperty("aceptadoPendienteBd",true);a.addProperty("httpAceptado",http);}
    JsonObject intento=new JsonObject();intento.addProperty("inicioUtc",inicio.toString());intento.addProperty("id",a.get("id").getAsString());intento.addProperty("http",http);intento.addProperty("resultado",codigo);intento.addProperty("duracionMs",(System.nanoTime()-reloj)/1000000);intento.add("cuerpo",a.get("cuerpo").deepCopy());datos.getAsJsonArray("auditoria").add(intento);while(datos.getAsJsonArray("auditoria").size()>1000)datos.getAsJsonArray("auditoria").remove(0);guardar();
   }
   repo.fechaEnvio(a.get("idSql").getAsInt(),a.get("tipo").getAsString(),inicio);
   if(aceptado){if(a.get("tipo").getAsString().equals("RECUPERACION"))conocidas().remove(correlacion(a));datos.getAsJsonArray("pendientes").remove(a);datos.getAsJsonArray("entregados").add(a.get("id"));while(datos.getAsJsonArray("entregados").size()>100000)datos.getAsJsonArray("entregados").remove(0);guardar();}
   else bloqueados.add(a.get("clave").getAsString());hechos++;
  }return hechos;
 }
 public JsonObject resumen(){JsonObject r=new JsonObject();r.addProperty("pendientes",datos.getAsJsonArray("pendientes").size());r.addProperty("entregadosRegistrados",datos.getAsJsonArray("entregados").size());r.add("ultimosIntentos",datos.get("auditoria").deepCopy());r.addProperty("auditoriaLimitadaA",1000);return r;}
 private void guardar()throws Exception{escribir(archivo,datos);}
 private void escribir(Path destino,JsonObject d)throws Exception {byte[] bytes=d.toString().getBytes(StandardCharsets.UTF_8);if(bytes.length>128*1024*1024)throw new java.io.IOException("Archivo de cola supera limite");Path tmp=Files.createTempFile(carpeta,"cola-",".tmp");try{try(FileChannel f=FileChannel.open(tmp,StandardOpenOption.WRITE)){java.nio.ByteBuffer b=java.nio.ByteBuffer.wrap(bytes);while(b.hasRemaining())f.write(b);f.force(true);}try{Files.move(tmp,destino,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,destino,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(tmp);}}
 public void close()throws java.io.IOException{try{bloqueo.release();}finally{canal.close();}}
}
