package asm;

import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.time.*;
import java.util.Properties;
import javax.net.ssl.SSLContext;

/** Reutiliza el lector y motor historico, entre 1 y 100 horas. No usa JDBC. */
public final class ElasticBetaMailSource {
    private ElasticBetaMailSource() {}
    static Properties configure(Properties input,Instant until) {
        Properties p=new Properties();p.putAll(input);
        if(!"itnow-asm".equals(p.getProperty("elastic.dataStream","itnow-asm")))throw new IllegalArgumentException("Esta prueba requiere itnow-asm");
        p.setProperty("elastic.dataStream","itnow-asm");p.setProperty("report.hours",Integer.toString(LookbackHours.parse(input.getProperty("report.hours","24"))));p.setProperty("report.maxHours","100");p.setProperty("report.untilUtc",until.toString());
        p.setProperty("query.technology","MASM");p.setProperty("query.betaOnly","true");p.setProperty("query.resultOnly","true");p.setProperty("query.minimalSource","true");
        p.setProperty("query.includeExcluded","false");p.setProperty("query.strictSourceTimestamp","true");p.setProperty("query.trace","false");p.setProperty("technologies","MASM");
        p.setProperty("report.toleranciaError","2");p.setProperty("report.toleranciaUp","1");p.setProperty("report.includeHistory","true");p.setProperty("report.onlyDown","false");
        p.setProperty("report.clientIndices","itnow-asm:1");String zone=input.getProperty("mail.timeZone","SYSTEM");p.setProperty("report.displayZone","SYSTEM".equals(zone)?ZoneId.systemDefault().getId():ZoneId.of(zone).getId());return p;
    }
    static JsonObject collect(Properties p,ElasticWindowReader reader) {
        JsonObject result=ElasticIncidentReport.reconstruct(p,reader);result.addProperty("notificacionesEnInformeSeparado",true);return result;
    }
    public static JsonObject read(Properties input)throws Exception {
        LookbackHours.parse(input.getProperty("report.hours","24"));String[] credentials=LocalCredentials.configured(input,"elastic");if(credentials==null)credentials=ElasticConnectionTest.credentials(input);SSLContext ssl=ElasticConnectionTest.context(input,System.getenv(input.getProperty("tls.trustStorePasswordEnv","ASM_ELASTIC_TRUSTSTORE_PASSWORD")));
        Properties p=configure(input,Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));return collect(p,new ElasticWindowReader(p,credentials[0],credentials[1],ssl));
    }
    public static Path save(Properties p,JsonObject report)throws Exception{return ElasticIncidentReport.save(p,report);}
}
