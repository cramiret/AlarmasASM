package net.nextret.alarmas.asm.ejecucion;

import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.nextret.alarmas.asm.configuracion.*;
import net.nextret.alarmas.asm.conexiones.elastic.ClienteElasticHttps;
import net.nextret.alarmas.asm.notificaciones.webhook.DespachadorWebhook;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal;
import net.nextret.alarmas.asm.reportes.ReporteServicio;

/** Entrada Java 8 del despliegue PRE: 00 carga inicial; 01 servicio recuperable. */
public final class AplicacionAlarmas {
    public static void main(String[] args) {
        try {ejecutar(args);}catch(Exception e){System.err.println("Ejecucion detenida: "+e.getClass().getSimpleName()+". "+mensaje(e));System.exit(1);}
    }
    private static String mensaje(Exception e){
        if(e instanceof IllegalArgumentException || e instanceof IllegalStateException)return e.getMessage();
        return "Revisar configuracion local, conectividad, certificados y espacio libre. El diario conserva el progreso confirmado.";
    }
    private static void ejecutar(String[] args)throws Exception {
        if(args.length==1 && args[0].equals("--version")){System.out.println("AlarmasASM v0.1 PRE · Java 8 · archivos/Elastic/webhook");return;}
        if(args.length!=2 || !(args[0].equals("00") || args[0].equals("01") || args[0].equals("credenciales")))throw new IllegalArgumentException("Uso: java -jar AlarmasASM-v0.1.jar 00|01|credenciales config/preproductivo.local.properties");
        Path archivo=Paths.get(args[1]);
        if(args[0].equals("credenciales")){CredencialesElastic.configure(archivo);return;}
        ConfiguracionServicio cfg=ConfiguracionServicio.cargar(archivo);Properties p=cfg.propiedades;
        BufferedReader entrada=new BufferedReader(new InputStreamReader(System.in));
        AtomicBoolean activo=new AtomicBoolean(true);Thread principal=Thread.currentThread();
        Thread cierre=new Thread(()->{activo.set(false);principal.interrupt();try{principal.join(15000);}catch(InterruptedException ignored){}},"asm-cierre");
        Runtime.getRuntime().addShutdownHook(cierre);
        try(AlmacenEstadoLocal almacen=AlmacenEstadoLocal.abrir(cfg.estado,cfg.identidad())) {
            boolean inicial=args[0].equals("00");
            String fase=almacen.estado().get("fase").getAsString();
            if(inicial && !fase.equals("VACIO"))throw new IllegalStateException("00 solo con estado vacio; continuar con 01");
            if(!inicial && fase.equals("VACIO"))throw new IllegalStateException("Ejecutar primero 00");
            int horas=0,intervalo=0;boolean enviar=false,sql=false;
            if(inicial){horas=numero(entrada,"Ultimas horas (0..240; 0 = ultimos 120 segundos): ",0,240);enviar=siNo(entrada,"Enviar notificaciones webhook S/N: ");sql=siNo(entrada,"Generar scripts SQL S/N: ");}
            else intervalo=numero(entrada,"Intervalo entre lecturas en segundos (1..86400; sugerido 60..300): ",1,86400);
            String[] claves=CredencialesElastic.obtener(archivo,p,new CredencialesElastic.Entrada() {
                public String usuario(String actual)throws IOException {
                    System.out.print("Usuario Elastic"+(actual.isEmpty()?"": " ["+actual+"]")+": ");System.out.flush();
                    String valor=entrada.readLine();if(valor==null)throw new EOFException("Entrada finalizada");return valor;
                }
                public char[] password()throws IOException {
                    Console consola=System.console();if(consola!=null)return consola.readPassword("Password Elastic (oculta): ");
                    System.out.print("Password Elastic (entrada sin consola interactiva): ");System.out.flush();
                    String valor=entrada.readLine();return valor==null?null:valor.toCharArray();
                }
            });
            ClienteElasticHttps elastic=new ClienteElasticHttps(p,claves[0],claves[1]);Arrays.fill(claves,null);
            DespachadorWebhook webhook=new DespachadorWebhook(DespachadorWebhook.http(p),ConfiguracionServicio.entero(p,"webhook.maxPerCycle",100,1,10000),ConfiguracionServicio.entero(p,"webhook.retrySeconds",30,1,86400));
            ReporteServicio reporte=new ReporteServicio(cfg.reportes);
            ServicioAlarmas servicio=new ServicioAlarmas(cfg,almacen,elastic,webhook,reporte,activo::get);
            System.out.println("Reportes: "+reporte.carpeta.toAbsolutePath());
            if(inicial)servicio.inicial(horas,enviar,sql,Instant.now());
            else {
                int ciclos=0;
                while(activo.get() && (cfg.maxCiclos==0 || ciclos<cfg.maxCiclos)) {
                    long comienzo=System.nanoTime();
                    try {servicio.prepararContinuo();servicio.continuo(Instant.now());}
                    catch(Exception e){if(!activo.get())break;System.err.println("Ciclo incompleto ("+e.getClass().getSimpleName()+"): se reintentara desde el progreso confirmado.");}
                    ciclos++;if(cfg.maxCiclos>0 && ciclos>=cfg.maxCiclos)break;
                    long esperar=Math.max(1000,intervalo*1000L-(System.nanoTime()-comienzo)/1000000);
                    try{Thread.sleep(esperar);}catch(InterruptedException e){activo.set(false);}
                }
            }
        } finally {activo.set(false);try{Runtime.getRuntime().removeShutdownHook(cierre);}catch(IllegalStateException ignored){}}
    }
    private static String leer(BufferedReader r,String prompt)throws IOException {System.out.print(prompt);System.out.flush();String s=r.readLine();if(s==null)throw new EOFException("Entrada finalizada");return s.trim();}
    private static int numero(BufferedReader r,String prompt,int min,int max)throws IOException {for(;;){String s=leer(r,prompt);try{int n=Integer.parseInt(s);if(n>=min && n<=max)return n;}catch(NumberFormatException ignored){}System.out.println("Introducir un entero entre "+min+" y "+max);}}
    private static boolean siNo(BufferedReader r,String prompt)throws IOException {for(;;){String s=leer(r,prompt);if(s.equalsIgnoreCase("S"))return true;if(s.equalsIgnoreCase("N"))return false;System.out.println("Responder S o N");}}
}
