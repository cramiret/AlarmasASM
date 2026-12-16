package net.nextret.alarmas.asm.diagnostico.sql;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.Security;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/** Ejecutable independiente Java 8. Solo DNS/TCP/JDBC y consultas de lectura. */
public final class DiagnosticoSqlApp {
    public static void main(String[] args) {
        if(args.length==1&&args[0].equals("--version")){System.out.println("AlarmasASM Diagnostico SQL v0.1 - Java 8 - solo lectura");return;}
        int codigo=ejecutar(args);if(codigo!=0)System.exit(codigo);
    }
    static int ejecutar(String[] args) {
        RegistroDiagnostico log=null;String fase="INICIO";int codigo=1;
        try {
            if(args.length<1||args.length>3||args.length==2||(args.length==3&&!args[1].equals("--host")))throw new IllegalArgumentException("Uso: java -Djsse.enableCBCProtection=false -jar DiagnosticoSqlASM.jar config/diagnostico-sql.local.properties [--host localhost]");
            log=new RegistroDiagnostico(Paths.get("logs"));log.linea("INFO",fase,"Reporte y log: "+log.carpeta.toAbsolutePath());log.guardar();
            ConfiguracionDiagnosticoSql cfg=new ConfiguracionDiagnosticoSql(Paths.get(args[0]),args.length==3?args[2]:null);
            JsonObject entorno=new JsonObject();entorno.addProperty("javaVersion",System.getProperty("java.version"));entorno.addProperty("javaVendor",System.getProperty("java.vendor"));entorno.addProperty("sistema",System.getProperty("os.name"));entorno.addProperty("arquitectura",System.getProperty("os.arch"));entorno.addProperty("equipo",System.getenv("COMPUTERNAME"));entorno.addProperty("cbcProtection",System.getProperty("jsse.enableCBCProtection","NO_DEFINIDA"));entorno.addProperty("tlsDisabledAlgorithms",Security.getProperty("jdk.tls.disabledAlgorithms"));log.reporte.add("entorno",entorno);log.linea("INFO","JAVA",entorno.toString());
            JsonObject configuracion=new JsonObject();configuracion.addProperty("host",cfg.host);configuracion.addProperty("puerto",cfg.puerto);configuracion.addProperty("base",cfg.base);configuracion.addProperty("encrypt",cfg.p.getProperty("sql.encrypt","true"));configuracion.addProperty("trustServerCertificate",cfg.p.getProperty("sql.trustServerCertificate","true"));configuracion.addProperty("sslProtocol",cfg.p.getProperty("sql.sslProtocol","TLS"));log.reporte.add("conexionSolicitada",configuracion);log.guardar();
            fase="CREDENCIALES";final BufferedReader entrada=new BufferedReader(new InputStreamReader(System.in));String[] claves=cfg.credenciales(new ConfiguracionDiagnosticoSql.Entrada(){public String usuario()throws IOException{System.out.print("Usuario SQL Server: ");System.out.flush();return entrada.readLine();}public char[] password()throws IOException{Console c=System.console();if(c!=null)return c.readPassword("Password SQL Server (oculta): ");System.out.print("Password SQL Server (sin consola interactiva): ");System.out.flush();String s=entrada.readLine();return s==null?null:s.toCharArray();}});log.secreto(claves[1]);
            fase="DRIVER";Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");Driver driver=DriverManager.getDriver(cfg.url());JsonObject drv=new JsonObject();drv.addProperty("version",driver.getMajorVersion()+"."+driver.getMinorVersion());drv.addProperty("clase",driver.getClass().getName());drv.addProperty("paqueteVersion",driver.getClass().getPackage().getImplementationVersion());log.reporte.add("driver",drv);log.linea("INFO",fase,drv.toString());
            fase="DNS";InetAddress[] resueltos=InetAddress.getAllByName(cfg.host);JsonArray ips=new JsonArray();for(InetAddress i:resueltos)ips.add(i.getHostAddress());log.reporte.add("direccionesSql",ips);log.linea("INFO",fase,cfg.host+" -> "+ips);log.guardar();
            fase="TCP";long inicio=System.nanoTime();try(Socket s=new Socket()){s.connect(new InetSocketAddress(cfg.host,cfg.puerto),cfg.conexionMs);}log.reporte.addProperty("tcpMs",(System.nanoTime()-inicio)/1000000);log.linea("OK",fase,"Puerto accesible");log.guardar();
            fase="JDBC_TLS_LOGIN";Properties cred=cfg.conexion(claves[0],claves[1]);log.secreto(cred.getProperty("trustStorePassword"));log.linea("INFO",fase,"Conectando a "+cfg.host+":"+cfg.puerto+" / "+cfg.base);
            inicio=System.nanoTime();Connection db;
            try{db=DriverManager.getConnection(cfg.url(),cred);}finally{cred.remove("password");cred.remove("trustStorePassword");Arrays.fill(claves,null);}
            try(Connection conexion=db) {
                log.reporte.addProperty("jdbcMs",(System.nanoTime()-inicio)/1000000);log.reporte.addProperty("conexionOk",true);log.linea("OK",fase,"Conexion establecida");log.guardar();
                if(!cfg.base.equals(conexion.getCatalog()))throw new SQLException("Base actual distinta del destino solicitado");
                try{conexion.setReadOnly(true);}catch(SQLFeatureNotSupportedException e){log.linea("INFO","LECTURA","El driver no aplica setReadOnly; las consultas del inspector son solo SELECT");}
                conexion.setAutoCommit(false);
                try {
                    fase="ESQUEMA";JsonObject observacion=InspectorEsquemaSql.recoger(conexion,log,cfg.consultaSeg);log.reporte.add("metadatos",observacion);JsonArray resultados=InspectorEsquemaSql.evaluar(observacion,InspectorEsquemaSql.esperado());log.reporte.add("comprobaciones",resultados);int errores=0,warns=0;
                    for(JsonElement e:resultados){JsonObject c=e.getAsJsonObject();String nivel=c.get("nivel").getAsString();if(nivel.equals("ERROR"))errores++;if(nivel.equals("WARN"))warns++;if(!nivel.equals("OK"))log.linea(nivel,fase,c.get("codigo")+" "+c.get("objeto")+" "+c.get("mensaje"));}
                    log.reporte.addProperty("erroresEsquema",errores);log.reporte.addProperty("observacionesEsquema",warns);log.reporte.addProperty("estado",errores==0?(warns==0?"CONEXION_Y_ESQUEMA_OK":"CONEXION_OK_ESQUEMA_CON_OBSERVACIONES"):"CONEXION_OK_ESQUEMA_INCOMPATIBLE");codigo=errores==0?0:2;log.linea(errores==0?"OK":"ERROR",fase,"Comprobaciones="+resultados.size()+", errores="+errores+", observaciones="+warns);
                } finally {conexion.rollback();log.linea("INFO","FIN_SQL","Sesion de lectura revertida; no se ejecutaron instrucciones de escritura");}
            }
        } catch(Exception e) {
            codigo=1;
            if(log==null){System.err.println("No se pudo iniciar el diagnostico: "+e.getClass().getSimpleName());return 1;}
            try{log.reporte.addProperty("estado","FALLO_"+fase);log.error(fase,e);}catch(IOException io){System.err.println("No se pudo registrar el error; revisar permisos y espacio libre");}
        } finally {
            if(log!=null)try{log.reporte.addProperty("finUtc",Instant.now().toString());log.reporte.addProperty("codigoSalida",codigo);log.guardar();log.linea("INFO","FIN","Codigo="+codigo+". Compartir solo la carpeta de logs de esta prueba, sin config local");log.close();}catch(IOException e){System.err.println("Fallo al guardar/cerrar reporte: "+e.getClass().getSimpleName());codigo=1;}
        }
        return codigo;
    }
}
