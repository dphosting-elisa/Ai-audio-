package com.sonicworks.studio;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.media.*;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.database.Cursor;
import android.util.AtomicFile;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Offline research workbench in its own non-exported process.
 * Worker owns candidate session and transport; main thread owns all UI.
 * No live Studio PCM or production DSP is shared.
 */
public final class DsrWorkbenchActivity extends Activity {
    private static final int PICK=61,EXPORT=62;
    private HandlerThread workerThread;private Handler worker;
    private volatile boolean foreground,busy,cancelled,destroyed;
    private boolean ready,loaded,dragging,documentPending,synthetic,focusHeld,receiverRegistered;
    private Uri pendingSource,pendingExport,sourceUri;
    private String displayName="",lastReport="";
    private DsrWorkbenchSession session;private DsrWorkbenchSession.Pair pair;private DsrPlayback playback;
    private String pairReport="";
    private TextView status,metrics,clock,report;
    private Button choose,fixture,cancel,close,original,processed,play,blindButton,verify,export,copy;
    // Main-thread presentation state only. Worker still plays physical slots 0/1.
    private DsrBlindTrial blind;
    private String namedMetrics="";
    private final EnumMap<DsrWorkbenchSession.Profile,Button> modes=new EnumMap<>(DsrWorkbenchSession.Profile.class);
    private SeekBar seek;private ScrollView scroll;
    private AudioManager audio;private AudioFocusRequest focus;
    private static boolean staleCleaned;
    private interface Job{void run()throws Exception;}
    private final BroadcastReceiver noisy=new BroadcastReceiver(){public void onReceive(Context c,Intent i){pauseAndAbandon();}};
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);audio=(AudioManager)getSystemService(AUDIO_SERVICE);
        workerThread=new HandlerThread("dsr-workbench-worker");workerThread.start();worker=new Handler(workerThread.getLooper());
        build();IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(noisy,filter,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(noisy,filter);receiverRegistered=true;
        controls();worker.post(()->{try{clearStale(getCacheDir().toPath());}catch(IOException e){ui(()->status.setText("Scratch cleanup required: "+e.getMessage()));}});
        worker.post(pump);
    }
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private TextView text(LinearLayout root,String value,int size){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setPadding(0,dp(4),0,dp(4));root.addView(t);return t;}
    private Button button(LinearLayout root,String label,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setOnClickListener(v->action.run());root.addView(b);return b;}
    private void build(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(20),dp(12),dp(20),dp(24));
        scroll=new ScrollView(this);scroll.addView(root);setContentView(scroll);
        text(root,"DSR Workbench",24);text(root,"Digital sound reconstruction • offline research",14);
        status=text(root,"Choose a recording to prepare a comparison.",16);
        choose=button(root,"Choose WAV recording",this::chooseSource);
        fixture=button(root,"Synthetic device check",()->begin("Preparing engineering fixture",this::loadSynthetic,true));
        text(root,"Stereo PCM16/24 WAV • 44.1, 48 or 96 kHz • at least 3 s • up to 15 million frames. Existing Studio processing is not altered.",13);
        cancel=button(root,"Cancel processing",this::requestCancel);
        close=button(root,"Close recording",()->{blind=null;begin("Cleaning private scratch",()->{clean();ui(()->{loaded=ready=false;namedMetrics="";status.setText("Choose a recording to prepare a comparison.");metrics.setText("");});publish(metadata()+"scratchCleanup=PASS\n");},false);});
        text(root,"Prepare one profile",18);
        for(var p:DsrWorkbenchSession.Profile.values())modes.put(p,button(root,p.title,()->prepare(p)));
        text(root,"G and H use E as a prepared base. H protects the same E-derived G residual before any delivery gain. These are optional research routes, not a universal order.",12);
        metrics=text(root,"",14);
        LinearLayout ab=new LinearLayout(this);ab.setOrientation(LinearLayout.HORIZONTAL);root.addView(ab);
        original=new Button(this);original.setAllCaps(false);original.setText("Original");original.setOnClickListener(v->select(0));ab.addView(original,new LinearLayout.LayoutParams(0,-2,1));
        processed=new Button(this);processed.setAllCaps(false);processed.setText("Processed");processed.setOnClickListener(v->select(1));ab.addView(processed,new LinearLayout.LayoutParams(0,-2,1));
        clock=text(root,"00:00 / 00:00",15);seek=new SeekBar(this);seek.setContentDescription("Audition position");root.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){dragging=true;}
            public void onStopTrackingTouch(SeekBar s){int f=s.getProgress();dragging=false;postAudio(()->{if(playback!=null){playback.seek(f);if(!playback.playing())ui(DsrWorkbenchActivity.this::abandonFocus);}refreshPlayback();});}
            public void onProgressChanged(SeekBar s,int p,boolean user){if(user)clock.setText(time(p,rateUi)+" / "+time(s.getMax(),rateUi));}
        });
        play=button(root,"Play",this::toggle);
        blindButton=button(root,"Start blind comparison",()->{if(blind==null)startBlind();else finishBlind();});
        verify=button(root,"Verify 24-bit WAV locally",()->verifyOrExport(null));
        export=button(root,"Export processed 24-bit WAV",this::chooseExport);
        copy=button(root,"Copy validation report",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("DSR report",lastReport));Toast.makeText(this,"Report copied",Toast.LENGTH_SHORT).show();});
        report=text(root,"",12);report.setTextIsSelectable(true);
    }
    private void ui(Runnable r){runOnUiThread(()->{if(!destroyed)r.run();});}
    private void controls(){
        boolean idle=!busy&&!documentPending;choose.setEnabled(idle&&!loaded);fixture.setEnabled(idle&&!loaded);
        cancel.setVisibility(busy?View.VISIBLE:View.GONE);cancel.setEnabled(busy&&!cancelled);close.setEnabled(idle&&loaded);
        boolean named=blind==null;
        for(Button b:modes.values())b.setEnabled(idle&&loaded&&named);
        for(View v:new View[]{original,processed,seek,play,blindButton})v.setEnabled(idle&&ready);
        blindButton.setText(named?"Start blind comparison":"Finish blind comparison");
        verify.setEnabled(idle&&ready&&named);export.setEnabled(idle&&ready&&!synthetic&&named);
        copy.setEnabled(!lastReport.isEmpty()&&!busy&&named);
        metrics.setVisibility(named?View.VISIBLE:View.GONE);report.setVisibility(named?View.VISIBLE:View.GONE);
        if(busy)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private static synchronized void clearStale(Path cache)throws IOException{
        if(staleCleaned)return;try(var dirs=Files.newDirectoryStream(cache,"dsr-workbench-private-*")){for(Path p:dirs)DsrWorkbenchSession.remove(p);}
        try(var files=Files.newDirectoryStream(cache,"dsr-fixture-*.wav")){for(Path p:files)Files.deleteIfExists(p);}staleCleaned=true;
    }
    private void begin(String message,Job job,boolean resetOnFailure){
        if(busy||destroyed||!foreground)return;
        abandonFocus();busy=true;cancelled=false;status.setText(message);controls();
        worker.post(()->{
            try{if(playback!=null)playback.pause();DsrWorkbenchSession.check();if(cancelled||!foreground)throw new InterruptedIOException("Cancelled");job.run();DsrWorkbenchSession.check();}
            catch(Exception|OutOfMemoryError e){
                boolean stopped=cancelled||e instanceof InterruptedIOException;Thread.interrupted();
                if(resetOnFailure)try{clean();}catch(IOException ce){e.addSuppressed(ce);}
                else if(playback!=null)playback.pause();
                android.util.Log.e("DSRWorkbench","Research operation stopped",e);
                publish(metadata()+"result="+(stopped?"CANCELLED":"FAIL")+"\nreason="+e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage())+"\nproductionApproved=false\n");
                ui(()->{if(resetOnFailure){ready=loaded=false;metrics.setText("");}status.setText(stopped?"Cancelled. Choose recording again if needed.":"Stopped: "+String.valueOf(e.getMessage()));});
            }finally{Thread.interrupted();busy=false;ui(this::controls);}
        });
    }
    private void requestCancel(){if(busy){cancelled=true;workerThread.interrupt();status.setText("Cancelling…");controls();}}
    private void chooseSource(){
        if(busy||loaded||documentPending)return;documentPending=true;controls();
        try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),PICK);}
        catch(ActivityNotFoundException e){documentPending=false;controls();status.setText("Document picker not available");}
    }
    private void chooseExport(){
        if(busy||!ready||synthetic||documentPending||blind!=null)return;pauseAndAbandon();documentPending=true;controls();
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("audio/wav").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_TITLE,"SonicWorks DSR "+profileUi+" - matched 24bit.wav");
        try{startActivityForResult(i,EXPORT);}catch(ActivityNotFoundException e){documentPending=false;controls();status.setText("Document picker not available");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK||request==EXPORT){documentPending=false;if(result==RESULT_OK&&data!=null){if(request==PICK)pendingSource=data.getData();else pendingExport=data.getData();}dispatchPending();controls();}
    }
    private void dispatchPending(){
        if(!foreground||busy)return;if(pendingSource!=null){Uri u=pendingSource;pendingSource=null;begin("Importing recording",()->load(u),true);}
        else if(pendingExport!=null){Uri u=pendingExport;pendingExport=null;verifyOrExport(u);}
    }
    private void progress(String v){ui(()->status.setText(v));}
    private void load(Uri uri)throws Exception{
        clearStale(getCacheDir().toPath());clean();
        String name="Selected recording";
        try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&!c.isNull(0))name=c.getString(0);}
        try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Cannot read selected WAV");session=DsrWorkbenchSession.open(in,getCacheDir().toPath(),this::progress);}
        sourceUri=uri;displayName=name;loaded(name,false);
    }
    private void loadSynthetic()throws Exception{
        clearStale(getCacheDir().toPath());clean();Path file=getCacheDir().toPath().resolve("dsr-fixture-"+UUID.randomUUID()+".wav");
        try{DsrWorkbenchSession.synthetic(file);try(InputStream in=Files.newInputStream(file)){session=DsrWorkbenchSession.open(in,getCacheDir().toPath(),this::progress);}}
        finally{Files.deleteIfExists(file);}
        sourceUri=null;displayName="Synthetic 4-second device fixture";loaded(displayName,true);
    }
    private void loaded(String name,boolean isSynthetic){
        var w=session.wav;String sha=session.wavSha;publish(metadata()+"import.wavSha256="+sha+"\nimport.frames="+w.frames()+"\nimport.rate="+w.rate()+"\nimport.bits="+w.bits()+"\nimport.sourceSha256="+session.original.sha256()+"\nimport.sourceSnapshot=PASS\nproductionApproved=false\n");
        ui(()->{loaded=true;ready=false;synthetic=isSynthetic;status.setText(name+" • "+String.format(Locale.US,"%.2f s",w.frames()/(double)w.rate())+" • choose a profile");metrics.setText("");controls();});
    }
    private void prepare(DsrWorkbenchSession.Profile profile){
        if(!loaded||busy||blind!=null)return;
        ready=false;controls();
        begin("Preparing "+profile.title,()->{
            if(playback!=null){playback.close();playback=null;}pair=null;pair=session.prepare(profile,this::progress);
            playback=new DsrPlayback(pair);var p=pair;var a=p.plan().entries().get(0);var b=p.plan().entries().get(1);
            pairReport=metadata()+"recording="+displayName.replace('\n',' ').replace('\r',' ')+"\nprofile="+profile.name()+"\nroute="+profile.route+"\nsource.wavSha256="+session.wavSha+"\nsource.rawSha256="+session.original.sha256()+"\nresult.rawSha256="+b.candidate().input().sha256()+"\n"+p.dependencies()+"\nrate="+session.wav.rate()+"\nframes="+session.wav.frames()+"\nelapsedMs="+p.elapsedMs()+"\nheapLimitBytes="+Runtime.getRuntime().maxMemory()+"\noriginalLufs="+a.after().lufs()+"\nprocessedLufs="+b.after().lufs()+"\noriginalGainDb="+a.gainDb()+"\nprocessedGainDb="+b.gainDb()+"\ncommonGainDb="+p.plan().commonGainDb()+"\noriginalPeakEstimate="+a.after().peakDbtpEstimate()+"\nprocessedPeakEstimate="+b.after().peakDbtpEstimate()+"\nsourceSnapshot=PASS\ncomparisonAdmission=PASS\nproductionApproved=false\n";
            publish(pairReport);String label=String.format(Locale.US,"%s\nMatched original %.2f LUFS | processed %.2f LUFS\nPeak estimates %.2f / %.2f dBTP\nCommon gain %.2f dB\n%s",profile.title,a.after().lufs(),b.after().lufs(),a.after().peakDbtpEstimate(),b.after().peakDbtpEstimate(),p.plan().commonGainDb(),profile.route);
            int frames=playback.frames(),rate=playback.rate();
            ui(()->{ready=true;profileUi=profile.name();rateUi=rate;seek.setMax(frames);seek.setProgress(0);clock.setText("00:00 / "+time(frames,rate));original.setText("▶ Original");processed.setText("Processed");play.setText("Play");namedMetrics=label;metrics.setText(label);status.setText("Matched comparison ready");controls();scroll.smoothScrollTo(0,metrics.getTop());});
        },true);
    }
    private String profileUi="";private int rateUi=48000;
    private void postAudio(Job job){if(destroyed)return;worker.post(()->{try{job.run();}catch(Exception e){if(playback!=null)playback.pause();ui(()->{abandonFocus();status.setText("Playback stopped: "+e.getMessage());});refreshPlayback();}});}
    private void select(int visibleSlot){
        if(!ready||busy)return;int slot=blind==null?visibleSlot:blind.physical(visibleSlot);
        postAudio(()->{if(playback!=null)playback.select(slot);refreshPlayback();});
    }
    private void startBlind(){
        if(!ready||busy||blind!=null)return;
        pauseAndAbandon();blind=new DsrBlindTrial(new java.security.SecureRandom().nextBoolean());
        status.setText("Blind comparison • listen to A and B before revealing");
        original.setText("A");processed.setText("B");play.setText("Play");controls();
        select(0);
    }
    private void finishBlind(){
        if(blind==null||busy||!ready)return;
        pauseAndAbandon();
        new android.app.AlertDialog.Builder(this).setTitle("Which version sounds better?")
            .setItems(new String[]{"Prefer A","Prefer B","No preference","Reveal without preference"},(d,index)->revealBlind(DsrBlindTrial.Choice.values()[index]))
            .setNegativeButton("Keep listening",null).show();
    }
    private void revealBlind(DsrBlindTrial.Choice choice){
        DsrBlindTrial trial=blind;if(trial==null||busy||!ready)return;
        blind=null;metrics.setText(namedMetrics);
        status.setText("A = "+trial.name(0)+" • B = "+trial.name(1)+" • Preference: "+trial.preferred(choice));
        // Save only the last single-trial result for this matched comparison.
        // A new trial replaces its predecessor; nothing is fed into DSP.
        String evidence=trial.report(choice);
        postAudio(()->{int at=pairReport.indexOf("\n--- Blind listening trial ---");if(at>=0)pairReport=pairReport.substring(0,at);pairReport+=evidence;publish(pairReport);refreshPlayback();});
        controls();
    }
    private void toggle(){
        if(!ready||busy||!foreground)return;
        if(focusHeld){pauseAndAbandon();return;}
        if(!requestFocus())return;
        postAudio(()->{if(playback!=null&&foreground&&!busy)playback.play();else ui(this::abandonFocus);refreshPlayback();});
    }
    private boolean requestFocus(){
        if(audio==null)return false;
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener(change->{if(change<=0)pauseAndAbandon();}).setWillPauseWhenDucked(true).build();
        focusHeld=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;if(!focusHeld)status.setText("Audio focus unavailable");return focusHeld;
    }
    private void abandonFocus(){if(focusHeld&&audio!=null&&focus!=null)audio.abandonAudioFocusRequest(focus);focusHeld=false;focus=null;}
    private void pauseAndAbandon(){abandonFocus();postAudio(()->{if(playback!=null)playback.pause();refreshPlayback();});}
    private final Runnable pump=new Runnable(){public void run(){
        if(destroyed)return;
        try{if(!busy&&playback!=null&&playback.playing()){if(!foreground)playback.pause();else playback.pump();if(!playback.playing())ui(DsrWorkbenchActivity.this::abandonFocus);if(!playback.playing()||SystemClock.elapsedRealtime()-lastUi>150){lastUi=SystemClock.elapsedRealtime();refreshPlayback();}}}
        catch(Exception e){if(playback!=null)playback.pause();ui(()->{abandonFocus();status.setText("Playback stopped: "+e.getMessage());});refreshPlayback();}
        worker.postDelayed(this,playback!=null&&playback.playing()?10:150);
    }};
    private long lastUi;
    private void refreshPlayback(){if(playback==null)return;int pos=playback.position(),frames=playback.frames(),rate=playback.rate(),slot=playback.selected();boolean playing=playback.playing();
        ui(()->{if(!ready)return;if(!dragging){seek.setProgress(pos);clock.setText(time(pos,rate)+" / "+time(frames,rate));}int visible=blind==null?slot:blind.visible(slot);
            String left=blind==null?"Original":"A",right=blind==null?"Processed":"B";
            original.setText((visible==0?"▶ ":"")+left);processed.setText((visible==1?"▶ ":"")+right);play.setText(playing?"Pause":"Play");});
    }
    private static String time(int f,int rate){int s=f/Math.max(1,rate);return String.format(Locale.US,"%02d:%02d",s/60,s%60);}
    private void verifyOrExport(Uri destination){
        if(!ready||busy||blind!=null)return;
        begin(destination==null?"Verifying local 24-bit WAV":"Preparing verified export",()->{
            DsrWorkbenchSession.Export result=session.export24(pair);
            try{
                String delivery="export.destinationReadback=not-requested\n";
                if(destination!=null){
                    if(aliases(sourceUri,destination))throw new IOException("Refusing original recording destination");
                    if(sourceUri==null)throw new IOException("Synthetic fixture export disabled");
                    requireSourceUri();
                    // Require a newly created EMPTY document. A nonempty source
                    // cannot be truncated even when a provider returns an alias.
                    try(InputStream in=getContentResolver().openInputStream(destination)){if(in==null||in.read()!=-1)throw new IOException("Destination is not a new empty document");}
                    try(OutputStream out=getContentResolver().openOutputStream(destination,"wt");InputStream in=Files.newInputStream(result.path())){
                        if(out==null)throw new IOException("Cannot open destination");DsrWorkbenchSession.copy(in,out,result.bytes());
                    }
                    try(InputStream in=getContentResolver().openInputStream(destination)){if(in==null||!result.wavSha().equals(DsrWorkbenchSession.hash(in,result.bytes())))throw new IOException("Destination readback differs; discard unverified output");}
                    requireSourceUri();delivery="export.destinationReadback=PASS\nexport.originalProviderReadback=PASS\n";
                }
                publish(pairReport+"\n--- WAV verification ---\nexport.bits=24\nexport.frames="+result.frames()+"\nexport.wavSha256="+result.wavSha()+"\nexport.pcmSha256="+result.pcmSha()+"\nexport.lufs="+result.lufs()+"\nexport.peakEstimate="+result.peakDb()+"\nexport.maxQuantisationError="+result.maxError()+"\nexport.localReadback=PASS\n"+delivery+"exportVerification=PASS\nproductionApproved=false\n");
                progress(destination==null?"Local 24-bit WAV verification passed":"Destination WAV verified");
            }catch(Exception failure){if(destination!=null)throw new IOException("Export unverified; discard any incomplete new destination. "+failure.getMessage(),failure);throw failure;}finally{Files.deleteIfExists(result.path());}
        },false);
    }
    private void requireSourceUri()throws IOException{
        try(InputStream in=getContentResolver().openInputStream(sourceUri)){if(in==null||!session.wavSha.equals(DsrWorkbenchSession.hash(in,DsrWorkbenchSession.MAX_WAV)))throw new IOException("Original provider source changed or cannot be verified");}
    }
    private boolean aliases(Uri a,Uri b){
        if(Objects.equals(a,b))return true;if(a==null||b==null)return false;
        if(Objects.equals(a.getAuthority(),b.getAuthority())&&DocumentsContract.isDocumentUri(this,a)&&DocumentsContract.isDocumentUri(this,b))
            return DocumentsContract.getDocumentId(a).equals(DocumentsContract.getDocumentId(b));
        return false;
    }
    private String metadata(){return "SonicWorks DSR Workbench 0.1 research\nmanufacturer="+Build.MANUFACTURER+"\nmodel="+Build.MODEL+"\nandroid="+Build.VERSION.RELEASE+"\narch="+System.getProperty("os.arch")+"\nphysicalDeviceAttested=false\n";}
    private void publish(String value){
        FileOutputStream out=null;AtomicFile file=new AtomicFile(new File(getFilesDir(),"dsr-report.txt"));
        try{out=file.startWrite();out.write(value.getBytes(StandardCharsets.UTF_8));file.finishWrite(out);}catch(IOException e){if(out!=null)file.failWrite(out);android.util.Log.e("DSRWorkbench","Report save failed",e);}
        ui(()->{lastReport=value;report.setText(value);controls();});
    }
    private void clean()throws IOException{
        if(playback!=null){playback.close();playback=null;}pair=null;pairReport="";
        if(session!=null){var s=session;session=null;s.close();}
        sourceUri=null;displayName="";
    }
    @Override protected void onResume(){super.onResume();foreground=true;dispatchPending();}
    @Override protected void onPause(){foreground=false;pauseAndAbandon();if(busy)requestCancel();super.onPause();}
    @Override protected void onDestroy(){
        destroyed=true;foreground=false;abandonFocus();if(receiverRegistered)unregisterReceiver(noisy);
        cancelled=true;workerThread.interrupt();worker.removeCallbacks(pump);
        worker.post(()->{Thread.interrupted();try{clean();}catch(IOException e){android.util.Log.e("DSRWorkbench","Scratch cleanup",e);}workerThread.quitSafely();});
        super.onDestroy();
    }
}
