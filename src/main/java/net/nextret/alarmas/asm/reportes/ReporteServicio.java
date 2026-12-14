package net.nextret.alarmas.asm.reportes;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.UUID;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal;

/** Proyecciones regenerables del diario: historial en disco, sin acumularlo en RAM. */
public final class ReporteServicio {
    public final Path carpeta;
    public ReporteServicio(Path raiz)throws IOException {
        carpeta=raiz.resolve(Instant.now().toString().replace(":","-")+"-"+UUID.randomUUID().toString().substring(0,8));Files.createDirectories(carpeta);
    }
    public void ciclo(JsonObject ciclo)throws IOException {
        try(BufferedWriter w=Files.newBufferedWriter(carpeta.resolve("ciclos.jsonl"),StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.APPEND)) {w.write(ciclo.toString());w.newLine();}
    }
    public void generar(AlmacenEstadoLocal almacen)throws Exception {
        Path html=Files.createTempFile(carpeta,"resumen-",".tmp"),eventos=Files.createTempFile(carpeta,"historial-",".tmp"),avisos=Files.createTempFile(carpeta,"webhook-",".tmp");
        try {
            try(BufferedWriter h=Files.newBufferedWriter(html,StandardCharsets.UTF_8);BufferedWriter e=Files.newBufferedWriter(eventos,StandardCharsets.UTF_8);BufferedWriter a=Files.newBufferedWriter(avisos,StandardCharsets.UTF_8)) {
                h.write("<!doctype html><html lang='es'><meta charset='utf-8'><title>AlarmasASM v0.1</title><style>body{font:14px system-ui;margin:28px}table{border-collapse:collapse;width:100%;margin-bottom:24px}td,th{padding:8px;border:1px solid #ccc;text-align:left}pre{white-space:pre-wrap;overflow-wrap:anywhere}th{background:#e8eef5}</style><h1>AlarmasASM v0.1</h1><p>Generado UTC: "+Instant.now()+" · Zona local: "+esc(ZoneId.systemDefault().toString())+"</p><h2>Estado recuperable</h2><pre>"+esc(new GsonBuilder().setPrettyPrinting().create().toJson(almacen.estado()))+"</pre><h2>Ciclos de esta ejecución</h2><table><tr><th>Ventana / resultados / errores</th></tr>");
                Path ciclos=carpeta.resolve("ciclos.jsonl");
                if(Files.exists(ciclos))try(BufferedReader r=Files.newBufferedReader(ciclos,StandardCharsets.UTF_8)){String linea;while((linea=r.readLine())!=null)h.write("<tr><td><pre>"+esc(linea)+"</pre></td></tr>");}
                h.write("</table><h2>Historial de incidencias (incluye ejecuciones anteriores)</h2><table><tr><th>Fecha UTC / local</th><th>Incidencia</th><th>Tour / robot / paso</th><th>Evento</th><th>Contador</th></tr>");
                almacen.recorrerTransacciones(tx->{
                    String tipo=tx.get("tipo").getAsString();
                    if(tipo.equals("INTENTO")){a.write(tx.toString());a.newLine();}
                    if(!tipo.equals("RESULTADO") || !tx.has("evento"))return;
                    e.write(tx.toString());e.newLine();JsonObject ev=tx.getAsJsonObject("evento"),r=ev.getAsJsonObject("resultado");
                    String fecha=ev.get("fechaUtc").getAsString();
                    h.write("<tr><td>"+esc(fecha)+"<br>"+esc(Instant.parse(fecha).atZone(ZoneId.systemDefault()).toString())+"</td><td>"+esc(ev.get("incidenciaId").getAsString())+"</td><td>"+esc(texto(r,"testName"))+" / "+esc(texto(r,"robotName"))+" / "+esc(texto(r,"stepName"))+"</td><td>"+esc(ev.get("accion").getAsString())+"</td><td>"+ev.get("contadorAntes")+" → "+ev.get("contadorDespues")+"</td></tr>");
                });
                h.write("</table><p>Los intentos de webhook, su destino, cuerpo JSON, código HTTP y duración quedan en intentos-webhook.jsonl. Un HTTP 2xx confirma aceptación técnica. SQL solo se exporta; no se ha cargado automáticamente.</p></html>");
            }
            publicar(html,"resumen-ejecucion.html");publicar(eventos,"historial-incidencias.jsonl");publicar(avisos,"intentos-webhook.jsonl");
            Path resumen=Files.createTempFile(carpeta,"estado-",".tmp");Files.write(resumen,almacen.estado().toString().getBytes(StandardCharsets.UTF_8));publicar(resumen,"resumen-ejecucion.json");
        } finally {Files.deleteIfExists(html);Files.deleteIfExists(eventos);Files.deleteIfExists(avisos);}
    }
    private void publicar(Path p,String nombre)throws IOException {try{Files.move(p,carpeta.resolve(nombre),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(p,carpeta.resolve(nombre),StandardCopyOption.REPLACE_EXISTING);}}
    private static String texto(JsonObject j,String clave){return !j.has(clave)||j.get(clave).isJsonNull()?"":j.get(clave).getAsString();}
    public static String esc(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
}
