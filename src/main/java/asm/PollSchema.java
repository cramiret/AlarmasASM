package asm;

import java.sql.*;
import java.util.*;
import com.google.gson.*;

/** Solo metadatos/SELECT: nunca crea tablas ni instala triggers. */
public final class PollSchema {
    private PollSchema() {}
    static final String[] TABLES={"AlarmasActivasASM","AlarmasActivasDetalle","AlarmasActivasEventos","AlarmasCerradasASM","AlarmasLecturaProgreso","AlarmasResultadosProcesados"};
    static Map<String,String> expected() {
        Map<String,String> e=new LinkedHashMap<String,String>();
        for(String table:new String[]{"AlarmasActivasASM","AlarmasCerradasASM","AlarmasActivasDetalle"}) {
            for(String col:new String[]{"IncidenciaId","idRobot","idTest","idPaso","idError","idCliente","idGrupTest"})e.put(table+"."+col,"int:4:0");
            for(String col:new String[]{"NameTest","NamePaso","NameRobot","ClaseErrorIa"})e.put(table+"."+col,"nvarchar:1024:0");
            e.put(table+".NameIdentificador","nvarchar:512:0");e.put(table+".Entorno","nvarchar:100:0");
            for(String col:new String[]{"TipoError","DescErrorIa"})e.put(table+"."+col,"nvarchar:-1:0");
        }
        for(String table:new String[]{"AlarmasActivasASM","AlarmasCerradasASM"}) {
            for(String col:new String[]{"FechaInicioIncidenciaUtc","FechaLastUpdateUtc","FechaFinIncidenciaUtc","FechaDownUtc","FechaUpUtc","FechaEnvioDownUtc","FechaEnvioUpUtc"})e.put(table+"."+col,"datetime2:7:3");
            e.put(table+".Estado","nvarchar:100:0");e.put(table+".EjecucionesConsecutivas","int:4:0");e.put(table+".EnRecuperacion","bit:1:0");e.put(table+".TipoCierre","nvarchar:60:0");e.put(table+".MotivoCierre","nvarchar:-1:0");
        }
        String detail="AlarmasActivasDetalle.";e.put(detail+"FechaResultadoUtc","datetime2:7:3");
        for(String col:new String[]{"PathCaptura","PathVideo","PathReport","PathHar","PathLog","UrlFailed"})e.put(detail+col,"nvarchar:-1:0");
        for(String col:new String[]{"Browser","Movil"})e.put(detail+col,"nvarchar:100:0");
        e.put("AlarmasActivasEventos.EventoId","int:4:0");e.put("AlarmasActivasEventos.IncidenciaId","int:4:0");e.put("AlarmasActivasEventos.FechaEventoUtc","datetime2:7:3");e.put("AlarmasActivasEventos.NameEvento","nvarchar:100:0");e.put("AlarmasActivasEventos.DescEvento","nvarchar:-1:0");
        String progress="AlarmasLecturaProgreso.";e.put(progress+"FuenteClave","nvarchar:256:0");for(String col:new String[]{"VentanaHastaUtc","UltimoResultadoObservadoUtc","FechaActualizacionUtc"})e.put(progress+col,"datetime2:7:3");
        String receipt="AlarmasResultadosProcesados.";e.put(receipt+"DocumentoHash","binary:32:0");e.put(receipt+"FuenteClave","nvarchar:256:0");
        for(String col:new String[]{"IndiceElastic","DocumentoElastic"})e.put(receipt+col,"nvarchar:1024:0");
        for(String col:new String[]{"idCliente","idTest","idPaso"})e.put(receipt+col,"int:4:0");e.put(receipt+"Entorno","nvarchar:100:0");
        for(String col:new String[]{"FechaResultadoUtc","FechaProcesoUtc"})e.put(receipt+col,"datetime2:7:3");e.put(receipt+"EstadoProceso","varchar:20:0");return e;
    }
    public static JsonObject validate(Connection db) throws SQLException {
        JsonObject report=new JsonObject();report.addProperty("base",db.getCatalog());report.addProperty("driver",db.getMetaData().getDriverVersion());report.addProperty("versionSql",db.getMetaData().getDatabaseProductVersion());
        Map<String,String> actual=new HashMap<String,String>();Map<String,Boolean> identity=new HashMap<String,Boolean>();
        String tables="'AlarmasActivasASM','AlarmasActivasDetalle','AlarmasActivasEventos','AlarmasCerradasASM','AlarmasLecturaProgreso','AlarmasResultadosProcesados'";
        try(PreparedStatement st=db.prepareStatement("SELECT t.name,c.name,y.name,c.max_length,c.scale,c.is_identity FROM sys.tables t JOIN sys.columns c ON c.object_id=t.object_id JOIN sys.types y ON y.user_type_id=c.user_type_id WHERE t.schema_id=SCHEMA_ID('dbo') AND t.name IN ("+tables+")");ResultSet rs=st.executeQuery()) {
            while(rs.next()){String key=rs.getString(1)+"."+rs.getString(2);actual.put(key,rs.getString(3)+":"+rs.getInt(4)+":"+rs.getInt(5));identity.put(key,rs.getBoolean(6));}
        }
        for(Map.Entry<String,String> e:expected().entrySet()) {
            String found=actual.get(e.getKey());boolean matches=e.getValue().equals(found);
            // Importan tipo y escala; el tamaño fisico de datetime2 no forma parte del contrato.
            if(e.getValue().startsWith("datetime2:"))matches=found!=null && found.startsWith("datetime2:") && found.endsWith(":3");
            if(!matches)throw new SQLException("Esquema incompatible: "+e.getKey()+" requiere "+e.getValue()+"; encontrado="+found);
        }
        if(!Boolean.TRUE.equals(identity.get("AlarmasActivasASM.IncidenciaId")) || !Boolean.TRUE.equals(identity.get("AlarmasActivasEventos.EventoId")) || Boolean.TRUE.equals(identity.get("AlarmasCerradasASM.IncidenciaId")))throw new SQLException("IDENTITY de activas/eventos/cerradas no coincide con el esquema acordado");
        Map<String,List<String>> keys=new HashMap<String,List<String>>();
        try(PreparedStatement st=db.prepareStatement("SELECT t.name,c.name FROM sys.tables t JOIN sys.indexes i ON i.object_id=t.object_id AND i.is_primary_key=1 JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id AND k.key_ordinal>0 JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE t.schema_id=SCHEMA_ID('dbo') AND t.name IN ("+tables+") ORDER BY t.name,k.key_ordinal");ResultSet rs=st.executeQuery()) {
            while(rs.next()){String table=rs.getString(1);if(!keys.containsKey(table))keys.put(table,new ArrayList<String>());keys.get(table).add(rs.getString(2));}
        }
        for(String table:TABLES) {
            String key="AlarmasActivasEventos".equals(table)?"EventoId":"AlarmasLecturaProgreso".equals(table)?"FuenteClave":"AlarmasResultadosProcesados".equals(table)?"DocumentoHash":"IncidenciaId";
            if(!Collections.singletonList(key).equals(keys.get(table)))throw new SQLException("Esquema incompatible: PK de "+table+" debe ser "+key);
        }
        boolean archive=false;
        try(PreparedStatement st=db.prepareStatement("SELECT r.name,t.name,r.is_disabled,r.is_instead_of_trigger FROM sys.triggers r JOIN sys.tables t ON t.object_id=r.parent_id WHERE t.schema_id=SCHEMA_ID('dbo') AND t.name IN ("+tables+")");ResultSet rs=st.executeQuery()) {
            while(rs.next())if(!rs.getBoolean(3)) {
                if("TR_AlarmasActivasASM_ArchivarCierre".equals(rs.getString(1)) && "AlarmasActivasASM".equals(rs.getString(2)) && !rs.getBoolean(4))archive=true;
                else throw new SQLException("Trigger adicional habilitado en tablas de prueba: "+rs.getString(1));
            }
        }
        if(!archive)throw new SQLException("Falta trigger AFTER DELETE de archivo habilitado");
        ClientIndexCatalog clients=ClientIndexCatalog.load(db);if(clients.resolve("itnow-asm")!=1)throw new SQLException("itnow-asm debe corresponder a idCliente=1");
        report.addProperty("esquemaValidado",true);report.addProperty("triggerArchivoHabilitado",true);report.addProperty("itnowCliente",1);
        report.addProperty("soloLectura",true);return report;
    }
}
