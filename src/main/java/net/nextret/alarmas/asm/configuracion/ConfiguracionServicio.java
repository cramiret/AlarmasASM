package net.nextret.alarmas.asm.configuracion;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.nextret.alarmas.asm.dominio.Model.Policy;
import net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocal;

/** Configuracion local del despliegue por ficheros. No carga JDBC ni SMTP. */
public final class ConfiguracionServicio {
    public final Properties propiedades;
    public final Map<String,Integer> clientes;
    public final Path estado, reportes, sql;
    public final int minutosBloque, maxCiclos;
    public ConfiguracionServicio(Properties p) {
        propiedades=new Properties(); propiedades.putAll(p);
        // Alcance cerrado de esta marcha blanca.
        p=propiedades;
        exigir(p,"query.technology","MASM"); exigir(p,"query.betaOnly","true");
        exigir(p,"query.resultOnly","true"); exigir(p,"query.includeExcluded","false");
        exigir(p,"query.minimalSource","false"); exigir(p,"query.strictSourceTimestamp","true");
        clientes=new TreeMap<String,Integer>();
        for(String par:p.getProperty("client.indices","itnow-asm:1").split(",",-1)) {
            String[] partes=par.trim().split(":",-1);
            if(partes.length!=2 || clientes.containsKey(partes[0]))throw new IllegalArgumentException("client.indices invalido");
            clientes.put(partes[0],Integer.valueOf(partes[1]));
        }
        new CatalogoIndices(clientes);
        if(!clientes.containsKey(p.getProperty("elastic.dataStream","itnow-asm")))throw new IllegalArgumentException("Indice sin cliente configurado");
        estado=Paths.get(p.getProperty("state.directory","estado-local"));
        reportes=Paths.get(p.getProperty("report.directory","reportes-preproductivo"));
        sql=Paths.get(p.getProperty("sql.directory","scripts-generados"));
        minutosBloque=entero(p,"read.chunkMinutes",60,1,1440);
        maxCiclos=entero(p,"poll.maxCycles",0,0,1000000);
        entero(p,"webhook.maxPerCycle",100,1,10000);
    }
    static void exigir(Properties p,String clave,String valor) {
        if(p.containsKey(clave) && !valor.equals(p.getProperty(clave)))throw new IllegalArgumentException("Esta version requiere "+clave+"="+valor);
        p.setProperty(clave,valor);
    }
    public static ConfiguracionServicio cargar(Path archivo)throws Exception {
        Properties p=new Properties();try(Reader in=Files.newBufferedReader(archivo,StandardCharsets.UTF_8)){p.load(in);}
        return new ConfiguracionServicio(p);
    }
    public static int entero(Properties p,String clave,int defecto,int min,int max) {
        int n=Integer.parseInt(p.getProperty(clave,Integer.toString(defecto)));
        if(n<min || n>max)throw new IllegalArgumentException("Fuera de rango: "+clave);return n;
    }
    public AlmacenEstadoLocal.Configuracion identidad() {
        Properties p=propiedades;
        return new AlmacenEstadoLocal.Configuracion(p.getProperty("state.source","ASM_MASM_BETA_PRE_V01"),clientes,"MASM",true,
            new Policy(entero(p,"toleranciaError",2,1,1000000),entero(p,"toleranciaUp",1,1,1000000),false),
            p.getProperty("webhook.node","ISMSQLSRV1"),p.getProperty("webhook.url","http://pre.example.invalid:84/"));
    }
}
