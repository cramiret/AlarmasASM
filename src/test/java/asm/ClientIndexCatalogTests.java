package asm;

import net.nextret.alarmas.asm.dominio.Model;

import net.nextret.alarmas.asm.dominio.Model.*;
import com.google.gson.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

public final class ClientIndexCatalogTests {
    static int checks;
    static void check(boolean ok,String name){checks++;if(!ok)throw new AssertionError(name);}
    static void fails(Runnable task,String name){boolean failed=false;try{task.run();}catch(IllegalArgumentException e){failed=true;}check(failed,name);}
    static ClientIndexCatalog sql(Object[][] rows) throws SQLException {
        final int[] cursor={-1};final boolean[] wasNull={false};
        ResultSet rs=(ResultSet)Proxy.newProxyInstance(ClientIndexCatalogTests.class.getClassLoader(),new Class<?>[]{ResultSet.class},(proxy,method,args)->{
            if(method.getName().equals("next"))return ++cursor[0]<rows.length;
            if(method.getName().equals("close"))return null;
            if(method.getName().equals("wasNull"))return wasNull[0];
            if(method.getName().equals("getInt") || method.getName().equals("getString")){
                Object v=rows[cursor[0]][(Integer)args[0]-1];wasNull[0]=v==null;
                return method.getName().equals("getInt")?(v==null?0:v):v;
            }
            throw new AssertionError("ResultSet inesperado: "+method.getName());
        });
        PreparedStatement st=(PreparedStatement)Proxy.newProxyInstance(ClientIndexCatalogTests.class.getClassLoader(),new Class<?>[]{PreparedStatement.class},(proxy,method,args)->{
            if(method.getName().equals("executeQuery"))return rs;
            if(method.getName().equals("close"))return null;
            throw new AssertionError("No se permiten escrituras de catalogo: "+method.getName());
        });
        Connection db=(Connection)Proxy.newProxyInstance(ClientIndexCatalogTests.class.getClassLoader(),new Class<?>[]{Connection.class},(proxy,method,args)->{
            if(method.getName().equals("prepareStatement") && args[0].equals("SELECT idCliente,IndexElasticCliente FROM dbo.Clientes WHERE IndexElasticCliente IS NOT NULL"))return st;
            throw new AssertionError("Operacion JDBC inesperada: "+method.getName());
        });
        return ClientIndexCatalog.load(db);
    }
    static void invalidSql(Object[][] rows,String name) throws SQLException {
        boolean failed=false;try{sql(rows);}catch(IllegalArgumentException error){failed=true;}check(failed,name);
    }
    public static void main(String[] args) throws Exception {
        ClientIndexCatalog catalog=sql(new Object[][]{{1,"itnow-asm"},{2,"bsm-asm"},{3,null},{4,""}});
        check(catalog.resolve("itnow-asm")==1 && catalog.resolve("bsm-asm")==2,"Catalogo SQL asocia dos clientes");
        check(catalog.resolve(".ds-itnow-asm-2026.09.21-000001")==1,"Indice fisico se relaciona con data stream");
        check(catalog.resolve(".ds-itnow-asm-2026.12.09-000123")==1,"Rollover conserva cliente");
        check(catalog.resolve(".ds-bsm-asm-2026.12.09-000001")==2,"Rollover de otro cliente");
        fails(()->catalog.resolve(".ds-itnow-asm-extra-2026.12.09-000001"),"No aceptar coincidencia parcial de prefijo");
        fails(()->catalog.resolve("otro-asm"),"No confiar en indices sin catalogar");
        fails(()->catalog.resolve(".ds-itnow-asm-invalido"),"No adivinar formatos desconocidos");
        invalidSql(new Object[][]{{1,"itnow-asm"},{2,"itnow-asm"}},"Rechazar indice asignado a dos clientes");
        invalidSql(new Object[][]{{1,"itnow-asm"},{1,"itnow-asm"}},"Rechazar filas duplicadas tambien con el mismo cliente");
        invalidSql(new Object[][]{{0,"itnow-asm"}},"Rechazar cliente no positivo");
        invalidSql(new Object[][]{{null,"itnow-asm"}},"Rechazar cliente NULL");
        invalidSql(new Object[][]{{1,"itnow-*"}},"Exigir nombre literal sin comodines");
        invalidSql(new Object[][]{{1,"https://node:9200/itnow-asm"}},"Catalogo no es una URL");
        invalidSql(new Object[][]{{1,null}},"Catalogo vacio no inventa cliente");
        Properties p=new Properties();p.setProperty("preview.clientIndices","itnow-asm:1,bsm-asm:2");
        check(ClientIndexCatalog.preview(p).resolve("bsm-asm")==2,"Simulacion con catalogo explicito sin SQL");
        p.setProperty("preview.clientIndices","itnow-asm:1,itnow-asm:2");
        fails(()->ClientIndexCatalog.preview(p),"Preview rechaza asignacion ambigua");
        OfflineReader reader=new OfflineReader("origen-estable","SELENIUM,MASM",catalog);
        JsonObject response=new JsonParser().parse(new String(Files.readAllBytes(Paths.get("muestras/03_MuestraMASM_Error.json")),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject hit=response.getAsJsonObject("hits").getAsJsonArray("hits").get(2).getAsJsonObject().deepCopy();
        hit.getAsJsonObject("_source").remove("idCliente");String original=hit.toString();
        Event itnow=reader.normalize(hit.deepCopy());
        check(itnow.client==1,"Normalizar resultado sin idCliente");
        check(hit.toString().equals(original),"No modificar documento original para enriquecer cliente");
        check(itnow.key.equals(Model.hex(Model.digest("origen-estable",itnow.index,itnow.documentId))),"Huella mantiene indice fisico y documento");
        JsonObject bsm=hit.deepCopy();bsm.addProperty("_index",".ds-bsm-asm-2026.12.09-000001");
        Event other=reader.normalize(bsm);
        check(other.client==2 && other.test==itnow.test && other.step==itnow.step && !other.alarmKey().equals(itnow.alarmKey()),"Mismo tour/paso de dos clientes permanece separado");
        check(!other.key.equals(itnow.key),"Mismo _id de otro indice no es duplicado");
        hit.getAsJsonObject("_source").addProperty("idCliente",1);check(reader.normalize(hit).client==1,"Campo opcional coincidente valido");
        hit.getAsJsonObject("_source").addProperty("idCliente",2);fails(()->reader.normalize(hit),"Campo opcional contradictorio se rechaza");
        hit.addProperty("_index","desconocido");hit.getAsJsonObject("_source").addProperty("idCliente",1);
        fails(()->reader.normalize(hit),"idCliente presente no permite saltarse el catalogo");
        Path dir=Files.createTempDirectory("asm-client-index-");Path file=dir.resolve("state.json");
        try {
            PreviewStore store=new PreviewStore(file,reader,"origen-estable");Policy policy=new Policy(2,1,false);
            store.process(itnow,policy);store.commit();
            PreviewStore restart=new PreviewStore(file,reader,"origen-estable");
            check("DUPLICADO".equals(restart.process(itnow,policy)),"Reinicio no vuelve a contar documento sin cliente en _source");
            JsonObject next=bsm.deepCopy();next.addProperty("_index",itnow.index);next.addProperty("_id","siguiente-fallo");
            next.getAsJsonObject("_source").addProperty("@timestamp",itnow.time.plusSeconds(60).toString());
            check("APLICADO".equals(restart.process(reader.normalize(next),policy)),"Recuperar evidencia sin idCliente tras reinicio");
            check(restart.activeCount()==1,"La evidencia reconstruida conserva su cliente");
        } finally {Files.deleteIfExists(file);Files.deleteIfExists(dir);}
        System.out.println("OK: "+checks+" comprobaciones de cliente por indice; JDBC simulado, SQL real pendiente.");
    }
}
