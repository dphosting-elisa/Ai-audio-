package com.sonicworks.studio;

import android.app.*;
import com.sonicworks.studio.acr.OrderAcrBridge;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.provider.DocumentsContract;
import android.database.Cursor;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/** Private research process: one source, independent route choices and a verified, matched short audition. */
public final class UnifiedAuditionActivity extends Activity {
    private static final int PICK=91,EXPORT=92;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private volatile boolean destroyed,cancelRequested;
    private volatile Thread active;
    private boolean busy,foreground,picker,loaded,dragging,blind,resumeRequested,documentPending,advancedOpen;
    private boolean openSaveWhenReady;
    private UnifiedAuditionSession session; // worker-owned
    private Uri pendingExport;
    private ProcessingOrderAudition.Choice admittedOrder;
    private UnifiedAuditionSession.Choices admittedChoices;
    private OrderDelivery.Verified verifiedDelivery;
    private String verifiedRoute;
    private Uri sourceUri; // main thread; immutable for loaded session, captured by jobs
    private UnifiedAuditionSession.Prepared prepared;
    private String sourceName="",receipt="";
    private TextView status,details,clock,modeNote;
    private Button pick,generate,cancel,play,blindButton,copy,close,export,advancedButton;
    private Spinner aar,dsr,orderProfile;
    private CheckBox acr,orderMode;
    private LinearLayout variants,advancedPanel;
    private SeekBar seek;
    private final List<Button> slots=new ArrayList<>();
    private final List<Integer> order=new ArrayList<>();
    private int position,selected;
    private MediaPlayer player;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private boolean focusHeld,receiverRegistered;
    private final BroadcastReceiver noisy=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction()))pause();}};
    private int dp(int value){return Math.round(getResources().getDisplayMetrics().density*value);}
    private TextView label(LinearLayout root,String s,int size){
        TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(0xffedf4ff);v.setPadding(0,dp(5),0,dp(5));root.addView(v);return v;
    }
    private Button button(LinearLayout root,String title,Runnable action){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextColor(0xffedf4ff);b.setBackground(StudioSkin.button(this,false));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(46));p.setMargins(0,dp(3),0,dp(3));root.addView(b,p);b.setOnClickListener(v->action.run());return b;
    }
    private Spinner spinner(LinearLayout root,String title,String[] values){
        label(root,title,14);Spinner s=new Spinner(this);ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,values);s.setAdapter(adapter);s.setContentDescription(title);root.addView(s,new LinearLayout.LayoutParams(-1,dp(48)));return s;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        audio=(AudioManager)getSystemService(AUDIO_SERVICE);
        if(audio!=null)focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(change->{if(change<0)pause();},handler).build();
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(15),dp(12),dp(15),dp(12));root.setBackground(StudioSkin.backdrop());
        label(root,"SonicWorks Research Audition",22);
        label(root,"Choose a song, compare at the same loudness, save what you prefer.",14);
        status=label(root,"Choose a 48 kHz stereo PCM16/PCM24 WAV (3–274.96 s).",13);
        pick=button(root,"Choose or change WAV recording",this::pick);
        aar=spinner(root,"Sound option • Natural clarity uses the recording's own analysis",new String[]{"None","Natural clarity (AAR guided / exact reference)","Alternative clarity trial"});
        aar.setSelection(1);
        advancedButton=button(root,"More options: analogue, digital and processing order",()->{advancedOpen=!advancedOpen;refresh();});
        advancedPanel=new LinearLayout(this);advancedPanel.setOrientation(LinearLayout.VERTICAL);root.addView(advancedPanel);
        dsr=spinner(advancedPanel,"Digital Sound Reconstruction",new String[]{"None","E — Reconstruction","D — Historical dehiss","C — Expressive Clean"});
        acr=new CheckBox(this);acr.setText("ACR Valve I + Hybrid Tape K");acr.setTextColor(0xffedf4ff);advancedPanel.addView(acr,new LinearLayout.LayoutParams(-1,dp(48)));
        orderMode=new CheckBox(this);orderMode.setText("Processing order (compare both directions)");orderMode.setTextColor(0xffedf4ff);advancedPanel.addView(orderMode,new LinearLayout.LayoutParams(-1,dp(48)));
        // Explicit opt-in: exactly one EQ or DSR route, plus one selected analogue profile.
        // Both protected ACR renders still process the complete Valve/Tape pair.
        orderProfile=new Spinner(this);ArrayAdapter<String> profiles=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Valve I — Analogue Valve","Hybrid Tape K"});orderProfile.setAdapter(profiles);
        orderProfile.setContentDescription("Order analogue profile");advancedPanel.addView(orderProfile,new LinearLayout.LayoutParams(-1,dp(48)));
        modeNote=label(advancedPanel,"",12);
        orderMode.setOnCheckedChangeListener((b,checked)->refresh());
        generate=button(root,"Prepare same-passage comparison",this::prepare);
        cancel=button(root,"Cancel processing",this::cancel);
        variants=new LinearLayout(this);variants.setOrientation(LinearLayout.VERTICAL);root.addView(variants);
        seek=new SeekBar(this);seek.setMax(1000);seek.setContentDescription("Matched excerpt playback position");root.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar v){dragging=true;}
            public void onProgressChanged(SeekBar v,int i,boolean user){if(user)position=(int)((long)duration()*i/1000);}
            public void onStopTrackingTouch(SeekBar v){dragging=false;if(player!=null)try{player.seekTo(position,MediaPlayer.SEEK_CLOSEST);}catch(Exception e){playbackError(e);} }
        });
        clock=label(root,"00:00 / 00:00",13);
        play=button(root,"Play",this::toggle);blindButton=button(root,"Start blind comparison",this::blindAction);
        copy=button(root,"Copy research report",()->{
            android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if(!blind&&prepared!=null&&cm!=null)cm.setPrimaryClip(ClipData.newPlainText("SonicWorks unified audition",receipt));
        });
        export=button(root,"Save selected full song • 24-bit WAV",this::chooseExport);
        close=button(root,"Close research audition",()->{cancel();finish();});
        details=label(root,"",12);details.setTextIsSelectable(true);
        ScrollView view=new ScrollView(this);view.setFillViewport(true);view.addView(root);setContentView(view);refresh();
        worker.execute(()->cleanupOld(getCacheDir().toPath()));
    }
    private static void cleanupOld(Path cache){
        try(var list=Files.list(cache)){
            for(Path p:list.filter(f->f.getFileName().toString().startsWith("unified-audition-private-")).collect(java.util.stream.Collectors.toList()))
                if(System.currentTimeMillis()-Files.getLastModifiedTime(p).toMillis()>24L*60*60*1000)try{DsrWorkbenchSession.remove(p);}catch(IOException ignored){}
        }catch(IOException ignored){}
    }
    private void pick(){
        if(busy||picker||documentPending)return;picker=true;refresh();
        try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(i,PICK);}
        catch(ActivityNotFoundException e){picker=false;status.setText("Document picker unavailable.");refresh();}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==EXPORT){
            documentPending=false;
            if(result==RESULT_OK&&data!=null&&data.getData()!=null){pendingExport=data.getData();dispatchExport();}
            else status.setText("Save cancelled. Verified audio is still ready; tap Save to choose a location.");
            refresh();return;
        }
        if(request!=PICK)return;picker=false;
        if(result==RESULT_OK&&data!=null&&data.getData()!=null){
            pause();release();dropVerified();prepared=null;admittedOrder=null;admittedChoices=null;receipt="";
            variants.removeAllViews();slots.clear();order.clear();selected=position=0;blind=false;loaded=false;
            aar.setSelection(1);dsr.setSelection(0);acr.setChecked(false);orderMode.setChecked(false);
            Uri uri=data.getData();sourceUri=uri;sourceName=displayName(uri);load(uri);
        }
        else refresh();
    }
    private String displayName(Uri uri){
        try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()){String s=c.getString(0);if(s!=null&&!s.isBlank())return s;}
        }catch(Exception ignored){}return "Selected WAV";
    }
    private void verifyProvider(Uri uri,UnifiedAuditionSession s)throws IOException{
        try(InputStream in=getContentResolver().openInputStream(uri)){
            if(in==null||!s.sha().equals(DsrWorkbenchSession.hash(in,DsrWorkbenchSession.MAX_WAV)))throw new IOException("Provider source changed or no longer readable.");
        }
    }
    private void dropVerified(){
        if(verifiedDelivery!=null)try{Files.deleteIfExists(verifiedDelivery.path());}catch(IOException ignored){}
        verifiedDelivery=null;verifiedRoute=null;openSaveWhenReady=false;
    }
    private interface Job{void run()throws Exception;}
    private void ui(Runnable r){runOnUiThread(()->{if(!destroyed)r.run();});}
    private void progress(String s){ui(()->{if(busy&&!cancelRequested)status.setText(s);});}
    private void begin(String message,Job job){
        if(busy||destroyed)return;busy=true;cancelRequested=false;status.setText(message);refresh();
        worker.execute(()->{
            active=Thread.currentThread();
            try{if(cancelRequested)throw new InterruptedIOException("Cancelled");job.run();}
            catch(Exception|OutOfMemoryError e){ui(()->status.setText(cancelRequested?"Cancelled. Original unchanged.":"Not completed: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage())));}
            finally{active=null;Thread.interrupted();ui(()->{
                busy=false;cancelRequested=false;refresh();
                if(openSaveWhenReady&&verifiedDelivery!=null&&foreground)launchSavePicker();
            });}
        });
    }
    private void load(Uri uri){
        begin("Importing read-only source",()->{
            UnifiedAuditionSession opened=null;boolean keep=false;
            try(InputStream in=getContentResolver().openInputStream(uri)){
                if(session!=null){session.close();session=null;}
                if(in==null)throw new IOException("Source unavailable");
                opened=UnifiedAuditionSession.open(in,getCacheDir().toPath(),this::progress);
                verifyProvider(uri,opened);DsrWorkbenchSession.check();if(cancelRequested)throw new InterruptedIOException("Cancelled");
                session=opened;keep=true;int frames=opened.frames();String sha=opened.sha();
                ui(()->{loaded=true;status.setText(sourceName+" • "+String.format(Locale.US,"%.2f s",frames/48000.0));
                    var anchor=RefinementRecipes.find(sha,48000,2);
                    String identity=anchor==null?"No exact AAR listening-reference file match. Guided EQ remains an experimental trial.":"Exact AAR listening-reference file match: "+anchor.name()+".";
                    details.setText("Source SHA-256: "+sha+"\n"+identity+"\nSelect one or more options. All alternatives start from Original.");refresh();});
            }finally{if(!keep&&opened!=null)opened.close();}
        });
    }
    private void prepare(){
        if(!loaded||busy||blind)return;
        var choices=new UnifiedAuditionSession.Choices(UnifiedAuditionSession.AAR.values()[aar.getSelectedItemPosition()],UnifiedAuditionSession.DSR.values()[dsr.getSelectedItemPosition()],acr.isChecked());
        final boolean compareOrder=orderMode.isChecked();
        int profileIndex=orderProfile.getSelectedItemPosition();
        final ProcessingOrderAudition.Choice orderChoice=compareOrder&&profileIndex>=0&&profileIndex<OrderAcrBridge.Profile.values().length?new ProcessingOrderAudition.Choice(choices.aar(),choices.dsr(),OrderAcrBridge.Profile.values()[profileIndex]):null;
        if(compareOrder&&(orderChoice==null||!orderChoice.valid())){status.setText("Order comparison: select exactly one EQ or DSR route. Set the other to None.");return;}
        if(!compareOrder&&!choices.any()){status.setText("Select a refinement or reconstruction option first.");return;}
        pause();release();dropVerified();admittedOrder=null;admittedChoices=null;prepared=null;receipt="";slots.clear();variants.removeAllViews();order.clear();position=selected=0;
        final Uri uri=sourceUri;
        begin("Verifying original source",()->{
            if(session==null)throw new IOException("Source session unavailable.");
            verifyProvider(uri,session);
            var ready=compareOrder?session.prepareOrder(orderChoice,this::progress):session.prepare(choices,this::progress);
            try{verifyProvider(uri,session);DsrWorkbenchSession.check();if(cancelRequested)throw new InterruptedIOException("Cancelled");}
            catch(Exception e){session.clear();throw e;}
            String result=ready.report()+"\nProvider readback SHA-256 unchanged: PASS.";
            ui(()->{prepared=ready;admittedOrder=compareOrder?orderChoice:null;admittedChoices=compareOrder?null:choices;
                receipt=result;details.setText(receipt);status.setText("Matched audition ready. Compare the same passage.");rebuild();refresh();});
        });
    }
    private boolean aliases(Uri a,Uri b){
        if(Objects.equals(a,b))return true;
        if(a==null||b==null)return false;
        return Objects.equals(a.getAuthority(),b.getAuthority())&&DocumentsContract.isDocumentUri(this,a)&&DocumentsContract.isDocumentUri(this,b)&&
            Objects.equals(DocumentsContract.getDocumentId(a),DocumentsContract.getDocumentId(b));
    }
    private boolean exportableSelection(){
        if(prepared==null||order.isEmpty()||selected<0||selected>=order.size())return false;
        if(admittedOrder!=null)return true;
        if(admittedChoices==null)return false;
        String name=prepared.plan().clips().get(order.get(selected)).name();
        return name.startsWith("AAR ")||name.startsWith("DSR ");
    }
    private void chooseExport(){
        if(!exportableSelection()||busy||blind||documentPending||picker)return;
        pause();
        String route=prepared.plan().clips().get(order.get(selected)).name();
        if(verifiedDelivery!=null&&route.equals(verifiedRoute)){launchSavePicker();return;}
        dropVerified();
        final Uri source=sourceUri;final ProcessingOrderAudition.Choice orderChoice=admittedOrder;
        final UnifiedAuditionSession.Choices choices=admittedChoices;
        final UnifiedAuditionSession.Prepared admitted=prepared;
        final int slot=order.get(selected);
        openSaveWhenReady=true;
        begin("Preparing and verifying the full song before Save",()->{
            if(session==null||admitted==null)throw new IOException("Audition source unavailable");
            verifyProvider(source,session);
            var result=orderChoice!=null?session.exportOrder(orderChoice,admitted,slot,this::progress)
                :session.exportIndependent(choices,admitted,slot,this::progress);
            try{verifyProvider(source,session);DsrWorkbenchSession.check();}
            catch(Exception e){Files.deleteIfExists(result.path());throw e;}
            ui(()->{verifiedDelivery=result;verifiedRoute=route;
                status.setText("Full song verified. Choose where to save it.");refresh();});
        });
    }
    private void launchSavePicker(){
        if(verifiedDelivery==null||busy||documentPending||!foreground)return;
        openSaveWhenReady=false;documentPending=true;refresh();
        String safe=sourceName.replaceAll("(?i)\\.wav$","").replaceAll("[^A-Za-z0-9 ._-]","_");
        if(safe.isBlank())safe="SonicWorks";
        String name=safe+" - "+verifiedRoute.replaceAll("[^A-Za-z0-9 ._-]","_")+" - research 24bit.wav";
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("audio/wav").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name);
        try{startActivityForResult(intent,EXPORT);}
        catch(ActivityNotFoundException e){documentPending=false;status.setText("Document picker unavailable; verified audio remains ready.");refresh();}
    }
    private void dispatchExport(){
        if(!foreground||busy||pendingExport==null||verifiedDelivery==null)return;
        Uri destination=pendingExport;pendingExport=null;
        final Uri source=sourceUri;
        final OrderDelivery.Verified result=verifiedDelivery;
        final String route=verifiedRoute;
        begin("Copying verified WAV and reading it back",()->{
            if(session==null||result==null||route==null||aliases(source,destination))throw new IOException("Export source or destination unavailable");
            verifyProvider(source,session);
            boolean newEmpty=false;
            try{
                // Do not touch a pre-existing document; the picker should return a new empty one.
                try(InputStream in=getContentResolver().openInputStream(destination)){
                    if(in==null||in.read()!=-1)throw new IOException("Destination is not a new empty document");
                    newEmpty=true;
                }
                if(!result.sha().equals(DsrWorkbenchSession.hash(result.path())))throw new IOException("Verified private WAV changed before delivery");
                verifyProvider(source,session);DsrWorkbenchSession.check();
                try(OutputStream out=getContentResolver().openOutputStream(destination,"w");InputStream in=Files.newInputStream(result.path())){
                    if(out==null)throw new IOException("Destination unavailable");DsrWorkbenchSession.copy(in,out,result.bytes());
                }
                try(InputStream in=getContentResolver().openInputStream(destination)){
                    if(in==null||!result.sha().equals(DsrWorkbenchSession.hash(in,result.bytes())))throw new IOException("Destination WAV readback differs");
                }
                verifyProvider(source,session);DsrWorkbenchSession.check();
                String delivery="\n\n--- Selected full-route export ---\nroute="+route+"\nexport.wavSha256="+result.sha()+"\nexport.pcmSha256="+result.pcmSha()+"\nexport.candidateSha256="+result.candidateSha()+"\nexport.frames="+result.frames()+"\nexport.bits=24\nexport.lufs="+result.lufs()+"\nexport.peakEstimateDb="+result.peakDb()+"\nexport.maxQuantisationError="+result.maxError()+"\nexport.localReadback=PASS\nexport.destinationReadback=PASS\nexport.originalProviderReadback=PASS\nexportVerification=PASS\nproductionApproved=false";
                ui(()->{receipt+=delivery;details.setText(receipt);status.setText("Verified full song saved. Original unchanged.");dropVerified();refresh();});
            }catch(Exception e){
                boolean removed=false;
                if(newEmpty)try{removed=DocumentsContract.deleteDocument(getContentResolver(),destination);}catch(Exception ignored){}
                throw new IOException("Save unverified; "+(removed?"incomplete destination removed. ":"delete the incomplete destination. ")+e.getMessage(),e);
            }
        });
    }
    private void rebuild(){
        variants.removeAllViews();slots.clear();order.clear();if(prepared==null)return;
        for(int i=0;i<prepared.plan().clips().size();i++){order.add(i);final int index=i;slots.add(button(variants,"",()->select(index)));}
        selected=0;position=0;
    }
    private void cancel(){
        if(!busy)return;cancelRequested=true;Thread t=active;if(t!=null)t.interrupt();status.setText("Cancelling…");refresh();
    }
    private int duration(){return prepared==null?0:(int)(prepared.plan().frames()*1000L/prepared.plan().rate());}
    private void select(int index){
        if(busy||documentPending||prepared==null||index<0||index>=order.size())return;
        boolean playing=resumeRequested||playing();if(!resumeRequested)savePosition();release();
        if(index!=selected)dropVerified();selected=index;if(playing)startPlayback();refresh();
    }
    private void toggle(){if(prepared==null||busy)return;if(resumeRequested||playing())pause();else startPlayback();refresh();}
    private void startPlayback(){
        if(!foreground||prepared==null||busy)return;
        try{
            if(audio==null||focus==null)throw new IOException("Audio focus unavailable");
            if(!focusHeld){focusHeld=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;if(!focusHeld)throw new IOException("Audio focus denied");}
            if(player==null){
                var clip=prepared.plan().clips().get(order.get(selected));
                player=new MediaPlayer();player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                player.setDataSource(clip.path().toString());player.prepare();
                player.setOnCompletionListener(p->{if(player==p){position=0;release();refresh();}});
                int at=Math.min(position,Math.max(0,player.getDuration()-1));
                if(at>0){
                    resumeRequested=true;
                    player.setOnSeekCompleteListener(p->{if(player==p&&resumeRequested&&foreground&&!busy){resumeRequested=false;p.setOnSeekCompleteListener(null);try{p.start();handler.removeCallbacks(ticker);handler.post(ticker);refresh();}catch(Exception e){playbackError(e);}}});
                    player.seekTo(at,MediaPlayer.SEEK_CLOSEST);refresh();return;
                }
            }
            resumeRequested=false;player.start();handler.removeCallbacks(ticker);handler.post(ticker);
        }catch(Exception e){playbackError(e);}
    }
    private void playbackError(Exception e){release();status.setText(blind?"Playback unavailable. Try again.":"Playback unavailable: "+e.getMessage());refresh();}
    private boolean playing(){try{return player!=null&&player.isPlaying();}catch(IllegalStateException e){return false;}}
    private void savePosition(){if(player!=null&&!dragging)try{position=player.getCurrentPosition();}catch(IllegalStateException ignored){}}
    private void pause(){
        if(!resumeRequested)savePosition();resumeRequested=false;if(player!=null)try{if(player.isPlaying())player.pause();}catch(IllegalStateException ignored){}
        handler.removeCallbacks(ticker);if(focusHeld&&audio!=null&&focus!=null){audio.abandonAudioFocusRequest(focus);focusHeld=false;}refresh();
    }
    private void release(){
        resumeRequested=false;handler.removeCallbacks(ticker);if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}
        if(focusHeld&&audio!=null&&focus!=null){audio.abandonAudioFocusRequest(focus);focusHeld=false;}
    }
    private final Runnable ticker=new Runnable(){public void run(){if(destroyed||!foreground||player==null)return;savePosition();refresh();handler.postDelayed(this,200);}};
    private void blindAction(){
        if(prepared==null||busy)return;
        pause();release();dropVerified();
        if(!blind){
            Collections.shuffle(order,new SecureRandom());selected=0;position=0;blind=true;
            details.setText("Labels and measurements hidden. Listen at the same position; reveal when ready.");
            status.setText("Blind matched comparison.");refresh();return;
        }
        String[] choices=new String[order.size()+2];
        for(int i=0;i<order.size();i++)choices[i]="Prefer "+(char)('A'+i);
        choices[order.size()]="No preference";choices[order.size()+1]="Reveal without voting";
        new AlertDialog.Builder(this).setTitle("Reveal comparison").setItems(choices,(d,index)->{
            StringBuilder outcome=new StringBuilder("Blind comparison: ");
            for(int i=0;i<order.size();i++)outcome.append((char)('A'+i)).append('=').append(prepared.plan().clips().get(order.get(i)).name()).append("; ");
            outcome.append("Preference: ").append(index<order.size()?prepared.plan().clips().get(order.get(index)).name():index==order.size()?"No preference":"Not recorded").append(". Subjective comparison only.");
            blind=false;receipt+="\n\n"+outcome;details.setText(receipt);status.setText(outcome);refresh();
        }).setNegativeButton("Keep listening",null).show();
    }
    private static String time(int ms){int s=Math.max(0,ms/1000);return String.format(Locale.US,"%02d:%02d",s/60,s%60);}
    private void refresh(){
        if(status==null||destroyed)return;boolean ready=prepared!=null&&!busy;
        pick.setEnabled(!picker&&!busy&&!documentPending);aar.setEnabled(!busy&&!blind&&loaded&&!documentPending);dsr.setEnabled(!busy&&!blind&&loaded&&!documentPending);
        advancedButton.setEnabled(!busy&&!documentPending);
        advancedButton.setText(advancedOpen?"Hide advanced sound options":"More options: analogue, digital and processing order");
        advancedPanel.setVisibility(advancedOpen?View.VISIBLE:View.GONE);
        boolean ordering=orderMode.isChecked(),editable=!busy&&!blind&&loaded;
        orderMode.setEnabled(editable);orderProfile.setEnabled(editable&&ordering);orderProfile.setVisibility(ordering?View.VISIBLE:View.GONE);
        acr.setEnabled(editable&&!ordering);acr.setVisibility(ordering?View.GONE:View.VISIBLE);
        String note=ordering?"Choose one EQ or DSR route and one analogue profile. Both orders render the full recording; may take several minutes.":"Each selected route is compared with Original at matched loudness. Save a selected, verified processed route after listening.";
        if(!note.contentEquals(modeNote.getText()))modeNote.setText(note);
        generate.setEnabled(loaded&&!busy&&!blind&&!documentPending);cancel.setVisibility(busy?View.VISIBLE:View.GONE);cancel.setEnabled(busy&&!cancelRequested);
        for(int i=0;i<slots.size();i++){slots.get(i).setEnabled(ready&&!documentPending);if(ready){String name=prepared.plan().clips().get(order.get(i)).name();
            slots.get(i).setText((i==selected?"▶ ":"")+(blind?String.valueOf((char)('A'+i)):name.startsWith("AAR guided")?"Natural clarity • "+name:name));}}
        play.setEnabled(ready);play.setText(resumeRequested||playing()?"Pause":"Play");seek.setEnabled(ready);
        if(!dragging)seek.setProgress(duration()>0?(int)((long)position*1000/duration()):0);
        clock.setText(time(position)+" / "+time(duration()));blindButton.setEnabled(ready);blindButton.setText(blind?"Reveal / record preference":"Start blind comparison");
        copy.setEnabled(ready&&!blind);export.setEnabled(ready&&!blind&&exportableSelection()&&!documentPending);
    }
    @Override protected void onStart(){super.onStart();foreground=true;if(!receiverRegistered){IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);if(Build.VERSION.SDK_INT>=33)registerReceiver(noisy,filter,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(noisy,filter);receiverRegistered=true;}refresh();dispatchExport();if(openSaveWhenReady&&verifiedDelivery!=null)launchSavePicker();}
    @Override protected void onStop(){foreground=false;pause();if(busy)cancel();if(receiverRegistered){unregisterReceiver(noisy);receiverRegistered=false;}super.onStop();}
    @Override protected void onDestroy(){
        destroyed=true;cancelRequested=true;Thread t=active;if(t!=null)t.interrupt();release();
        worker.execute(()->{if(session!=null)try{session.close();}catch(IOException ignored){}session=null;});worker.shutdown();super.onDestroy();
    }
}
