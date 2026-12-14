package asm;

import java.sql.*;
import java.lang.reflect.*;
import java.util.*;

public final class PollSchemaTests {
    static int checks;static void check(boolean pass,String text){checks++;if(!pass)throw new AssertionError(text);}
    static Connection database(boolean badScale,boolean badKey,boolean extraTrigger) {
        return (Connection)Proxy.newProxyInstance(PollSchemaTests.class.getClassLoader(),new Class<?>[]{Connection.class},(proxy,method,args)->{
            if(method.getName().equals("getCatalog"))return "UserManagement";
            if(method.getName().equals("getMetaData"))return Proxy.newProxyInstance(PollSchemaTests.class.getClassLoader(),new Class<?>[]{DatabaseMetaData.class},(p,m,a)->m.getName().equals("getDriverVersion")?"driver-test":m.getName().equals("getDatabaseProductVersion")?"10.50-test":JdbcMemory.fallback(m));
            if(method.getName().equals("prepareStatement")) {
                String sql=(String)args[0];if(!sql.startsWith("SELECT "))throw new AssertionError("Preflight con escritura");List<Map<String,Object>> rows=new ArrayList<Map<String,Object>>();
                if(sql.contains("i.is_primary_key=1")) {
                    for(String table:PollSchema.TABLES){String key=table.equals("AlarmasActivasEventos")?"EventoId":table.equals("AlarmasLecturaProgreso")?"FuenteClave":table.equals("AlarmasResultadosProcesados")?"DocumentoHash":"IncidenciaId";if(badKey && table.equals("AlarmasResultadosProcesados"))key="FuenteClave";rows.add(JdbcMemory.row("table",table,"key",key));}
                }else if(sql.contains("FROM sys.tables")) {
                    for(Map.Entry<String,String> e:PollSchema.expected().entrySet()) {
                        String[] name=e.getKey().split("\\."),type=e.getValue().split(":");int scale=Integer.parseInt(type[2]);if(badScale && e.getKey().equals("AlarmasActivasASM.FechaDownUtc"))scale=0;
                        boolean identity=e.getKey().equals("AlarmasActivasASM.IncidenciaId") || e.getKey().equals("AlarmasActivasEventos.EventoId");
                        rows.add(JdbcMemory.row("table",name[0],"column",name[1],"type",type[0],"length",type[0].equals("datetime2")?8:Integer.parseInt(type[1]),"scale",scale,"identity",identity));
                    }
                }else if(sql.contains("FROM sys.triggers")) {
                    rows.add(JdbcMemory.row("name","TR_AlarmasActivasASM_ArchivarCierre","table","AlarmasActivasASM","disabled",false,"instead",false));if(extraTrigger)rows.add(JdbcMemory.row("name","TR_OTRO","table","AlarmasActivasASM","disabled",false,"instead",false));
                }else if(sql.contains("FROM dbo.Clientes"))rows.add(JdbcMemory.row("id",1,"index","itnow-asm"));
                else throw new AssertionError("SELECT inesperado: "+sql);
                return Proxy.newProxyInstance(PollSchemaTests.class.getClassLoader(),new Class<?>[]{PreparedStatement.class},(p,m,a)->m.getName().equals("executeQuery")?JdbcMemory.result(rows):JdbcMemory.fallback(m));
            }
            return JdbcMemory.fallback(method);
        });
    }
    static boolean fails(Connection db){try{PollSchema.validate(db);return false;}catch(SQLException e){return true;}}
    public static void main(String[] args)throws Exception {
        check(PollSchema.validate(database(false,false,false)).get("esquemaValidado").getAsBoolean(),"Preflight de esquema solo lectura con datetime2(3), sin depender del tamaño fisico");
        check(fails(database(true,false,false)),"No permitir perdida de precision temporal");check(fails(database(false,true,false)),"Exigir PK que protege deduplicacion");check(fails(database(false,false,true)),"No ejecutar con triggers adicionales desconocidos");
        System.out.println("OK: "+checks+" comprobaciones de preflight SQL con metadatos simulados.");
    }
}
