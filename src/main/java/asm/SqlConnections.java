package asm;
import java.sql.*;
import java.util.Properties;
import java.io.Console;
import java.util.Arrays;
final class SqlConnections {
    static Connection open(Properties p) throws Exception {
        String password=System.getenv(p.getProperty("sql.passwordEnv","ASM_SQL_PASSWORD"));
        String user=System.getenv(p.getProperty("sql.userEnv","ASM_SQL_USER"));
        if(password==null || user==null) {
            Console console=System.console();
            if(console==null)throw new IllegalArgumentException("Definir ASM_SQL_USER y ASM_SQL_PASSWORD o usar una consola interactiva");
            if(user==null)user=console.readLine("Usuario SQL Server: ");
            if(password==null){char[] chars=console.readPassword("Password SQL Server (oculta): ");if(chars==null)throw new IllegalArgumentException("Entrada SQL cancelada");password=new String(chars);Arrays.fill(chars,'\0');}
        }
        if(user==null || user.isEmpty() || password.isEmpty())throw new IllegalArgumentException("Usuario/password SQL vacios");
        String url=p.getProperty("sql.url","");
        if(url.toLowerCase(java.util.Locale.ROOT).matches("(?s).*(?:;|\\{)(?:user|username|password|pwd)\\s*=.*"))throw new IllegalArgumentException("No incluir credenciales en sql.url");
        Class.forName(p.getProperty("sql.driver","com.microsoft.sqlserver.jdbc.SQLServerDriver"));
        Properties credentials=new Properties(); credentials.setProperty("user",user); credentials.setProperty("password",password);
        String store=p.getProperty("sql.trustStorePath","").trim();
        if(!store.isEmpty()) {
            String storePassword=System.getenv(p.getProperty("sql.trustStorePasswordEnv","ASM_SQL_TRUSTSTORE_PASSWORD"));
            if(storePassword==null)throw new IllegalArgumentException("Falta password del truststore SQL en su variable de entorno");
            credentials.setProperty("trustStore",store);credentials.setProperty("trustStorePassword",storePassword);
        }
        Connection db=DriverManager.getConnection(url,credentials);
        if(!"UserManagement".equalsIgnoreCase(db.getCatalog())) {db.close(); throw new SQLException("Base destino no es UserManagement");}
        return db;
    }
}
