package com.sonicworks.studio;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.function.LongSupplier;

/** Opt-in worker-local timing. Inclusive nested stages are not additive.
 * No per-bin timing, no audio state, no networking. Disabled outside a trace.
 */
final class RestorationTrace implements AutoCloseable {
    private static final ThreadLocal<RestorationTrace> ACTIVE=new ThreadLocal<>();
    private final LongSupplier cpuClock;
    private final LinkedHashMap<String,Reading> readings=new LinkedHashMap<>();
    private boolean closed;
    private static final class Reading {long wall,cpu;int calls;boolean cpuUnavailable;}
    interface Span extends AutoCloseable {@Override void close();}
    private static final Span NOOP=()->{};
    private RestorationTrace(LongSupplier clock){cpuClock=clock;}
    static RestorationTrace begin(LongSupplier clock){
        if(clock==null||ACTIVE.get()!=null)throw new IllegalStateException("Invalid or nested restoration trace");
        RestorationTrace t=new RestorationTrace(clock);ACTIVE.set(t);return t;
    }
    static Span span(String label){
        RestorationTrace t=ACTIVE.get();if(t==null)return NOOP;
        long wall=System.nanoTime(),cpu=t.cpuClock.getAsLong();
        return new Span(){boolean done;
            public void close(){
                if(done||t.closed)return;done=true;
                long endCpu=t.cpuClock.getAsLong(),endWall=System.nanoTime();
                Reading r=t.readings.computeIfAbsent(label,k->new Reading());
                r.calls++;r.wall+=Math.max(0,endWall-wall);
                if(cpu<0||endCpu<cpu)r.cpuUnavailable=true;else r.cpu+=endCpu-cpu;
            }
        };
    }
    String report(){
        StringBuilder b=new StringBuilder("RESTORATION SUBSTAGE TIMING (inclusive; nested rows are not additive)");
        for(var e:readings.entrySet()){
            Reading r=e.getValue();
            b.append(String.format(Locale.US,"\n%s: wall %.3f s; worker CPU %s; calls %d",
                e.getKey(),r.wall/1e9,r.cpuUnavailable?"unavailable":String.format(Locale.US,"%.3f s",r.cpu/1e9),r.calls));
        }
        return b.toString();
    }
    @Override public void close(){if(closed)return;if(ACTIVE.get()!=this)throw new IllegalStateException("Trace closed on wrong worker");closed=true;ACTIVE.remove();}
}
