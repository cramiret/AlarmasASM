package asm;

import net.nextret.alarmas.asm.dominio.Model;

import net.nextret.alarmas.asm.dominio.Model.*;
import com.google.gson.*;
import java.time.Instant;

public final class IncidentReportTests {
    static int checks;
    static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    static Event event(int n,boolean ok) {
        Event e=new Event();e.client=1;e.test=100;e.step=3;e.robot=9;e.technology="MASM";e.error=ok?0:1;e.ok=ok;
        e.index=".ds-itnow-asm-2026.12.09-000001";e.documentId="doc-"+n;e.key=Model.hex(Model.digest("test",e.index,e.documentId));
        e.resultId="resultado-"+n;e.time=Instant.parse("2026-12-09T12:00:00Z").plusSeconds(n*60);
        e.testName="Tour <script>alert(1)</script>";e.stepName="Paso";e.robotName="Robot";e.errorText="Error <img src=x onerror=alert(1)>";e.aiClass="Timeout";e.aiReason="<b>IA</b>";return e;
    }
    public static void main(String[] args) {
        IncidentReport report=new IncidentReport(new Policy(2,1,false),false,100);
        report.accept(event(0,true));report.accept(event(1,false));report.accept(event(2,false));report.accept(event(3,true));
        JsonObject result=report.result(),row=result.getAsJsonArray("incidencias").get(0).getAsJsonObject();
        check(result.getAsJsonArray("incidencias").size()==1,"Un ciclo produce una incidencia");
        check(row.get("estadoFinal").getAsString().equals("RECUPERADA"),"Up=1 cierra");
        check(row.get("severidadMaxima").getAsString().equals("DOWN"),"Se conserva severidad maxima tras recuperar");
        check(row.get("maxFallosConsecutivos").getAsInt()==2 && row.get("fallosObservados").getAsInt()==2,"Contar dos fallos, no el contador de UP");
        check(row.getAsJsonArray("cambiosEstado").size()==3,"WARNING, DOWN y RECUPERACION");
        check(row.get("fechaCierreObservadaUtc").getAsString().equals(event(3,true).time.toString()),"Fecha cierre de evidencia");
        check(result.getAsJsonObject("resumen").get("okSinIncidencia").getAsInt()==1,"OK sano no es una incidencia");
        report.accept(event(4,false));report.accept(event(4,false));
        Event ambiguous=event(5,false);ambiguous.time=event(4,false).time;report.accept(ambiguous);
        Event late=event(6,true);late.time=event(4,false).time.minusSeconds(1);report.accept(late);
        result=report.result();
        check(result.getAsJsonArray("incidencias").size()==2,"Nuevo ciclo independiente");
        check(result.getAsJsonObject("resumen").get("duplicadosOmitidos").getAsInt()==1,"No contar duplicados");
        check(result.getAsJsonObject("resumen").get("ambiguosSinReevaluar").getAsInt()==1 && result.getAsJsonObject("resumen").get("tardiosSinReevaluar").getAsInt()==1,"Conservar politica de empates y tardios");
        check(!result.get("aplicacionSinAmbiguedades").getAsBoolean(),"Advertir observaciones de contadores");
        Event otherStep=event(7,true);otherStep.step=4;report.accept(otherStep);
        check(report.result().getAsJsonObject("resumen").get("abiertasAlFinal").getAsInt()==1,"OK de otro paso no recupera");
        IncidentReport onlyDown=new IncidentReport(new Policy(2,1,false),true,100);
        onlyDown.accept(event(1,false));onlyDown.accept(event(2,true));
        check(onlyDown.result().getAsJsonArray("incidencias").size()==0,"Filtro DOWN omite warning recuperado");
        onlyDown.accept(event(3,false));onlyDown.accept(event(4,false));
        check(onlyDown.result().getAsJsonArray("incidencias").size()==1,"Filtro DOWN incluye incidencia abierta");
        IncidentReport differentClient=new IncidentReport(new Policy(2,1,false),false,100);
        differentClient.accept(event(1,false));Event client2=event(2,true);client2.client=2;differentClient.accept(client2);
        check(differentClient.result().getAsJsonObject("resumen").get("abiertasAlFinal").getAsInt()==1,"Cliente distinto no recupera");
        IncidentReport limit=new IncidentReport(new Policy(2,1,false),false,1);limit.accept(event(1,false));limit.accept(event(2,true));
        boolean failed=false;try{limit.accept(event(3,false));}catch(IllegalArgumentException e){failed=true;}check(failed,"Limite no trunca silenciosamente incidencias");
        JsonObject htmlReport=report.result();htmlReport.addProperty("lecturaCompleta",true);htmlReport.addProperty("desdeUtc","2026-12-09T12:00:00Z");htmlReport.addProperty("hastaUtcExclusiva","2026-12-09T15:00:00Z");htmlReport.addProperty("zonaVisualizacion","UTC");htmlReport.addProperty("soloDown",false);htmlReport.add("lectura",new JsonObject());
        String html=ElasticIncidentReport.html(htmlReport);
        check(!html.contains("<script>") && !html.contains("<img src=x"),"Escapar contenido de tours, errores e IA en HTML");
        check(html.contains("&lt;script&gt;") && html.contains("RECUPERADA"),"Conservar texto escapado y estados");
        check(!html.contains("https://") && !html.contains("src='http"),"HTML sin recursos remotos");
        check(!result.toString().contains("_source"),"No incluir resultados sanos ni fuentes completas");
        System.out.println("OK: "+checks+" comprobaciones de reconstruccion/reporte con el motor actual.");
    }
}
