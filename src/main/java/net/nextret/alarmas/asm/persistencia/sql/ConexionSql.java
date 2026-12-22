package net.nextret.alarmas.asm.persistencia.sql;
import java.sql.*;
import java.util.*;
/** Misma configuracion JDBC/TLS validada en el diagnostico del servidor. */
public final class ConexionSql {
 private final Properties p;public ConexionSql(Properties p){this.p=p;}
 public Connection abrir()throws Exception {
  String host=p.getProperty("sql.host","localhost");if(!host.matches("[A-Za-z0-9][A-Za-z0-9.-]{0,252}"))throw new IllegalArgumentException("Host SQL invalido");int port=Integer.parseInt(p.getProperty("sql.port","1433"));if(port<1||port>65535)throw new IllegalArgumentException("Puerto SQL invalido");if(!p.getProperty("sql.database","UserManagement").equals("UserManagement"))throw new IllegalArgumentException("Base SQL debe ser UserManagement");
  Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");Properties c=new Properties();c.setProperty("user",p.getProperty("sql.username",""));c.setProperty("password",p.getProperty("sql.password",""));
  for(String k:Arrays.asList("encrypt","trustServerCertificate","sslProtocol"))c.setProperty(k,p.getProperty("sql."+k,k.equals("sslProtocol")?"TLS":"true"));
  c.setProperty("loginTimeout","10");c.setProperty("socketTimeout",p.getProperty("sql.socketTimeoutMs","30000"));c.setProperty("queryTimeout",p.getProperty("sql.queryTimeoutSeconds","30"));c.setProperty("cancelQueryTimeout","5");c.setProperty("applicationName","AlarmasASM-v0.3.1");
  Connection db=DriverManager.getConnection("jdbc:sqlserver://"+host+":"+port+";databaseName=UserManagement",c);if(!db.getCatalog().equals("UserManagement")){db.close();throw new SQLException("Base SQL incorrecta");}return db;
 }
}
