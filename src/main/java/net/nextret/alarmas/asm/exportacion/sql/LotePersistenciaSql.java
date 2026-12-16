package net.nextret.alarmas.asm.exportacion.sql;
import com.google.gson.*;
import java.time.Instant;
import java.util.*;
/** SQL parametrizado en estructura, con literales verificados; se ejecuta en memoria, nunca genera .sql. */
public final class LotePersistenciaSql {
 private LotePersistenciaSql(){}
 public static String esquema()throws Exception{StringBuilder s=new StringBuilder();EsquemaCargaSql.escribir(l->s.append(l).append('\n'));return s.toString();}
 public static String construir(List<JsonObject> txs,JsonObject identidad,Instant hasta,Instant observado)throws Exception {
  StringBuilder sql=new StringBuilder();GuionCargaSql g=new GuionCargaSql(l->{if(sql.length()+l.length()>16*1024*1024)throw new java.io.IOException("Lote JDBC excesivo");sql.append(l).append('\n');},identidad,s->{},true);g.iniciar();
  for(JsonObject tx:txs)g.resultado(tx);
  JsonObject estado=new JsonObject();estado.addProperty("limiteCompletadoUtc",hasta==null?null:hasta.toString());estado.addProperty("maximoObservadoUtc",observado==null?null:observado.toString());g.terminar(estado,txs.size());return sql.toString();
 }
}
