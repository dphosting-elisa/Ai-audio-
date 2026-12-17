package com.sonicworks.studio;

import android.content.Context;
import android.os.Debug;
import android.os.PowerManager;
import android.os.SystemClock;
import java.util.Locale;

/** Local stage-boundary diagnostics only. No polling, networking, permissions or DSP changes.
 * Thermal status is the OS category, not a temperature. Heap is Java heap, not total RAM.
 * Thread CPU excludes other workers and native processes; CPU/wall is not device utilization.
 */
final class RestorationPerformance {
    private record Snapshot(long wall,long cpu,long used,long max,int thermal,long gcCount,long gcTime){}
    private final Context context;
    private final Snapshot start;
    private RestorationPerformance(Context context){this.context=context;start=snapshot(context);}
    static RestorationPerformance begin(Context context){return new RestorationPerformance(context);}
    private static long runtimeStat(String name){
        try{String value=Debug.getRuntimeStat(name);return value==null?-1:Long.parseLong(value);}
        catch(RuntimeException e){return -1;}
    }
    private static Snapshot snapshot(Context context){
        int thermal=-1;
        try{
            PowerManager pm=(PowerManager)context.getSystemService(Context.POWER_SERVICE);
            if(pm!=null)thermal=pm.getCurrentThermalStatus();
        }catch(RuntimeException ignored){}
        Runtime r=Runtime.getRuntime();
        return new Snapshot(SystemClock.elapsedRealtimeNanos(),Debug.threadCpuTimeNanos(),r.totalMemory()-r.freeMemory(),r.maxMemory(),thermal,runtimeStat("art.gc.gc-count"),runtimeStat("art.gc.gc-time"));
    }
    String finish(String stage){
        Snapshot end=snapshot(context);
        double wall=Math.max(0,end.wall-start.wall)/1e9;
        String cpu=start.cpu<0||end.cpu<start.cpu?"unavailable":String.format(Locale.US,"%.2f s",(end.cpu-start.cpu)/1e9);
        String gc=start.gcCount<0||start.gcTime<0||end.gcCount<start.gcCount||end.gcTime<start.gcTime?
                "ART process GC unavailable.":String.format(Locale.US,"ART process GC delta %d collections, %d ms (not pause time).",end.gcCount-start.gcCount,end.gcTime-start.gcTime);
        return String.format(Locale.US,"%s: wall %.2f s; worker CPU %s; Java heap used %.1f → %.1f MiB (max %.1f MiB); OS thermal %s → %s.",
                stage,wall,cpu,start.used/1048576.0,end.used/1048576.0,end.max/1048576.0,thermalLabel(start.thermal),thermalLabel(end.thermal))+" "+gc;
    }
    static String thermalLabel(int status){
        return switch(status){
            case 0 -> "none";case 1 -> "light";case 2 -> "moderate";case 3 -> "severe";
            case 4 -> "critical";case 5 -> "emergency";case 6 -> "shutdown";
            default -> "unavailable";
        };
    }
}
