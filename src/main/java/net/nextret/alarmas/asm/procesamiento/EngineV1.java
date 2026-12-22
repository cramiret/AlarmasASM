package net.nextret.alarmas.asm.procesamiento;
import net.nextret.alarmas.asm.dominio.Model.*;

/** Semantica historica del diario v0.1: contador compartido para fallos y recuperaciones. */
public final class EngineV1 {
    public Decision evaluate(Event e, Alarm previous, Policy p) {
        if (previous==null && e.ok) return new Decision(null,false,"OK_SIN_INCIDENCIA");
        Alarm a=previous==null ? new Alarm() : previous.copy();
        if(previous==null) { a.start=e.time; a.state="WARNING"; }
        a.last=e.time;
        if(e.ok) {
            a.counter=a.recovering ? Math.addExact(a.counter,1) : 1;
            a.recovering=true;
            if(a.counter>=p.up) { a.up=e.time; return new Decision(a,true,"RECUPERACION"); }
            return new Decision(a,false,"RECUPERACION_PARCIAL");
        }
        a.counter=previous==null || a.recovering ? 1 : Math.addExact(a.counter,1);
        a.recovering=false; a.failure=e;
        String before=previous==null ? null : previous.state;
        // Interrumpir una recuperacion no reduce la severidad ya alcanzada.
        a.state=p.alwaysWarning ? "WARNING" : (a.counter>=p.down || "DOWN".equals(before) ? "DOWN" : "WARNING");
        if("DOWN".equals(a.state) && !"DOWN".equals(before)) a.down=e.time;
        return new Decision(a,false, a.state.equals(before) ? "FALLO_REPETIDO" : a.state);
    }
}
