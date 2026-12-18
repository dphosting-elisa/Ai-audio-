package com.sonicworks.acrlab;

import android.app.Activity;
import android.content.*;
import android.media.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.sonicworks.studio.acr.AcrAuditionSession;
import com.sonicworks.studio.acr.AcrTransport;
import java.io.*;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Properties;

/** Separate research target: no import/render/export or production master handoff. */
public final class AcrLabActivity extends Activity {
    private HandlerThread thread;
    private Handler worker;
    private volatile boolean foreground, destroyed, admitting;
    // All audio and session operations confined to worker.
    private AcrTransport transport;
    private AcrAuditionSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private boolean focusHeld;
    private int lastFrame=-1;
    private long lastProgress, lastUi;
    private TextView status,clock,measurements;
    private Button play,blind,reset;
    private final Button[] slots=new Button[3];
    private SeekBar seek;
    private boolean dragging, ready;
    private boolean receiverRegistered;
    private final BroadcastReceiver noisy=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){post(()->pauseAndRelease());}
    };
    private interface Command {void run()throws Exception;}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        audio=(AudioManager)getSystemService(AUDIO_SERVICE);
        thread=new HandlerThread("acr-lab-worker");
        thread.start();worker=new Handler(thread.getLooper());
        buildUi();setControls(false);
        IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(noisy,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy,filter);
        receiverRegistered=true;
        worker.post(()->{
            admitting=true;
            try{if(!destroyed)openCapture();}
            catch(Exception|OutOfMemoryError e){if(!destroyed)fail(e);}
            finally{
                admitting=false;
                // Do not carry a cancellation interrupt into the handler's message loop.
                Thread.interrupted();
                if(destroyed)closeAudio();
            }
        });
    }
    private void buildUi(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*getResources().getDisplayMetrics().density);root.setPadding(pad,pad,pad,pad);
        TextView title=new TextView(this);title.setText("SonicWorks • ACR Laboratory");title.setTextSize(24);root.addView(title);
        status=new TextView(this);status.setText("Research only • opening verified capture");root.addView(status);
        TextView notice=new TextView(this);notice.setText("Mastering / dehiss bypassed. Comparison only. Switches pause and flush audio; gapless playback is not certified.");root.addView(notice);
        for(int i=0;i<3;i++){final int slot=i;slots[i]=new Button(this);slots[i].setText(i==0?"Original":i==1?"Valve I":"Hybrid Tape K");slots[i].setOnClickListener(v->post(()->{transport.select(slot);refresh();}));root.addView(slots[i]);}
        clock=new TextView(this);root.addView(clock);seek=new SeekBar(this);root.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){dragging=true;}
            public void onStopTrackingTouch(SeekBar s){int frame=s.getProgress();dragging=false;post(()->{transport.seek(frame);refresh();});}
            public void onProgressChanged(SeekBar s,int p,boolean user){if(user)clock.setText(time(p)+" / "+time(s.getMax()));}
        });
        play=new Button(this);play.setText("Play");play.setOnClickListener(v->post(()->{
            if(transport.state().playing())pauseAndRelease();else if(foreground&&requestFocus()){transport.play();refresh();}
        }));root.addView(play);
        blind=new Button(this);blind.setText("Start blind comparison");blind.setOnClickListener(v->post(()->{
            if(transport.state().blind())transport.reveal();else {pauseAndRelease();transport.beginBlind(new SecureRandom());}refresh();
        }));root.addView(blind);
        reset=new Button(this);reset.setText("Restore named order");reset.setOnClickListener(v->post(()->{pauseAndRelease();transport.resetOrder();refresh();}));root.addView(reset);
        measurements=new TextView(this);root.addView(measurements);
        ScrollView scroll=new ScrollView(this);scroll.addView(root);setContentView(scroll);
    }
    private void setControls(boolean enabled){ready=enabled;for(Button b:slots)b.setEnabled(enabled);play.setEnabled(enabled);blind.setEnabled(enabled);reset.setEnabled(enabled);seek.setEnabled(enabled);}
    private static String time(int frames){int seconds=frames/48000;return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);}
    private void openCapture()throws Exception{
        // Only a developer-prepared, independently verified private capture is accepted.
        // TRUSTED.properties is never generated from COMPLETE.properties by this app.
        Path root=getFilesDir().toPath().resolve("acr-capture");
        Properties trusted=new Properties();
        try(InputStream in=Files.newInputStream(root.resolve("TRUSTED.properties"))){trusted.load(in);}
        if(!"48k-stereo-f64-research-v1".equals(trusted.getProperty("format")))throw new IOException("Unsupported trust manifest");
        int frames=Integer.parseInt(trusted.getProperty("frames"));
        session=AcrAuditionSession.open(root.resolve("source.f64"),root.resolve("run"),frames,
                trusted.getProperty("sourceSha256"),trusted.getProperty("valveSha256"),trusted.getProperty("tapeSha256"));
        if(destroyed){session.close();session=null;return;}
        NativeSink sink=new NativeSink();
        try{transport=new AcrTransport(new SessionSource(session),sink);}catch(RuntimeException|Error e){sink.close();throw e;}
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(NativeSink.ATTR).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(change->{if(change<0){try{pauseAndRelease();}catch(Exception e){fail(e);}}},worker).build();
        if(destroyed)return;
        lastProgress=SystemClock.elapsedRealtime();refresh();worker.post(tick);
    }
    private boolean requestFocus(){
        if(focusHeld)return true;
        focusHeld=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if(!focusHeld)runOnUiThread(()->status.setText("Audio focus unavailable; paused"));
        return focusHeld;
    }
    private void releaseFocus(){if(focusHeld){focusHeld=false;audio.abandonAudioFocusRequest(focus);}}
    private void pauseAndRelease()throws IOException{
        try{if(transport!=null)transport.pause();}finally{releaseFocus();}
        if(transport!=null)refresh();
    }
    private void post(Command c){
        if(worker==null||destroyed)return;
        worker.post(()->{if(destroyed||transport==null)return;try{c.run();}catch(Exception|OutOfMemoryError e){fail(e);}});
    }
    private final Runnable tick=new Runnable(){
        public void run(){
            if(destroyed||transport==null)return;
            try{
                if(!foreground&&transport.state().playing())pauseAndRelease();
                transport.pump();
                AcrTransport.State s=transport.state();long now=SystemClock.elapsedRealtime();
                if(!s.playing()){releaseFocus();lastProgress=now;}
                else if(s.frame()!=lastFrame)lastProgress=now;
                else if(now-lastProgress>3000)throw new IOException("Playback head stalled");
                lastFrame=s.frame();
                if(now-lastUi>=100){refresh();lastUi=now;}
                worker.postDelayed(this,5);
            }catch(Exception|OutOfMemoryError e){fail(e);}
        }
    };
    private static String named(String label){
        return switch(label){case "ORIGINAL"->"Original";case "VALVE_I"->"Valve I — Analogue Valve";case "HYBRID_K"->"Hybrid Tape K";default->label;};
    }
    private void refresh()throws IOException{
        AcrTransport.State s=transport.state();String metrics;
        if(s.blind())metrics="Blind comparison: identities and measurements hidden";
        else {
            AcrAuditionSession.Measurements m=session.measurements();
            metrics=String.format(Locale.ROOT,"Integrated loudness (LUFS)\nOriginal %.3f | I %.3f | K %.3f\nCommon gain %.3f dB\nReference peak estimate, not independent true-peak proof",
                    m.originalLufs(),m.valveLufs(),m.tapeLufs(),session.commonGainDb());
        }
        runOnUiThread(()->{
            if(destroyed)return;if(!ready)setControls(true);
            status.setText("Research only • "+(s.playing()?"Playing":"Paused")+" • 48 kHz stereo");
            String[] names={s.a(),s.b(),s.c()};for(int i=0;i<3;i++){slots[i].setText((i==s.slot()?"▶ ":"")+named(names[i]));}
            play.setText(s.playing()?"Pause":"Play");blind.setText(s.blind()?"Reveal profiles":"Start blind comparison");reset.setEnabled(!s.blind());
            if(!dragging){seek.setMax(s.total());seek.setProgress(s.frame());clock.setText(time(s.frame())+" / "+time(s.total()));}
            measurements.setText(metrics);
        });
    }
    private void fail(Throwable e){
        android.util.Log.e("ACRLab","Research playback/validation stopped",e);closeAudio();
        runOnUiThread(()->{if(!destroyed){setControls(false);status.setText("Validation or playback failed. Close the laboratory and check the research logs.");measurements.setText("");}});
    }
    private void closeAudio(){
        releaseFocus();worker.removeCallbacks(tick);
        try{if(transport!=null)transport.close();else if(session!=null)session.close();}catch(Exception e){android.util.Log.e("ACRLab","Close failed",e);}
        transport=null;session=null;
    }
    @Override protected void onResume(){super.onResume();foreground=true;}
    @Override protected void onPause(){foreground=false;post(()->pauseAndRelease());super.onPause();}
    @Override protected void onDestroy(){
        destroyed=true;foreground=false;
        if(receiverRegistered){unregisterReceiver(noisy);receiverRegistered=false;}
        if(admitting)thread.interrupt();
        worker.post(()->{closeAudio();thread.quitSafely();});
        super.onDestroy();
    }

    private static final class SessionSource implements AcrTransport.Source{
        final AcrAuditionSession s;SessionSource(AcrAuditionSession s){this.s=s;}
        public int frames(){return s.frames();}public int read(int a,int f,float[] o,int n)throws IOException{return s.read(a,f,o,n);}
        public String label(int a){return s.label(a);}public boolean isBlind(){return s.isBlind();}public void beginBlind(java.util.Random r){s.beginBlind(r);}
        public void reveal(){s.reveal();}public void resetOrder(){s.resetOrder();}public void close()throws IOException{s.close();}
    }
    private final class NativeSink implements AcrTransport.Sink {
        static final AudioAttributes ATTR=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        final AudioTrack track;
        private int routeId=-1;
        final AudioRouting.OnRoutingChangedListener routing=r->{
            AudioDeviceInfo device=r.getRoutedDevice();int id=device==null?-1:device.getId();
            if(routeId!=-1&&id!=routeId)try{pauseAndRelease();}catch(Exception e){fail(e);}
            routeId=id;
        };
        NativeSink()throws IOException{
            int minimum=AudioTrack.getMinBufferSize(48000,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_FLOAT);
            if(minimum<=0)throw new IOException("Float stereo playback unsupported");
            track=new AudioTrack.Builder().setAudioAttributes(ATTR)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(minimum,4096*8)).build();
            if(track.getState()!=AudioTrack.STATE_INITIALIZED||track.getSampleRate()!=48000){track.release();throw new IOException("AudioTrack initialization failed");}
            track.addOnRoutingChangedListener(routing,worker);
        }
        public void play(){track.play();}
        public void pause(){track.pause();}
        public long consumed(){return Integer.toUnsignedLong(track.getPlaybackHeadPosition());}
        public void flush()throws IOException{track.flush();if(consumed()!=0)throw new IOException("Playback head did not reset");}
        public int write(float[] samples,int frames)throws IOException{
            int n=track.write(samples,0,frames*2,AudioTrack.WRITE_NON_BLOCKING);
            if(n<0||(n&1)!=0)throw new IOException("AudioTrack write error "+n);return n/2;
        }
        public void close(){track.removeOnRoutingChangedListener(routing);try{track.pause();track.flush();}finally{track.release();}}
    }
}
