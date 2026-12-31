package com.sonicworks.studio;

import java.io.IOException;
import java.util.Locale;

/** Bounded reclamation between tracks, without relaxing PCM admission checks. */
final class BatchMemory {
    private static final long MIB=1024L*1024;
    record Snapshot(long before,long after,boolean requested){
        String describe(){return String.format(Locale.US,"%.1f -> %.1f MiB available; GC %s",before/(double)MIB,after/(double)MIB,requested?"requested":"not needed");}
    }
    static boolean shouldCollect(long max,long baseline,long available){
        return available<max/2 || (baseline>available && baseline-available>=32*MIB);
    }
    static Snapshot reclaim(long baseline,boolean force)throws IOException{
        AudioEngine.interrupt();
        long before=AudioEngine.availableHeap();
        boolean request=force||shouldCollect(Runtime.getRuntime().maxMemory(),baseline,before);
        if(request)System.gc(); // ART may ignore the request. Recheck real heap, never assume it worked.
        AudioEngine.interrupt();
        return new Snapshot(before,AudioEngine.availableHeap(),request);
    }
    static boolean retryAllowed(Throwable error,int retries,boolean outputStarted){
        return retries==0&&!outputStarted&&error instanceof AudioEngine.MemoryAdmissionException;
    }
}
