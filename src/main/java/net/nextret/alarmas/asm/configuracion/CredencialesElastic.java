package net.nextret.alarmas.asm.configuracion;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Credenciales locales: configuracion explicita, DPAPI CurrentUser o flujo previo. */
public final class CredencialesElastic {
    private CredencialesElastic() {}
    public static final class Failure extends IllegalArgumentException {Failure(String message){super(message);}}
    private static final String MAGIC="ALARMAS-ASM-DPAPI-CURRENTUSER-1\n";
    interface Protector {byte[] protect(byte[] plain)throws Exception;byte[] unprotect(byte[] cipher)throws Exception;}
    static final Protector WINDOWS=new Protector(){public byte[] protect(byte[] b)throws Exception{return dpapi(b,true);}public byte[] unprotect(byte[] b)throws Exception{return dpapi(b,false);}};
    public static String[] configured(Properties p,String service)throws Exception {return configured(p,service,WINDOWS);}
    static String[] configured(Properties p,String service,Protector protector)throws Exception {
        if(!service.equals("elastic"))throw new Failure("SERVICIO_CREDENCIALES_INVALIDO");
        String prefix="auth."+service+".";boolean user=p.containsKey(prefix+"username"),password=p.containsKey(prefix+"password");
        if(user || password){if(!user || !password)throw new Failure("CONFIG_CREDENCIALES_INCOMPLETA_"+service);return pair(p,prefix);}
        String file=p.getProperty("credentials.dpapiFile","").trim();if(file.isEmpty())return null;
        Properties secrets=read(Paths.get(file),protector);return pair(secrets,prefix);
    }
    /** Las claves explicitas vacias solicitan solo los datos ausentes y los guardan localmente. */
    public interface Entrada {
        String usuario(String actual)throws IOException;
        char[] password()throws IOException;
    }
    public static String[] obtener(Path archivo,Properties p,Entrada entrada)throws Exception {
        String prefijo="auth.elastic.";
        boolean explicitas=p.containsKey(prefijo+"username") || p.containsKey(prefijo+"password");
        if(!explicitas && !p.getProperty("credentials.dpapiFile","").trim().isEmpty())return configured(p,"elastic");
        String usuario=p.getProperty(prefijo+"username","");String clave=p.getProperty(prefijo+"password","");
        boolean faltaUsuario=usuario.trim().isEmpty(),faltaClave=clave.trim().isEmpty();
        if(!faltaUsuario && !faltaClave)return configured(p,"elastic");
        if(faltaUsuario) {
            String valor=entrada.usuario(usuario);
            if(valor==null || valor.trim().isEmpty() || valor.contains(":"))throw new Failure("USUARIO_ELASTIC_INVALIDO");
            usuario=valor.trim();
        }
        if(faltaClave) {
            char[] chars=entrada.password();if(chars==null)throw new Failure("CREDENCIALES_CANCELADAS");
            try{clave=new String(chars);if(clave.trim().isEmpty())throw new Failure("PASSWORD_ELASTIC_VACIA");}
            finally{Arrays.fill(chars,'\0');}
        }
        if(usuario.contains(":"))throw new Failure("USUARIO_ELASTIC_INVALIDO");
        Properties copia=new Properties();copia.putAll(p);copia.setProperty(prefijo+"username",usuario);copia.setProperty(prefijo+"password",clave);
        Path destino=archivo.toAbsolutePath(),padre=destino.getParent();
        Path temporal=Files.createTempFile(padre,"config-credenciales-",".tmp");
        try {
            try(Writer out=Files.newBufferedWriter(temporal,StandardCharsets.UTF_8)){copia.store(out,"Configuracion local AlarmasASM; contiene credenciales");}
            try(java.nio.channels.FileChannel canal=java.nio.channels.FileChannel.open(temporal,StandardOpenOption.WRITE)){canal.force(true);}
            try{Files.move(temporal,destino,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(temporal,destino,StandardCopyOption.REPLACE_EXISTING);}
        } finally {Files.deleteIfExists(temporal);}
        p.setProperty(prefijo+"username",usuario);p.setProperty(prefijo+"password",clave);
        System.out.println("Credenciales guardadas en la configuracion local.");return new String[]{usuario,clave};
    }
    static String[] pair(Properties p,String prefix) {
        String user=p.getProperty(prefix+"username"),password=p.getProperty(prefix+"password");
        if(user==null || user.isEmpty() || password==null || password.isEmpty())throw new Failure("CREDENCIALES_LOCALES_INCOMPLETAS");
        return new String[]{user,password};
    }
    public static void save(Path file,Properties secrets)throws Exception {save(file,secrets,WINDOWS);}
    static void save(Path file,Properties secrets,Protector protector)throws Exception {
        pair(secrets,"auth.elastic.");StringWriter plain=new StringWriter();secrets.store(plain,"Credenciales locales ASM");byte[] bytes=plain.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>16384)throw new Failure("CREDENCIALES_DEMASIADO_LARGAS");byte[] encrypted;try{encrypted=protector.protect(bytes);}finally{Arrays.fill(bytes,(byte)0);}
        Path parent=file.toAbsolutePath().getParent();Files.createDirectories(parent);Path tmp=Files.createTempFile(parent,"credenciales-",".tmp");
        try{Files.write(tmp,(MAGIC+Base64.getEncoder().encodeToString(encrypted)).getBytes(StandardCharsets.US_ASCII));if(Files.exists(file))Files.copy(file,Paths.get(file.toString()+".bak"),StandardCopyOption.REPLACE_EXISTING);try{Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(tmp);}
    }
    static Properties read(Path file,Protector protector)throws Exception {
        if(!Files.exists(file))throw new Failure("FALTA_ARCHIVO_DPAPI: ejecutar 00_configurar-credenciales.cmd en este equipo");
        if(Files.size(file)>65536)throw new Failure("ARCHIVO_CREDENCIALES_EXCESIVO");String encoded=new String(Files.readAllBytes(file),StandardCharsets.US_ASCII);
        if(!encoded.startsWith(MAGIC))throw new Failure("FORMATO_CREDENCIALES_NO_ADMITIDO");byte[] plain;
        try{plain=protector.unprotect(Base64.getDecoder().decode(encoded.substring(MAGIC.length()).trim()));}catch(Exception e){throw new Failure("NO_SE_PUDIERON_DESCIFRAR_CREDENCIALES: configurar bajo el usuario Windows que ejecuta el JAR");}
        try{Properties p=new Properties();p.load(new StringReader(new String(plain,StandardCharsets.UTF_8)));return p;}finally{Arrays.fill(plain,(byte)0);}
    }
    static byte[] dpapi(byte[] bytes,boolean protect)throws Exception {
        if(!System.getProperty("os.name","").toLowerCase(Locale.ROOT).startsWith("windows"))throw new Failure("DPAPI_REQUIERE_WINDOWS: configurar en el PC o servidor de destino");
        String windows=System.getenv("SystemRoot");if(windows==null)throw new Failure("NO_SE_ENCONTRO_WINDOWS_POWERSHELL");Path shell=Paths.get(windows,"System32","WindowsPowerShell","v1.0","powershell.exe");
        String script="$ErrorActionPreference='Stop';try{Add-Type -AssemblyName System.Security;$b=[Convert]::FromBase64String([Console]::In.ReadToEnd());$r=[System.Security.Cryptography.ProtectedData]::"+(protect?"Protect":"Unprotect")+"($b,$null,[System.Security.Cryptography.DataProtectionScope]::CurrentUser);[Console]::Out.Write([Convert]::ToBase64String($r))}catch{[Console]::Error.Write('DPAPI_ERROR');exit 1}";
        Process process;try{process=new ProcessBuilder(shell.toString(),"-NoLogo","-NoProfile","-NonInteractive","-Command",script).redirectErrorStream(true).start();}catch(IOException e){throw new Failure("NO_SE_PUDO_INICIAR_WINDOWS_POWERSHELL");}
        FutureTask<byte[]> output=new FutureTask<byte[]>(()->{try(InputStream in=process.getInputStream()){ByteArrayOutputStream buffer=new ByteArrayOutputStream();byte[] b=new byte[1024];int n;while((n=in.read(b))!=-1){if(buffer.size()+n>262144)throw new IOException("Salida excesiva");buffer.write(b,0,n);}return buffer.toByteArray();}});Thread reader=new Thread(output,"asm-dpapi-output");reader.setDaemon(true);reader.start();
        try{try(OutputStream input=process.getOutputStream()){input.write(Base64.getEncoder().encode(bytes));}if(!process.waitFor(30,TimeUnit.SECONDS)){process.destroyForcibly();throw new Failure("TIEMPO_DPAPI_AGOTADO");}byte[] result=output.get(2,TimeUnit.SECONDS);if(process.exitValue()!=0)throw new Failure("OPERACION_DPAPI_RECHAZADA");return Base64.getDecoder().decode(new String(result,StandardCharsets.US_ASCII).trim());}
        catch(Exception e){process.destroyForcibly();if(e instanceof IllegalArgumentException)throw e;throw new Failure("OPERACION_DPAPI_NO_COMPLETADA");}
    }
    public static void configure(Path config)throws Exception {
        if(!System.getProperty("os.name","").toLowerCase(Locale.ROOT).startsWith("windows"))throw new Failure("DPAPI_REQUIERE_WINDOWS: ejecutar la configuracion en cada equipo de destino");
        Console console=System.console();if(console==null)throw new Failure("CONFIGURAR_CREDENCIALES_REQUIERE_CONSOLA_INTERACTIVA");Properties p=new Properties();try(Reader r=Files.newBufferedReader(config,StandardCharsets.UTF_8)){p.load(r);}Properties secrets=new Properties();
        for(String service:new String[]{"elastic"}){
            String fallback=p.getProperty("auth."+service+".username","");String user=console.readLine("Usuario %s [%s]: ",service,fallback);if(user==null)throw new Failure("CONFIGURACION_CANCELADA");if(user.trim().isEmpty())user=fallback;
            char[] a=console.readPassword("Password %s (oculta): ",service),b=console.readPassword("Repetir password %s: ",service);if(a==null || b==null){if(a!=null)Arrays.fill(a,'\0');if(b!=null)Arrays.fill(b,'\0');throw new Failure("CONFIGURACION_CANCELADA");}
            try{if(a.length==0 || !Arrays.equals(a,b))throw new Failure("PASSWORDS_VACIAS_O_NO_COINCIDEN: repetir la configuracion");secrets.setProperty("auth."+service+".username",user);secrets.setProperty("auth."+service+".password",new String(a));}finally{Arrays.fill(a,'\0');Arrays.fill(b,'\0');}
        }
        String vault=p.getProperty("credentials.dpapiFile","").trim();if(vault.isEmpty())vault=(config.getParent()==null?Paths.get("credenciales.dpapi"):config.getParent().resolve("credenciales.dpapi")).toString();save(Paths.get(vault),secrets);p.setProperty("credentials.dpapiFile",vault);
        for(String service:new String[]{"elastic"}){p.remove("auth."+service+".username");p.remove("auth."+service+".password");}
        Path tmp=Files.createTempFile(config.toAbsolutePath().getParent(),"config-",".tmp");try{try(Writer out=Files.newBufferedWriter(tmp,StandardCharsets.UTF_8)){p.store(out,"Configuracion local; credenciales protegidas con DPAPI CurrentUser");}Files.move(tmp,config,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(tmp);}
        System.out.println("Credenciales guardadas con DPAPI CurrentUser. No se imprimen ni se guardan en claro.");System.out.println("Archivo: "+Paths.get(vault).toAbsolutePath());System.out.println("Repetir este paso en cada equipo/usuario Windows que ejecutara el JAR.");
    }
}
