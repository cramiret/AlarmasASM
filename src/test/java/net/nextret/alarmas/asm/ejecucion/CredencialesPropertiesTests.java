package net.nextret.alarmas.asm.ejecucion;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.nextret.alarmas.asm.configuracion.CredencialesElastic;

public final class CredencialesPropertiesTests {
    static int checks;
    static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
    static class Entrada implements CredencialesElastic.Entrada {
        int usuarios,passwords;String user="usuario-prueba";char[] clave=" Clave #=á漢字\\de prueba ".toCharArray();
        public String usuario(String actual){usuarios++;return user;}
        public char[] password(){passwords++;return clave;}
    }
    public static void main(String[] args)throws Exception {
        Path raiz=Files.createTempDirectory("asm-properties-");Path config=raiz.resolve("prueba.local.properties");
        try {
            Properties p=new Properties();p.setProperty("elastic.nodes","https://elastic.example.invalid:9200");p.setProperty("webhook.node","Nodo á");p.setProperty("auth.elastic.username","");p.setProperty("auth.elastic.password","");
            try(Writer w=Files.newBufferedWriter(config,StandardCharsets.UTF_8)){p.store(w,"Config de prueba");}
            Entrada e=new Entrada();String esperado=new String(e.clave);String[] resultado=CredencialesElastic.obtener(config,p,e);
            check(e.usuarios==1 && e.passwords==1,"Pregunta solo campos vacios");check(resultado[1].equals(esperado),"No altera caracteres ni espacios de password");
            for(char c:e.clave)check(c=='\0',"Limpia array introducido");
            Properties recargada=new Properties();try(Reader r=Files.newBufferedReader(config,StandardCharsets.UTF_8)){recargada.load(r);}
            check(recargada.getProperty("auth.elastic.password").equals(esperado),"Properties conserva password al releer");check(recargada.getProperty("webhook.node").equals("Nodo á"),"Preserva parametros y Unicode");
            Entrada segunda=new Entrada();CredencialesElastic.obtener(config,recargada,segunda);check(segunda.usuarios==0 && segunda.passwords==0,"Reinicio sin nuevas preguntas");
            recargada.setProperty("auth.elastic.password","");Entrada parcial=new Entrada();CredencialesElastic.obtener(config,recargada,parcial);check(parcial.usuarios==0 && parcial.passwords==1,"Solo pregunta password faltante");
            byte[] antes=Files.readAllBytes(config);recargada.setProperty("auth.elastic.username","");Entrada invalida=new Entrada();invalida.user="";
            boolean fallo=false;try{CredencialesElastic.obtener(config,recargada,invalida);}catch(IllegalArgumentException ex){fallo=true;}
            check(fallo && Arrays.equals(antes,Files.readAllBytes(config)),"Entrada invalida no modifica config");
            check(!net.nextret.alarmas.asm.notificaciones.webhook.DespachadorWebhook.codigoFallo(new java.net.UnknownHostException("secreto")).contains("secreto"),"Diagnostico no registra mensaje ni secretos");
            check(net.nextret.alarmas.asm.notificaciones.webhook.DespachadorWebhook.codigoFallo(new java.net.UnknownHostException()).equals("DNS_NO_RESUELTO"),"Distingue DNS");
            check(net.nextret.alarmas.asm.notificaciones.webhook.DespachadorWebhook.codigoFallo(new java.net.SocketTimeoutException()).equals("TIEMPO_AGOTADO"),"Distingue timeout");
            try(java.util.stream.Stream<Path> archivos=Files.list(raiz)){check(archivos.count()==1,"No deja temporales con credenciales");}
            System.out.println("CredencialesPropertiesTests OK: "+checks+" comprobaciones");
        } finally {try(java.util.stream.Stream<Path> all=Files.walk(raiz)){for(Path f:(Iterable<Path>)all.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(f);}}
    }
}
