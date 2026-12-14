package net.nextret.alarmas.asm.configuracion;

import java.util.*;
import java.util.regex.*;

/** Autoridad de cliente: indice logico de dbo.Clientes, no el contenido del resultado. */
public final class CatalogoIndices {
    private static final Pattern BACKING=Pattern.compile("^\\.ds-(.+)-\\d{4}\\.\\d{2}\\.\\d{2}-\\d{6,}$");
    private final Map<String,Integer> clients;
    public CatalogoIndices(Map<String,Integer> entries) {
        Map<String,Integer> copy=new HashMap<String,Integer>();
        for(Map.Entry<String,Integer> e:entries.entrySet()) add(copy,e.getKey(),e.getValue());
        if(copy.isEmpty()) throw new IllegalArgumentException("No hay indices de clientes configurados");
        clients=Collections.unmodifiableMap(copy);
    }
    private static void add(Map<String,Integer> entries,String index,Integer id) {
        if(index==null || !index.matches("[a-z0-9][a-z0-9._-]{0,254}") || id==null || id<1 || entries.containsKey(index))
            throw new IllegalArgumentException("Catalogo de indices invalido o repetido");
        entries.put(index,id);
    }
    public int resolve(String physicalIndex) {
        Integer client=clients.get(physicalIndex);
        if(client==null) {
            Matcher match=BACKING.matcher(physicalIndex);
            if(match.matches()) client=clients.get(match.group(1));
        }
        if(client==null) throw new IllegalArgumentException("Indice sin cliente asociado: "+physicalIndex);
        return client;
    }
}
