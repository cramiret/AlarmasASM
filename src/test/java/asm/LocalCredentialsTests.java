package asm;

import javax.crypto.*;
import javax.crypto.spec.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;

/** Sustituto criptografico solo para pruebas: no emula ni acredita DPAPI Windows. */
public final class LocalCredentialsTests {
    static int checks;static void check(boolean pass,String message){checks++;if(!pass)throw new AssertionError(message);}
    static LocalCredentials.Protector fixture() {byte[] key=new byte[16];new SecureRandom().nextBytes(key);return new LocalCredentials.Protector(){
        public byte[] protect(byte[] plain)throws Exception {byte[] iv=new byte[12];new SecureRandom().nextBytes(iv);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));byte[] encrypted=c.doFinal(plain),result=new byte[iv.length+encrypted.length];System.arraycopy(iv,0,result,0,iv.length);System.arraycopy(encrypted,0,result,iv.length,encrypted.length);return result;}
        public byte[] unprotect(byte[] encrypted)throws Exception {Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,Arrays.copyOfRange(encrypted,0,12)));return c.doFinal(Arrays.copyOfRange(encrypted,12,encrypted.length));}
    };}
    public static void main(String[] args)throws Exception {
        Path directory=Files.createTempDirectory("asm-credentials-");try {
            Properties raw=new Properties();raw.setProperty("auth.elastic.username","usuario-á");raw.setProperty("auth.elastic.password","unit-secret-$()&=\\漢字");raw.setProperty("auth.smtp.username","mail@example.invalid");raw.setProperty("auth.smtp.password","smtp-unit-secret");Path file=directory.resolve("credenciales.dpapi");LocalCredentials.Protector user=fixture();LocalCredentials.save(file,raw,user);
            String stored=new String(Files.readAllBytes(file),StandardCharsets.US_ASCII);check(!stored.contains("unit-secret") && !stored.contains("usuario"),"Archivo protegido sin valores en claro");Properties p=new Properties();p.setProperty("credentials.dpapiFile",file.toString());check(Arrays.equals(LocalCredentials.configured(p,"elastic",user),new String[]{raw.getProperty("auth.elastic.username"),raw.getProperty("auth.elastic.password")}),"Unicode y caracteres especiales preservados");check(LocalCredentials.configured(p,"smtp",user)[1].equals(raw.getProperty("auth.smtp.password")),"Ambos servicios recuperan sus credenciales");
            boolean failed=false;try{LocalCredentials.configured(p,"elastic",fixture());}catch(LocalCredentials.Failure e){failed=e.getMessage().startsWith("NO_SE_PUDIERON_DESCIFRAR") && !e.getMessage().contains("unit-secret");}check(failed,"Otro protector no descifra ni expone valores");
            Properties explicit=new Properties();explicit.putAll(p);explicit.setProperty("auth.elastic.username","config-user");explicit.setProperty("auth.elastic.password","config-password");check(LocalCredentials.configured(explicit,"elastic",fixture())[0].equals("config-user"),"Par explicito de configuracion prevalece sobre vault");explicit.remove("auth.elastic.password");failed=false;try{LocalCredentials.configured(explicit,"elastic",user);}catch(LocalCredentials.Failure e){failed=true;}check(failed,"No mezclar usuario parcial con password de otro origen");
            LocalCredentials.save(file,raw,user);check(Files.exists(directory.resolve("credenciales.dpapi.bak")) && !new String(Files.readAllBytes(directory.resolve("credenciales.dpapi.bak")),StandardCharsets.US_ASCII).contains("unit-secret"),"Copia previa permanece cifrada");check(LocalCredentials.configured(new Properties(),"elastic",user)==null,"Sin configuracion se conserva flujo previo");
            p.setProperty("credentials.dpapiFile",directory.resolve("ausente.dpapi").toString());failed=false;try{LocalCredentials.configured(p,"smtp",user);}catch(LocalCredentials.Failure e){failed=e.getMessage().startsWith("FALTA_ARCHIVO_DPAPI");}check(failed,"No sustituir silenciosamente un vault ausente por otro usuario");
            if(!System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows")){failed=false;try{LocalCredentials.save(directory.resolve("real.dpapi"),raw);}catch(LocalCredentials.Failure e){failed=e.getMessage().startsWith("DPAPI_REQUIERE_WINDOWS");}check(failed && !Files.exists(directory.resolve("real.dpapi")),"DPAPI nativo falla explicitamente fuera de Windows");}
            System.out.println("OK: "+checks+" comprobaciones de resolucion/configuracion, contenedor protegido y fallos sin revelar valores. DPAPI nativo pendiente de Windows.");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(directory)){for(Path path:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(path);}}
    }
}
