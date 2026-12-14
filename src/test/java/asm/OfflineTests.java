package asm;

import net.nextret.alarmas.asm.dominio.Model;
import net.nextret.alarmas.asm.procesamiento.Engine;
import net.nextret.alarmas.asm.dominio.Model.*;
import com.google.gson.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

public final class OfflineTests {
    static int checks;
    static void check(boolean pass,String message) { checks++; if(!pass) throw new AssertionError(message); }
    static Event event(int n,boolean ok) {
        Event e=new Event(); e.index="index"; e.documentId="doc-"+n; e.resultId="result-"+n;
        e.client=1; e.test=100; e.step=3; e.robot=9; e.error=ok?0:1; e.technology="MASM";
        e.ok=ok; e.time=Instant.parse("2026-11-26T01:00:00Z").plusSeconds(n*60);
        return e;
    }
    static void fails(Runnable task,String name) {
        boolean failed=false; try {task.run();} catch(RuntimeException ex) {failed=true;} check(failed,name);
    }
    public static void main(String[] args) throws Exception {
        Engine engine=new Engine(); Policy p=new Policy(2,2,false);
        Decision first=engine.evaluate(event(1,false),null,p);
        check("WARNING".equals(first.alarm.state) && first.alarm.counter==1,"Primer fallo warning");
        Decision down=engine.evaluate(event(2,false),first.alarm,p);
        check("DOWN".equals(down.alarm.state) && down.alarm.counter==2,"Segundo fallo down");
        check(first.alarm.counter==1,"Motor no muta el estado original");
        Decision partial=engine.evaluate(event(3,true),down.alarm,p);
        check(!partial.close && partial.alarm.recovering && partial.alarm.counter==1 && "DOWN".equals(partial.alarm.state),"Recuperacion parcial conserva down");
        Decision broken=engine.evaluate(event(4,false),partial.alarm,p);
        check(!broken.alarm.recovering && broken.alarm.counter==1 && "DOWN".equals(broken.alarm.state),"Fallo interrumpe recuperacion sin downgrade");
        Decision one=engine.evaluate(event(5,true),broken.alarm,p);
        Decision close=engine.evaluate(event(6,true),one.alarm,p);
        check(close.close && close.alarm.counter==2 && close.alarm.up.equals(event(6,true).time),"Cierre al alcanzar M");
        check(!one.close,"No se cierra antes del umbral");
        check(engine.evaluate(event(2,true),first.alarm,new Policy(2,1,false)).close,"M=1 cierra con primer OK");
        check(engine.evaluate(event(1,true),null,p).alarm==null,"OK sin alerta no abre seguimiento");
        check("WARNING".equals(engine.evaluate(event(2,false),down.alarm,new Policy(2,1,true)).alarm.state),"Siempre warning impide down");
        check("DOWN".equals(engine.evaluate(event(1,false),null,new Policy(1,1,false)).alarm.state),"Umbral1 abre directo down");
        fails(()->new Policy(0,1,false),"Tolerancias invalidas");
        check(!Model.hex(Model.digest("ab","c")).equals(Model.hex(Model.digest("a","bc"))),"Claves con longitudes sin ambiguedad de delimitador");
        check(!Model.hex(Model.digest("src","idx","ID")).equals(Model.hex(Model.digest("src","idx","id"))),"Identidad sensible a mayusculas");

        OfflineReader reader=new OfflineReader("test-source","SELENIUM,MASM",new ClientIndexCatalog(Collections.singletonMap("itnow-asm",1)));
        List<Path> files=Arrays.asList(Paths.get("muestras/02_MuestraSelenium_OK.json"),Paths.get("muestras/03_MuestraMASM_Error.json"),Paths.get("muestras/09_MuestraOnDemand.json"));
        List<Event> events=reader.read(files);
        check(events.size()==10 && reader.excluded==3,"Muestras: 10 resultados, 3 excluidos");
        check(events.stream().filter(e->!e.ok).count()==1,"Un fallo real en fixtures");
        Event sample=events.stream().filter(e->!e.ok).findFirst().get();
        check(sample.time.equals(Instant.parse("2026-11-26T05:38:44Z")),"Offset convertido correctamente a UTC");
        JsonObject hit=new JsonObject(); hit.addProperty("_index",sample.index); hit.addProperty("_id",sample.documentId); hit.add("_source",sample.source.deepCopy());
        hit.getAsJsonObject("_source").remove("idCliente");
        check(reader.normalize(hit).client==1,"Cliente ausente se resuelve por el indice configurado");
        hit.getAsJsonObject("_source").addProperty("idCliente",2);
        fails(()->reader.normalize(hit),"Rechazar cliente del documento distinto al del indice");
        hit.add("_source",sample.source.deepCopy()); hit.getAsJsonObject("_source").addProperty("idError",999);
        check(!reader.normalize(hit).ok,"Todo codigo no cero cuenta como fallo, aunque no estuviera catalogado");
        hit.getAsJsonObject("_source").addProperty("idError",-1);
        check(!reader.normalize(hit).ok,"Codigo negativo no cero tambien es fallo");
        hit.getAsJsonObject("_source").addProperty("idError",1.5);
        fails(()->reader.normalize(hit),"No truncar codigos de error decimales");
        hit.getAsJsonObject("_source").remove("idError");
        fails(()->reader.normalize(hit),"Un codigo ausente no se convierte en OK");
        hit.getAsJsonObject("_source").addProperty("idError",1); hit.getAsJsonObject("_source").addProperty("idTest",1.5);
        fails(()->reader.normalize(hit),"No truncar IDs decimales");

        Path state=Files.createTempDirectory("asm-test-").resolve("state.json");
        try {
            PreviewStore store=new PreviewStore(state,reader,"test-source");
            for(Event e:events) store.process(e,p);
            store.commit(); check(store.activeCount()==1,"Una alerta tras leer las muestras");
            PreviewStore restart=new PreviewStore(state,reader,"test-source");
            for(Event e:events) check("DUPLICADO".equals(restart.process(e,p)),"Reinicio no duplica documento");
            check(restart.activeCount()==1 && restart.closedCount()==0,"Reinicio conserva estado");
            JsonObject okHit=new JsonObject(); okHit.addProperty("_index",sample.index); okHit.addProperty("_id","ok-1"); okHit.add("_source",sample.source.deepCopy());
            okHit.getAsJsonObject("_source").addProperty("idError",0); okHit.getAsJsonObject("_source").addProperty("id","ok-1");
            okHit.getAsJsonObject("_source").addProperty("@timestamp","2026-11-26T07:00:00Z");
            check("APLICADO".equals(restart.process(reader.normalize(okHit),p)),"Primer OK parcial despues del reinicio");
            restart.commit();
            restart=new PreviewStore(state,reader,"test-source");
            okHit.addProperty("_id","ok-2"); okHit.getAsJsonObject("_source").addProperty("id","ok-2");
            okHit.getAsJsonObject("_source").addProperty("@timestamp","2026-11-26T07:01:00Z");
            restart.process(reader.normalize(okHit),p); restart.commit();
            check(restart.activeCount()==0 && restart.closedCount()==1,"M=2 persiste entre reinicios y cierra");
            check("DUPLICADO".equals(restart.process(sample,p)),"Fallo antiguo no reabre despues del cierre");
            okHit.addProperty("_id","late"); okHit.getAsJsonObject("_source").addProperty("@timestamp","2026-11-26T07:00:30Z");
            check("TARDIO".equals(restart.process(reader.normalize(okHit),p)),"Documento tardio se registra sin alterar estado");
            okHit.addProperty("_id","tie"); okHit.getAsJsonObject("_source").addProperty("@timestamp","2026-11-26T07:01:00Z");
            check("AMBIGUO".equals(restart.process(reader.normalize(okHit),p)),"Empate temporal no altera contadores");
        } finally {Files.deleteIfExists(state); Files.deleteIfExists(state.getParent());}
        System.out.println("OK: "+checks+" comprobaciones. Persistencia SQL no probada: requiere SQL Server.");
    }
}
