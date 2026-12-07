package asm;
import java.sql.*;
import java.util.Properties;
final class SqlConnections {
    static Connection open(Properties p) throws Exception {
        String password=System.getenv(p.getProperty("sql.passwordEnv","ASM_SQL_PASSWORD"));
        String user=System.getenv(p.getProperty("sql.userEnv","ASM_SQL_USER"));
        if(password==null || user==null) throw new IllegalArgumentException("Faltan variables de entorno de acceso SQL");
        Class.forName(p.getProperty("sql.driver","com.microsoft.sqlserver.jdbc.SQLServerDriver"));
        Properties credentials=new Properties(); credentials.setProperty("user",user); credentials.setProperty("password",password);
        Connection db=DriverManager.getConnection(p.getProperty("sql.url"),credentials);
        if(!"UserManagement".equalsIgnoreCase(db.getCatalog())) {db.close(); throw new SQLException("Base destino no es UserManagement");}
        return db;
    }
}
