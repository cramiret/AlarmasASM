package net.nextret.alarmas.asm.diagnostico.sql;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Conexion estructurada: URL sin secretos y parametros TLS explicitos. */
public final class ConfiguracionDiagnosticoSql {
    final Properties p;
    final Path archivo;
    final String host,base;
    final int puerto,conexionMs,consultaSeg;
    public ConfiguracionDiagnosticoSql(Path archivo,String hostAlternativo)throws Exception {
        this.archivo=archivo; p=new Properties();try(Reader r=Files.newBufferedReader(archivo,StandardCharsets.UTF_8)){p.load(r);}
        host=hostAlternativo==null?p.getProperty("sql.host","localhost").trim():hostAlternativo;
        if(!host.matches("[A-Za-z0-9][A-Za-z0-9.-]{0,252}"))throw new IllegalArgumentException("sql.host debe ser una IP IPv4 o nombre sin rutas, parametros ni credenciales");
        base=p.getProperty("sql.database","UserManagement");if(!base.equals("UserManagement"))throw new IllegalArgumentException("Esta prueba requiere UserManagement");
        puerto=numero("sql.port",1433,1,65535);conexionMs=numero("sql.connectTimeoutMs",10000,100,120000);consultaSeg=numero("sql.queryTimeoutSeconds",15,1,120);
        if(!Arrays.asList("TLS","TLSv1","TLSv1.1","TLSv1.2").contains(p.getProperty("sql.sslProtocol","TLS")))throw new IllegalArgumentException("sql.sslProtocol invalido");
        booleano("sql.encrypt",true);booleano("sql.trustServerCertificate",true);
    }
    int numero(String k,int d,int min,int max){int n=Integer.parseInt(p.getProperty(k,Integer.toString(d)));if(n<min||n>max)throw new IllegalArgumentException("Parametro fuera de rango: "+k);return n;}
    boolean booleano(String k,boolean d){String s=p.getProperty(k,Boolean.toString(d));if(!s.equals("true")&&!s.equals("false"))throw new IllegalArgumentException("Booleano invalido: "+k);return Boolean.parseBoolean(s);}
    String url(){return "jdbc:sqlserver://"+host+":"+puerto+";databaseName="+base;}
    Properties conexion(String usuario,String clave) {
        Properties c=new Properties();c.setProperty("user",usuario);c.setProperty("password",clave);
        c.setProperty("encrypt",p.getProperty("sql.encrypt","true"));c.setProperty("trustServerCertificate",p.getProperty("sql.trustServerCertificate","true"));c.setProperty("sslProtocol",p.getProperty("sql.sslProtocol","TLS"));
        c.setProperty("loginTimeout",Integer.toString(Math.max(1,conexionMs/1000)));c.setProperty("socketTimeout",Integer.toString(numero("sql.socketTimeoutMs",15000,1000,300000)));c.setProperty("queryTimeout",Integer.toString(consultaSeg));c.setProperty("cancelQueryTimeout","5");c.setProperty("applicationName","AlarmasASM-Diagnostico-SoloLectura");
        String trust=p.getProperty("sql.trustStorePath","").trim();if(!trust.isEmpty()){c.setProperty("trustStore",trust);String password=System.getenv(p.getProperty("sql.trustStorePasswordEnv","ASM_SQL_TRUSTSTORE_PASSWORD"));if(password==null)throw new IllegalArgumentException("Falta variable del password de truststore SQL");c.setProperty("trustStorePassword",password);}
        return c;
    }
    public interface Entrada {String usuario()throws IOException;char[] password()throws IOException;}
    String[] credenciales(Entrada entrada)throws Exception {
        String user=p.getProperty("sql.username",""),pass=p.getProperty("sql.password","");boolean guardar=false;
        if(user.trim().isEmpty()){user=entrada.usuario();if(user==null || user.trim().isEmpty())throw new IllegalArgumentException("Usuario SQL vacio");user=user.trim();guardar=true;}
        if(pass.trim().isEmpty()){char[] chars=entrada.password();if(chars==null)throw new EOFException("Entrada de password cancelada");try{pass=new String(chars);if(pass.trim().isEmpty())throw new IllegalArgumentException("Password SQL vacia");}finally{Arrays.fill(chars,'\0');}guardar=true;}
        if(guardar){Properties copia=new Properties();copia.putAll(p);copia.setProperty("sql.username",user);copia.setProperty("sql.password",pass);Path tmp=Files.createTempFile(archivo.toAbsolutePath().getParent(),"config-sql-",".tmp");try{try(Writer w=Files.newBufferedWriter(tmp,StandardCharsets.UTF_8)){copia.store(w,"Configuracion local de diagnostico; contiene credenciales");}try{Files.move(tmp,archivo,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,archivo,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(tmp);}p.putAll(copia);}
        return new String[]{user,pass};
    }
}
