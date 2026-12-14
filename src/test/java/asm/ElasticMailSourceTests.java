package asm;

import com.google.gson.*;
import java.time.*;
import java.util.*;

public final class ElasticMailSourceTests {
    public static void main(String[] args) {
        Properties p=new Properties();p.setProperty("elastic.nodes","https://localhost:9200");p.setProperty("report.pageSize","2");p.setProperty("report.hours","24");p.setProperty("query.betaOnly","false");p.setProperty("mail.timeZone","SYSTEM");
        p=ElasticBetaMailSource.configure(p,Instant.parse("2026-12-10T12:00:00Z"));JsonObject result=ElasticBetaMailSource.collect(p,new ElasticWindowReader(p,new BetaReportTests.Transport()));
        if(!result.get("lecturaCompleta").getAsBoolean() || result.get("toleranciaUp").getAsInt()!=1 || !result.get("zonaVisualizacion").getAsString().equals(ZoneId.systemDefault().getId()))throw new AssertionError("Alcance/horario del nuevo lector");
        if(!Duration.between(Instant.parse(result.get("desdeUtc").getAsString()),Instant.parse(result.get("hastaUtcExclusiva").getAsString())).equals(Duration.ofHours(24)))throw new AssertionError("Ventana debe ser exactamente 24h");
        if(!ElasticIncidentReport.html(result).contains("resumen-envios.html"))throw new AssertionError("Enlace de notificaciones separado");
        boolean failed=false;p.setProperty("elastic.dataStream","otro-indice");try{ElasticBetaMailSource.configure(p,Instant.now());}catch(IllegalArgumentException e){failed=true;}if(!failed)throw new AssertionError("No aceptar otro indice");
        p.setProperty("elastic.dataStream","itnow-asm");
        for(String value:new String[]{"1","24","36","48","100"}){p.setProperty("report.hours",value);Properties configured=ElasticBetaMailSource.configure(p,Instant.now());if(!value.equals(configured.getProperty("report.hours")) || !"100".equals(configured.getProperty("report.maxHours")))throw new AssertionError("Respetar horas y limite");}
        for(String value:new String[]{"0","-1","101","1000","1.5","NaN","999999999999999999"}){failed=false;p.setProperty("report.hours",value);try{ElasticBetaMailSource.configure(p,Instant.now());}catch(IllegalArgumentException e){failed=true;}if(!failed)throw new AssertionError("Horas invalidas admitidas");}
        if(LookbackHours.prompt(p,"48")!=48)throw new AssertionError("Argumento de horas explicito");
        System.out.println("OK: 1, 24, 36, 48 y 100 horas admitidas; fuera de rango/fractiones rechazados; MASM BETA y 2/1 conservados.");
    }
}
