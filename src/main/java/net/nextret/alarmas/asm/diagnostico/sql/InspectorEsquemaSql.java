package net.nextret.alarmas.asm.diagnostico.sql;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;

/** Recoge metadatos con SELECT y evalua el contrato de seis tablas. */
public final class InspectorEsquemaSql {
    private static final String FILTRO="t.schema_id=SCHEMA_ID(N'dbo') AND t.name IN (N'AlarmasActivasASM',N'AlarmasActivasDetalle',N'AlarmasActivasEventos',N'AlarmasCerradasASM',N'AlarmasLecturaProgreso',N'AlarmasResultadosProcesados')";
    public static JsonObject esperado()throws IOException {
        try(InputStream in=InspectorEsquemaSql.class.getResourceAsStream("/diagnostico-sql-esquema.json")){if(in==null)throw new IOException("Falta recurso de esquema");return JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();}
    }
    static JsonArray consulta(Connection db,String sql,int timeout)throws SQLException {
        String codigo=sql.replaceAll("'([^']|'')*'", "''").toUpperCase(Locale.ROOT);
        if(!codigo.trim().startsWith("SELECT ") || codigo.contains(";") || codigo.contains("--") || codigo.contains("/*") || codigo.matches("(?s).*\\b(INSERT|UPDATE|DELETE|EXEC|MERGE|DROP|ALTER|CREATE|TRUNCATE|GRANT|DENY|REVOKE|INTO)\\b.*"))throw new IllegalArgumentException("Diagnostico solo admite SELECT");
        try(Statement s=db.createStatement()){s.setQueryTimeout(timeout);try(ResultSet rs=s.executeQuery(sql)){JsonArray filas=new JsonArray();ResultSetMetaData md=rs.getMetaData();int n=md.getColumnCount();while(rs.next()){if(filas.size()>=10000)throw new SQLException("Metadatos exceden limite de diagnostico");JsonObject f=new JsonObject();for(int i=1;i<=n;i++){Object o=rs.getObject(i);if(o==null)f.add(md.getColumnLabel(i),JsonNull.INSTANCE);else if(o instanceof Number)f.addProperty(md.getColumnLabel(i),(Number)o);else if(o instanceof Boolean)f.addProperty(md.getColumnLabel(i),(Boolean)o);else f.addProperty(md.getColumnLabel(i),o.toString());}filas.add(f);}return filas;}}
    }
    public static JsonObject recoger(Connection db,RegistroDiagnostico log,int timeout)throws Exception {
        JsonObject d=new JsonObject();log.reporte.add("metadatos",d);
        d.add("contexto",consulta(db,"SELECT DB_NAME() AS BaseActual,CONVERT(nvarchar(128),SERVERPROPERTY('ServerName')) AS Servidor,CONVERT(nvarchar(128),SERVERPROPERTY('ProductVersion')) AS VersionMotor,CONVERT(nvarchar(128),SERVERPROPERTY('Edition')) AS Edicion,SYSTEM_USER AS LoginSql,USER_NAME() AS UsuarioBase",timeout));
        log.linea("INFO","SQL","Contexto: "+d.get("contexto"));
        d.add("columnas",consulta(db,"SELECT t.name AS Tabla,c.name AS Columna,y.name AS Tipo,c.max_length AS Longitud,c.scale AS Escala,c.is_nullable AS Nulable,c.is_identity AS Identidad FROM sys.tables t JOIN sys.columns c ON c.object_id=t.object_id JOIN sys.types y ON y.user_type_id=c.user_type_id WHERE "+FILTRO+" ORDER BY t.name,c.column_id",timeout));
        d.add("pk",consulta(db,"SELECT t.name AS Tabla,c.name AS Columna,k.key_ordinal AS Orden FROM sys.tables t JOIN sys.indexes i ON i.object_id=t.object_id AND i.is_primary_key=1 JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id AND k.key_ordinal>0 JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE "+FILTRO+" ORDER BY t.name,k.key_ordinal",timeout));
        d.add("identidades",consulta(db,"SELECT t.name AS Tabla,c.name AS Columna,CONVERT(bigint,c.seed_value) AS Semilla,CONVERT(bigint,c.increment_value) AS Incremento,CONVERT(bigint,c.last_value) AS UltimoValor FROM sys.tables t JOIN sys.identity_columns c ON c.object_id=t.object_id WHERE "+FILTRO,timeout));
        d.add("fk",consulta(db,"SELECT f.name AS Nombre,OBJECT_NAME(f.parent_object_id) AS TablaPadre,cp.name AS ColumnaPadre,OBJECT_NAME(f.referenced_object_id) AS TablaReferenciada,cr.name AS ColumnaReferenciada,f.is_disabled AS Deshabilitada,f.is_not_trusted AS NoConfiable,f.delete_referential_action_desc AS AlBorrar,f.update_referential_action_desc AS AlActualizar FROM sys.foreign_keys f JOIN sys.foreign_key_columns k ON k.constraint_object_id=f.object_id JOIN sys.columns cp ON cp.object_id=k.parent_object_id AND cp.column_id=k.parent_column_id JOIN sys.columns cr ON cr.object_id=k.referenced_object_id AND cr.column_id=k.referenced_column_id JOIN sys.tables t ON t.object_id=f.parent_object_id WHERE "+FILTRO+" ORDER BY f.name,k.constraint_column_id",timeout));
        d.add("triggers",consulta(db,"SELECT r.name AS Nombre,r.is_disabled AS Deshabilitado,r.is_instead_of_trigger AS EnLugarDe,ev.type_desc AS Evento,OBJECT_DEFINITION(r.object_id) AS Definicion FROM sys.triggers r JOIN sys.trigger_events ev ON ev.object_id=r.object_id WHERE r.parent_id=OBJECT_ID(N'dbo.AlarmasActivasASM') ORDER BY r.name,ev.type_desc",timeout));
        d.add("checks",consulta(db,"SELECT t.name AS Tabla,c.name AS Nombre,c.definition AS Definicion,c.is_disabled AS Deshabilitada,c.is_not_trusted AS NoConfiable FROM sys.check_constraints c JOIN sys.tables t ON t.object_id=c.parent_object_id WHERE "+FILTRO,timeout));
        JsonArray permisos=new JsonArray();JsonObject conteos=new JsonObject();Set<String> presentes=new HashSet<String>();for(JsonElement c:d.getAsJsonArray("columnas"))presentes.add(c.getAsJsonObject().get("Tabla").getAsString());
        for(String tabla:esperado().getAsJsonObject("tablas").keySet()) {
            for(String permiso:Arrays.asList("SELECT","INSERT","UPDATE","DELETE")) {
                JsonObject p=new JsonObject();p.addProperty("Tabla",tabla);p.addProperty("Permiso",permiso);JsonArray q=consulta(db,"SELECT HAS_PERMS_BY_NAME(N'dbo."+tabla+"',N'OBJECT',N'"+permiso+"') AS Valor",timeout);p.add("Valor",q.get(0).getAsJsonObject().get("Valor"));permisos.add(p);
            }
            if(presentes.contains(tabla)) {try{JsonArray q=consulta(db,"SELECT COUNT_BIG(*) AS Filas FROM dbo.["+tabla+"]",timeout);conteos.add(tabla,q.get(0).getAsJsonObject().get("Filas"));}catch(SQLException e){log.linea("WARN","CONTEO",tabla+": SQLState="+e.getSQLState()+", codigo="+e.getErrorCode());conteos.addProperty(tabla,"NO_DISPONIBLE");}}
        }
        d.add("permisos",permisos);d.add("conteos",conteos);
        try{d.add("catalogoClientes",consulta(db,"SELECT idCliente,NombreCliente,IndexElasticCliente FROM dbo.Clientes WHERE IndexElasticCliente IS NOT NULL",timeout));}
        catch(SQLException e){d.add("catalogoClientes",new JsonArray());d.addProperty("catalogoError",true);log.error("CATALOGO_CLIENTES",e);}
        return d;
    }
    static boolean bool(JsonObject o,String k){JsonElement e=o.get(k);return e.isJsonPrimitive()&&e.getAsJsonPrimitive().isBoolean()?e.getAsBoolean():e.getAsInt()!=0;}
    static void resultado(JsonArray out,String nivel,String codigo,String objeto,String mensaje){JsonObject j=new JsonObject();j.addProperty("nivel",nivel);j.addProperty("codigo",codigo);j.addProperty("objeto",objeto);j.addProperty("mensaje",mensaje);out.add(j);}
    public static JsonArray evaluar(JsonObject d,JsonObject recurso) {
        JsonArray out=new JsonArray();Map<String,JsonObject> columnas=new HashMap<String,JsonObject>();Map<String,List<String>> pks=new HashMap<String,List<String>>();
        for(JsonElement e:d.getAsJsonArray("columnas")){JsonObject c=e.getAsJsonObject();columnas.put(c.get("Tabla").getAsString()+"."+c.get("Columna").getAsString(),c);}
        for(JsonElement e:d.getAsJsonArray("pk")){JsonObject c=e.getAsJsonObject();String t=c.get("Tabla").getAsString();if(!pks.containsKey(t))pks.put(t,new ArrayList<String>());pks.get(t).add(c.get("Columna").getAsString());}
        for(Map.Entry<String,JsonElement> tabla:recurso.getAsJsonObject("tablas").entrySet()) {
            for(JsonElement e:tabla.getValue().getAsJsonObject().getAsJsonArray("columnas")) {
                JsonObject c=e.getAsJsonObject();String clave=tabla.getKey()+"."+c.get("columna").getAsString();JsonObject real=columnas.get(clave);
                if(real==null){resultado(out,"ERROR","COLUMNA_AUSENTE",clave,"Falta tabla/columna o visibilidad de metadatos");continue;}
                boolean compatible=c.get("tipo").getAsString().equals(real.get("Tipo").getAsString()) && c.get("nulable").getAsBoolean()==bool(real,"Nulable") && c.get("identidad").getAsBoolean()==bool(real,"Identidad");
                if(c.get("tipo").getAsString().equals("datetime2"))compatible &= real.get("Escala").getAsInt()==c.get("escala").getAsInt();
                else {int largo=c.get("longitud").getAsInt(),r=real.get("Longitud").getAsInt();compatible &= largo==-1?r==-1:r==-1||r>=largo;}
                resultado(out,compatible?"OK":"ERROR",compatible?"COLUMNA_OK":"COLUMNA_INCOMPATIBLE",clave,compatible?"Tipo, longitud, nulabilidad e identidad compatibles":"Esperado="+c+"; actual="+real);
            }
            List<String> esperadoPk=new ArrayList<String>();for(JsonElement e:tabla.getValue().getAsJsonObject().getAsJsonArray("pk"))esperadoPk.add(e.getAsString());boolean pk=esperadoPk.equals(pks.get(tabla.getKey()));resultado(out,pk?"OK":"ERROR",pk?"PK_OK":"PK_INCOMPATIBLE",tabla.getKey(),"Esperada="+esperadoPk+", actual="+pks.get(tabla.getKey()));
        }
        if(d.has("catalogoError"))resultado(out,"ERROR","CATALOGO_NO_ACCESIBLE","Clientes","Falta el catalogo o permiso de lectura");
        boolean trigger=false;
        for(JsonElement e:d.getAsJsonArray("triggers")) {
            JsonObject t=e.getAsJsonObject();if(!t.get("Nombre").getAsString().equals(recurso.get("trigger").getAsString()))continue;
            boolean correcto=!bool(t,"Deshabilitado")&&!bool(t,"EnLugarDe")&&t.get("Evento").getAsString().equals("DELETE");trigger |= correcto;
            resultado(out,correcto?"OK":"ERROR","TRIGGER_CIERRE",t.get("Nombre").getAsString(),"Debe ser AFTER DELETE y estar habilitado");
            if(t.get("Definicion").isJsonNull())resultado(out,"WARN","TRIGGER_SIN_DEFINICION",t.get("Nombre").getAsString(),"Solicitar VIEW DEFINITION para revisar el cuerpo");
        }
        if(!trigger)resultado(out,"ERROR","TRIGGER_AUSENTE","AlarmasActivasASM","Falta trigger de archivo AFTER DELETE habilitado o permiso para verlo");
        for(JsonElement e:d.getAsJsonArray("identidades")){JsonObject i=e.getAsJsonObject();boolean inc=i.get("Incremento").getAsInt()==1;resultado(out,inc?"OK":"ERROR","IDENTITY_INCREMENTO",i.get("Tabla").getAsString(),"Incremento="+i.get("Incremento")+", ultimo="+i.get("UltimoValor"));}
        for(JsonElement e:d.getAsJsonArray("fk")){JsonObject f=e.getAsJsonObject();boolean bien=!bool(f,"Deshabilitada")&&!bool(f,"NoConfiable");resultado(out,bien?"OK":"WARN","FK_ESTADO",f.get("Nombre").getAsString(),bien?"Habilitada y confiable":"FK deshabilitada o no confiable");}
        if(d.getAsJsonArray("fk").size()==0)resultado(out,"INFO","SIN_FK_EN_SEIS_TABLAS","dbo","El esquema base no declara FK obligatorias entre estas seis tablas; se informa sin crearlas");
        for(JsonElement e:d.getAsJsonArray("permisos")){JsonObject p=e.getAsJsonObject();boolean permiso=!p.get("Valor").isJsonNull()&&p.get("Valor").getAsInt()==1;resultado(out,permiso?"OK":"WARN","PERMISO_"+p.get("Permiso").getAsString(),p.get("Tabla").getAsString(),permiso?"Concedido":"No concedido/no visible; considerar para la futura persistencia");}
        boolean cliente=false;for(JsonElement e:d.getAsJsonArray("catalogoClientes")){JsonObject c=e.getAsJsonObject();if(c.get("idCliente").getAsInt()==1 && c.get("IndexElasticCliente").getAsString().equals("itnow-asm"))cliente=true;}
        resultado(out,cliente?"OK":"WARN","CLIENTE_INDICE","Clientes","Se espera cliente 1 -> itnow-asm; no se modifica el catalogo");
        return out;
    }
}
