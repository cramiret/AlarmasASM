package asm;

import java.time.Instant;
import java.util.function.BooleanSupplier;

/** Planificacion secuencial; descarta turnos vencidos, nunca solapa consumidores. */
public final class PollSchedule {
    private PollSchedule() {}
    interface Clock {long nanoTime();Instant utc();void sleep(long millis) throws InterruptedException;}
    interface Task {void run(BooleanSupplier stillRunning) throws Exception;}
    static final Clock SYSTEM=new Clock(){public long nanoTime(){return System.nanoTime();}public Instant utc(){return Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);}public void sleep(long ms)throws InterruptedException{Thread.sleep(ms);}};
    static void run(Clock clock,long startedNanos,long durationNanos,long intervalNanos,Task task) throws Exception {
        long next=clock.nanoTime()-startedNanos;
        BooleanSupplier running=()->!Thread.currentThread().isInterrupted() && clock.nanoTime()-startedNanos<durationNanos;
        while(running.getAsBoolean()) {
            long elapsed=clock.nanoTime()-startedNanos;
            if(elapsed>=next) {
                task.run(running);next+=intervalNanos;long now=clock.nanoTime()-startedNanos;
                if(now>=next)next+=((now-next)/intervalNanos+1)*intervalNanos;
            } else {
                long remaining=Math.min(next-elapsed,durationNanos-elapsed);
                clock.sleep(Math.max(1,Math.min(1000,(remaining+999999)/1000000)));
            }
        }
    }
}
