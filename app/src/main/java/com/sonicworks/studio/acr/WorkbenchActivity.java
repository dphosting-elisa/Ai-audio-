package com.sonicworks.studio.acr;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.media.*;
import android.os.*;
import android.util.AtomicFile;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;

public final class WorkbenchActivity extends Activity {
    private static final int PICK=42, EXPORT=43;
    private HandlerThread thread;
    private Handler worker;
    private volatile boolean foreground,destroyed,busy,cancelled,deviceGate;
    private boolean ready,dragging,receiverRegistered,blindUi;
    private Uri pendingSelection,sourceUri,pendingDestination;
    private boolean exportValve,exportPending;
    private WorkbenchIo.Imported imported;
    private String valveHash,tapeHash,auditionReport="";
    private Button exportI,exportK;
    private Path work;
    private static boolean staleCleaned;
    private AcrAuditionSession session;
    private AcrTransport transport;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private boolean focusHeld;
    private long lastProgress,lastUi;
    private int lastFrame=-1;
    private String current="",lastReport="",gateReport="";
    private TextView status,clock,metrics,report,notice;
    private Button validate,pick,synthetic,cancel,copy,close,play,blind,reset;
    private final Button[] slots=new Button[3];
    private SeekBar seek;
    private final BroadcastReceiver noisy=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){post(()->pauseAndRelease());}
    };
    private interface Job {void run()throws Exception;}
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private TextView text(LinearLayout root,String value,int size){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setPadding(0,dp(4),0,dp(4));root.addView(t);return t;
    }
    private Button button(LinearLayout root,String label,Runnable r){
        Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setOnClickListener(v->r.run());root.addView(b);return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        work=getCacheDir().toPath().resolve("acr-workbench-private-"+UUID.randomUUID());
        audio=(AudioManager)getSystemService(AUDIO_SERVICE);
        thread=new HandlerThread("acr-workbench-worker");thread.start();worker=new Handler(thread.getLooper());
        buildUi();
        IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(noisy,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy,filter);
        receiverRegistered=true;
        controls();
    }
    private void buildUi(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20),dp(16),dp(20),dp(24));ScrollView scroll=new ScrollView(this);scroll.addView(root);setContentView(scroll);
        text(root,"ACR Workbench",22);
        text(root,"SonicWorks • Offline research only",14);
        status=text(root,"Run device checks before listening.",17);
        validate=button(root,"Run device checks",()->{deviceGate=false;gateReport="";begin(this::validateDevice);});
        pick=button(root,"Choose your WAV recording",this::choose);
        synthetic=button(root,"Test playback (synthetic signal)",()->begin(this::prepareSynthetic));
        cancel=button(root,"Cancel processing",this::requestCancel);
        close=button(root,"Close audition",()->post(()->{closeAndClean();ui(()->{ready=false;status.setText("Ready to choose another WAV");controls();});}));
        notice=text(root,"48 kHz stereo PCM16 or PCM24 WAV, 0.4–274.96 seconds. Offline experimental comparison only. No mastering, restoration or dehiss.",13);
        for(int i=0;i<3;i++){final int slot=i;slots[i]=button(root,i==0?"Original":i==1?"Valve I":"Hybrid Tape K",()->post(()->{transport.select(slot);refresh();}));}
        clock=text(root,"00:00 / 00:00",15);
        seek=new SeekBar(this);root.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){dragging=true;}
            public void onStopTrackingTouch(SeekBar s){int f=s.getProgress();dragging=false;post(()->{transport.seek(f);refresh();});}
            public void onProgressChanged(SeekBar s,int p,boolean user){if(user)clock.setText(time(p)+" / "+time(s.getMax()));}
        });
        play=button(root,"Play",()->post(()->{if(transport.state().playing())pauseAndRelease();else if(foreground&&requestFocus()){lastProgress=SystemClock.elapsedRealtime();transport.play();refresh();}}));
        blind=button(root,"Start blind comparison",()->post(()->{if(transport.state().blind())transport.reveal();else{pauseAndRelease();transport.beginBlind(new SecureRandom());}refresh();}));
        reset=button(root,"Restore named order",()->post(()->{pauseAndRelease();transport.resetOrder();refresh();}));
        metrics=text(root,"",14);
        exportI=button(root,"Export Valve I • 24-bit WAV",()->chooseExport(true));
        exportK=button(root,"Export Hybrid Tape K • 24-bit WAV",()->chooseExport(false));
        copy=button(root,"Copy validation report",()->{
            ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ACR lab report",lastReport));
            Toast.makeText(this,"Report copied",Toast.LENGTH_SHORT).show();
        });
        report=text(root,"",12);report.setTextIsSelectable(true);
    }
    private void ui(Runnable r){runOnUiThread(()->{if(!destroyed)r.run();});}
    private void controls(){
        validate.setEnabled(!busy&&!ready);pick.setEnabled(deviceGate&&!busy&&!ready);
        synthetic.setEnabled(deviceGate&&!busy&&!ready);
        exportI.setEnabled(ready&&!busy&&!blindUi&&!exportPending);exportK.setEnabled(ready&&!busy&&!blindUi&&!exportPending);
        exportI.setVisibility(ready&&!blindUi?View.VISIBLE:View.GONE);exportK.setVisibility(ready&&!blindUi?View.VISIBLE:View.GONE);
        cancel.setEnabled(busy&&!cancelled);close.setEnabled(ready&&!busy);
        for(Button b:slots)b.setEnabled(ready&&!busy);
        seek.setEnabled(ready&&!busy);play.setEnabled(ready&&!busy);blind.setEnabled(ready&&!busy);reset.setEnabled(ready&&!busy&&!blindUi);
        copy.setEnabled(!busy&&!lastReport.isEmpty());
        validate.setVisibility(ready?View.GONE:View.VISIBLE);
        pick.setVisibility(ready||!deviceGate?View.GONE:View.VISIBLE);
        synthetic.setVisibility(ready||!deviceGate?View.GONE:View.VISIBLE);
        cancel.setVisibility(busy?View.VISIBLE:View.GONE);
        close.setVisibility(ready?View.VISIBLE:View.GONE);
        notice.setVisibility(ready?View.GONE:View.VISIBLE);
        for(Button b:slots)b.setVisibility(ready?View.VISIBLE:View.GONE);
        for(View v:new View[]{clock,seek,play,blind,reset,metrics})v.setVisibility(ready?View.VISIBLE:View.GONE);
        if(busy)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void status(String s){ui(()->status.setText(s));}
    private void progress(String s){if(!cancelled)status(s);}
    private void choose(){
        if(!deviceGate||busy||ready)return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i,PICK);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK&&result==RESULT_OK&&data!=null){pendingSelection=data.getData();}
        if(request==EXPORT){exportPending=false;if(result==RESULT_OK&&data!=null)pendingDestination=data.getData();}
    }
    private void begin(Job job){
        if(busy||ready||destroyed)return;
        final boolean checking=!deviceGate;
        busy=true;cancelled=false;lastReport="";report.setText("");controls();
        worker.post(()->{
            try{
                if(cancelled||!foreground)throw new InterruptedIOException("Cancelled");
                job.run();
                if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
            }catch(Exception|OutOfMemoryError e){
                boolean stopped=cancelled||e instanceof InterruptedIOException;
                if(checking){deviceGate=false;gateReport="";}
                Thread.interrupted();
                if(transport==null)try{WorkbenchIo.remove(work);}catch(IOException cleanup){e.addSuppressed(cleanup);}
                else try{closeAndClean();}catch(Exception cleanup){e.addSuppressed(cleanup);}
                android.util.Log.e("ACRWorkbench","Research task stopped",e);
                publish(metadata()+"result="+(stopped?"CANCELLED":"FAIL")+"\nreason="+e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage())+"\nproductionApproved=false\n");
                ui(()->{ready=false;metrics.setText("");status.setText(stopped?"Cancelled":"Stopped: "+String.valueOf(e.getMessage()));});
            }finally{
                Thread.interrupted();
                busy=false;ui(this::controls);
            }
        });
    }
    private void requestCancel(){
        if(!busy)return;
        cancelled=true;thread.interrupt();status.setText("Cancelling…");controls();
    }
    private void publish(String detail){
        // Small private report; no raw audio or source path.
        FileOutputStream out=null;
        AtomicFile file=new AtomicFile(new File(getFilesDir(),"lab-report.txt"));
        try{out=file.startWrite();out.write(detail.getBytes(StandardCharsets.UTF_8));file.finishWrite(out);}
        catch(IOException e){if(out!=null)file.failWrite(out);android.util.Log.e("ACRWorkbench","Report save failed",e);}
        ui(()->{lastReport=detail;report.setText(detail);controls();});
    }
    private String metadata(){
        return "SonicWorks ACR Workbench 0.1\nmanufacturer="+Build.MANUFACTURER+"\nmodel="+Build.MODEL+"\nandroid="+Build.VERSION.RELEASE+"\nsdk="+Build.VERSION.SDK_INT
            +"\nvm="+System.getProperty("java.vm.name")+"\narch="+System.getProperty("os.arch")+"\nphysicalDeviceAttested=false\n";
    }
    private void check()throws InterruptedIOException{if(cancelled||Thread.currentThread().isInterrupted()||!foreground)throw new InterruptedIOException("Cancelled");}
    private static synchronized void clearPreviousProcess(Path cache)throws IOException{
        if(staleCleaned)return;
        try(DirectoryStream<Path> entries=Files.newDirectoryStream(cache,"acr-workbench-private-*")){
            for(Path p:entries)WorkbenchIo.remove(p);
        }
        staleCleaned=true;
    }
    private void newWork()throws IOException {clearPreviousProcess(work.getParent());WorkbenchIo.remove(work);Files.createDirectory(work);}
    private void validateDevice()throws Exception {
        deviceGate=false;newWork();
        if(Runtime.getRuntime().maxMemory()<256L*1024*1024)throw new IOException("At least 256 MiB app heap required");
        prepareFixture(true);
    }
    private void prepareSynthetic()throws Exception{
        if(!deviceGate)throw new IOException("Complete device checks first");
        newWork();prepareFixture(false);
    }
    private void prepareFixture(boolean gate)throws Exception{
        Path fixture=work.resolve("fixture.wav");progress("Generating synthetic device check…");
        WorkbenchFixtures.generate(fixture);
        try(InputStream in=Files.newInputStream(fixture)){imported=WorkbenchIo.importWav(in,work);}
        Files.delete(fixture);sourceUri=null;
        renderPair(true);
        if(gate){deviceGate=true;gateReport=metadata()+"deviceChecks=PASS\nsyntheticAnchorHashes=PASS\n";}
        admit("Synthetic device check",true);
    }
    private void prepareSong(Uri uri)throws Exception{
        if(!deviceGate)throw new IOException("Complete device checks first");
        newWork();progress("Importing PCM WAV without conversion…");
        try(InputStream in=getContentResolver().openInputStream(uri)){
            if(in==null)throw new IOException("Source unavailable");imported=WorkbenchIo.importWav(in,work);
        }
        sourceUri=uri;renderPair(false);admit("Your recording",false);
    }
    private void renderPair(boolean anchor)throws Exception{
        check();Path source=work.resolve("source.f64"),run=work.resolve("run");
        progress("Rendering protected Valve I and Hybrid Tape K…");
        AcrArtHarness.render(source,run,48000,2,imported.frames(),imported.f64Sha(),false);
        valveHash=AcrArtHarness.scan(run.resolve("valve.f64"),imported.frames(),anchor?WorkbenchFixtures.VALVE:null);
        tapeHash=AcrArtHarness.scan(run.resolve("tape.f64"),imported.frames(),anchor?WorkbenchFixtures.TAPE:null);
        if(anchor)AcrArtHarness.scan(source,imported.frames(),WorkbenchFixtures.SOURCE);
        check();
        Properties p=new Properties();try(InputStream in=Files.newInputStream(run.resolve("COMPLETE.properties"))){p.load(in);}
        StringBuilder detail=new StringBuilder(metadata()).append("scope=").append(anchor?"pinned synthetic Java anchors":"unrestricted WAV capture integrity; not independent Python parity").append('\n');
        detail.append("import.bits=").append(imported.bits()).append("\nimport.wavSha256=").append(imported.wavSha()).append("\n");
        for(String key:new TreeSet<>(p.stringPropertyNames()))detail.append(key).append('=').append(p.getProperty(key)).append('\n');
        auditionReport=detail.append("captureIntegrity=PASS\nsourceSnapshotUnchanged=true\n").append("syntheticAnchorHashes=").append(anchor?"PASS":"not-applicable").append("\n").toString();
    }
    private void admit(String label,boolean anchor)throws Exception{
        check();progress("Checking matched loudness and playback safety…");
        // On arbitrary files, hashes are fresh capture scans, not independently pinned Python oracles.
        session=AcrAuditionSession.open(work.resolve("source.f64"),work.resolve("run"),imported.frames(),imported.f64Sha(),valveHash,tapeHash);
        try{
            check();NativeSink sink=new NativeSink();
            try{transport=new AcrTransport(new SessionSource(session),sink);}catch(RuntimeException|Error e){sink.close();throw e;}
            focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(NativeSink.ATTR)
                .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(change->{if(change<0)try{pauseAndRelease();}catch(Exception e){fail(e);}},worker).build();
            check();current=label;
            var m=session.measurements();
            auditionReport=gateReport+"\n--- Audition ---\n"+auditionReport+"auditionAdmission=PASS\noriginalLufs="+m.originalLufs()+"\nvalveLufs="+m.valveLufs()+"\ntapeLufs="+m.tapeLufs()
                +"\noriginalPeakEstimateDb="+m.originalPeakDb()+"\nvalvePeakEstimateDb="+m.valvePeakDb()+"\ntapePeakEstimateDb="+m.tapePeakDb()+"\nproductionApproved=false\n";
            publish(auditionReport);
            lastProgress=SystemClock.elapsedRealtime();refresh();worker.post(tick);
        }catch(Exception|OutOfMemoryError e){closeAudio();throw e;}
    }
    private void chooseExport(boolean valve){
        if(!ready||busy||blindUi||exportPending)return;
        exportValve=valve;exportPending=true;controls();
        post(()->{pauseAndRelease();ui(()->{
            if(!foreground||destroyed){exportPending=false;controls();return;}
            Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("audio/wav").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_TITLE,"SonicWorks_"+(valve?"Valve_I":"Hybrid_Tape_K")+"_"+System.currentTimeMillis()+".wav");
            try{startActivityForResult(i,EXPORT);}catch(ActivityNotFoundException e){exportPending=false;controls();status.setText("No document picker available");}
        });});
    }
    private static boolean aliases(Uri a,Uri b){
        if(a==null||b==null)return false;
        if(a.equals(b))return true;
        if(!Objects.equals(a.getAuthority(),b.getAuthority()))return false;
        try{return android.provider.DocumentsContract.getDocumentId(a).equals(android.provider.DocumentsContract.getDocumentId(b));}
        catch(IllegalArgumentException e){return false;}
    }
    private void beginExport(Uri destination){
        if(busy||!ready||blindUi||destroyed)return;
        final boolean valve=exportValve;busy=true;cancelled=false;controls();
        worker.post(()->{
            Path staged=work.resolve("export.wav");
            boolean externalWrite=false;
            try{
                check();if(session==null||session.isBlind())throw new IOException("Reveal profiles first");
                if(aliases(sourceUri,destination))throw new IOException("Refusing to write the original source");
                pauseAndRelease();
                AcrArtHarness.scan(work.resolve("source.f64"),imported.frames(),imported.f64Sha());
                var m=session.measurements();String expected=valve?valveHash:tapeHash;
                progress("Writing and checking 24-bit WAV…");
                var proof=WorkbenchIo.export24(work.resolve("run").resolve(valve?"valve.f64":"tape.f64"),expected,imported.frames(),staged,
                    valve?m.valveLufs():m.tapeLufs(),valve?m.valvePeakDb():m.tapePeakDb());
                check();long bytes=Files.size(staged);
                // ACTION_CREATE_DOCUMENT supplies a new provider document. Never write a picked source URI.
                externalWrite=true;
                try(InputStream in=Files.newInputStream(staged);OutputStream out=getContentResolver().openOutputStream(destination,"w")){
                    if(out==null)throw new IOException("Destination unavailable");WorkbenchIo.copy(in,out,bytes);
                }
                check();
                try(InputStream in=getContentResolver().openInputStream(destination)){
                    if(in==null||!WorkbenchIo.hash(in,bytes).equals(proof.sha()))throw new IOException("Destination read-back mismatch");
                }
                AcrArtHarness.scan(work.resolve("source.f64"),imported.frames(),imported.f64Sha());
                check();publish(auditionReport+"\n--- Export ---\nexport.profile="+(valve?"VALVE_I":"HYBRID_K")+"\nexport.f64Sha256="+expected+"\n"+proof.report()+"export.destinationReadback=PASS\nexportVerification=PASS\nproductionApproved=false\n");
                status("24-bit WAV saved and verified");
            }catch(Exception|OutOfMemoryError e){
                Thread.interrupted();
                publish(auditionReport+"\nexportVerification=FAIL\nreason="+e.getClass().getSimpleName()+": "+e.getMessage()+"\nproductionApproved=false\n");
                status("Export stopped"+(externalWrite?"; incomplete destination may remain":"; no audio written"));
            }finally{
                Thread.interrupted();try{Files.deleteIfExists(staged);}catch(IOException e){android.util.Log.e("ACRWorkbench","Export scratch cleanup failed",e);}
                busy=false;ui(this::controls);
            }
        });
    }
    private void post(Job job){
        if(worker==null||destroyed)return;
        worker.post(()->{if(destroyed||transport==null)return;try{job.run();}catch(Exception|OutOfMemoryError e){fail(e);}});
    }
    private boolean requestFocus(){
        if(focusHeld)return true;
        focusHeld=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if(!focusHeld)status("Audio focus unavailable; paused");return focusHeld;
    }
    private void releaseFocus(){if(focusHeld){focusHeld=false;audio.abandonAudioFocusRequest(focus);}}
    private void pauseAndRelease()throws IOException{
        try{if(transport!=null)transport.pause();}finally{releaseFocus();}
        if(transport!=null)refresh();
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
                if(!busy&&now-lastUi>=100){refresh();lastUi=now;}
                worker.postDelayed(this,5);
            }catch(Exception|OutOfMemoryError e){fail(e);}
        }
    };
    private static String time(int frames){int seconds=frames/48000;return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);}
    private static String name(String label){return switch(label){case "ORIGINAL"->"Original";case "VALVE_I"->"Valve I — Analogue Valve";case "HYBRID_K"->"Hybrid Tape K";default->label;};}
    private void refresh()throws IOException{
        AcrTransport.State s=transport.state();String summary;
        if(s.blind())summary="Blind comparison: identities and measurements hidden";
        else{var m=session.measurements();summary=String.format(Locale.ROOT,
            "Matched loudness (LUFS)\nOriginal %.3f | I %.3f | K %.3f\nCommon gain %.3f dB\nReference peak estimates; not certified true peak",
            m.originalLufs(),m.valveLufs(),m.tapeLufs(),session.commonGainDb());}
        ui(()->{
            if(!ready){ready=true;controls();}
            status.setText(current+" • "+(s.playing()?"Playing":"Paused")+" • 48 kHz stereo");
            String[] names={s.a(),s.b(),s.c()};for(int i=0;i<3;i++)slots[i].setText((i==s.slot()?"▶ ":"")+name(names[i]));
            blindUi=s.blind();play.setText(s.playing()?"Pause":"Play");blind.setText(s.blind()?"Reveal profiles":"Start blind comparison");reset.setEnabled(!busy&&!s.blind());
            exportI.setVisibility(s.blind()?View.GONE:View.VISIBLE);exportK.setVisibility(s.blind()?View.GONE:View.VISIBLE);
            if(!dragging){seek.setMax(s.total());seek.setProgress(s.frame());clock.setText(time(s.frame())+" / "+time(s.total()));}
            metrics.setText(summary);report.setVisibility(s.blind()?View.GONE:View.VISIBLE);copy.setVisibility(s.blind()?View.GONE:View.VISIBLE);
        });
    }
    private void closeAudio(){
        releaseFocus();worker.removeCallbacks(tick);
        try{if(transport!=null)transport.close();else if(session!=null)session.close();}catch(Exception e){android.util.Log.e("ACRWorkbench","Close failed",e);}
        transport=null;session=null;
    }
    private void closeAndClean()throws IOException{
        closeAudio();WorkbenchIo.remove(work);sourceUri=null;imported=null;valveHash=null;tapeHash=null;auditionReport="";
        ui(()->{ready=false;blindUi=false;metrics.setText("");report.setVisibility(View.VISIBLE);copy.setVisibility(View.VISIBLE);clock.setText("00:00 / 00:00");controls();});
    }
    private void fail(Throwable e){
        android.util.Log.e("ACRWorkbench","Playback stopped",e);
        try{closeAndClean();}catch(IOException cleanup){e.addSuppressed(cleanup);}
        publish(metadata()+"playback=FAIL\nreason="+e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage())+"\nproductionApproved=false\n");
        status("Playback stopped: "+String.valueOf(e.getMessage()));
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;
        if(pendingSelection!=null){Uri uri=pendingSelection;pendingSelection=null;begin(()->prepareSong(uri));}
        if(pendingDestination!=null){Uri dst=pendingDestination;pendingDestination=null;beginExport(dst);}
        controls();
    }
    @Override protected void onPause(){foreground=false;if(busy)requestCancel();post(this::pauseAndRelease);super.onPause();}
    @Override protected void onDestroy(){
        destroyed=true;foreground=false;if(receiverRegistered)unregisterReceiver(noisy);
        if(busy){cancelled=true;thread.interrupt();}
        worker.post(()->{try{closeAndClean();}catch(IOException e){android.util.Log.e("ACRWorkbench","Cleanup failed",e);}thread.quitSafely();});
        super.onDestroy();
    }
    private static final class SessionSource implements AcrTransport.Source{
        final AcrAuditionSession s;SessionSource(AcrAuditionSession s){this.s=s;}
        public int frames(){return s.frames();}public int read(int a,int f,float[] o,int n)throws IOException{return s.read(a,f,o,n);}
        public String label(int a){return s.label(a);}public boolean isBlind(){return s.isBlind();}public void beginBlind(Random r){s.beginBlind(r);}
        public void reveal(){s.reveal();}public void resetOrder(){s.resetOrder();}public void close()throws IOException{s.close();}
    }
    private final class NativeSink implements AcrTransport.Sink{
        static final AudioAttributes ATTR=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        final AudioTrack track;
        private int routeId=-1;
        final AudioRouting.OnRoutingChangedListener routing=r->{
            AudioDeviceInfo device=r.getRoutedDevice();int id=device==null?-1:device.getId();
            if(routeId!=-1&&id!=routeId)try{pauseAndRelease();}catch(Exception e){fail(e);}routeId=id;
        };
        NativeSink()throws IOException{
            int minimum=AudioTrack.getMinBufferSize(48000,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_FLOAT);
            if(minimum<=0)throw new IOException("Float stereo playback unsupported");
            track=new AudioTrack.Builder().setAudioAttributes(ATTR).setAudioFormat(new AudioFormat.Builder().setSampleRate(48000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(minimum,4096*8)).build();
            if(track.getState()!=AudioTrack.STATE_INITIALIZED||track.getSampleRate()!=48000){track.release();throw new IOException("AudioTrack initialization failed");}
            track.addOnRoutingChangedListener(routing,worker);
        }
        public void play(){track.play();}public void pause(){track.pause();}
        public long consumed(){return Integer.toUnsignedLong(track.getPlaybackHeadPosition());}
        public void flush()throws IOException{track.flush();if(consumed()!=0)throw new IOException("Playback head did not reset");}
        public int write(float[] samples,int frames)throws IOException{
            int n=track.write(samples,0,frames*2,AudioTrack.WRITE_NON_BLOCKING);if(n<0||(n&1)!=0)throw new IOException("AudioTrack write error "+n);return n/2;
        }
        public void close(){track.removeOnRoutingChangedListener(routing);try{track.pause();track.flush();}finally{track.release();}}
    }
}
