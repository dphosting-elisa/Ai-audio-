package com.sonicworks.studio;

import java.util.Locale;

/** Observed state dwell times, not a CPU frequency/scheduling measurement.
 * Time between observations belongs to the previous observed state.
 */
final class RestorationExecutionConditions {
    private long last=-1,visibleMs,hiddenMs,screenOffMs,powerSaveMs;
    private boolean visible,interactive,powerSave;
    private int maxThermal=-1,samples,visibilityChanges,screenChanges;
    synchronized void sample(long now,boolean nextVisible,boolean nextInteractive,boolean nextPowerSave,int thermal){
        if(last>=0){
            long dt=Math.max(0,now-last);
            if(!interactive)screenOffMs+=dt;
            else if(visible)visibleMs+=dt;
            else hiddenMs+=dt;
            if(powerSave)powerSaveMs+=dt;
            if(visible!=nextVisible)visibilityChanges++;
            if(interactive!=nextInteractive)screenChanges++;
        }
        last=Math.max(last,now);visible=nextVisible;interactive=nextInteractive;powerSave=nextPowerSave;
        if(thermal>=0&&thermal<=6)maxThermal=Math.max(maxThermal,thermal);
        samples++;
    }
    synchronized String report(){
        return String.format(Locale.US,
            "Observed execution conditions (sampled estimates): visible + interactive %.2f s; hidden + interactive %.2f s; noninteractive %.2f s; power saver %.2f s (overlapping); visibility changes %d; interactive changes %d; samples %d; highest sampled OS thermal %s. Not CPU frequency or core placement.",
            visibleMs/1000.0,hiddenMs/1000.0,screenOffMs/1000.0,powerSaveMs/1000.0,visibilityChanges,screenChanges,samples,
            switch(maxThermal){case 0->"none";case 1->"light";case 2->"moderate";case 3->"severe";case 4->"critical";case 5->"emergency";case 6->"shutdown";default->"unavailable";});
    }
}
