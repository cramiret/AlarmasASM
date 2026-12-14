package asm;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;

/** Ensayo acotado: seis tablas de datos, cliente leido del catalogo y ningun envio. */
public final class PeriodicMasmApp {
    static final String SOURCE="itnow-asm:MASM:BETA:pilot-v0.1";
    private PeriodicMasmApp() {}
    static void configure(Properties p) {
        if(Boolean.parseBoolean(p.getProperty("notifications.enabled","false")))throw new IllegalArgumentException("Esta prueba no admite notifications.enabled=true");
        if(!"itnow-asm".equals(p.getProperty("elastic.dataStream","itnow-asm")))throw new IllegalArgumentException("El ensayo requiere itnow-asm");
        if(!SOURCE.equals(p.getProperty("source.key",SOURCE)))throw new IllegalArgumentException("Mantener source.key estable para reanudar sin duplicados");
        p.setProperty("source.key",SOURCE);p.setProperty("notifications.enabled","false");p.setProperty("engine.policySource","FIXED");p.setProperty("events.includeRepeated","true");
        p.setProperty("query.technology","MASM");p.setProperty("query.betaOnly","true");p.setProperty("query.resultOnly","true");p.setProperty("query.minimalSource","false");
        p.setProperty("query.includeExcluded","false");p.setProperty("query.trace","false");p.setProperty("query.strictSourceTimestamp","true");
        p.setProperty("poll.overlapMinutes","4");
    }
    public static void main(String[] args) {
        long started=System.nanoTime();Instant launch=PollSchedule.SYSTEM.utc();PollRunReport report=null;int exit=0;
        try {
            if(args.length!=2 || !(args[0].equals("run") || args[0].equals("check-sql")))throw new IllegalArgumentException("Uso: java -jar alarmas-asm-piloto.jar run|check-sql config/piloto-sql.local.properties");
            Properties p=new Properties();try(Reader in=Files.newBufferedReader(Paths.get(args[1]),StandardCharsets.UTF_8)){p.load(in);}configure(p);
            report=new PollRunReport(Paths.get(p.getProperty("poll.reportDirectory","ejecuciones-sql")).toAbsolutePath(),launch);report.save();
            report.data.addProperty("modo",args[0]);report.data.addProperty("toleranciaError",ElasticConnectionTest.positive(p,"engine.toleranciaError",2));report.data.addProperty("toleranciaUp",ElasticConnectionTest.positive(p,"engine.toleranciaUp",1));
            System.out.println("Reporte HTML: "+report.directory.resolve("resumen-ejecucion.html"));
            try(Connection connection=SqlConnections.open(p)) {
                connection.setAutoCommit(false);JsonObject validation;
                try{validation=PollSchema.validate(connection);}finally{connection.rollback();}
                report.data.add("validacionSql",validation);report.save();
                if(args[0].equals("check-sql")){report.finish("COMPROBACION_SQL_CORRECTA_SIN_ESCRITURAS");report.save();System.out.println("Conexion, catalogo y esquema SQL correctos. No se escribieron datos.");return;}
                if(!Boolean.parseBoolean(p.getProperty("sql.writeEnabled","false")))throw new IllegalArgumentException("El ensayo requiere sql.writeEnabled=true en la configuracion local");
                String[] credentials=ElasticConnectionTest.credentials(p);SSLContext ssl=ElasticConnectionTest.context(p,System.getenv(p.getProperty("tls.trustStorePasswordEnv","ASM_ELASTIC_TRUSTSTORE_PASSWORD")));
                try(JdbcStore db=new JdbcStore(p,connection,false)) {
                    db.acquirePollingLease();PollRunReport output=report;output.data.addProperty("estado","EN_EJECUCION");output.save();
                    PollSchedule.run(PollSchedule.SYSTEM,started,TimeUnit.HOURS.toNanos(2),TimeUnit.MINUTES.toNanos(2),running->{
                        Instant cycleStart=PollSchedule.SYSTEM.utc();JsonObject cycle;
                        try{cycle=PollCycle.execute(p,PollCycle.store(db),new ElasticWindowReader(p,credentials[0],credentials[1],ssl),cycleStart,running);}
                        catch(PollCycle.SqlCycleFailure sql){cycle=sql.report;cycle.addProperty("inicioUtc",cycleStart.toString());cycle.addProperty("finUtc",PollSchedule.SYSTEM.utc().toString());output.cycle(cycle);output.save();throw sql;}
                        catch(Exception failure){cycle=new JsonObject();cycle.addProperty("estado","FALLIDA");cycle.addProperty("inicioUtc",cycleStart.toString());cycle.addProperty("finUtc",PollSchedule.SYSTEM.utc().toString());cycle.addProperty("error",PollRunReport.error(failure));output.cycle(cycle);output.save();throw failure;}
                        cycle.addProperty("inicioUtc",cycleStart.toString());cycle.addProperty("finUtc",PollSchedule.SYSTEM.utc().toString());output.cycle(cycle);output.save();
                        System.out.println("Lectura "+output.cycles.size()+": "+cycle.get("estado").getAsString()+"; "+cycle.get("contadores"));
                    });
                }
                boolean failures=false;for(JsonElement cycle:report.cycles)if(!"COMPLETADA".equals(cycle.getAsJsonObject().get("estado").getAsString()))failures=true;
                report.finish(failures?"FINALIZADA_CON_OBSERVACIONES":"FINALIZADA_POR_DURACION");report.save();if(failures)exit=2;
                System.out.println("Ensayo terminado. No se borraron tablas ni se enviaron notificaciones.");
            }
        }catch(Exception e) {
            exit=1;Throwable detail=e instanceof PollCycle.SqlCycleFailure?e.getCause():e;String message=PollRunReport.error(detail instanceof Exception?(Exception)detail:e);
            System.err.println(message);if(report!=null)try{report.data.addProperty("error",message);report.finish("FALLIDA");report.save();}catch(Exception ignored){System.err.println("No se pudo guardar el resumen final; revisar consola y BDD.");}
        }
        if(exit!=0)System.exit(exit);
    }
}
