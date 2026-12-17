package com.sonicworks.studio;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Foreground execution for user-initiated restoration and mastering.
 * Same process, one job, no automatic restart and no persistent audio.
 * The existing Activity still owns the session and cancels on destruction.
 */
public final class RestorationProcessingService extends Service {
    private static final String CHANNEL="sonicworks_processing",START="com.sonicworks.studio.RESTORE_START",
            CANCEL="com.sonicworks.studio.RESTORE_CANCEL",TOKEN="job";
    private static final int NOTICE=4819;
    private static final long JOB_LIMIT_MS=30*60*1000L;
    private record Job(String title,Runnable work,Runnable cancel,Consumer<Throwable> rejected){}
    private static final RestorationJobSlot<Job> SLOT=new RestorationJobSlot<>();
    private static final ThreadLocal<RestorationJobCompletion> COMPLETION=new ThreadLocal<>();
    private static final ThreadLocal<RestorationExecutionMonitor> EXECUTION=new ThreadLocal<>();
    private static volatile boolean visible;
    // Main-thread only reference; never holds an Activity or audio.
    private static RestorationExecutionMonitor visibleMonitor;
    static boolean studioVisible(){return visible;}
    static void setStudioVisible(boolean value){
        visible=value;
        if(visibleMonitor!=null)visibleMonitor.sample();
    }
    static String executionReport(){
        var monitor=EXECUTION.get();
        return monitor==null?"Observed execution conditions unavailable.":monitor.report();
    }

    /** Worker supplies one terminal UI action, delivered only after slot/power cleanup. */
    static void completeOnMain(Runnable action){
        var completion=COMPLETION.get();
        if(completion==null)throw new IllegalStateException("No active foreground restoration worker");
        completion.set(action);
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private RestorationJobSlot.Ticket<Job> active;
    private PowerManager.WakeLock wake;
    private RestorationExecutionMonitor executionMonitor;
    private int activeStart;
    private boolean destroyed;
    private final Runnable limit=()->{if(active!=null)active.value().cancel().run();};

    /** Called from a visible Activity in response to a user action. */
    static void submit(Context context,String title,Runnable work,Runnable cancel,Consumer<Throwable> rejected){
        if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("Start restoration from the UI");
        RestorationJobSlot.Ticket<Job> t=null;
        try{
            t=SLOT.reserve(new Job(title,work,cancel,rejected));
            Intent i=new Intent(context,RestorationProcessingService.class).setAction(START).putExtra(TOKEN,t.id());
            if(context.startForegroundService(i)==null)throw new IllegalStateException("Processing service unavailable");
        }catch(RuntimeException e){
            if(t!=null)SLOT.release(t.id());
            rejected.accept(e);
        }
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null){if(active==null)stopSelf(startId);return START_NOT_STICKY;}
        // Every delivered start ID counts, including stale notification actions.
        // Otherwise stopSelf(oldId) may leave an idle service running.
        if(active!=null)activeStart=startId;
        long id=intent.getLongExtra(TOKEN,-1);
        if(CANCEL.equals(intent.getAction())){
            if(active!=null&&active.id()==id){
                activeStart=startId;active.value().cancel().run();
            }else if(active==null){
                var pending=SLOT.find(id);
                if(pending!=null)pending.value().cancel().run();
                else stopSelf(startId);
            }
            return START_NOT_STICKY;
        }
        if(!START.equals(intent.getAction())){if(active==null)stopSelf(startId);return START_NOT_STICKY;}
        if(active!=null){activeStart=startId;return START_NOT_STICKY;}
        var t=SLOT.claim(id);
        if(t==null){stopSelf(startId);return START_NOT_STICKY;}
        active=t;activeStart=startId;
        try{
            // SDK 34 local-file-processing type. Upgrade to mediaProcessing with
            // the planned SDK migration; no network access or playback type.
            startForeground(NOTICE,notification(t),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
            if(pm==null)throw new IllegalStateException("Power manager unavailable");
            wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"SonicWorks:Restoration");
            wake.setReferenceCounted(false);wake.acquire(JOB_LIMIT_MS);
            main.postDelayed(limit,JOB_LIMIT_MS);
            var monitor=new RestorationExecutionMonitor(main,pm);
            executionMonitor=monitor;visibleMonitor=monitor;monitor.start();
            executor.execute(()->{
                Throwable problem=null;
                var completion=new RestorationJobCompletion();
                COMPLETION.set(completion);EXECUTION.set(monitor);
                try{t.value().work().run();}catch(Throwable e){problem=e;}
                finally{COMPLETION.remove();EXECUTION.remove();}
                final Throwable failed=problem;
                main.post(()->{
                    // Finish before the dialog enables another operation. Both
                    // actions run in the same main-thread dispatch.
                    finish(t);
                    if(failed!=null)t.value().rejected().accept(failed);
                    else if(!completion.deliver())t.value().rejected().accept(
                        new IllegalStateException("Processing returned without a terminal result"));
                });
            });
        }catch(RuntimeException e){
            finish(t);t.value().rejected().accept(e);
        }
        return START_NOT_STICKY;
    }
    private Notification notification(RestorationJobSlot.Ticket<Job> t){
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(nm==null)throw new IllegalStateException("Notification manager unavailable");
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Audio processing",NotificationManager.IMPORTANCE_LOW));
        Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent resume=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Intent cancel=new Intent(this,RestorationProcessingService.class).setAction(CANCEL).putExtra(TOKEN,t.id());
        // Unique data URI prevents a stale notification from updating a later job's token.
        cancel.setData(android.net.Uri.parse("sonicworks://processing/"+t.id()));
        PendingIntent stop=PendingIntent.getService(this,0,cancel,PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("SonicWorks Studio").setContentText(t.value().title())
                .setContentIntent(resume).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .setProgress(0,0,true).addAction(new Notification.Action.Builder(null,"Cancel",stop).build()).build();
    }
    private void releasePower(){
        main.removeCallbacks(limit);
        if(executionMonitor!=null){
            if(visibleMonitor==executionMonitor)visibleMonitor=null;
            executionMonitor.close();executionMonitor=null;
        }
        if(wake!=null){
            try{if(wake.isHeld())wake.release();}
            catch(RuntimeException ignored){/* The bounded OS timeout may have released it. */}
            finally{wake=null;}
        }
    }
    private void finish(RestorationJobSlot.Ticket<Job> t){
        SLOT.release(t.id());
        if(active!=t)return;
        active=null;releasePower();
        if(!destroyed){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf(activeStart);}
    }
    @Override public void onTaskRemoved(Intent rootIntent){
        if(active!=null)active.value().cancel().run();
        super.onTaskRemoved(rootIntent);
    }
    @Override public void onDestroy(){
        destroyed=true;
        if(active!=null)active.value().cancel().run();
        releasePower();
        // Allow a queued cancelled task to enter its normal cleanup path. No UI join.
        executor.shutdown();
        super.onDestroy();
    }
}
