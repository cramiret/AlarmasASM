package net.nextret.alarmas.asm.persistencia.sql;
import com.google.gson.*;
import java.time.Instant;
import java.util.*;
import net.nextret.alarmas.asm.dominio.Model.Alarm;
public interface AlmacenAlarmasSql extends AutoCloseable {
 JsonObject contexto()throws Exception; Instant progreso()throws Exception; int siguienteId()throws Exception;
 Map<String,Alarm> cargarActivas()throws Exception;
 default Map<String,Alarm> cargarContextoActivas()throws Exception{return cargarActivas();}Map<String,Instant> ultimosResultados()throws Exception;Set<String> recibos(Instant desde,Instant hasta)throws Exception;
 List<RepositorioAlarmasSql.Intervalo> cerradas(Instant desde,Instant hasta)throws Exception;
 void guardar(List<JsonObject> txs,Instant hasta,Instant observado,boolean rollbackPrueba)throws Exception;
 Map<Integer,Integer> resolverIds(List<JsonObject> transiciones)throws Exception;
 int recibosConfirmados(List<String> hashes)throws Exception;void fechaEnvio(int id,String tipo,Instant instante)throws Exception;
 JsonObject conteos()throws Exception;boolean commitIncierto();void close();
}
