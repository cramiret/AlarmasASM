package asm;

import net.nextret.alarmas.asm.dominio.Model;

import java.sql.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.regex.*;
import java.time.Instant;

/** Doble JDBC transaccional. No sustituye probar el trigger/driver en SQL Server real. */
final class JdbcMemory implements InvocationHandler {
    static final class State {
        Map<Integer,Map<String,Object>> active=new LinkedHashMap<Integer,Map<String,Object>>(),details=new LinkedHashMap<Integer,Map<String,Object>>(),closed=new LinkedHashMap<Integer,Map<String,Object>>();
        List<Map<String,Object>> events=new ArrayList<Map<String,Object>>();Map<String,Map<String,Object>> receipts=new LinkedHashMap<String,Map<String,Object>>(),progress=new LinkedHashMap<String,Map<String,Object>>();
        State copy(){State s=new State();for(Map.Entry<Integer,Map<String,Object>> e:active.entrySet())s.active.put(e.getKey(),new LinkedHashMap<String,Object>(e.getValue()));for(Map.Entry<Integer,Map<String,Object>> e:details.entrySet())s.details.put(e.getKey(),new LinkedHashMap<String,Object>(e.getValue()));for(Map.Entry<Integer,Map<String,Object>> e:closed.entrySet())s.closed.put(e.getKey(),new LinkedHashMap<String,Object>(e.getValue()));for(Map<String,Object> e:events)s.events.add(new LinkedHashMap<String,Object>(e));for(Map.Entry<String,Map<String,Object>> e:receipts.entrySet())s.receipts.put(e.getKey(),new LinkedHashMap<String,Object>(e.getValue()));for(Map.Entry<String,Map<String,Object>> e:progress.entrySet())s.progress.put(e.getKey(),new LinkedHashMap<String,Object>(e.getValue()));return s;}
    }
    State committed=new State(),working=new State();boolean failReceipt;int nextId=1,commits,rollbacks;final List<String> statements=new ArrayList<String>();
    Connection connection(){return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},this);}
    static Object fallback(Method m){Class<?> t=m.getReturnType();if(t==boolean.class)return false;if(t==int.class)return 0;if(t==long.class)return 0L;return null;}
    public Object invoke(Object proxy,Method method,Object[] args)throws Throwable {
        String name=method.getName();if(name.equals("commit")){committed=working.copy();working=committed.copy();commits++;return null;}
        if(name.equals("rollback")){working=committed.copy();rollbacks++;return null;}
        if(name.equals("prepareStatement") || name.equals("prepareCall")) {
            String sql=(String)args[0];statements.add(sql);
            if(sql.contains("AlarmasPerfil") || sql.contains("AlarmasTest") || sql.contains("AlarmasNotificacion"))throw new AssertionError("Tabla no autorizada para el ensayo: "+sql);
            Map<Integer,Object> p=new HashMap<Integer,Object>();final Integer[] generated={null};
            Class<?> type=name.equals("prepareCall")?CallableStatement.class:PreparedStatement.class;
            return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{type},(st,m,a)->{
                String n=m.getName();if(n.startsWith("set")){if(n.equals("setTimestamp") && a.length==3 && !"UTC".equals(((Calendar)a[2]).getTimeZone().getID()))throw new AssertionError("Fecha sin UTC");p.put((Integer)a[0],n.equals("setNull")?null:a[1]);return null;}
                if(n.equals("executeQuery"))return result(query(sql,p));
                if(n.equals("executeUpdate"))return update(sql,p,generated);
                if(n.equals("getGeneratedKeys"))return result(Collections.singletonList(row("id",generated[0])));
                if(n.equals("getInt"))return 0;
                return fallback(m);
            });
        }
        return fallback(method);
    }
    static LinkedHashMap<String,Object> row(Object... values){LinkedHashMap<String,Object> r=new LinkedHashMap<String,Object>();for(int i=0;i<values.length;i+=2)r.put((String)values[i],values[i+1]);return r;}
    static ResultSet result(List<Map<String,Object>> rows) {
        int[] position={-1};boolean[] wasNull={false};
        return (ResultSet)Proxy.newProxyInstance(JdbcMemory.class.getClassLoader(),new Class<?>[]{ResultSet.class},(r,m,a)->{
            String n=m.getName();if(n.equals("next"))return ++position[0]<rows.size();if(n.equals("wasNull"))return wasNull[0];
            if(n.startsWith("get")){Map<String,Object> current=rows.get(position[0]);Object value=a[0] instanceof Integer?new ArrayList<Object>(current.values()).get((Integer)a[0]-1):current.get((String)a[0]);wasNull[0]=value==null;if(n.equals("getInt"))return value==null?0:((Number)value).intValue();if(n.equals("getBoolean"))return value!=null && (Boolean)value;if(n.equals("getString") || n.equals("getNString"))return value==null?null:value.toString();return value;}
            return fallback(m);
        });
    }
    List<Map<String,Object>> query(String sql,Map<Integer,Object> p)throws SQLException {
        if(sql.startsWith("SELECT is_disabled"))return Collections.singletonList(row("disabled",false));
        if(sql.contains("FROM dbo.Clientes"))return Collections.singletonList(row("idCliente",1,"IndexElasticCliente","itnow-asm"));
        if(sql.startsWith("SELECT FuenteClave")){Map<String,Object> r=working.receipts.get(Model.hex((byte[])p.get(1)));return r==null?Collections.emptyList():Collections.singletonList(row("FuenteClave",r.get("FuenteClave"),"IndiceElastic",r.get("IndiceElastic"),"DocumentoElastic",r.get("DocumentoElastic"),"idCliente",r.get("idCliente")));}
        if(sql.startsWith("SELECT MAX")) {
            Timestamp latest=null;for(Map<String,Object> r:working.receipts.values())if(Objects.equals(p.get(1),r.get("FuenteClave")) && Objects.equals(p.get(2),r.get("idCliente")) && Objects.equals(p.get(3),r.get("Entorno")) && Objects.equals(p.get(4),r.get("idTest")) && Objects.equals(p.get(5),r.get("idPaso")) && ("APLICADO".equals(r.get("EstadoProceso")) || "SIN_INCIDENCIA".equals(r.get("EstadoProceso")))){Timestamp t=(Timestamp)r.get("FechaResultadoUtc");if(latest==null || t.after(latest))latest=t;}
            return Collections.singletonList(row("latest",latest));
        }
        if(sql.startsWith("SELECT * FROM dbo.AlarmasActivasASM") || sql.startsWith("SELECT TOP (1)")) {
            List<Map<String,Object>> result=new ArrayList<Map<String,Object>>();Map<Integer,Map<String,Object>> data=sql.startsWith("SELECT TOP")?working.closed:working.active;
            for(Map<String,Object> r:data.values())if(Objects.equals(r.get("idCliente"),p.get(1)) && Objects.equals(r.get("Entorno"),p.get(2)) && Objects.equals(r.get("idTest"),p.get(3)) && Objects.equals(r.get("idPaso"),p.get(4)))result.add(sql.startsWith("SELECT TOP")?row("IncidenciaId",r.get("IncidenciaId")):r);
            return result;
        }
        if(sql.startsWith("SELECT VentanaHastaUtc")){Map<String,Object> r=working.progress.get(p.get(1));return r==null?Collections.emptyList():Collections.singletonList(row("VentanaHastaUtc",r.get("VentanaHastaUtc")));}
        throw new AssertionError("SELECT inesperado: "+sql);
    }
    int update(String sql,Map<Integer,Object> p,Integer[] generated)throws SQLException {
        if(sql.startsWith("INSERT INTO dbo.AlarmasResultadosProcesados")) {
            if(failReceipt){failReceipt=false;throw new SQLException("Fallo de recibo inyectado");}
            String key=Model.hex((byte[])p.get(1));if(working.receipts.containsKey(key))throw new SQLException("Recibo duplicado");
            working.receipts.put(key,row("FuenteClave",p.get(2),"IndiceElastic",p.get(3),"DocumentoElastic",p.get(4),"idCliente",p.get(5),"Entorno",p.get(6),"idTest",p.get(7),"idPaso",p.get(8),"FechaResultadoUtc",p.get(9),"EstadoProceso",p.get(10)));return 1;
        }
        if(sql.startsWith("INSERT INTO dbo.AlarmasLecturaProgreso")) {
            String source=(String)p.get(1);if(working.progress.containsKey(source))throw new SQLException("Progreso duplicado");
            working.progress.put(source,row("FuenteClave",source,sql.contains("VentanaHastaUtc")?"VentanaHastaUtc":"UltimoResultadoObservadoUtc",p.get(2)));return 1;
        }
        if(sql.startsWith("UPDATE dbo.AlarmasLecturaProgreso")) {
            Map<String,Object> r=working.progress.get(p.get(sql.contains("SET VentanaHastaUtc")?2:3));if(r==null)return 0;
            if(sql.contains("SET VentanaHastaUtc")){Timestamp old=(Timestamp)r.get("VentanaHastaUtc");if(old!=null && old.after((Timestamp)p.get(3)))return 0;r.put("VentanaHastaUtc",p.get(1));}
            else{Timestamp old=(Timestamp)r.get("UltimoResultadoObservadoUtc");if(old==null || old.before((Timestamp)p.get(1)))r.put("UltimoResultadoObservadoUtc",p.get(2));}return 1;
        }
        if(sql.startsWith("DELETE FROM dbo.AlarmasActivasDetalle"))return working.details.remove(p.get(1))==null?0:1;
        if(sql.startsWith("DELETE FROM dbo.AlarmasActivasASM")) {
            int id=(Integer)p.get(1);Map<String,Object> r=working.active.remove(id);if(r==null)return 0;
            if(r.get("TipoCierre")==null || r.get("FechaFinIncidenciaUtc")==null || r.get("FechaUpUtc")==null)throw new SQLException("Cierre incompleto en doble de trigger");
            working.closed.put(id,new LinkedHashMap<String,Object>(r));working.details.remove(id);working.events.removeIf(e->Objects.equals(e.get("IncidenciaId"),id));return 1;
        }
        if(sql.startsWith("UPDATE dbo.AlarmasActivasASM")) {
            Matcher columns=Pattern.compile("\\[([^]]+)\\]=\\?").matcher(sql);List<String> names=new ArrayList<String>();while(columns.find())names.add(columns.group(1));
            Map<String,Object> r=working.active.get(p.get(names.size()+1));if(r==null)return 0;for(int i=0;i<names.size();i++)r.put(names.get(i),p.get(i+1));return 1;
        }
        if(sql.startsWith("INSERT INTO dbo.AlarmasActivas")) {
            String table=sql.substring("INSERT INTO dbo.".length(),sql.indexOf(" ("));String raw=sql.substring(sql.indexOf('(')+1,sql.indexOf(')'));
            String[] columns=raw.replace("[","").replace("]","").split(",");Map<String,Object> r=new LinkedHashMap<String,Object>();for(int i=0;i<columns.length;i++)r.put(columns[i].trim(),p.get(i+1));
            if(table.equals("AlarmasActivasASM")){int id=nextId++;r.put("IncidenciaId",id);generated[0]=id;working.active.put(id,r);}
            else if(table.equals("AlarmasActivasDetalle")){int id=(Integer)r.get("IncidenciaId");if(working.details.put(id,r)!=null)throw new SQLException("Detalle duplicado");}
            else if(table.equals("AlarmasActivasEventos"))working.events.add(r);
            else throw new AssertionError("Tabla inesperada: "+table);return 1;
        }
        throw new AssertionError("Escritura inesperada: "+sql);
    }
}
