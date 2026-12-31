package com.sonicworks.studio;

import android.app.*;
import android.content.*;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.ExecutorService;
import java.util.Locale;

/** Explicit research audition; no result is admitted to Studio's mastering/restoration chain. */
final class RefinementDialog {
    interface Host {
        void chooseExport(boolean flac,boolean streaming);
        String verifyExport(Uri uri,AudioEngine.Audio audio,boolean flac,double peak,double ceiling)throws Exception;
        void closed();
    }
    private final Activity activity;
    private final ExecutorService worker;
    private final Host host;
    private final AudioEngine.Audio source;
    private final String rawHash,name;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private AlertDialog dialog,planDialog;
    private TextView status,report,time;
    private Button selectPlan,generate,finish,original,refined,play,wav,flac,close,blindButton,copyReport,quick;
    private RefinementBlindTrial blind;
    private String visibleReport="";
    private SeekBar seek;
    private RefinementSession.Proposal baseProposal,proposal;
    private RefinementSession.Result result;
    private int previewDuration; // zero means there is no preview; PCM lives only in worker scratch
    private String previewPreference="";
    private File a,b;
    private MediaPlayer player;
    private boolean working,picker,exporting,refinedSelected,streamingResult,visible=true,seekDragging,hostClosed;
    private volatile boolean stopped,destroyed;
    private volatile Thread active;
    private int position;
    RefinementDialog(Activity activity,ExecutorService worker,Host host,AudioEngine.Audio source,String rawHash,String name){
        this.activity=activity;this.worker=worker;this.host=host;this.source=source;this.rawHash=rawHash;this.name=name;
    }
    private int dp(int x){return Math.round(x*activity.getResources().getDisplayMetrics().density);}
    private TextView label(String text,int size){TextView v=new TextView(activity);v.setText(text);v.setTextColor(0xffedf4ff);v.setTextSize(size);v.setPadding(0,dp(5),0,dp(5));return v;}
    private Button button(LinearLayout root,String text,Runnable action){Button v=new Button(activity);v.setText(text);v.setAllCaps(false);v.setBackground(StudioSkin.button(activity,false));v.setTextColor(0xffedf4ff);v.setOnClickListener(w->action.run());LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(46));p.setMargins(0,dp(3),0,dp(3));root.addView(v,p);return v;}
    void show(){
        LinearLayout root=new LinearLayout(activity);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(15),dp(12),dp(15),dp(12));root.setBackground(StudioSkin.backdrop());
        root.addView(label(name+" • song-specific EQ",16));status=label("Analysing original…",14);root.addView(status);
        quick=button(root,"Listen to a 20-second comparison",this::preview);
        generate=button(root,"Prepare EQ version",()->render(false));
        finish=button(root,"Prepare streaming finish",()->render(true));
        root.addView(label("Streaming finish: EQ first, then level toward −14 LUFS with a −1 dBTP peak ceiling. No dehiss or reconstruction.",12));
        selectPlan=button(root,"Adjust EQ settings",this::choosePlan);
        original=button(root,"Original",()->select(blind!=null?blind.isRefined(false):false));refined=button(root,"EQ version",()->select(blind!=null?blind.isRefined(true):true));
        seek=new SeekBar(activity);seek.setMax(1000);root.addView(seek);time=label("00:00 / 00:00",13);root.addView(time);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar v){seekDragging=true;}
            public void onProgressChanged(SeekBar v,int p,boolean user){if(user)position=(int)(auditionMillis()*p/1000.0);}
            public void onStopTrackingTouch(SeekBar v){seekDragging=false;if(player!=null)player.seekTo(position);}
        });
        play=button(root,"Play",this::toggle);wav=button(root,"Export EQ version as WAV",()->choose(false));
        LinearLayout advanced=new LinearLayout(activity);advanced.setOrientation(LinearLayout.VERTICAL);
        Button more=button(root,"More options and measurements",()->{});
        more.setOnClickListener(v->{boolean show=advanced.getVisibility()!=View.VISIBLE;
            advanced.setVisibility(show?View.VISIBLE:View.GONE);more.setText(show?"Hide options and measurements":"More options and measurements");});
        root.addView(advanced);
        blindButton=button(advanced,"Start blind A/B",this::blindAction);flac=button(advanced,"Export EQ version as FLAC",()->choose(true));
        copyReport=button(advanced,"Copy EQ report",()->{android.content.ClipboardManager cm=(android.content.ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);cm.setPrimaryClip(ClipData.newPlainText("SonicWorks EQ",report.getText()));});
        report=label("Choose EQ only or a separate streaming level/peak finish. Original unchanged.",13);report.setTextIsSelectable(true);advanced.addView(report);
        advanced.setVisibility(View.GONE);
        close=button(root,"Close audition",this::closeRequested);
        ScrollView scroll=new ScrollView(activity);scroll.addView(root);
        dialog=new AlertDialog.Builder(activity).setTitle("Song-specific EQ").setView(scroll).create();
        dialog.setCancelable(false);dialog.setCanceledOnTouchOutside(false);dialog.show();refresh();
        launch("Analysing original…",()->{
            var p=RefinementSession.propose(source,rawHash);
            ui(()->{baseProposal=p;applyPlan(p);});
        });
    }
    private interface Job {void run()throws Exception;}
    private void ui(Runnable r){activity.runOnUiThread(()->{if(!stopped&&!destroyed)r.run();});}
    private void launch(String message,Job job){
        if(stopped||working)return;working=true;status.setText(message);refresh();
        try{worker.execute(()->{
            active=Thread.currentThread();
            try{if(!stopped)job.run();}
            catch(Exception|OutOfMemoryError e){ui(()->status.setText("Not completed: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage())));}
            finally{
                active=null;
                // A cancelled task must not leak its interrupt into the shared Studio executor.
                if(stopped)Thread.interrupted();
                activity.runOnUiThread(()->{working=false;exporting=false;if(stopped){finishClose();}else refresh();});
            }
        });}catch(RuntimeException e){working=false;exporting=false;status.setText("Cannot start refinement.");refresh();}
    }
    private void applyPlan(RefinementSession.Proposal p){
        release();if(a!=null)a.delete();if(b!=null)b.delete();a=null;b=null;result=null;previewDuration=0;previewPreference="";position=0;refinedSelected=false;streamingResult=false;blind=null;visibleReport="";
        proposal=p;report.setText(p.describe());
        status.setText(p.recipe().bypass()?"Original retained. Choose another research plan if desired.":p.anchor()?"Exact reference ready. Generate a matched audition.":"Experimental plan selected. Generate an audition before deciding.");
        refresh();
    }
    private void choosePlan(){
        if(stopped||working||picker||baseProposal==null)return;
        pause();final var base=baseProposal;var options=new java.util.ArrayList<String>();var plans=new java.util.ArrayList<RefinementSession.Proposal>();
        if(base.anchor()){options.add("Exact listening-approved reference");plans.add(base);}
        else if(RefinementTrialRecipes.find(rawHash,source.rate(),source.channels())!=null){
            options.add("This recording's provisional EQ trial");plans.add(base);
        }
        if(!base.analysis().recipe().bypass()){options.add("Narrow corrective trial");plans.add(base.trial(base.analysis().recipe(),"Narrow corrective trial"));}
        var broad=base.broad();
        if(broad!=null){
            var clarity=RefinementCalibratedAdvisor.clarity(broad,source.rate());
            if(!clarity.recipe().bypass()){
                options.add("Reference-informed clarity trial");plans.add(base.trial(clarity.recipe(),clarity.explanation()));
                addClaritySpatial(options,plans,base,clarity,broad.openPresence(),"open presence");
                addClaritySpatial(options,plans,base,clarity,broad.focusPresence(),"focus presence");
            }
            if(!broad.tonal().bypass()){options.add("Broad tonal clarity trial");plans.add(base.trial(broad.tonal(),"Broad tonal trial — persistent contrast"));}
            addSpatial(options,plans,base,broad.openPresence(),"Open presence (creative trial)");
            addSpatial(options,plans,base,broad.focusPresence(),"Focus presence (creative trial)");
            addSpatial(options,plans,base,broad.focusBass(),"Center low bass (creative trial)");
        }
        options.add("Edit custom EQ and side filters…");plans.add(null);
        options.add("Original only — bypass");plans.add(base.trial(new RefinementDsp.Recipe("Bypass",java.util.List.of(),java.util.List.of(),0,0),"Explicit bypass"));
        planDialog=new AlertDialog.Builder(activity).setTitle("Choose refinement plan").setItems(options.toArray(new String[0]),(d,index)->{
            var chosen=plans.get(index);if(chosen==null)editPlan();else applyPlan(chosen);
        }).setNegativeButton("Cancel",null).show();
    }
    private static void addClaritySpatial(java.util.List<String> labels,java.util.List<RefinementSession.Proposal> plans,
                                           RefinementSession.Proposal base,RefinementCalibratedAdvisor.Trial clarity,
                                           RefinementDsp.Filter side,String intent){
        if(side==null)return;
        String title="Clarity + "+intent;
        labels.add(title);plans.add(base.trial(new RefinementDsp.Recipe(title,clarity.recipe().eq(),java.util.List.of(side),0,0),
            clarity.explanation()+" Explicit creative side EQ: "+intent+"."));
    }
    private static void addSpatial(java.util.List<String> labels,java.util.List<RefinementSession.Proposal> plans,
                                   RefinementSession.Proposal base,RefinementDsp.Filter side,String intent){
        if(side==null)return;
        // Explicit creative choice; any available broad tonal reduction is a separate, disclosed option.
        labels.add(intent+" • side only");
        plans.add(base.trial(new RefinementDsp.Recipe(intent,java.util.List.of(),java.util.List.of(side),0,0),intent+" — only side EQ"));
        if(!base.broad().tonal().bypass()){
            labels.add("Broad tone + "+intent.toLowerCase(Locale.ROOT));plans.add(base.trial(new RefinementDsp.Recipe("Broad tone + "+intent,base.broad().tonal().eq(),java.util.List.of(side),0,0),"Broad tone + "+intent+" — explicit combination"));
        }
    }
    private record FilterEditor(Spinner kind,EditText hz,EditText q,EditText gain) {}
    private EditText numberField(String hint,String value,boolean signed){
        EditText field=new EditText(activity);field.setSingleLine(true);field.setHint(hint);field.setText(value);
        field.setTextColor(0xffedf4ff);field.setHintTextColor(0xffaebed0);field.setTextSize(13);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|(signed?android.text.InputType.TYPE_NUMBER_FLAG_SIGNED:0));return field;
    }
    private FilterEditor filterRow(LinearLayout root,String title,RefinementDsp.Filter existing){
        root.addView(label(title,13));LinearLayout row=new LinearLayout(activity);row.setOrientation(LinearLayout.HORIZONTAL);
        Spinner kind=new Spinner(activity);String[] types={"Off","Peak","Low shelf"};ArrayAdapter<String> adapter=new ArrayAdapter<>(activity,android.R.layout.simple_spinner_dropdown_item,types);kind.setAdapter(adapter);
        kind.setSelection(existing==null?0:existing.kind()==RefinementDsp.Kind.PEAK?1:2);
        kind.setContentDescription(title+" filter type");
        EditText hz=numberField("Hz",existing==null?"":String.format(Locale.US,"%.2f",existing.hz()),false),q=numberField("Q",existing==null?"":String.format(Locale.US,"%.9f",existing.q()),false),gain=numberField("dB",existing==null?"":String.format(Locale.US,"%.3f",existing.db()),true);
        hz.setContentDescription(title+" frequency Hz");q.setContentDescription(title+" Q");gain.setContentDescription(title+" gain dB");
        row.addView(kind,new LinearLayout.LayoutParams(0,dp(48),1.45f));
        for(EditText f:new EditText[]{hz,q,gain})row.addView(f,new LinearLayout.LayoutParams(0,dp(48),1));
        root.addView(row);return new FilterEditor(kind,hz,q,gain);
    }
    private static double value(EditText field){return Double.parseDouble(field.getText().toString().trim().replace(',','.'));}
    private java.util.List<RefinementDsp.Filter> readFilters(java.util.List<FilterEditor> editors){
        var result=new java.util.ArrayList<RefinementDsp.Filter>();
        for(FilterEditor e:editors){
            int k=e.kind().getSelectedItemPosition();if(k==0)continue;
            double hz=value(e.hz()),q=value(e.q()),gain=value(e.gain());
            if(!Double.isFinite(hz)||hz<20||hz>=source.rate()*.5||!Double.isFinite(q)||q<.1||q>20||!Double.isFinite(gain)||Math.abs(gain)>3)
                throw new IllegalArgumentException("Use 20 Hz to source Nyquist, Q 0.1–20, gain −3 to +3 dB; disable unused rows.");
            if(gain!=0)result.add(new RefinementDsp.Filter(k==1?RefinementDsp.Kind.PEAK:RefinementDsp.Kind.LOW,hz,q,gain));
        }
        return java.util.List.copyOf(result);
    }
    private void editPlan(){
        if(stopped||working||picker||proposal==null)return;
        final var seed=proposal.recipe();
        LinearLayout root=new LinearLayout(activity);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(12),dp(8),dp(12),dp(12));root.setBackground(StudioSkin.backdrop());
        root.addView(label("Edit an ordered research plan. This is not an exact reference reproduction. Loudness compensation will be remeasured; no limiter.",13));
        root.addView(label("Type / Frequency (Hz) / Q / Gain (dB)",12));
        var stereo=new java.util.ArrayList<FilterEditor>();var sides=new java.util.ArrayList<FilterEditor>();
        for(int i=0;i<4;i++)stereo.add(filterRow(root,"Stereo EQ "+(i+1),i<seed.eq().size()?seed.eq().get(i):null));
        for(int i=0;i<3;i++)sides.add(filterRow(root,"Side EQ "+(i+1),i<seed.side().size()?seed.side().get(i):null));
        ScrollView scroll=new ScrollView(activity);scroll.addView(root);
        AlertDialog d=new AlertDialog.Builder(activity).setTitle("Custom refinement filters").setView(scroll).setPositiveButton("Use plan",null).setNegativeButton("Cancel",null).create();
        planDialog=d;d.show();d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{var eq=readFilters(stereo);var side=readFilters(sides);var custom=new RefinementDsp.Recipe("Custom recording-specific trial",eq,side,0,0);applyPlan(baseProposal.trial(custom,"Manually edited plan; unvalidated, measured loudness matching"));d.dismiss();}
            catch(RuntimeException e){Toast.makeText(activity,"Invalid filter: "+(e.getMessage()==null?"check frequency, Q and gain":e.getMessage()),Toast.LENGTH_LONG).show();}
        });
    }
    private boolean hasAudition(){return result!=null||previewDuration>0;}
    private int auditionMillis(){return previewDuration>0?previewDuration:(int)(source.seconds()*1000);}
    private void clearAuditionFiles(){
        release();if(a!=null)a.delete();if(b!=null)b.delete();a=null;b=null;
    }
    private void preview(){
        if(working||picker||proposal==null||proposal.recipe().bypass()||hasAudition()||blind!=null)return;
        final var p=proposal;
        launch("Selecting and verifying a quick audition…",()->{
            var r=RefinementSession.preview(source,p);
            long bytes=44+3L*r.original().pcm().length;
            if(activity.getCacheDir().getUsableSpace()<2*bytes+16L*1024*1024)throw new IOException("Insufficient cache space for audition files.");
            File x=null,y=null;
            try{
                x=File.createTempFile("refine-original-",".wav",activity.getCacheDir());
                y=File.createTempFile("refine-candidate-",".wav",activity.getCacheDir());
                try(OutputStream o=new FileOutputStream(x)){AudioEngine.writeWav(o,r.original(),24,r.originalGain(),false);}
                try(OutputStream o=new FileOutputStream(y)){AudioEngine.writeWav(o,r.refined(),24,r.refinedGain(),false);}
                RefinementSession.verifyPreviewIdentity(source,r);RefinementDsp.interrupt();
                final File xx=x,yy=y;
                activity.runOnUiThread(()->{if(stopped||destroyed){xx.delete();yy.delete();return;}
                    clearAuditionFiles();a=xx;b=yy;previewDuration=(int)(r.original().seconds()*1000);position=0;refinedSelected=false;
                    report.setText(r.report());status.setText("Quick matched audition ready. Full-track generation required for export.");refresh();});
                x=null;y=null;
            }finally{if(x!=null)x.delete();if(y!=null)y.delete();}
        });
    }
    private void render(boolean streaming){
        if(working||picker||proposal==null||proposal.recipe().bypass()||blind!=null||
            (result!=null&&(!streaming||streamingResult)))return;
        pause();
        final RefinementSession.Proposal p=proposal;
        launch(streaming?"Preparing EQ and streaming finish…":"Preparing song-specific EQ…",()->{
            RefinementSession.Result eq=result!=null?result:RefinementSession.render(source,p);
            RefinementSession.Result r=streaming?StreamingFinish.render(source,eq,StreamingFinish.DEFAULT_TARGET,StreamingFinish.DEFAULT_CEILING):eq;
            long bytes=44+3L*source.pcm().length;
            if(activity.getCacheDir().getUsableSpace()<2*bytes+16L*1024*1024)throw new IOException("Insufficient cache space for the two audition files.");
            File x=null,y=null;
            try{
                x=File.createTempFile("refine-original-",".wav",activity.getCacheDir());
                y=File.createTempFile("refine-candidate-",".wav",activity.getCacheDir());
                try(OutputStream o=new FileOutputStream(x)){AudioEngine.writeWav(o,source,24,r.originalAuditionGain(),false);}
                try(OutputStream o=new FileOutputStream(y)){AudioEngine.writeWav(o,r.audio(),24,r.refinedAuditionGain(),false);}
                RefinementSession.verifyIdentity(source,r);RefinementDsp.interrupt();
                final File xx=x,yy=y;
                // Install or remove both on the UI thread even if the user closed meanwhile.
                activity.runOnUiThread(()->{if(stopped||destroyed){xx.delete();yy.delete();return;}clearAuditionFiles();a=xx;b=yy;result=r;streamingResult=streaming;previewDuration=0;position=0;refinedSelected=false;report.setText(r.report()+(previewPreference.isEmpty()?"":"\n\nQuick audition preference: "+previewPreference));status.setText(streaming?"Streaming finish ready. Compare at matched loudness.":"Matched audition ready. Listen to Original and Refined.");refresh();});
                x=null;y=null;
            }finally{if(x!=null)x.delete();if(y!=null)y.delete();}
        });
    }
    private void blindAction(){
        if(!hasAudition()||working||picker||stopped)return;
        if(blind==null){
            pause();
            visibleReport=report.getText().toString();
            blind=new RefinementBlindTrial(new java.security.SecureRandom().nextBoolean());
            // Always restart on A; pause stops identifying cues in the prior playback.
            select(blind.isRefined(false));
            report.setText("Labels hidden. Compare A and B at the same position and loudness. Choose a preference or reveal without voting.");
            status.setText("Blind A/B ready.");
            refresh();
            return;
        }
        pause();
        String[] labels={"Prefer A","Prefer B","No preference","Reveal without voting"};
        final RefinementBlindTrial activeTrial=blind;
        planDialog=new AlertDialog.Builder(activity).setTitle("Blind comparison result")
            .setItems(labels,(d,index)->{
                if(stopped||blind!=activeTrial)return;
                String outcome=activeTrial.result(RefinementBlindTrial.Preference.values()[index]);
                if(previewDuration>0)previewPreference=outcome;
                blind=null;report.setText(visibleReport+"\n\n"+outcome);visibleReport="";
                status.setText(outcome);refresh();
            }).setNegativeButton("Keep listening",null).show();
    }
    private void choose(boolean isFlac){
        if(working||picker||result==null||!result.exportable()||stopped||blind!=null)return;
        pause();picker=true;refresh();
        try{host.chooseExport(isFlac,streamingResult);}catch(RuntimeException e){picker=false;status.setText("Unable to open destination picker.");refresh();}
    }
    void exportResult(Uri uri,boolean isFlac){
        if(!picker||stopped)return;picker=false;
        if(uri==null){status.setText("Export cancelled.");refresh();return;}
        RefinementSession.Result r=result;
        if(r==null||!r.exportable()){status.setText("No eligible candidate.");refresh();return;}
        exporting=true;
        launch("Writing and verifying delivery…",()->{
            RefinementSession.verifyIdentity(source,r);
            double peak=ExportGuard.verify(r.audio(),r.ceilingDb());
            String receipt=host.verifyExport(uri,r.audio(),isFlac,peak,r.ceilingDb());
            RefinementSession.verifyIdentity(source,r);
            ui(()->{report.append("\n\n"+receipt+"\nSource PCM unchanged after export: PASS.");status.setText("Verified audio export complete.");});
        });
    }
    private void select(boolean useRefined){
        if(!hasAudition()||working||picker)return;
        boolean wasPlaying=player!=null&&player.isPlaying();savePosition();refinedSelected=useRefined;release();
        if(wasPlaying)start();refresh();
    }
    private void toggle(){if(!hasAudition()||working||picker)return;if(player!=null&&player.isPlaying())pause();else start();refresh();}
    private void start(){
        if(!visible||stopped)return;
        try{
            if(player==null){player=new MediaPlayer();player.setDataSource((refinedSelected?b:a).getAbsolutePath());player.prepare();player.seekTo(Math.min(position,Math.max(0,player.getDuration()-1)));player.setOnCompletionListener(p->{position=0;release();refresh();});}
            else if(seekDragging)player.seekTo(position);
            player.start();handler.removeCallbacks(ticker);handler.post(ticker);
        }catch(Exception e){release();status.setText("Playback unavailable: "+e.getMessage());}
    }
    private void savePosition(){if(player!=null)try{position=player.getCurrentPosition();}catch(Exception ignored){}}
    private void pause(){savePosition();if(player!=null)try{if(player.isPlaying())player.pause();}catch(Exception ignored){}handler.removeCallbacks(ticker);refresh();}
    private void release(){handler.removeCallbacks(ticker);if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}}
    private final Runnable ticker=new Runnable(){public void run(){if(stopped||!visible||player==null)return;if(!seekDragging)savePosition();refresh();handler.postDelayed(this,200);}};
    private static String clock(int ms){int sec=ms/1000;return String.format(Locale.US,"%02d:%02d",sec/60,sec%60);}
    private void refresh(){
        if(dialog==null||stopped)return;
        boolean ready=hasAudition()&&!working&&!picker;
        selectPlan.setEnabled(!working&&!picker&&baseProposal!=null&&blind==null);
        generate.setEnabled(!working&&!picker&&blind==null&&proposal!=null&&!proposal.recipe().bypass()&&result==null);
        finish.setEnabled(!working&&!picker&&blind==null&&proposal!=null&&!proposal.recipe().bypass()&&!streamingResult);
        quick.setEnabled(!working&&!picker&&blind==null&&proposal!=null&&!proposal.recipe().bypass()&&!hasAudition());
        original.setEnabled(ready);refined.setEnabled(ready);play.setEnabled(ready);seek.setEnabled(ready);
        if(blind==null){
            original.setText(refinedSelected?"Original":"▶ Original");String label=streamingResult?"Streaming version":"EQ version";refined.setText(refinedSelected?"▶ "+label:label);
        }else{
            boolean aSelected=refinedSelected==blind.isRefined(false);
            original.setText(aSelected?"▶ A":"A");refined.setText(aSelected?"B":"▶ B");
        }
        blindButton.setEnabled(ready);blindButton.setText(blind==null?"Start blind A/B":"Reveal / record preference");
        copyReport.setEnabled(blind==null);
        play.setText(player!=null&&player.isPlaying()?"Pause":"Play");
        if(!seekDragging&&auditionMillis()>0)seek.setProgress((int)((long)position*1000/auditionMillis()));
        time.setText((previewDuration>0?"Excerpt • ":"")+clock(position)+" / "+clock(auditionMillis()));
        wav.setText(streamingResult?"Export streaming WAV":"Export EQ version as WAV");
        flac.setText(streamingResult?"Export streaming FLAC":"Export EQ version as FLAC");
        wav.setEnabled(ready&&blind==null&&result!=null&&result.exportable());flac.setEnabled(ready&&blind==null&&result!=null&&result.exportable());
        close.setText(working?"Cancel and close":"Close audition");close.setEnabled(!picker&&!exporting);
    }
    void suspendUi(){visible=false;pause();}
    void resumeUi(){visible=true;refresh();}
    private void closeRequested(){
        if(stopped||exporting)return;stopped=true;release();
        if(working){status.setText("Cancelling…");close.setEnabled(false);Thread t=active;if(t!=null)t.interrupt();}
        else finishClose();
    }
    private void finishClose(){
        release();if(a!=null)a.delete();if(b!=null)b.delete();a=null;b=null;result=null;previewDuration=0;previewPreference="";proposal=null;baseProposal=null;blind=null;visibleReport="";
        if(planDialog!=null&&planDialog.isShowing())planDialog.dismiss();planDialog=null;
        if(dialog!=null&&dialog.isShowing())dialog.dismiss();
        if(!destroyed&&!hostClosed){hostClosed=true;host.closed();}
    }
    static void cleanupOld(File dir){
        File[] files=dir.listFiles((d,n)->(n.startsWith("refine-original-")||n.startsWith("refine-candidate-"))&&n.endsWith(".wav"));
        if(files!=null)for(File f:files)if(System.currentTimeMillis()-f.lastModified()>24L*60*60*1000)f.delete();
    }
    void destroy(){destroyed=true;stopped=true;Thread t=active;if(t!=null)t.interrupt();finishClose();}
}

