package com.sonicworks.studio;

import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;

/** Lightweight per-job sampler. Main handler polls only while a job is active.
 * Visibility transitions also sample immediately. No privileged CPU access.
 */
final class RestorationExecutionMonitor implements AutoCloseable {
    private final Handler main;
    private final PowerManager power;
    private final RestorationExecutionConditions conditions=new RestorationExecutionConditions();
    private boolean closed,unavailable;
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            synchronized(RestorationExecutionMonitor.this){
                if(closed)return;
                sample();
                main.postDelayed(this,2000);
            }
        }
    };
    RestorationExecutionMonitor(Handler main,PowerManager power){this.main=main;this.power=power;}
    synchronized void start(){sample();main.postDelayed(tick,2000);}
    synchronized void sample(){
        if(closed||unavailable)return;
        try{
            conditions.sample(SystemClock.elapsedRealtime(),RestorationProcessingService.studioVisible(),
                power.isInteractive(),power.isPowerSaveMode(),power.getCurrentThermalStatus());
        }catch(RuntimeException e){unavailable=true;}
    }
    synchronized String report(){
        sample();
        return unavailable?"Observed execution conditions unavailable (OS query failed).":conditions.report();
    }
    @Override public synchronized void close(){
        if(closed)return;sample();closed=true;main.removeCallbacks(tick);
    }
}
