package asm;

import java.sql.*;
import java.util.*;
import java.util.regex.*;

/** Autoridad de cliente: indice logico de dbo.Clientes, no el contenido del resultado. */
public final class ClientIndexCatalog {
    private static final Pattern BACKING=Pattern.compile("^\\.ds-(.+)-\\d{4}\\.\\d{2}\\.\\d{2}-\\d{6,}$");
    private final Map<String,Integer> clients;
    public ClientIndexCatalog(Map<String,Integer> entries) {
        Map<String,Integer> copy=new HashMap<String,Integer>();
        for(Map.Entry<String,Integer> e:entries.entrySet()) add(copy,e.getKey(),e.getValue());
        if(copy.isEmpty()) throw new IllegalArgumentException("No hay indices de clientes configurados");
        clients=Collections.unmodifiableMap(copy);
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
    static ClientIndexCatalog load(Connection db) throws SQLException {
        Map<String,Integer> entries=new HashMap<String,Integer>();
        try(PreparedStatement st=db.prepareStatement("SELECT idCliente,IndexElasticCliente FROM dbo.Clientes WHERE IndexElasticCliente IS NOT NULL");ResultSet rs=st.executeQuery()) {
            while(rs.next()) {
                String index=rs.getString(2);
                if(index==null || index.trim().isEmpty()) continue; // Clientes de otros sistemas sin indice ASM.
                int id=rs.getInt(1);
                if(rs.wasNull()) throw new IllegalArgumentException("Cliente de indice Elastic sin idCliente");
                add(entries,index,id);
            }
        }
        return new ClientIndexCatalog(entries);
    }
    static ClientIndexCatalog preview(Properties p) {
        Map<String,Integer> entries=new HashMap<String,Integer>();
        String value=p.getProperty("preview.clientIndices","");
        if(value.trim().isEmpty()) throw new IllegalArgumentException("Configurar preview.clientIndices, por ejemplo itnow-asm:1");
        for(String entry:value.split(",",-1)) {
            String[] pair=entry.trim().split(":",-1);
            if(pair.length!=2) throw new IllegalArgumentException("Formato de preview.clientIndices: indice:cliente,indice:cliente");
            add(entries,pair[0],Integer.valueOf(pair[1].trim()));
        }
        return new ClientIndexCatalog(entries);
    }
    private static void add(Map<String,Integer> entries,String index,Integer id) {
        if(index==null || !index.matches("[a-z0-9][a-z0-9._-]{0,254}") || id==null || id<1)
            throw new IllegalArgumentException("IndexElasticCliente debe ser un nombre logico literal y el cliente debe ser positivo");
        if(entries.containsKey(index)) throw new IllegalArgumentException("Indice Elastic asignado mas de una vez: "+index);
        entries.put(index,id);
    }
}
