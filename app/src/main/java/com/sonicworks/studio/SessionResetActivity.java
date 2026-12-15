package com.sonicworks.studio;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Private foreground handoff. Never kills a supplied PID or another app's process. */
public final class SessionResetActivity extends Activity {
    static final String HANDOFF="studio.reset.handoff",LIFETIME="studio.reset.lifetime",RECEIVER="studio.reset.receiver",OPEN_PICKER="studio.reset.openPicker";
    static final int READY=917;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private IBinder oldLifetime;
    private ResultReceiver receiver;
    private boolean openPicker,armed,dead,resumed,launched,timedOut;
    private TextView status;
    private Button fallback;
    private final IBinder.DeathRecipient death=()->handler.post(()->{dead=true;launchIfReady();});
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);layout.setGravity(Gravity.CENTER);
        int pad=(int)(24*getResources().getDisplayMetrics().density);layout.setPadding(pad,pad,pad,pad);
        layout.setBackgroundColor(0xff0d1117);
        status=new TextView(this);status.setTextColor(0xffedf4f7);status.setTextSize(19);
        status.setText("Starting a fresh SonicWorks Studio session…\nSaved projects and exported files remain intact.");
        layout.addView(status,new LinearLayout.LayoutParams(-1,-2));
        fallback=new Button(this);fallback.setText("Return to Studio");fallback.setEnabled(false);
        fallback.setOnClickListener(v->{if(dead)launchIfReady();else finishAndRemoveTask();});
        layout.addView(fallback,new LinearLayout.LayoutParams(-1,-2));setContentView(layout);
        Bundle handoff=getIntent().getBundleExtra(HANDOFF);
        if(handoff!=null){oldLifetime=handoff.getBinder(LIFETIME);receiver=handoff.getParcelable(RECEIVER);openPicker=handoff.getBoolean(OPEN_PICKER,false);}
        if(oldLifetime==null||receiver==null){fail("Fresh-session request unavailable. Return to Studio and try again.");}
    }
    @Override protected void onResume(){
        super.onResume();resumed=true;
        if(dead){launchIfReady();return;}
        if(armed||timedOut)return;
        armed=true;
        try{oldLifetime.linkToDeath(death,0);}
        catch(RemoteException gone){dead=true;launchIfReady();return;}
        receiver.send(READY,null);
        handler.postDelayed(()->{
            if(!dead&&!launched)fail("The previous Studio process did not exit. Return to Studio, or force stop SonicWorks in Android settings and reopen.");
        },15000);
    }
    @Override protected void onPause(){resumed=false;super.onPause();}
    private void fail(String message){timedOut=true;status.setText(message);fallback.setEnabled(true);}
    private void launchIfReady(){
        if(!dead||!resumed||launched||isFinishing())return;
        launched=true;
        status.setText("Previous Studio process closed. Opening a fresh session…");
        try{
            Intent next=new Intent(this,MainActivity.class);
            next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
            next.putExtra(OPEN_PICKER,openPicker);
            startActivity(next);finishAndRemoveTask();
        }catch(RuntimeException failed){
            launched=false;fail("Old process closed, but Studio could not reopen automatically. Tap Return to Studio or launch SonicWorks from your home screen.");
        }
    }
    @Override public void onBackPressed(){if(timedOut||dead)super.onBackPressed();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);if(oldLifetime!=null&&armed)try{oldLifetime.unlinkToDeath(death,0);}catch(Exception ignored){}super.onDestroy();}
}
