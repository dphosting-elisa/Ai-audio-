package com.sonicworks.studio;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.*;
import java.io.*;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/** Experimental, modal pre-master workflow. Existing Studio source/result/history stay unchanged. */
final class HissPreviewDialog {
    interface Host {
        void chooseExport(boolean flac);
        String verifyExport(Uri uri,AudioEngine.Audio audio,boolean flac,double peak,double ceiling)throws Exception;
        void closed();
    }
    private final Activity activity;
    private final ExecutorService worker;
    private final Host host;
    private final AudioEngine.Audio original;
    private final AudioEngine.Edit edit;
    private final String name;
    private final Dialog dialog;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ArrayList<View> controls=new ArrayList<>();
    private final TextView status,detail,summary,depthLabel,transportLabel;
    private final Button detailToggle,markReferences;
    private AstraMarkerDialog markerDialog;
    private final Spinner mode,method,workerChoice;
    private final EditText referenceInput;
    private final TextView referenceHint,methodHint;
    private final SeekBar depth,seek;
    private final Button generate,play,originalButton,restoredButton,residualButton,masterButton,masterListen,wav,flac,copy,close,cancel;
    private final ProgressBar progress;
    private HissSession session;
    private HissSession.Preview selected;
    private HissAuditionFiles files;
    private HissMasterHandoff.Receipt receipt;
    private File masterFile;
    private MediaPlayer player;
    private File playingFile;
    private int position;
    private boolean working,picking,exported,changedControls,initializing=true;
    private boolean controlsChangedAdaptiveNotice,flexibleLightNotice;
    private HissSession.Method lastMethod=HissSession.Method.SONICWORKS;
    private volatile boolean disposed;
    private final Object cancelLock=new Object();
    private Thread runningThread;
    private boolean cancelRequested,cancellable;
    private String report="",preparationPerformance="";
    private boolean uiVisible;
    private StudioProgressMailbox masterProgress;
    private final Runnable tick=new Runnable(){public void run(){
        if(disposed||!uiVisible)return;
        if(working&&!cancelRequested&&masterProgress!=null){
            var update=masterProgress.take();
            if(update!=null){progress.setProgress(update.percent());status.setText(update.percent()+"% • "+update.message());}
        }
        if(player!=null)try{int duration=player.getDuration();position=player.getCurrentPosition();
            seek.setProgress(duration==0?0:(int)(position*10000L/duration));
            transportLabel.setText(clock(position)+" / "+clock(duration));
        }catch(RuntimeException ignored){}
        handler.postDelayed(this,200);
    }};
    HissPreviewDialog(Activity a,ExecutorService worker,Host host,AudioEngine.Audio source,AudioEngine.Edit edit,String name){
        activity=a;this.worker=worker;this.host=host;original=source;this.edit=edit;this.name=name;
        dialog=new Dialog(a);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);dialog.setCancelable(false);
        LinearLayout shell=column();shell.setBackground(StudioSkin.backdrop());shell.setPadding(dp(10),dp(8),dp(10),dp(8));
        TextView heading=label("Pre-master restoration",20,StudioSkin.CYAN);add(shell,heading);
        TextView recording=label(name,13,0xffedf4ff);recording.setMaxLines(1);recording.setEllipsize(android.text.TextUtils.TruncateAt.END);add(shell,recording);
        LinearLayout progressPanel=panel(shell);
        ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);
        LinearLayout root=column();root.setPadding(dp(0),dp(4),dp(0),dp(4));scroll.addView(root);
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        add(root,label("Full recording • original preserved • audition before approval",12,0xffaebed0));
        LinearLayout choices=panel(root);
        add(choices,label("1   Select restoration",17,StudioSkin.CYAN));
        method=new Spinner(a);
        String[] methods=original.channels()==2?new String[]{"SonicWorks — original method","Astra Exact — original test recording only","Astra Intelligent — discovered reference gaps","Astra Manual — selected reference gaps","Astra Exact — Unlocked Trial","Astra Flexible — Audition only"}:new String[]{"SonicWorks — original method"};
        ArrayAdapter<String> methodAdapter=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,methods);
        methodAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        method.setAdapter(methodAdapter);method.setSelection(0);add(choices,method);controls.add(method);
        methodHint=label("SonicWorks retains the existing restoration and experimental Adaptive mode.",12,0xffaebed0);add(choices,methodHint);
        referenceHint=label("Enter 4–7 nonoverlapping gaps, 0.25–1.20 s each, across at least two thirds of the track. One range per line in seconds or m:ss.s. Use the waveform picker to listen and mark gaps, or type timestamps.",12,0xffaebed0);
        add(choices,referenceHint);
        referenceInput=new EditText(a);referenceInput.setTextColor(0xffedf4ff);referenceInput.setHintTextColor(0xffaebed0);
        referenceInput.setHint("0:12.0 - 0:13.1\n0:26.5 - 0:27.0\n...");
        referenceInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        referenceInput.setMinLines(4);referenceInput.setMaxLines(7);referenceInput.setTextSize(14);add(choices,referenceInput);controls.add(referenceInput);
        markReferences=button(choices,"Mark reference gaps on waveform",false,this::openMarker);
        mode=new Spinner(a);ArrayAdapter<String> adapter=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,new String[]{"Off — original","Light — 4 dB","Moderate — 8 dB","Strong — 13 dB","Adaptive — experimental","Custom"});adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);mode.setAdapter(adapter);mode.setSelection(2);add(choices,mode);controls.add(mode);
        depthLabel=label("Custom depth: 8.0 dB",13,0xffaebed0);add(choices,depthLabel);depth=new SeekBar(a);depth.setMax(130);depth.setProgress(80);add(choices,depth);controls.add(depth);
        add(choices,label("Processing workers (same audio quality)",12,0xffaebed0));
        workerChoice=new Spinner(a);
        ArrayAdapter<String> workerAdapter=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,
                new String[]{"Automatic — up to 3 workers","Up to 2 workers","Single worker"});
        workerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        workerChoice.setAdapter(workerAdapter);workerChoice.setSelection(0);add(choices,workerChoice);controls.add(workerChoice);
        generate=button(choices,"Prepare restoration audition",true,this::prepare);
        add(choices,label("Each trial starts from the original. Adaptive may decline. Quiet musical information may also be affected.",12,0xffaebed0));
        LinearLayout audition=panel(root);add(audition,label("2   Listen and compare",17,StudioSkin.CYAN));
        LinearLayout ab=new LinearLayout(a);ab.setOrientation(LinearLayout.HORIZONTAL);add(audition,ab);
        originalButton=button(ab,"A — original",false,()->listen(files==null?null:files.original));
        restoredButton=button(ab,"B — restored",false,()->listen(files==null?null:files.restored));
        residualButton=button(audition,"Removed signal — boosted",false,()->listen(files==null?null:files.residual));
        transportLabel=label("00:00 / 00:00",13,0xffaebed0);add(audition,transportLabel);
        seek=new SeekBar(a);seek.setMax(10000);add(audition,seek);controls.add(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int p,boolean user){if(user&&player!=null)try{player.seekTo((int)(player.getDuration()*p/10000L));}catch(RuntimeException ignored){}}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        play=button(audition,"Play / pause",false,this::toggle);
        summary=label("No trial prepared.",13,0xffedf4ff);add(audition,summary);
        detail=label("",12,0xffedf4ff);detail.setTextIsSelectable(true);
        detailToggle=button(audition,"Show technical details",false,()->toggleDetails());
        add(audition,detail);detail.setVisibility(View.GONE);
        LinearLayout delivery=panel(root);add(delivery,label("3   Approve, master and export",17,StudioSkin.CYAN));
        add(delivery,label(String.format(Locale.US,"Integrated Auto Studio • %.0f%% strength • %.1f LUFS • %.1f dBTP ceiling\nFull track, neutral manual EQ/gain/fades. Existing Studio settings and history unchanged.",edit.strength()*100,edit.target(),edit.ceiling()),12,0xffaebed0));
        masterButton=button(delivery,"Approve restoration & master",true,this::confirmMaster);
        masterListen=button(delivery,"Listen to final master",false,()->listen(masterFile));
        LinearLayout formats=new LinearLayout(a);formats.setOrientation(LinearLayout.HORIZONTAL);add(delivery,formats);
        wav=button(formats,"24-bit WAV",true,()->pick(false));
        flac=button(formats,"24-bit FLAC",false,()->pick(true));
        copy=button(delivery,"Copy verification report",false,this::copy);
        progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);add(progressPanel,progress);
        status=label("Choose a method and level, then prepare the audition.",13,StudioSkin.CYAN);status.setMaxLines(3);status.setEllipsize(android.text.TextUtils.TruncateAt.END);add(progressPanel,status);
        status.setOnClickListener(v->new AlertDialog.Builder(activity).setTitle("Restoration status").setMessage(status.getText()).setPositiveButton("Close",null).show());
        cancel=button(progressPanel,"Cancel processing",false,this::cancelProcessing);
        close=button(root,"Return to Studio",false,this::requestClose);
        dialog.setContentView(shell);
        if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);dialog.setOnDismissListener(d->{dispose();host.closed();});
        mode.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(android.widget.AdapterView<?> p,View v,int i,long id){if(!initializing)controlsChanged();}public void onNothingSelected(android.widget.AdapterView<?> p){}});
        depth.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int p,boolean user){depthLabel.setText(String.format(Locale.US,"Custom depth: %.1f dB",p/10.0));if(user)controlsChanged();}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        method.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(android.widget.AdapterView<?> p,View v,int i,long id){if(!initializing)controlsChanged();}public void onNothingSelected(android.widget.AdapterView<?> p){}});
        referenceInput.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){if(!initializing)controlsChanged();}
            public void afterTextChanged(android.text.Editable e){}
        });
        initializing=false;enable();
    }
    void show(){dialog.show();if(dialog.getWindow()!=null)dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);resumeUi();}
    void resumeUi(){if(disposed)return;uiVisible=true;handler.removeCallbacks(tick);handler.post(tick);}
    void suspendUi(){uiVisible=false;handler.removeCallbacks(tick);pause();}
    private int dp(int v){return Math.round(v*activity.getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(activity);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout panel(LinearLayout root){LinearLayout p=column();p.setPadding(dp(9),dp(8),dp(9),dp(8));p.setBackground(StudioSkin.glass(activity,false));add(root,p);return p;}
    private void add(LinearLayout p,View v){LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(-1,-2);l.bottomMargin=dp(5);p.addView(v,l);}
    private TextView label(String s,int size,int color){TextView t=new TextView(activity);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    private Button button(LinearLayout p,String label,boolean primary,Runnable action){
        Button b=new Button(activity);b.setText(label);b.setAllCaps(false);b.setTextSize(14);b.setTextColor(primary?0xff070b13:0xffedf4ff);b.setBackground(StudioSkin.button(activity,primary));b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setPadding(dp(8),dp(4),dp(8),dp(4));b.setOnClickListener(v->action.run());
        if(p.getOrientation()==LinearLayout.HORIZONTAL){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
            if(p.getChildCount()>0)lp.leftMargin=dp(5);p.addView(b,lp);
        }else add(p,b);
        controls.add(b);return b;
    }
    private void set(View v,boolean enabled){v.setEnabled(enabled);v.setAlpha(enabled?1f:.65f);}
    private void toggleDetails(){
        boolean show=detail.getVisibility()!=View.VISIBLE;
        detail.setVisibility(show?View.VISIBLE:View.GONE);
        detailToggle.setText(show?"Hide technical details":"Show technical details");
    }
    private void collapseDetails(){
        detail.setVisibility(View.GONE);detailToggle.setText("Show technical details");
    }
    private void enable(){
        boolean idle=!working&&!picking&&!disposed;
        for(View v:controls)set(v,idle);
        HissSession.Method selectedMethod=methodChoice();
        boolean manual=selectedMethod==HissSession.Method.ASTRA_MANUAL;
        referenceInput.setVisibility(manual?View.VISIBLE:View.GONE);referenceHint.setVisibility(manual?View.VISIBLE:View.GONE);
        set(referenceInput,idle&&manual);
        markReferences.setVisibility(manual?View.VISIBLE:View.GONE);set(markReferences,idle&&manual);
        methodHint.setText(switch(selectedMethod){
            case SONICWORKS -> "SonicWorks retains the existing restoration and experimental Adaptive mode.";
            case ASTRA_EXACT -> "Original Astra recipe; only the exact verified original recording is accepted. Strong reproduces the 13 dB trial.";
            case ASTRA_DISCOVERED -> "Experimental recording-specific upper-band gap discovery. May decline if evidence is insufficient.";
            case ASTRA_MANUAL -> "Experimental recording-specific profile from your selected gaps. Manual listening approval required.";
            case ASTRA_UNLOCKED_TRIAL -> "Experimental: original fixed timestamps and absolute ceilings, relearned from this recording. May include music. Requires at least 3:33.4 of 48 kHz stereo. Listen to A, B and removed signal before approval.";
            case ASTRA_FLEXIBLE_TRIAL -> "Research audition only: retains complete original reference windows (not confirmed noise gaps). Requires at least 1:27.5 of 48 kHz stereo. Compare A, B and removed signal. Cannot approve, master or export the experimental result.";
        });
        boolean unsupportedAdaptive=selectedMethod!=HissSession.Method.SONICWORKS&&mode.getSelectedItemPosition()==4;
        boolean unsupportedTrial=selectedMethod==HissSession.Method.ASTRA_UNLOCKED_TRIAL
                &&mode.getSelectedItemPosition()!=0&&!(mode.getSelectedItemPosition()==5&&depth.getProgress()==0)
                &&!AstraOriginalTrial.supportsUnlockedTrial(original.rate(),original.channels(),original.frames());
        boolean unsupportedFlexible=selectedMethod==HissSession.Method.ASTRA_FLEXIBLE_TRIAL
                &&mode.getSelectedItemPosition()!=0&&!(mode.getSelectedItemPosition()==5&&depth.getProgress()==0)
                &&!AstraBoundedUnlockedTrial.supports(original.rate(),original.channels(),original.frames());
        set(generate,idle&&!unsupportedAdaptive&&!unsupportedTrial&&!unsupportedFlexible);
        if(unsupportedTrial||unsupportedFlexible)methodHint.append(String.format(Locale.US,
                "\nThis recording: %.2f s, %d Hz, %s. Recording too short or incompatible. Use Astra Intelligent or Manual%s.",
                original.seconds(),original.rate(),original.channels()==2?"stereo":"mono",
                unsupportedTrial?", or Flexible audition if eligible":""));
        if(selectedMethod==HissSession.Method.SONICWORKS)controlsChangedAdaptiveNotice=false;
        if(unsupportedAdaptive)methodHint.append("\nAstra Adaptive is unavailable; choose a manual strength or SonicWorks.");
        else if(controlsChangedAdaptiveNotice)methodHint.append("\nAdaptive is SonicWorks-only; switched to Light. You may choose another manual strength.");
        else if(flexibleLightNotice&&selectedMethod==HissSession.Method.ASTRA_FLEXIBLE_TRIAL)methodHint.append("\nFlexible trial starts at Light. You may choose another manual strength.");
        boolean custom=mode.getSelectedItemPosition()==5;
        depth.setVisibility(custom?View.VISIBLE:View.GONE);depthLabel.setVisibility(custom?View.VISIBLE:View.GONE);
        set(depth,idle&&custom);
        boolean ready=idle&&files!=null&&!changedControls;
        set(originalButton,ready);set(restoredButton,ready);set(residualButton,ready);
        set(play,idle&&player!=null);set(seek,idle&&player!=null);
        set(detailToggle,idle&&selected!=null&&!changedControls);
        set(masterButton,ready&&selected!=null&&selected.handoffEligible()&&receipt==null);
        set(masterListen,idle&&masterFile!=null);set(wav,idle&&receipt!=null);set(flac,idle&&receipt!=null);
        boolean previewReport=selected!=null&&selected.astra()!=null&&selected.astra().method()==HissSession.Method.ASTRA_FLEXIBLE_TRIAL&&receipt==null;
        copy.setText(previewReport?"Copy audition report":"Copy verification report");
        set(copy,idle&&!report.isEmpty()&&(!previewReport||!changedControls));set(close,idle);
        progress.setVisibility(working?View.VISIBLE:View.GONE);
        set(cancel,working&&cancellable&&!cancelRequested&&!disposed);cancel.setVisibility(working&&cancellable?View.VISIBLE:View.GONE);
    }
    private void cancelProcessing(){
        synchronized(cancelLock){if(disposed||!working||!cancellable||cancelRequested)return;cancelRequested=true;if(runningThread!=null)runningThread.interrupt();}
        status.setText("Cancelling…");enable();
    }
    private Runnable cancellableTask(Runnable task){
        synchronized(cancelLock){cancelRequested=false;cancellable=true;}
        enable();
        return ()->{
            synchronized(cancelLock){runningThread=Thread.currentThread();if(cancelRequested||disposed)runningThread.interrupt();}
            try{task.run();}finally{synchronized(cancelLock){runningThread=null;Thread.interrupted();}}
        };
    }
    private void submitCancellable(Runnable task){worker.execute(cancellableTask(task));}
    private void submitForeground(String stage,Runnable task,java.util.function.Consumer<Throwable> rejected){
        RestorationProcessingService.submit(activity,stage,cancellableTask(task),this::cancelProcessing,rejected);
    }
    private void finished(){synchronized(cancelLock){cancellable=false;cancelRequested=false;}working=false;masterProgress=null;}
    private void controlsChanged(){if(working||picking||disposed)return;
        if(selected!=null){changedControls=true;release();collapseDetails();summary.setText("Settings changed. Prepare a fresh audition. Any completed master remains exportable.");status.setText("Settings changed. Prepare a new audition before mastering.");}
        HissSession.Method choice=methodChoice();
        if(choice!=lastMethod){
            lastMethod=choice;flexibleLightNotice=false;
            if(choice==HissSession.Method.ASTRA_FLEXIBLE_TRIAL&&mode.getSelectedItemPosition()!=HissSession.Mode.ADAPTIVE.ordinal()){
                flexibleLightNotice=true;mode.setSelection(HissSession.Mode.LIGHT.ordinal());
            }
        }
        // Adaptive belongs to SonicWorks. When an incompatible selection is
        // made, visibly choose Light and let the user change manual strength.
        if(methodChoice()!=HissSession.Method.SONICWORKS&&mode.getSelectedItemPosition()==HissSession.Mode.ADAPTIVE.ordinal()){
            controlsChangedAdaptiveNotice=true;
            mode.setSelection(HissSession.Mode.LIGHT.ordinal());
        }
        enable();
    }
    private void release(){if(player!=null){try{position=player.getCurrentPosition();}catch(RuntimeException ignored){}try{player.release();}catch(RuntimeException ignored){}player=null;}playingFile=null;}
    void pause(){if(player!=null)try{player.pause();}catch(RuntimeException ignored){}if(markerDialog!=null)markerDialog.pause();}
    private static String clock(int ms){return String.format(Locale.US,"%02d:%02d",ms/60000,(ms/1000)%60);}
    private void listen(File f){
        if(f==null||working||picking||disposed)return;release();
        try{player=new MediaPlayer();player.setDataSource(f.getAbsolutePath());player.prepare();player.seekTo(Math.min(position,player.getDuration()));playingFile=f;player.start();status.setText(f==masterFile?"Listening to final master":files!=null&&f==files.residual?"Listening to boosted removed signal":files!=null&&f==files.original?"Listening to original":"Listening to restored audio");}
        catch(Exception e){release();status.setText("Playback unavailable: "+e.getMessage());}enable();
    }
    private void toggle(){if(player==null||working||picking)return;try{if(player.isPlaying())player.pause();else {if(player.getCurrentPosition()>=player.getDuration()-30)player.seekTo(0);player.start();}}catch(RuntimeException e){status.setText("Playback unavailable: "+e.getMessage());}}
    private void openMarker(){
        if(disposed||working||picking||markerDialog!=null||methodChoice()!=HissSession.Method.ASTRA_MANUAL)return;
        release();String initial=referenceInput.getText().toString();
        working=true;progress.setIndeterminate(true);status.setText("Preparing original waveform and reference audition…");enable();
        submitCancellable(()->{
            File temp=null;
            try{
                var envelope=AstraMarkerModel.envelope(original);
                long required=44+2L*original.pcm().length+16*1024L*1024;
                if(activity.getCacheDir().getUsableSpace()<required)throw new IOException("Insufficient cache space for reference audition");
                temp=File.createTempFile("astra-mark-original-",".wav",activity.getCacheDir());
                var metrics=AudioEngine.analyse(original);
                try(OutputStream out=new FileOutputStream(temp)){
                    AudioEngine.writeWav(out,original,16,Math.min(1,AudioEngine.amp(-.2-metrics.estimatedPeak())),false);
                }
                File ready=temp;
                activity.runOnUiThread(()->{
                    if(disposed){ready.delete();return;}
                    if(cancelRequested){ready.delete();finished();status.setText("Reference marking cancelled.");enable();return;}
                    finished();enable();
                    try{
                        markerDialog=new AstraMarkerDialog(activity,envelope,ready,initial,
                            value->{if(!disposed){referenceInput.setText(value);status.setText("Reference regions selected. Prepare restoration audition.");}},
                            ()->{markerDialog=null;});
                        markerDialog.show();
                        status.setText("Reference marker open. No restoration applied.");
                    }catch(RuntimeException e){if(markerDialog!=null){markerDialog.close();markerDialog=null;}ready.delete();failed("Reference marker",e);}
                });
            }catch(Throwable e){if(temp!=null)temp.delete();activity.runOnUiThread(()->failed("Reference marking",e));}
        });
    }
    private HissSession.Method methodChoice(){
        return HissSession.Method.values()[Math.max(0,method.getSelectedItemPosition())];
    }
    private void prepare(){
        if(working||picking||disposed)return;
        if(receipt!=null&&!exported){new AlertDialog.Builder(activity).setTitle("Replace unexported master?").setMessage("A new audition will discard this restoration workflow's current master. The main Studio recording stays unchanged.").setNegativeButton("Cancel",null).setPositiveButton("Replace",(d,w)->prepareNow()).show();}else prepareNow();
    }
    private void prepareNow(){
        if(disposed||working||picking)return;
        HissSession.Mode m=HissSession.Mode.values()[mode.getSelectedItemPosition()];double custom=depth.getProgress()/10.0;
        HissSession.Method chosenMethod=methodChoice();
        // A queued spinner callback cannot initiate an incompatible render.
        if(chosenMethod!=HissSession.Method.SONICWORKS&&m==HissSession.Mode.ADAPTIVE){
            mode.setSelection(HissSession.Mode.LIGHT.ordinal());controlsChangedAdaptiveNotice=true;enable();return;
        }
        controlsChangedAdaptiveNotice=false;flexibleLightNotice=false;
        final int lanes=GaussianWorkers.lanesForChoice(workerChoice.getSelectedItemPosition(),Runtime.getRuntime().availableProcessors());
        final java.util.List<AstraProfile.Region> marked;
        try{
            marked=chosenMethod==HissSession.Method.ASTRA_MANUAL&&m!=HissSession.Mode.OFF&&!(m==HissSession.Mode.CUSTOM&&custom==0)?
                AstraRegionText.parse(referenceInput.getText().toString(),original.seconds()):java.util.List.of();
        }catch(IllegalArgumentException e){status.setText(e.getMessage());referenceInput.setError(e.getMessage());return;}
        release();clearFiles();selected=null;receipt=null;report="";preparationPerformance="";exported=false;changedControls=false;position=0;
        seek.setProgress(0);transportLabel.setText("00:00 / 00:00");
        collapseDetails();summary.setText("Preparing audition from the original…");
        HissSession previous=session;session=null;
        working=true;progress.setIndeterminate(true);status.setText("Estimating profile and rendering from the original…");detail.setText("Processing. No automatic approval.");enable();
        submitForeground("Preparing restoration audition",()->{
            HissSession active=previous;HissAuditionFiles generated=null;
            try{
                var renderClock=RestorationPerformance.begin(activity);
                HissSession.Preview p;String substageReport;
                try(var trace=RestorationTrace.begin(android.os.Debug::threadCpuTimeNanos);
                    var gaussian=GaussianWorkers.open(lanes,android.os.Debug::threadCpuTimeNanos)){
                    if(active==null)active=new HissSession(original);
                    p=active.render(m,custom,chosenMethod,marked);
                    substageReport=trace.report()+"\n"+gaussian.report();
                }
                String renderPerf=renderClock.finish("Profile, restoration and checks")+"\n"+substageReport;
                var frozen=active.checkedEvidence(p.revision());
                int targetCount=frozen==null?0:frozen.targets();
                var auditionClock=RestorationPerformance.begin(activity);
                generated=HissAuditionFiles.prepare(activity.getCacheDir(),active,p.revision(),24);
                String preparation=renderPerf+"\n"+auditionClock.finish("Audition preparation")+"\nRestoration job: "+RestorationProcessingService.executionReport();
                HissSession ready=active;HissAuditionFiles prepared=generated;
                RestorationProcessingService.completeOnMain(()->{
                    if(disposed){prepared.close();ready.close();return;}
                    if(cancelRequested){prepared.close();ready.close();finished();status.setText("Restoration cancelled. Prepare a new audition.");enable();return;}
                    session=ready;selected=p;files=prepared;preparationPerformance=preparation;finished();changedControls=false;
                    transportLabel.setText("00:00 / "+clock((int)Math.round(original.seconds()*1000)));
                    seek.setProgress(0);
                    String measurement=p.astra()!=null&&p.astra().band()!=null&&p.astra().band().available()?
                        String.format(Locale.US,"\nSelected-reference band reduction: %.2f dB (%d regions).",p.astra().band().medianDb(),p.astra().band().readings().size()):"";
                    summary.setText(p.detail()+measurement);
                    String proof=p.proof()==null?"":String.format(Locale.US,"\nTechnical check: %s • musical checks: %s\nLoudness change: %+.2f LU • peak: %.2f dBTP\nStrict Adaptive target median reduction: %s • protected residual worst: %.1f dB",p.proof().technicalSafe()?"pass":"refused",p.proof().safe()?"pass":"review required",p.proof().loudnessDelta(),p.proof().candidatePeakDb(),targetCount<4?"not measured (insufficient targets)":String.format(Locale.US,"%.2f dB (%d regions)",p.proof().medianTargetDb(),targetCount),p.proof().worstProtectedResidualDb());
                    if(chosenMethod==HissSession.Method.ASTRA_FLEXIBLE_TRIAL&&p.proof()!=null){
                        proof+=String.format(Locale.US,"\nProtected low-band worst: %.3f dB; protected tonal worst: %.3f dB. Not perceptual scores.",p.proof().worstProtectedLowDb(),p.proof().worstProtectedTonalDb());
                    }
                    if(p.astra()!=null){
                        var info=p.astra();
                        proof+="\n"+(info.band()==null?"Selected-reference band energy: not measured.":info.band().describe());
                        for(var r:info.references())proof+=String.format(Locale.US,"\nReference %.2f–%.2f s",r.start(),r.end());
                    }
                    detail.setText(p.detail()+String.format(Locale.US,"\nSelected depth: %.1f dB\nAudition gain: A %+.1f dB, B %+.1f dB, removed %+.1f dB",p.depth(),20*Math.log10(prepared.originalGain),20*Math.log10(prepared.restoredGain),20*Math.log10(prepared.residualGain))+proof+"\n\nLOCAL PERFORMANCE DIAGNOSTICS\n"+preparation);
                    if(chosenMethod==HissSession.Method.ASTRA_FLEXIBLE_TRIAL){
                        report=ReportIdentity.header(name,p.sourceHash(),original,null)+"\nAstra Flexible — AUDITION ONLY (not a master)"+
                                "\nOriginal PCM SHA-256: "+p.sourceHash()+"\nCandidate PCM SHA-256: "+p.candidateHash()+"\n"+detail.getText();
                        status.setText(p.proof()==null?"No eligible Flexible correction. Original retained; mastering handoff disabled.":"Flexible audition ready. Compare A, B and removed signal; mastering handoff disabled.");
                    }else status.setText(p.handoffEligible()?"Audition ready. Compare before approving.":"No eligible handoff. Review details; choose another method or Off.");
                    enable();
                });
            }catch(Throwable e){if(generated!=null)generated.close();if(active!=null)active.close();RestorationProcessingService.completeOnMain(()->failed("Restoration",e));}
        },e->{if(previous!=null)previous.close();failed("Restoration service",e);});
    }
    private void confirmMaster(){
        if(disposed||working||picking||changedControls||selected==null||!selected.handoffEligible())return;
        boolean warning=selected.needsReview();
        new AlertDialog.Builder(activity).setTitle(warning?"Review restoration audition":"Approve selected restoration?")
            .setMessage(warning?"Listen to original, restored and removed signal first. Reference-band energy may include wanted music. Approve only if you prefer the restored sound. Technical checks cannot be overridden.":"Master the selected recording using its approved floating-point PCM. No intermediate WAV conversion.")
            .setNegativeButton("Cancel",null).setPositiveButton(warning?"Reviewed — approve & master":"Approve & master",(d,w)->master(warning)).show();
    }
    private void master(boolean reviewed){
        if(disposed||working||picking||changedControls||selected==null||session==null||!selected.handoffEligible())return;
        release();working=true;progress.setIndeterminate(false);progress.setMax(100);progress.setProgress(0);status.setText("Mastering approved PCM…");enable();
        HissSession active=session;long token=selected.revision();String prep=preparationPerformance;
        StudioProgressMailbox updates=new StudioProgressMailbox();masterProgress=updates;
        submitForeground("Mastering approved recording",()->{
            File f=null;
            try{
                var masterClock=RestorationPerformance.begin(activity);
                active.approve(token,reviewed);
                var r=HissMasterHandoff.run(active,token,edit,updates::publish);
                String masterPerf=masterClock.finish("Approved handoff and final checks");
                var previewClock=RestorationPerformance.begin(activity);
                f=File.createTempFile("hiss-master-",".wav",activity.getCacheDir());
                try(OutputStream out=new FileOutputStream(f)){AudioEngine.writeWav(out,r.result().audio(),16,Math.min(1,AudioEngine.amp(-.2-r.independentPeakDb())),false);}
                String performance=prep+"\n"+masterPerf+"\n"+previewClock.finish("Final audition preparation")+"\nMastering job: "+RestorationProcessingService.executionReport();
                File ready=f;
                RestorationProcessingService.completeOnMain(()->{
                    if(disposed){ready.delete();active.close();return;}
                    if(cancelRequested){ready.delete();finished();status.setText("Mastering cancelled. The restoration audition is retained.");enable();return;}
                    receipt=r;masterFile=ready;report=r.result().report()+"\n\nLOCAL PERFORMANCE DIAGNOSTICS\n"+performance;exported=false;finished();
                    status.setText(String.format(Locale.US,"Master ready • %.2f LUFS • %.2f dBTP. Listen and export.",r.independentLufs(),r.independentPeakDb()));enable();
                });
            }catch(Throwable e){if(f!=null)f.delete();RestorationProcessingService.completeOnMain(()->{if(disposed)active.close();else failed("Mastering",e);});}
        },e->{if(disposed)active.close();else failed("Mastering service",e);});
    }
    private void pick(boolean useFlac){if(disposed||working||picking||receipt==null)return;pause();picking=true;enable();try{host.chooseExport(useFlac);}catch(RuntimeException e){picking=false;failed("Export picker",e);}}
    void exportResult(Uri uri,boolean useFlac){
        if(disposed||!picking)return;picking=false;
        if(uri==null||receipt==null){status.setText("Export cancelled.");enable();return;}
        var r=receipt;working=true;progress.setIndeterminate(true);status.setText("Exporting and verifying decoded PCM…");enable();
        worker.execute(()->{try{
            var exportClock=RestorationPerformance.begin(activity);
            if(!r.finalHash().equals(PcmFingerprint.sha256(r.result().audio())))throw new IOException("Master PCM changed");
            String verification=host.verifyExport(uri,r.result().audio(),useFlac,r.independentPeakDb(),edit.ceiling());
            String exportPerf=exportClock.finish(useFlac?"FLAC export and read-back":"WAV export and read-back");
            activity.runOnUiThread(()->{if(!disposed){report+="\n"+exportPerf+"\n\n"+verification;exported=true;working=false;status.setText("Export verified. Tap Copy verification report for details.");enable();}});
        }catch(Throwable e){activity.runOnUiThread(()->failed("Export not verified; check destination for incomplete file",e));}});
    }
    private void copy(){if(report.isEmpty())return;ClipboardManager cb=(ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);if(cb!=null)cb.setPrimaryClip(ClipData.newPlainText(receipt==null?"Restoration audition":"Restoration verification",report));status.setText(receipt==null?"Audition report copied.":"Verification report copied.");}
    private void failed(String stage,Throwable e){if(disposed)return;boolean cancelled=cancelRequested||e instanceof InterruptedIOException;finished();picking=false;status.setText(cancelled?stage+" cancelled.":stage+" failed: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()));if(selected==null)summary.setText(status.getText());enable();}
    private void clearFiles(){if(files!=null){files.close();files=null;}if(masterFile!=null){masterFile.delete();masterFile=null;}}
    private void requestClose(){if(disposed||working||picking)return;if(receipt!=null&&!exported)new AlertDialog.Builder(activity).setTitle("Discard unexported restoration master?").setNegativeButton("Keep working",null).setPositiveButton("Return",(d,w)->dialog.dismiss()).show();else dialog.dismiss();}
    void destroy(){dispose();if(dialog.isShowing())dialog.dismiss();}
    private void dispose(){
        if(disposed)return;disposed=true;synchronized(cancelLock){cancelRequested=true;if(runningThread!=null)runningThread.interrupt();}uiVisible=false;masterProgress=null;handler.removeCallbacks(tick);if(markerDialog!=null){markerDialog.close();markerDialog=null;}release();clearFiles();selected=null;receipt=null;
        // Don't block the UI on a synchronized session while worker processing is active.
        HissSession active=session;session=null;
        if(active!=null&&!working)active.close();
    }
}
