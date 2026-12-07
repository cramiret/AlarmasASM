package asm;
import java.sql.*;
import java.util.*;

/** Despachador exclusivo por base; reserva de SESION, sin transaccion durante red. */
public final class NotificationDispatcher {
    private final Properties p;
    public NotificationDispatcher(Properties p) {
        this.p=new Properties(); this.p.putAll(p);
        String[] waits=this.p.getProperty("notifications.retrySeconds","30,120,300,900").split(",",-1);
        for(String wait:waits) {int v=Integer.parseInt(wait.trim()); if(v<1 || v>86400) throw new IllegalArgumentException("Espera de reintento fuera de rango");}
        Notification.positive(this.p,"notifications.maxPerRun",100);
    }
    public int dispatch() throws Exception {
        if(!Boolean.parseBoolean(p.getProperty("notifications.enabled","false"))) return 0;
        try(Connection db=SqlConnections.open(p)) {
            db.setAutoCommit(true);
            try(CallableStatement st=db.prepareCall("{? = call sys.sp_getapplock(?, ?, ?, ?)}")) {
                st.registerOutParameter(1,Types.INTEGER); st.setString(2,"asm:notification-dispatch-v1"); st.setString(3,"Exclusive"); st.setString(4,"Session"); st.setInt(5,0); st.execute();
                if(st.getInt(1)<0) throw new SQLException("Hay otro despachador activo o no se pudo reservar el envio");
            }
            db.setAutoCommit(false);
            try {
                // EN_CURSO de otra ejecucion implica resultado remoto desconocido.
                try(Statement st=db.createStatement()) {
                    st.executeUpdate("UPDATE i SET Estado='INDETERMINADO',FechaFinUtc=SYSUTCDATETIME(),CodigoError='INTERRUPCION' FROM dbo.AlarmasNotificacionIntentosASM i JOIN dbo.AlarmasNotificacionesASM n ON n.NotificacionId=i.NotificacionId WHERE n.Estado='EN_CURSO' AND i.Estado='EN_CURSO'");
                    st.executeUpdate("UPDATE dbo.AlarmasNotificacionesASM SET Estado=CASE WHEN Intentos>=MaxIntentos THEN 'AGOTADA' ELSE 'PENDIENTE' END,ProximoIntentoUtc=SYSUTCDATETIME(),UltimoError='INTERRUPCION',FechaActualizacionUtc=SYSUTCDATETIME() WHERE Estado='EN_CURSO'");
                }
                db.commit();
                int accepted=0;
                for(int i=0;i<Notification.positive(p,"notifications.maxPerRun",100);i++) {
                    Job job=claim(db); if(job==null) break;
                    if(job.suppressed) continue;
                    Integer response=null; String code=null; boolean ok=false,definite=false;
                    try {response=sender(job.message.channel).send(job.message); ok=true;}
                    catch(NotificationSender.Failure fail) {code=fail.code; response=fail.response; definite=true;}
                    catch(Exception fail) {code="RESULTADO_REMOTO_DESCONOCIDO";} // Nunca guardar excepciones con destinos/secretos.
                    finish(db,job,ok,definite,response,code); if(ok) accepted++;
                }
                return accepted;
            } catch(Exception failure) {try {db.rollback();} catch(SQLException rollback) {failure.addSuppressed(rollback);} throw failure;}
            finally {
                try {db.rollback();} finally {
                    try(CallableStatement st=db.prepareCall("{? = call sys.sp_releaseapplock(?, ?)}")) {
                        st.registerOutParameter(1,Types.INTEGER); st.setString(2,"asm:notification-dispatch-v1"); st.setString(3,"Session"); st.execute();
                    }
                }
            }
        }
    }
    NotificationSender sender(String channel) throws NotificationSender.Failure {
        if("WEBHOOK".equals(channel)) return new WebhookSender(p);
        if("EMAIL".equals(channel)) return new EmailSender(p);
        throw new NotificationSender.Failure("CANAL_NO_IMPLEMENTADO",null);
    }
    static final class Job {
        Notification message=new Notification(); int attempt,max; boolean suppressed;
    }
    private Job claim(Connection db) throws SQLException {
        Job job=null;
        String sql="SELECT TOP (1) n.* FROM dbo.AlarmasNotificacionesASM n WITH (UPDLOCK,READPAST,ROWLOCK) WHERE n.Estado='PENDIENTE' AND n.ProximoIntentoUtc<=SYSUTCDATETIME() AND NOT EXISTS (SELECT 1 FROM dbo.AlarmasNotificacionesASM anterior WHERE anterior.IncidenciaId=n.IncidenciaId AND anterior.OrdenEnvio<n.OrdenEnvio AND anterior.Estado IN ('PENDIENTE','EN_CURSO','AGOTADA','BLOQUEADA')) ORDER BY n.OrdenEnvio";
        try(Statement st=db.createStatement(); ResultSet rs=st.executeQuery(sql)) {
            if(rs.next()) {
                job=new Job(); Notification n=job.message;
                n.id=java.util.UUID.fromString(rs.getString("NotificacionId")).toString(); n.incident=rs.getInt("IncidenciaId"); n.client=rs.getInt("idCliente");
                n.profile=rs.getInt("idPerfil"); if(rs.wasNull()) n.profile=null;
                n.type=rs.getString("TipoEvento"); n.channel=rs.getString("Canal"); n.catalog=rs.getString("CatalogoEnvio"); n.payload=rs.getString("Contenido");
                job.attempt=rs.getInt("Intentos")+1; job.max=rs.getInt("MaxIntentos");
            }
        }
        if(job==null) {db.rollback(); return null;}
        Notification n=job.message;
        boolean allowed=false;
        if(n.profile!=null) try(PreparedStatement st=db.prepareStatement("SELECT EnvioRestringido FROM dbo.AlarmasPerfilEnvio WHERE idPerfil=? AND idCliente=?")) {
            st.setInt(1,n.profile); st.setInt(2,n.client);
            try(ResultSet rs=st.executeQuery()) {if(rs.next()) {allowed=!rs.getBoolean(1); if(rs.wasNull()) allowed=false;}}
        }
        if(!allowed) {
            try(PreparedStatement st=db.prepareStatement("UPDATE dbo.AlarmasNotificacionesASM SET Estado='OMITIDA',UltimoError='PERFIL_AUSENTE_O_RESTRINGIDO',FechaActualizacionUtc=SYSUTCDATETIME() WHERE NotificacionId=?")) {st.setString(1,n.id); st.executeUpdate();}
            db.commit(); job.suppressed=true; return job;
        }
        try(PreparedStatement st=db.prepareStatement("UPDATE dbo.AlarmasNotificacionesASM SET Estado='EN_CURSO',Intentos=?,FechaActualizacionUtc=SYSUTCDATETIME() WHERE NotificacionId=?")) {
            st.setInt(1,job.attempt); st.setString(2,n.id); st.executeUpdate();
        }
        try(PreparedStatement st=db.prepareStatement("INSERT INTO dbo.AlarmasNotificacionIntentosASM (NotificacionId,NumeroIntento,Estado) VALUES (?,?,'EN_CURSO')")) {st.setString(1,n.id); st.setInt(2,job.attempt); st.executeUpdate();}
        db.commit(); return job;
    }
    private void finish(Connection db,Job job,boolean ok,boolean definite,Integer response,String error) throws SQLException {
        Notification n=job.message;
        try(PreparedStatement st=db.prepareStatement("UPDATE dbo.AlarmasNotificacionIntentosASM SET Estado=?,FechaFinUtc=SYSUTCDATETIME(),CodigoRespuesta=?,CodigoError=? WHERE NotificacionId=? AND NumeroIntento=?")) {
            st.setString(1,ok?"ACEPTADO":definite?"FALLIDO":"INDETERMINADO");
            if(response==null) st.setNull(2,Types.INTEGER); else st.setInt(2,response);
            st.setString(3,error); st.setString(4,n.id); st.setInt(5,job.attempt); st.executeUpdate();
        }
        try(PreparedStatement st=db.prepareStatement("UPDATE dbo.AlarmasNotificacionesASM SET Estado=?,FechaAceptacionUtc=CASE WHEN ?=1 THEN SYSUTCDATETIME() ELSE NULL END,ProximoIntentoUtc=DATEADD(second,?,SYSUTCDATETIME()),UltimoError=?,FechaActualizacionUtc=SYSUTCDATETIME() WHERE NotificacionId=? AND Estado='EN_CURSO'")) {
            st.setString(1,ok?"ENVIADA":job.attempt>=job.max?"AGOTADA":"PENDIENTE"); st.setInt(2,ok?1:0); st.setInt(3,retrySeconds(job.attempt)); st.setString(4,error); st.setString(5,n.id);
            if(st.executeUpdate()!=1) throw new SQLException("La notificacion perdio su reserva");
        }
        if(ok && ("DOWN".equals(n.type) || "UP".equals(n.type))) {
            String col="DOWN".equals(n.type)?"FechaEnvioDownUtc":"FechaEnvioUpUtc";
            for(String table:Arrays.asList("AlarmasActivasASM","AlarmasCerradasASM")) try(PreparedStatement st=db.prepareStatement("UPDATE dbo."+table+" SET "+col+"=SYSUTCDATETIME(),FechaLastUpdateUtc=SYSUTCDATETIME() WHERE IncidenciaId=?")) {st.setInt(1,n.incident); st.executeUpdate();}
        }
        db.commit();
    }
    int retrySeconds(int attempt) {
        String[] values=p.getProperty("notifications.retrySeconds","30,120,300,900").split(",");
        int value=Integer.parseInt(values[Math.min(attempt-1,values.length-1)].trim());
        if(value<1 || value>86400) throw new IllegalArgumentException("Espera de reintento fuera de rango"); return value;
    }
}
