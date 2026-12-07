package asm;
import asm.Model.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/** Un documento, su evaluacion y el progreso se confirman en una misma transaccion. */
public final class JdbcStore implements AutoCloseable {
    private final Connection db;
    private final String source;
    private final Properties config;
    private final Set<String> warningTours;
    private final Engine engine=new Engine();
    public JdbcStore(Properties p) throws Exception {
        config=new Properties(); config.putAll(p);
        source=p.getProperty("source.key");
        warningTours=new HashSet<String>(Arrays.asList(p.getProperty("alwaysWarningTours", "").split(",")));
        db=SqlConnections.open(p);
        db.setAutoCommit(false);
        try(PreparedStatement st=db.prepareStatement("SELECT is_disabled FROM sys.triggers WHERE object_id=OBJECT_ID('dbo.TR_AlarmasActivasASM_ArchivarCierre') AND parent_id=OBJECT_ID('dbo.AlarmasActivasASM') AND is_instead_of_trigger=0"); ResultSet rs=st.executeQuery()) {
            if(!rs.next() || rs.getBoolean(1)) throw new SQLException("Falta trigger AFTER DELETE habilitado");
        } catch(Exception e) { db.close(); throw e; }
        db.rollback();
    }
    public String process(Event e) throws Exception {
        try {
            // Serializa al consumidor por origen, tambien entre procesos diferentes.
            try(CallableStatement st=db.prepareCall("{? = call sys.sp_getapplock(?, ?, ?, ?)}")) {
                st.registerOutParameter(1,Types.INTEGER); st.setString(2,"asm:"+source);
                st.setString(3,"Exclusive"); st.setString(4,"Transaction"); st.setInt(5,10000); st.execute();
                if(st.getInt(1)<0) throw new SQLException("No se pudo reservar el origen de lectura");
            }
            byte[] hash=Model.digest(source,e.index,e.documentId);
            try(PreparedStatement st=db.prepareStatement("SELECT FuenteClave,IndiceElastic,DocumentoElastic FROM dbo.AlarmasResultadosProcesados WHERE DocumentoHash=?")) {
                st.setBytes(1,hash);
                try(ResultSet rs=st.executeQuery()) { if(rs.next()) {
                    if(!source.equals(rs.getString(1)) || !e.index.equals(rs.getString(2)) || !e.documentId.equals(rs.getString(3))) throw new SQLException("Colision de huella de documento");
                    db.rollback(); return "DUPLICADO";
                }}
            }
            String result;
            Instant last=null;
            try(PreparedStatement st=db.prepareStatement("SELECT MAX(FechaResultadoUtc) FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=? AND idCliente=? AND Entorno=? AND idTest=? AND idPaso=? AND EstadoProceso IN ('APLICADO','SIN_INCIDENCIA')")) {
                st.setString(1,source); st.setInt(2,e.client); st.setString(3,e.technology); st.setInt(4,e.test); st.setInt(5,e.step);
                try(ResultSet rs=st.executeQuery()) { if(rs.next()) last=instant(rs,1); }
            }
            if(last!=null && !e.time.isAfter(last)) {
                result=e.time.equals(last) ? "AMBIGUO" : "TARDIO";
            } else {
                Policy policy=policy(e);
                Alarm previous=load(e);
                if(last==null && (previous!=null || hasClosed(e))) {
                    throw new SQLException("Hay historico/estado previo sin recibos para este paso; acordar bootstrap antes de procesar");
                }
                Decision decision=engine.evaluate(e,previous,policy);
                if(decision.alarm==null) result="SIN_INCIDENCIA";
                else {
                    if(previous==null) requireMetadata(e);
                    int id=save(e,decision,previous==null);
                    if(!e.ok) detail(id,e);
                    if(decision.close || !"FALLO_REPETIDO".equals(decision.event)) event(id,e,decision.event);
                    NotificationOutbox.enqueue(db,config,e,decision,previous,id);
                    if(decision.close) {
                        try(PreparedStatement st=db.prepareStatement("DELETE FROM dbo.AlarmasActivasASM WHERE IncidenciaId=?")) {
                            st.setInt(1,id); if(st.executeUpdate()!=1) throw new SQLException("Cierre no encontro incidencia");
                        }
                    }
                    result="APLICADO";
                }
            }
            try(PreparedStatement st=db.prepareStatement("INSERT INTO dbo.AlarmasResultadosProcesados (DocumentoHash,FuenteClave,IndiceElastic,DocumentoElastic,idCliente,Entorno,idTest,idPaso,FechaResultadoUtc,EstadoProceso) VALUES (?,?,?,?,?,?,?,?,?,?)")) {
                st.setBytes(1,hash); st.setString(2,source); st.setNString(3,e.index); st.setNString(4,e.documentId);
                st.setInt(5,e.client); st.setNString(6,e.technology); st.setInt(7,e.test); st.setInt(8,e.step);
                timestamp(st,9,e.time); st.setString(10,result); st.executeUpdate();
            }
            // No es checkpoint de ventana: la fecha maxima observada no acredita completitud.
            try(PreparedStatement st=db.prepareStatement("UPDATE dbo.AlarmasLecturaProgreso SET UltimoResultadoObservadoUtc=CASE WHEN UltimoResultadoObservadoUtc IS NULL OR UltimoResultadoObservadoUtc<? THEN ? ELSE UltimoResultadoObservadoUtc END, FechaActualizacionUtc=SYSUTCDATETIME() WHERE FuenteClave=?")) {
                timestamp(st,1,e.time); timestamp(st,2,e.time); st.setString(3,source);
                if(st.executeUpdate()==0) try(PreparedStatement ins=db.prepareStatement("INSERT INTO dbo.AlarmasLecturaProgreso (FuenteClave,UltimoResultadoObservadoUtc,FechaActualizacionUtc) VALUES (?,?,SYSUTCDATETIME())")) {
                    ins.setString(1,source); timestamp(ins,2,e.time); ins.executeUpdate();
                }
            }
            db.commit(); return result;
        } catch(Exception ex) { try { db.rollback(); } catch(SQLException rollback) { ex.addSuppressed(rollback); } throw ex; }
    }
    private boolean hasClosed(Event e) throws SQLException {
        try(PreparedStatement st=db.prepareStatement("SELECT TOP (1) IncidenciaId FROM dbo.AlarmasCerradasASM WHERE idCliente=? AND Entorno=? AND idTest=? AND idPaso=?")) {
            st.setInt(1,e.client); st.setNString(2,e.technology); st.setInt(3,e.test); st.setInt(4,e.step);
            try(ResultSet rs=st.executeQuery()) { return rs.next(); }
        }
    }
    private Policy policy(Event e) throws SQLException {
        try(PreparedStatement st=db.prepareStatement("SELECT ToleranciaDown,ToleranciaUp FROM dbo.AlarmasTestConfig WHERE idTest=? AND idCliente=?")) {
            st.setInt(1,e.test); st.setInt(2,e.client);
            try(ResultSet rs=st.executeQuery()) {
                if(!rs.next()) throw new SQLException("Falta AlarmasTestConfig para cliente="+e.client+", tour="+e.test);
                return new Policy(rs.getInt(1),rs.getInt(2),warningTours.contains(e.client+":"+e.test));
            }
        }
    }
    private Alarm load(Event e) throws SQLException {
        try(PreparedStatement st=db.prepareStatement("SELECT * FROM dbo.AlarmasActivasASM WITH (UPDLOCK,HOLDLOCK) WHERE idCliente=? AND Entorno=? AND idTest=? AND idPaso=?")) {
            st.setInt(1,e.client); st.setNString(2,e.technology); st.setInt(3,e.test); st.setInt(4,e.step);
            try(ResultSet rs=st.executeQuery()) {
                if(!rs.next()) return null;
                Alarm a=new Alarm(); a.id=rs.getInt("IncidenciaId"); a.state=rs.getString("Estado");
                if(!"DOWN".equals(a.state) && !"WARNING".equals(a.state)) throw new SQLException("Estado activo no reconocido");
                if(rs.getString("TipoCierre")!=null) throw new SQLException("Incidencia con cierre pendiente; revisar antes de continuar");
                a.counter=rs.getInt("EjecucionesConsecutivas"); if(rs.wasNull() || a.counter<1) throw new SQLException("Contador activo invalido");
                a.recovering=rs.getBoolean("EnRecuperacion"); a.start=instant(rs,"FechaInicioIncidenciaUtc"); a.last=instant(rs,"FechaLastUpdateUtc");
                a.down=instant(rs,"FechaDownUtc");
                Event f=new Event(); f.client=e.client; f.test=e.test; f.step=e.step; f.technology=e.technology;
                f.robot=rs.getInt("idRobot"); f.group=rs.getInt("idGrupTest"); f.error=rs.getInt("idError");
                f.testName=rs.getString("NameTest"); f.stepName=rs.getString("NamePaso"); f.robotName=rs.getString("NameRobot");
                f.errorText=rs.getString("TipoError"); f.aiClass=rs.getString("ClaseErrorIa"); f.aiReason=rs.getString("DescErrorIa");
                a.failure=f;
                if(rs.next()) throw new SQLException("Mas de una activa para el mismo cliente/entorno/tour/paso");
                return a;
            }
        }
    }
    private int save(Event e,Decision d,boolean insert) throws SQLException {
        Alarm a=d.alarm; Event f=a.failure;
        if(f==null) throw new SQLException("Falta evidencia de fallo");
        LinkedHashMap<String,Object> v=new LinkedHashMap<String,Object>();
        v.put("idRobot",f.robot); v.put("idTest",e.test); v.put("idPaso",e.step); v.put("idError",f.error);
        v.put("idCliente",e.client); v.put("idGrupTest",f.group);
        v.put("NameTest",f.testName); v.put("NamePaso",f.stepName); v.put("NameRobot",f.robotName);
        v.put("NameIdentificador",e.resultId); v.put("Entorno",e.technology);
        v.put("TipoError",f.errorText); v.put("ClaseErrorIa",f.aiClass); v.put("DescErrorIa",f.aiReason);
        v.put("FechaInicioIncidenciaUtc",a.start); v.put("FechaLastUpdateUtc",Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        v.put("FechaFinIncidenciaUtc",d.close ? e.time : null); v.put("FechaDownUtc",a.down);
        v.put("FechaUpUtc",a.up); v.put("Estado",a.state); v.put("EjecucionesConsecutivas",a.counter);
        v.put("EnRecuperacion",a.recovering); v.put("TipoCierre",d.close ? "RECUPERACION" : null);
        v.put("MotivoCierre",d.close ? "Umbral de OK consecutivos alcanzado por evidencia del mismo paso." : null);
        return write("AlarmasActivasASM",a.id,v,insert);
    }
    private void detail(int id,Event e) throws SQLException {
        requireMetadata(e);
        try(PreparedStatement st=db.prepareStatement("DELETE FROM dbo.AlarmasActivasDetalle WHERE IncidenciaId=?")) { st.setInt(1,id); st.executeUpdate(); }
        LinkedHashMap<String,Object> v=new LinkedHashMap<String,Object>();
        v.put("IncidenciaId",id); v.put("idRobot",e.robot); v.put("idTest",e.test); v.put("idPaso",e.step);
        v.put("idError",e.error); v.put("idCliente",e.client); v.put("idGrupTest",e.group);
        v.put("NameTest",e.testName); v.put("NamePaso",e.stepName); v.put("NameRobot",e.robotName);
        v.put("NameIdentificador",e.resultId); v.put("Entorno",e.technology); v.put("TipoError",e.errorText);
        v.put("ClaseErrorIa",e.aiClass); v.put("DescErrorIa",e.aiReason); v.put("FechaResultadoUtc",e.time);
        v.put("PathCaptura",OfflineReader.optional(e.source,"pathError")); v.put("PathVideo",OfflineReader.optional(e.source,"pathVideo"));
        v.put("PathHar",OfflineReader.optional(e.source,"harFile")); v.put("UrlFailed",OfflineReader.optional(e.source,"urlFailed"));
        v.put("Browser",OfflineReader.bounded(OfflineReader.optional(e.source,"browser"),50,"browser"));
        write("AlarmasActivasDetalle",id,v,true);
    }
    private int write(String table,int id,LinkedHashMap<String,Object> values,boolean insert) throws SQLException {
        StringBuilder columns=new StringBuilder(), marks=new StringBuilder();
        for(String col:values.keySet()) {
            if(columns.length()>0) {columns.append(','); marks.append(',');}
            columns.append('[').append(col).append(']'); if(!insert) columns.append("=?"); marks.append('?');
        }
        String sql=insert ? "INSERT INTO dbo."+table+" ("+columns+") VALUES ("+marks+")" : "UPDATE dbo."+table+" SET "+columns+" WHERE IncidenciaId=?";
        try(PreparedStatement st=db.prepareStatement(sql,insert && "AlarmasActivasASM".equals(table) ? Statement.RETURN_GENERATED_KEYS : Statement.NO_GENERATED_KEYS)) {
            int i=1;
            for(Map.Entry<String,Object> entry:values.entrySet()) {
                Object value=entry.getValue();
                if(value instanceof Instant) timestamp(st,i,(Instant)value);
                else if(value instanceof String) st.setNString(i,(String)value);
                else if(value==null) st.setNull(i,entry.getKey().startsWith("Fecha") ? Types.TIMESTAMP : entry.getKey().equals("idGrupTest") ? Types.INTEGER : Types.NVARCHAR);
                else st.setObject(i,value);
                i++;
            }
            if(!insert) st.setInt(i,id);
            if(st.executeUpdate()!=1) throw new SQLException("Numero inesperado de filas al guardar " + table);
            if(insert && "AlarmasActivasASM".equals(table)) try(ResultSet keys=st.getGeneratedKeys()) { if(!keys.next()) throw new SQLException("No se devolvio IncidenciaId"); return keys.getInt(1); }
            return id;
        }
    }
    private void event(int id,Event e,String name) throws SQLException {
        try(PreparedStatement st=db.prepareStatement("INSERT INTO dbo.AlarmasActivasEventos (IncidenciaId,FechaEventoUtc,NameEvento,DescEvento) VALUES (?,?,?,?)")) {
            st.setInt(1,id); timestamp(st,2,e.time); st.setNString(3,name);
            st.setNString(4,"Resultado="+e.resultId+"; cambio registrado por el motor"); st.executeUpdate();
        }
    }
    private static void requireMetadata(Event e) throws SQLException {
        if(e.group==null || e.testName==null || e.stepName==null || e.robotName==null) throw new SQLException("Faltan nombres o idGrupTest obligatorios por el esquema; no se inventan valores");
    }
    static Calendar utc() { return Calendar.getInstance(TimeZone.getTimeZone("UTC")); }
    static void timestamp(PreparedStatement st,int pos,Instant value) throws SQLException {
        if(value==null) st.setNull(pos,Types.TIMESTAMP); else st.setTimestamp(pos,Timestamp.from(value),utc());
    }
    static Instant instant(ResultSet rs,String col) throws SQLException { Timestamp t=rs.getTimestamp(col,utc()); return t==null?null:t.toInstant(); }
    static Instant instant(ResultSet rs,int col) throws SQLException { Timestamp t=rs.getTimestamp(col,utc()); return t==null?null:t.toInstant(); }
    public void close() throws SQLException { db.close(); }
}
