package asm.notifytest;

import com.google.gson.*;
import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Prueba el JAR final en procesos separados, sin clases de aplicacion en su classpath. */
public final class LauncherTests {
    static int checks;static Path root,jar;
    static void check(boolean pass,String message){checks++;if(!pass)throw new AssertionError(message);}
    static Path config(Properties p,String name)throws Exception {Path path=root.resolve(name+".properties");try(Writer w=Files.newBufferedWriter(path,StandardCharsets.UTF_8)){p.store(w,"DATOS SIMULADOS");}return path;}
    static Process process(String command,Path configuration)throws Exception {
        ProcessBuilder pb=new ProcessBuilder(Paths.get(System.getProperty("java.home"),"bin","java").toString(),"-Duser.timezone=Europe/Madrid","-jar",jar.toString(),command,configuration.toString());
        pb.environment().put("ASM_SMTP_USER","unit-user");pb.environment().put("ASM_SMTP_PASSWORD","unit-password");pb.redirectErrorStream(true);return pb.start();
    }
    static String finish(Process process)throws Exception {
        if(!process.waitFor(20,TimeUnit.SECONDS)){process.destroyForcibly();throw new AssertionError("El comprobador no termino");}
        ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buffer=new byte[1024];int n;while((n=process.getInputStream().read(buffer))!=-1)b.write(buffer,0,n);String log=new String(b.toByteArray(),StandardCharsets.UTF_8);
        check(process.exitValue()==0,"Proceso JAR fallo: "+log);check(!log.contains("unit-password"),"Consola no imprime password");return log;
    }
    static JsonObject lastReport(Path directory)throws Exception {try(java.util.stream.Stream<Path> paths=Files.walk(directory)){Path path=paths.filter(p->p.getFileName().toString().equals("resumen-notificaciones.json")).max(Comparator.comparing(Path::toString)).get();return Settings.object(path);}}
    public static void main(String[] args)throws Exception {
        jar=Paths.get(args[0]).toAbsolutePath();root=Files.createTempDirectory("asm-jar-cli-");TransportTests.temporary=root;TransportTests.ca=Paths.get(args[2]).toAbsolutePath();
        KeyStore keys=KeyStore.getInstance("JKS");try(InputStream in=Files.newInputStream(Paths.get(args[1]))){keys.load(in,"test-local-only".toCharArray());}KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(keys,"test-local-only".toCharArray());TransportTests.serverContext=SSLContext.getInstance("TLS");TransportTests.serverContext.init(km.getKeyManagers(),null,null);
        try {
            JsonObject fixture=new JsonObject();JsonArray events=new JsonArray();events.add(TransportTests.sample());fixture.add("notificaciones",events);Path sample=root.resolve("muestras.json");Files.write(sample,Settings.JSON.toJson(fixture).getBytes(StandardCharsets.UTF_8));
            Properties p=TransportTests.properties(25);p.setProperty("test.samplesPath",sample.toString());p.setProperty("test.reportDirectory",root.resolve("preview").toString());finish(process("preview",config(p,"preview")));JsonObject preview=lastReport(root.resolve("preview"));check(preview.get("zonaLocal").getAsString().equals("Europe/Madrid"),"JAR usa zona horaria del proceso que lo ejecuta");Path body;try(java.util.stream.Stream<Path> paths=Files.walk(root.resolve("preview"))){body=paths.filter(f->f.getFileName().toString().equals("correo-01.html")).findFirst().get();}String html=new String(Files.readAllBytes(body),StandardCharsets.UTF_8);check(html.contains("2026-12-09 07:13:18 Local Time") && !html.contains("Evento de prueba"),"JAR final renderiza UTC/local y oculta campo eliminado");
            try(TransportTests.Smtp server=new TransportTests.Smtp(2)){server.start();p=TransportTests.properties(server.listener.getLocalPort());p.setProperty("test.samplesPath",sample.toString());p.setProperty("test.reportDirectory",root.resolve("check").toString());finish(process("smtp-check",config(p,"check")));server.worker.join(5000);check(server.dataCount==0 && lastReport(root.resolve("check")).get("estado").getAsString().equals("SMTP_CORRECTO_SIN_ENVIO"),"CLI smtp-check no envia DATA");}
            try(TransportTests.Smtp server=new TransportTests.Smtp(2)){server.start();p=TransportTests.properties(server.listener.getLocalPort());p.setProperty("test.samplesPath",sample.toString());p.setProperty("test.reportDirectory",root.resolve("send").toString());finish(process("send-one",config(p,"send")));server.worker.join(5000);check(server.dataCount==1 && server.recipientCount==1 && lastReport(root.resolve("send")).get("mensajesAceptadosSmtp").getAsInt()==1,"CLI send-one envia un solo mensaje con dependencias del JAR");}
            int port;try(ServerSocket socket=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){port=socket.getLocalPort();}
            p=TransportTests.properties(25);p.setProperty("test.samplesPath",sample.toString());p.setProperty("test.reportDirectory",root.resolve("webhook-send").toString());p.setProperty("webhook.port",Integer.toString(port));p.setProperty("webhook.storageDirectory",root.resolve("capturas").toString());Path configuration=config(p,"webhook");Process receiver=process("webhook-receive",configuration);
            try {boolean ready=false;for(int i=0;i<50 && receiver.isAlive();i++){try{ready=TransportTests.request(port,"/salud","GET",null,null)==200;}catch(IOException ignored){}if(ready)break;Thread.sleep(100);}check(ready,"Receptor CLI arranca en loopback");finish(process("webhook-send",configuration));JsonObject receipt=Settings.object(root.resolve("capturas/resumen-webhook.json"));check(receipt.get("eventosNuevosEstaSesion").getAsInt()==1 && receipt.get("duplicadosEstaSesion").getAsInt()==1,"CLI webhook guarda una vez el evento repetido");}
            finally{receiver.destroy();if(!receiver.waitFor(10,TimeUnit.SECONDS))receiver.destroyForcibly();}
            System.out.println("OK: "+checks+" comprobaciones del JAR empaquetado: preview, SMTP sin envio, correo unico y receptor/cliente webhook. Solo localhost.");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root)){for(Path path:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(path);}}
    }
}
