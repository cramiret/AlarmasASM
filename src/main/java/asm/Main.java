package asm;
import net.nextret.alarmas.asm.dominio.Model.*;
import java.nio.file.*;
import java.nio.channels.*;
import java.util.*;
import java.io.*;

public final class Main {
    public static void main(String[] args) {
        try { run(args); }
        catch(Exception e) {
            if(e instanceof java.sql.SQLException) {
                java.sql.SQLException sql=(java.sql.SQLException)e;
                System.err.println("ERROR SQL: " + sql.getMessage() + "; estado="+sql.getSQLState()+"; codigo="+sql.getErrorCode());
            } else System.err.println("ERROR: "+e.getClass().getSimpleName()+": "+e.getMessage());
            System.exit(1);
        }
    }
    static void run(String[] args) throws Exception {
        if(args.length<2 || (!"preview".equals(args[0]) && !"sql".equals(args[0]) && !"dispatch".equals(args[0]))) {
            throw new IllegalArgumentException("Uso: java -jar alarmas-asm.jar preview|sql config.properties archivo1.json [...] | dispatch config.properties");
        }
        Properties p=new Properties();
        try(Reader r=Files.newBufferedReader(Paths.get(args[1]),java.nio.charset.StandardCharsets.UTF_8)) {p.load(r);}
        if("dispatch".equals(args[0])) {
            if(!"true".equals(p.getProperty("sql.writeEnabled"))) throw new IllegalArgumentException("Despachar requiere sql.writeEnabled=true");
            System.out.println("Notificaciones aceptadas="+new NotificationDispatcher(p).dispatch()); return;
        }
        if(args.length<3) throw new IllegalArgumentException("Faltan archivos JSON");
        String source=p.getProperty("source.key","");
        if(source.isEmpty() || source.length()>128) throw new IllegalArgumentException("source.key obligatorio, maximo 128 caracteres");
        OfflineReader reader;
        List<Path> paths=new ArrayList<Path>(); for(int i=2;i<args.length;i++) paths.add(Paths.get(args[i]));
        Map<String,Integer> summary=new TreeMap<String,Integer>();
        int sent=0;
        if("sql".equals(args[0])) {
            if(!"true".equals(p.getProperty("sql.writeEnabled"))) throw new IllegalArgumentException("Para persistir confirmar sql.writeEnabled=true en la configuracion local");
            try(JdbcStore db=new JdbcStore(p)) {
                reader=reader(p,source,db.clientIndices());
                List<Event> events=reader.read(paths); // Catalogo y entrada completos antes de escribir alarmas.
                for(Event e:events) count(summary,db.process(e));
            }
            sent=new NotificationDispatcher(p).dispatch();
        } else {
            reader=reader(p,source,ClientIndexCatalog.preview(p));
            List<Event> events=reader.read(paths);
            Path state=Paths.get(p.getProperty("preview.state","estado-preview.json")).toAbsolutePath();
            Files.createDirectories(state.getParent());
            try(FileChannel channel=FileChannel.open(Paths.get(state.toString()+".lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
                FileLock lock=channel.lock()) {
                PreviewStore store=new PreviewStore(state,reader,source);
                Policy policy=new Policy(Integer.parseInt(p.getProperty("preview.down","2")),Integer.parseInt(p.getProperty("preview.up","1")),Boolean.parseBoolean(p.getProperty("preview.alwaysWarning","false")));
                for(Event e:events) count(summary,store.process(e,policy));
                store.commit();
                System.out.println("SIMULACION LOCAL: activas="+store.activeCount()+", cerradas="+store.closedCount());
            }
        }
        System.out.println("Resultados="+summary+"; excluidos="+reader.excluded+"; notificacionesAceptadas="+sent+"; envio="+("sql".equals(args[0]) && Boolean.parseBoolean(p.getProperty("notifications.enabled","false")) ? "HABILITADO" : "DESACTIVADO"));
    }
    private static OfflineReader reader(Properties p,String source,ClientIndexCatalog clients) {
        return new OfflineReader(source,p.getProperty("technologies","SELENIUM,MASM"),clients);
    }
    private static void count(Map<String,Integer> m,String key) {m.put(key,m.containsKey(key)?m.get(key)+1:1);}
}
