package asm;

import net.nextret.alarmas.asm.procesamiento.Engine;
import net.nextret.alarmas.asm.dominio.Model.*;
import java.lang.reflect.*;
import java.sql.*;
import java.util.*;

/** Pruebas de seleccion y snapshots con dobles JDBC; no es un motor SQL. */
public final class OutboxTests {
    static int checks;
    static void check(boolean value,String text) {checks++; if(!value) throw new AssertionError(text);}
    static Object fallback(Method m) {
        Class<?> t=m.getReturnType(); if(t==boolean.class) return false; if(t==int.class) return 0; if(t==long.class) return 0L; return null;
    }
    static final class Db implements InvocationHandler {
        Object[] row; Map<Integer,Object> inserted; int queries; boolean wasNull;
        Db(Object... row) {this.row=row;}
        Connection connection() {return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},this);}
        public Object invoke(Object proxy,Method method,Object[] args) {
            if(!method.getName().equals("prepareStatement")) return fallback(method);
            queries++; final boolean select=((String)args[0]).startsWith("SELECT");
            final Map<Integer,Object> params=new HashMap<Integer,Object>();
            return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{PreparedStatement.class},(p,m,a)-> {
                if(m.getName().startsWith("set")) {params.put((Integer)a[0],m.getName().equals("setNull")?null:a[1]); return null;}
                if(m.getName().equals("executeUpdate")) {inserted=new HashMap<Integer,Object>(params); return 1;}
                if(m.getName().equals("executeQuery") && select) {
                    final int[] next={0};
                    return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{ResultSet.class},(r,rm,ra)-> {
                        if(rm.getName().equals("next")) return ++next[0]==1 && row.length>0;
                        if(rm.getName().equals("wasNull")) return wasNull;
                        if(rm.getName().startsWith("get")) {
                            Object value=row[(Integer)ra[0]-1]; wasNull=value==null;
                            if(rm.getName().equals("getInt")) return value==null?0:(Integer)value;
                            if(rm.getName().equals("getBoolean")) return value==null?false:(Boolean)value;
                            return value;
                        }
                        return fallback(rm);
                    });
                }
                return fallback(m);
            });
        }
    }
    static Db enqueue(Properties p,Object... row) throws Exception {
        Event e=OfflineTests.event(1,false); e.key="test-key"; e.testName="test"; e.stepName="paso"; e.robotName="robot";
        Decision d=new Engine().evaluate(e,null,new Policy(2,1,false)); Db db=new Db(row);
        NotificationOutbox.enqueue(db.connection(),p,e,d,null,42); return db;
    }
    public static void main(String[] args) throws Exception {
        Properties p=new Properties(); check(enqueue(p).queries==0,"Deshabilitado no toca la cola"); p.setProperty("notifications.enabled","true");
        Db db=enqueue(p); check("OMITIDA".equals(db.inserted.get(9)) && "SIN_PERFIL".equals(db.inserted.get(11)),"Sin perfil auditado sin envio");
        db=enqueue(p,10,1,"{\"url\":\"https://example.invalid\"}",false);
        check("WEBHOOK".equals(db.inserted.get(6)) && "PENDIENTE".equals(db.inserted.get(9)),"Tipo1 webhook");
        String content=(String)db.inserted.get(8); check(content.contains("eventoId") && content.contains("WARNING"),"Snapshot contiene evento");
        check(db.inserted.get(7).equals("{\"url\":\"https://example.invalid\"}"),"Catalogo congelado sin consultar tras envio");
        db=enqueue(p,10,3,"{}",false); check("EMAIL".equals(db.inserted.get(6)) && "PENDIENTE".equals(db.inserted.get(9)),"Tipo3 correo");
        db=enqueue(p,10,2,"comando legado",false); check("TIVOLI".equals(db.inserted.get(6)) && "BLOQUEADA".equals(db.inserted.get(9)),"Tipo2 Tivoli no se ejecuta");
        db=enqueue(p,10,1,"{}",true); check("OMITIDA".equals(db.inserted.get(9)),"Restriccion impide envio");
        db=enqueue(p,10,1,"{}",null); check("OMITIDA".equals(db.inserted.get(9)),"Restriccion sin definir no permite envio");
        db=enqueue(p,10,1,"no es JSON",false); check("BLOQUEADA".equals(db.inserted.get(9)),"Catalogo no JSON bloqueado");
        db=enqueue(p,10,99,"{}",false); check("BLOQUEADA".equals(db.inserted.get(9)),"Tipo desconocido no se redirige");
        System.out.println("OK: "+checks+" comprobaciones de perfiles/cola con dobles JDBC; SQL Server real pendiente.");
    }
}
