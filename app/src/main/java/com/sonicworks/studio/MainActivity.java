package com.sonicworks.studio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private static final int BG=0xff070b13,PANEL=0xff111827,LINE=0xff344158,TEXT=0xffedf4ff,MUTED=0xffaebed0,ACCENT=0xff36d9ef;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ArrayDeque<RepairEditState> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private final ArrayList<View> controls=new ArrayList<>();
    private AudioEngine.Audio source; private AudioEngine.Metrics sourceMetrics;
    private AudioEngine.Result rendered; private AudioEngine.Edit applied;
    private Set<CorrectionTimeline.Region> appliedExclusions=Set.of();
    private RepairEditState recoveredRequest;
    private Button resumeProjectRender,pcmStorageTest,largePcmTest;
    private File originalPreview,masterPreview,alternatePreview,monitorPreview; private boolean auditionAlternate=false; private String alternateName=""; private float[][] alternateWave; private Button alternateButton,monitorButton; private Spinner monitorPicker; private MediaPlayer player;
    private String fileName="No recording loaded", mode="Auto Studio";
    private String releaseEvidence="",wavEvidence="NOT RUN",flacEvidence="NOT RUN";
    private AudioEngine.Audio evidenceAudio;
    private Button copyRelease,copyBatch,closeRecording,freshSession,acrWorkbenchButton,dsrWorkbenchButton,unifiedAuditionButton;
    private android.os.Binder resetLifetime;
    private boolean resetPickerPending;
    private void resetReleaseEvidence(AudioEngine.Audio a){evidenceAudio=a;releaseEvidence="NOT RUN";wavEvidence=flacEvidence="NOT RUN";}
    private String shortReleaseReport(){return ReportIdentity.header(fileName,sourceHash,source,applied)+"\n\nRELEASE VALIDATION SUMMARY (advisory; not certified)\n"+format(rendered.after())+"\n\n"+releaseEvidence+"\nWAV delivery: "+wavEvidence+"\nFLAC delivery: "+flacEvidence+"\nListening approval: not measured.";}
    private boolean busy=false,master=false,setting=false,closed=false;
    private TextView title,subtitle,status,metrics,report,reportSummary,time,modeLabel,abLabel,selection;
    private Button timelineStudio,timelineAnalysis,loopButton; private Spinner deltaGainPicker; private int loopStart=-1,loopEnd=-1; private boolean loopSeeking=false;
    private Button play,ab,undoButton,redoButton,export,open,runButton,applyButton,codecCheck,codecCancel,releaseCheck; private StreamingCodecCheck.Control codecControl; private Spinner modePicker,exportFormat; private final ArrayList<LinearLayout> pages=new ArrayList<>(); private final ArrayList<Button> tabs=new ArrayList<>(); private ScrollView studioScroll;
    private ProgressBar progress; private WaveView wave; private SeekBar seek,start,end,fadeIn,fadeOut,bass,treble,gain,strength,bellFrequency,bellGain,bellQ,bell2Frequency,bell2Gain,bell2Q,bell3Frequency,bell3Gain,bell3Q; private EqView eqView; private AlternateStorage alternateStorage; private AudioEngine.Metrics alternateMetrics; private double alternateScale=1,sourceVolume=1; private Button exportAlternate; private TextView analysisSummary,comparisonSummary; private Button preferRender,referenceAdvanced,preferredMode; private int referenceRate;private MeterHistory.Reading sourceHistory,outputHistory;private ProDynamics.Masking sourceMasking,outputMasking; private final ArrayList<ComparisonRow> comparisons=new ArrayList<>(); private String comparisonHash="";
    private volatile boolean stopBatch=false; private boolean batchActive=false; private Button batchStop,batchResume,batchClear,restorationControls,capacityButton; private QualityIntelligence.Translation sourceTranslation,outputTranslation; private TextView modeHelp; private float[][] sourceWave,outputWave; private Spinner target,ceiling,batchModePicker; private StudioDiagnostics.Scan sourceScan,outputScan,referenceScan; private TextView detailScan,referenceLabel,batchLabel; private SpectrumView spectrum; private SectionView sectionView; private Button referenceApply,batchRun,batchPick; private final ArrayList<Uri> batchUris=new ArrayList<>(); private Uri sourceUri; private String sourceHash; private Button checkpointSave,checkpointOpen; private TextView checkpointLabel; private org.json.JSONObject pendingRecovery; private boolean checkpointReady=false; private AudioEngine.Audio checkedExportAudio; private Object checkedExportIdentity; private double checkedExportPeak; private boolean checkedCompatible;
    private HissPreviewDialog hissDialog;
    private RefinementDialog refinementDialog;
    private int position=0;
    private TextView dashboardLufs,dashboardPeak,dashboardKind,dashboardCodec,dashboardWav,dashboardFlac;
    private Button dashboardExport,dashboardValidate;
    private boolean studioVisible;
    private final Runnable ticker=new Runnable(){public void run(){if(closed||!studioVisible)return;refreshTransport();handler.postDelayed(this,150);}};

    @Override public void onCreate(Bundle b){super.onCreate(b);build();worker.execute(()->{DiskPcmStore.cleanupOld(getCacheDir(),System.currentTimeMillis());RefinementDialog.cleanupOld(getCacheDir());});
        if(b==null&&getIntent().getBooleanExtra(SessionResetActivity.OPEN_PICKER,false)){resetPickerPending=true;getIntent().removeExtra(SessionResetActivity.OPEN_PICKER);}
    }
    @Override protected void onPostResume(){super.onPostResume();if(resetPickerPending){resetPickerPending=false;handler.post(()->{if(!closed&&!busy&&source==null)pickAudio(1,false);});}}
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
    private GradientDrawable shape(int c,int radius,int border){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView text(String t,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);v.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));return v;}
    private void add(LinearLayout l,View v,int h){l.addView(v,new LinearLayout.LayoutParams(-1,h<0?h:dp(h)));}
    private void gap(LinearLayout l,int h){add(l,new Space(this),h);}
    private void weight(LinearLayout l,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(48),1);p.setMargins(dp(3),0,dp(3),0);l.addView(v,p);}
    private LinearLayout panel(LinearLayout root,String heading){LinearLayout l=column();l.setPadding(dp(14),dp(13),dp(14),dp(13));l.setBackground(StudioSkin.glass(this,false));add(root,l,-2);if(!heading.isEmpty()){add(l,text(heading,13,ACCENT,true),-2);gap(l,9);}gap(root,12);return l;}
    private Button button(String label,boolean primary,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(13);b.setTextColor(primary?BG:TEXT);b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setBackground(StudioSkin.button(this,primary));b.setPadding(dp(5),0,dp(5),0);b.setMinHeight(0);b.setMinimumHeight(0);b.setOnClickListener(v->action.run());controls.add(b);return b;}
    private SeekBar slider(LinearLayout parent,String name,int max,int initial,java.util.function.IntFunction<String> format){
        LinearLayout r=row();TextView label=text(name,13,TEXT,false),value=text(format.apply(initial),13,ACCENT,true);r.addView(label,new LinearLayout.LayoutParams(0,-2,1));r.addView(value);add(parent,r,-2);
        SeekBar s=new SeekBar(this);s.setMax(max);s.setProgress(initial);s.setProgressTintList(ColorStateList.valueOf(ACCENT));s.setThumbTintList(ColorStateList.valueOf(ACCENT));s.setContentDescription(name);add(parent,s,36);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar bar,int p,boolean user){value.setText(format.apply(p));if(user&&!setting){updateSelection();modeLabel.setText(mode+" • unapplied settings");}}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        controls.add(s);return s;
    }
    private Spinner spinner(LinearLayout parent,String name,String[] values,int initial){
        LinearLayout r=row();TextView label=text(name,13,TEXT,false);r.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        Spinner s=new Spinner(this);ArrayAdapter<String> ad=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(ad);s.setSelection(initial);s.setContentDescription(name);if(name.equals("Processing mode")||name.equals("Batch mode")||name.equals("File format")||name.equals("Monitor")){add(parent,labelForMode(name),-2);add(parent,s,48);}else{r.addView(s,new LinearLayout.LayoutParams(dp(125),dp(45)));add(parent,r,-2);}controls.add(s);return s;
    }
    private TextView labelForMode(String name){return text(name,13,TEXT,false);}
    private void build(){
        LinearLayout shell=column();shell.setBackground(StudioSkin.backdrop());shell.setPadding(dp(10),dp(8),dp(10),dp(8));
        ScrollView scroll=new ScrollView(this);studioScroll=scroll;scroll.setFillViewport(true);LinearLayout root=column();root.setPadding(dp(3),dp(8),dp(3),dp(12));scroll.addView(root);
        LinearLayout head=row();ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.studio_icon);logo.setContentDescription("SonicWorks Studio");head.addView(logo,new LinearLayout.LayoutParams(dp(42),dp(42)));LinearLayout names=column();names.setPadding(dp(7),0,0,0);TextView wordmark=text("SonicWorks Studio",21,TEXT,true);android.text.SpannableString brand=new android.text.SpannableString("SonicWorks Studio");brand.setSpan(new android.text.style.ForegroundColorSpan(StudioSkin.VIOLET),11,17,0);wordmark.setText(brand);add(names,wordmark,-2);TextView tagline=text("PROFESSIONAL MASTERING SUITE",9,MUTED,true);tagline.setLetterSpacing(.06f);add(names,tagline,-2);head.addView(names,new LinearLayout.LayoutParams(0,-2,1));TextView version=text("1.3 ASTRA",9,ACCENT,true);version.setPadding(dp(6),dp(6),dp(6),dp(6));version.setBackground(StudioSkin.glass(this,true));head.addView(version);add(shell,head,-2);gap(shell,10);LinearLayout nav=row();String[] labels={"Studio","Editor","Analysis","Export"};for(int i=0;i<labels.length;i++){final int index=i;Button tab=button(labels[i],false,()->showPage(index));controls.remove(tab);tabs.add(tab);weight(nav,tab);}add(shell,nav,-2);gap(shell,5);shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout studio=column(),editor=column(),analysis=column(),delivery=column();for(LinearLayout page:new LinearLayout[]{studio,editor,analysis,delivery}){pages.add(page);add(root,page,-2);}LinearLayout p=panel(studio,"SOURCE & TRANSPORT");
        title=text(fileName,18,TEXT,true);title.setMaxLines(2);add(p,title,-2);subtitle=text("Import WAV, FLAC or supported audio",12,MUTED,false);add(p,subtitle,-2);gap(p,12);
        open=button("Open audio",true,this::pick);add(p,open,48);gap(p,8);wave=new WaveView();add(p,wave,168);gap(p,5);
        seek=new SeekBar(this);seek.setMax(10000);seek.setThumbTintList(ColorStateList.valueOf(ACCENT));seek.setProgressTintList(ColorStateList.valueOf(ACCENT));seek.setContentDescription("Playback position");add(p,seek,32);controls.add(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int v,boolean user){if(user)seekFraction(v/10000.0);}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        LinearLayout tr=row();time=text("00:00 / 00:00",13,MUTED,true);tr.addView(time,new LinearLayout.LayoutParams(0,-2,1));abLabel=text("SOURCE",12,ACCENT,true);tr.addView(abLabel);add(p,tr,-2);gap(p,7);
        LinearLayout transport=row();weight(transport,button("Restart",false,()->seekFraction(0)));play=button("Play",true,this::togglePlayback);weight(transport,play);ab=button("A / B",false,this::switchAB);weight(transport,ab);add(p,transport,-2);gap(p,8);
        LinearLayout eqOnly=panel(studio,"SONG-SPECIFIC EQ");
        add(eqOnly,text("One recording, its own EQ settings. Compare at matched loudness, then save EQ only or add a streaming level/peak finish. Restoration stays separate.",12,MUTED,false),-2);
        add(eqOnly,button("Start song-specific EQ",true,this::openRefinement),50);
        LinearLayout advancedStudio=column();
        Button advancedToggle=button("Show advanced Studio tools",false,()->{});controls.remove(advancedToggle);
        advancedToggle.setOnClickListener(v->{boolean show=advancedStudio.getVisibility()!=View.VISIBLE;
            advancedStudio.setVisibility(show?View.VISIBLE:View.GONE);
            advancedToggle.setText(show?"Hide advanced Studio tools":"Show advanced Studio tools");});
        add(studio,advancedToggle,46);add(studio,advancedStudio,-2);advancedStudio.setVisibility(View.GONE);
        buildDashboard(advancedStudio);
        LinearLayout hiss=panel(advancedStudio,"PRE-MASTER RESTORATION");
        add(hiss,text("Broadband hiss • choose strength, compare, approve, then master. Experimental and separate from the current Studio result.",12,MUTED,false),-2);
        add(hiss,button("Open hiss restoration",true,this::openHissRestoration),50);
        LinearLayout unified=panel(advancedStudio,"RESEARCH AUDITION");
        add(unified,text("One WAV • compare refinement, digital reconstruction and analogue character in a matched passage.",12,MUTED,false),-2);
        unifiedAuditionButton=button("Open Research Audition",true,this::openUnifiedAudition);add(unified,unifiedAuditionButton,50);
        LinearLayout acr=panel(advancedStudio,"ANALOGUE CHARACTER RECONSTRUCTION");
        add(acr,text("Original Valve I and Hybrid Tape K • offline matched audition • isolated research session.",12,MUTED,false),-2);
        acrWorkbenchButton=button("Open ACR Workbench",true,this::openAcrWorkbench);add(acr,acrWorkbenchButton,50);
        LinearLayout dsr=panel(advancedStudio,"DIGITAL SOUND RECONSTRUCTION");
        add(dsr,text("Recovered E, C, D, G and H • matched original/processed audition • verified PCM24 WAV.",12,MUTED,false),-2);
        dsrWorkbenchButton=button("Open DSR Workbench",true,this::openDsrWorkbench);add(dsr,dsrWorkbenchButton,50);
        LinearLayout m=panel(analysis,"AUDIO DIAGNOSTICS");metrics=text("Import audio to measure loudness, peaks and stereo integrity.",14,TEXT,false);metrics.setLineSpacing(dp(4),1);analysisSummary=text("Open audio to begin.",15,ACCENT,true);add(m,analysisSummary,-2);gap(m,8);add(m,metrics,-2);gap(m,12);detailScan=text("Detailed measurements appear after import.",13,MUTED,false);Button showDetails=button("Show detailed diagnostics",false,()->{});showDetails.setOnClickListener(v->{boolean visible=detailScan.getVisibility()!=View.VISIBLE;detailScan.setVisibility(visible?View.VISIBLE:View.GONE);showDetails.setText(visible?"Hide detailed diagnostics":"Show detailed diagnostics");});add(m,showDetails,46);detailScan.setVisibility(View.GONE);add(m,detailScan,-2);gap(m,8);spectrum=new SpectrumView();add(m,spectrum,180);add(m,text("Green: source • blue: rendered | Relative band energy (dB, −45 to 0) | labels are lower band edges in Hz",11,MUTED,false),-2);gap(m,10);sectionView=new SectionView();add(m,sectionView,110);add(m,text("3-second RMS timeline • green source / blue output • −60 to 0 dBFS • horizontal scale is relative duration",11,MUTED,false),-2);
        LinearLayout compare=panel(analysis,"MASTER COMPARISON");comparisonSummary=text("Render multiple modes on the same source and range to compare metrics.",12,TEXT,false);comparisonSummary.setLineSpacing(dp(3),1);add(compare,comparisonSummary,-2);gap(compare,8);preferRender=button("Prefer selected master",false,this::recordPreference);add(compare,preferRender,46);gap(compare,8);preferredMode=button("Suggest preferred mode",false,this::suggestPreferredMode);add(compare,preferredMode,46);add(compare,text("Explicit local choices can suggest a mode after confirmation. No automatic DSP changes or sound-quality ranking.",11,MUTED,false),-2);add(compare,button("Clear saved preferences",false,()->new AlertDialog.Builder(this).setTitle("Clear listening preferences?").setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{getPreferences(0).edit().remove("listeningPreferences").apply();refreshComparison();}).show()),46);
        LinearLayout auto=panel(advancedStudio,"");auto.setBackground(StudioSkin.glass(this,true));add(auto,new StudioSkin.Hero(this),94);TextView heroTitle=text("Integrated Auto Studio",22,TEXT,true);heroTitle.setGravity(Gravity.CENTER);add(auto,heroTitle,-2);TextView heroSub=text("EVIDENCE-DRIVEN MASTERING",10,MUTED,true);heroSub.setLetterSpacing(.12f);heroSub.setGravity(Gravity.CENTER);add(auto,heroSub,-2);gap(auto,9);TextView stages=text("Restore   ·   Analyse   ·   Correct   ·   Verify",12,ACCENT,true);stages.setGravity(Gravity.CENTER);add(auto,stages,-2);gap(auto,10);add(auto,button("Run Integrated Auto Studio",true,()->renderMode("Integrated Auto Studio")),52);gap(auto,10);
        modeLabel=text("Auto Studio • no render yet",13,MUTED,false);add(auto,modeLabel,-2);gap(auto,9);
        modePicker=spinner(auto,"Processing mode",new String[]{"Auto Studio","Integrated Auto Studio","Intelligent Correction","Correction Arbitration","Normalized Arbitration","Adaptive Arbitration","Adaptive Spectral Correction","Verified High-Frequency Correction","Preservation Master","Restoration Lab","Verified Noise Repair","Impulse Repair Audition","Auto Producer","Auto Producer Pro","Auto Producer Pro v2","Auto Producer Pro v3","Auto Producer Pro v4","Auto Producer Pro v5","Auto Producer Pro v6","Auto Producer Pro v7","Auto Producer Pro v8","Verified Multiband","Oversampled Harmonics","Micro-Impulse Repair","Verified Sections","Verified Resonance","Verified Restore","Spectral Stereo","Reference Master","Auto Master","Natural Master","Enhanced Master","Section Master","Adaptive Sections","Creative Clarity","Creative Warmth","Creative Depth","Presence Focus","Studio Polish","Stereo Precision","Transient Detail","Dynamic Presence","Harshness Control","Bass Focus","Intelligent De-Esser","Dynamic Bass","Multiband Control","Harmonic Detail","Profile Acoustic","Profile Rock","Profile Pop","Profile Vintage","Restore & Master","Smart Restore","Adaptive Preview","Clarity Preview","Auto Repair","Click Repair","Whistle Repair","Noise Repair","Rumble Repair","Hum Repair 50 Hz","Hum Repair 60 Hz","Manual"},0);
        modeHelp=text("Balanced automatic analysis and correction.",12,MUTED,false);add(auto,modeHelp,-2);gap(auto,8);
        modePicker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(android.widget.AdapterView<?> p,View v,int i,long id){mode=p.getItemAtPosition(i).toString();modeLabel.setText(mode+" • ready");modeHelp.setText(modeDescription(mode));if(applyButton!=null)applyButton.setText("Apply edits • "+mode);if(runButton!=null)runButton.setText("Run "+mode);}public void onNothingSelected(android.widget.AdapterView<?> p){}});
        runButton=button("Run Auto Studio",true,()->renderMode(modePicker.getSelectedItem().toString()));add(auto,runButton,52);gap(auto,8);
        gap(auto,6);
        strength=slider(auto,"Auto strength",100,80,v->v+"%");
        target=spinner(auto,"Target loudness",new String[]{"-19","-16","-14","-12","-11"},2);
        ceiling=spinner(auto,"Estimated peak ceiling",new String[]{"-1","-1.5","-2","-3"},0);
        add(auto,text("Loudness is a goal, not a requirement. Peak safety takes priority. Auto modes compare conservative and adaptive DSP when justified; no neural model.",12,MUTED,false),-2);
        buildDeliveryDashboard(advancedStudio);
        LinearLayout projectTools=foldout(advancedStudio,"Recording & project recovery");
        closeRecording=button("Save & close recording",false,this::confirmCloseRecording);add(projectTools,closeRecording,46);gap(projectTools,8);freshSession=button("Fresh Studio session",false,this::confirmFreshSession);add(projectTools,freshSession,46);gap(projectTools,8);LinearLayout project=row();checkpointSave=button("Save project",false,this::saveCheckpoint);checkpointOpen=button("Recent projects",false,this::recoverCheckpoint);weight(project,checkpointSave);weight(project,checkpointOpen);add(projectTools,project,48);gap(projectTools,6);resumeProjectRender=button("Re-render recovered project",false,this::resumeProjectRender);add(projectTools,resumeProjectRender,46);checkpointLabel=text(getPreferences(0).contains("checkpoint")?"Saved project available. Tap Recent projects.":"No saved project yet. Opening audio creates an automatic recovery checkpoint.",11,MUTED,false);add(projectTools,checkpointLabel,-2);gap(projectTools,12);
        LinearLayout listeningTools=foldout(advancedStudio,"Advanced listening & correction timeline");
        alternateButton=button("Audition alternate candidate",false,this::switchAlternate);add(listeningTools,alternateButton,46);gap(listeningTools,8);monitorPicker=spinner(listeningTools,"Monitor",new String[]{"Full range","Mono","Small speaker","Phone","Delta (master - source)","Delta (master - restored)"},0);monitorButton=button("Apply preview monitor",false,this::applyMonitor);add(listeningTools,monitorButton,46);deltaGainPicker=spinner(listeningTools,"Delta listening gain",new String[]{"0 dB","+6 dB","+12 dB","+18 dB","+24 dB"},0);add(listeningTools,text("Delta gain applies when preparing the monitor; peak capped. Start at 0 dB and keep device volume comfortable.",11,MUTED,false),-2);add(listeningTools,text("Monitor affects listening only. Delta subtracts gain-aligned selected source from current master; select master or alternate first. Export never uses delta.",11,MUTED,false),-2);gap(listeningTools,8);timelineStudio=button("Correction timeline / audition",false,this::openTimeline);add(listeningTools,timelineStudio,46);loopButton=button("Target loop: off",false,()->{clearTargetLoop();status.setText("Target loop disabled.");});add(listeningTools,loopButton,46);add(listeningTools,text("Amber waveform marks show accepted local control targets, not every changed sample.",11,MUTED,false),-2);

        LinearLayout visuals=panel(analysis,"SPECTROGRAM & STEREO VECTORSCOPE");
        add(visuals,text("Sampled offline visual analysis. Logarithmic frequency axis; fixed absolute level scale. Stereo mid/side density uses original sample amplitudes, not playback gain.",12,MUTED,false),-2);
        add(visuals,button("Analyse selected source visually",false,()->visualAnalysis(false)),46);
        add(visuals,button("Analyse rendered audio visually",false,()->visualAnalysis(true)),46);
        LinearLayout repairPanel=panel(advancedStudio,"RESTORATION LAB");
        add(repairPanel,text("Repair the selected original audio without automatic mastering. Strength and peak ceiling apply; target loudness does not. Keep manual EQ, gain and fades neutral. For one-step repair and mastering use Integrated Auto Studio. Separate restoration mode still supports repaired-copy export.",12,MUTED,false),-2);gap(repairPanel,8);
        add(repairPanel,button("Inspect potential defects (no changes)",false,this::inspectRestoration),46);
        restorationControls=button("Run synthetic restoration tests",false,this::runRestorationControls);add(repairPanel,restorationControls,46);
        add(repairPanel,button("Benchmark local detector (60 s)",false,this::benchmarkDetector),46);
        add(repairPanel,button("Run verified restoration",false,()->renderMode("Restoration Lab")),46);
        add(repairPanel,button("Audition ambiguous impulse repairs",false,()->new AlertDialog.Builder(this).setTitle("Experimental impulse audition").setMessage("This mode may change natural musical transients. Use A/B and delta audition; conservative Restoration Lab is preferred for automatic repair.").setNegativeButton("Cancel",null).setPositiveButton("Audition",(d,w)->renderMode("Impulse Repair Audition")).show()),46);
        add(repairPanel,button("Run verified noise repair",false,()->renderMode("Verified Noise Repair")),46);
        LinearLayout refPanel=panel(advancedStudio,"REFERENCE MATCHING");
        referenceLabel=text("Optional: choose a comparable reference recording. Suggestions are broad, capped EQ adjustments.",13,MUTED,false);add(refPanel,referenceLabel,-2);gap(refPanel,8);
        add(refPanel,button("Load reference audio",false,()->pickAudio(4,false)),46);gap(refPanel,8);
        referenceApply=button("Apply suggested shelves to editor",false,this::applyReference);add(refPanel,referenceApply,46);gap(refPanel,8);referenceAdvanced=button("Fit 5-band reference EQ",false,this::applyAdvancedReference);add(refPanel,referenceAdvanced,46);gap(refPanel,8);add(refPanel,button("Run verified reference master",false,()->{if(source==null||referenceScan==null||busy){status.setText("Load a source and reference first.");return;}renderMode("Reference Master");}),46);add(refPanel,button("Clear loaded reference",false,()->{if(!busy){referenceScan=null;referenceRate=0;referenceLabel.setText("No reference loaded.");enable();}}),46);add(refPanel,text("Manual fit replaces current EQ only after confirmation. Verified Reference Master uses the selected range and loaded reference; reference is session-only, reload it after recovery. Avoid applying manual reference EQ twice.",11,MUTED,false),-2);
        LinearLayout edit=panel(editor,"PRECISION EDITOR");
        selection=text("Full source range",13,MUTED,false);add(edit,selection,-2);gap(edit,8);
        start=slider(edit,"Trim start",1000,0,v->String.format(Locale.US,"%.1f%%",v/10.0));
        end=slider(edit,"Trim end",1000,1000,v->String.format(Locale.US,"%.1f%%",v/10.0));
        fadeIn=slider(edit,"Fade in",100,0,v->String.format(Locale.US,"%.1f s",v/10.0));
        fadeOut=slider(edit,"Fade out",100,0,v->String.format(Locale.US,"%.1f s",v/10.0));
        bass=slider(edit,"Low shelf",120,60,v->String.format(Locale.US,"%+.1f dB",(v-60)/10.0));
        treble=slider(edit,"High shelf",120,60,v->String.format(Locale.US,"%+.1f dB",(v-60)/10.0));
        gain=slider(edit,"Manual gain",240,120,v->String.format(Locale.US,"%+.1f dB",(v-120)/10.0));
        gap(edit,8);add(edit,text("PARAMETRIC EQ • THREE BANDS",13,ACCENT,true),-2);eqView=new EqView();add(edit,eqView,150);add(edit,text("Combined bell response • 40 Hz–12 kHz • manual shelves not shown",11,MUTED,false),-2);gap(edit,8);add(edit,text("BAND 1",12,ACCENT,true),-2);
        bellFrequency=slider(edit,"Center frequency",1000,frequencyPosition(1000),v->String.format(Locale.US,"%.0f Hz",frequency(v)));
        bellGain=slider(edit,"Bell gain",120,60,v->String.format(Locale.US,"%+.1f dB",(v-60)/10.0));
        bellQ=slider(edit,"Q / bandwidth",77,7,v->String.format(Locale.US,"%.1f",.3+v/10.0));
        gap(edit,8);add(edit,text("BAND 2",12,ACCENT,true),-2);
        bell2Frequency=slider(edit,"Center frequency",1000,frequencyPosition(300),v->String.format(Locale.US,"%.0f Hz",frequency(v)));
        bell2Gain=slider(edit,"Bell gain",120,60,v->String.format(Locale.US,"%+.1f dB",(v-60)/10.0));
        bell2Q=slider(edit,"Q / bandwidth",77,7,v->String.format(Locale.US,"%.1f",.3+v/10.0));
        gap(edit,8);add(edit,text("BAND 3",12,ACCENT,true),-2);
        bell3Frequency=slider(edit,"Center frequency",1000,frequencyPosition(3500),v->String.format(Locale.US,"%.0f Hz",frequency(v)));
        bell3Gain=slider(edit,"Bell gain",120,60,v->String.format(Locale.US,"%+.1f dB",(v-60)/10.0));
        bell3Q=slider(edit,"Q / bandwidth",77,7,v->String.format(Locale.US,"%.1f",.3+v/10.0));
        gap(edit,6);applyButton=button("Apply edits • Auto Studio",true,()->renderMode(modePicker.getSelectedItem().toString()));add(edit,applyButton,48);gap(edit,8);
        LinearLayout history=row();undoButton=button("Undo",false,()->history(false));redoButton=button("Redo",false,()->history(true));weight(history,undoButton);weight(history,redoButton);weight(history,button("Reset",false,()->{if(source!=null)startRender(AudioEngine.Edit.initial(source),0);}));add(edit,history,-2);
        LinearLayout q=panel(analysis,"QUALITY REPORT");
        timelineAnalysis=button("Correction timeline / audition",false,this::openTimeline);add(q,timelineAnalysis,46);gap(q,8);
        add(q,button("Correction manager • stage controls",false,this::correctionManager),46);gap(q,8);
        reportSummary=text("Render to see a concise result summary.",13,TEXT,false);add(q,reportSummary,-2);gap(q,6);add(q,button("Show / hide technical details",false,()->report.setVisibility(report.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE)),46);gap(q,6);
        report=text("The original stays untouched. Render to see measured changes and any peak restriction.",13,TEXT,false);report.setLineSpacing(dp(3),1);add(q,report,-2);gap(q,10);add(q,button("Copy analysis report",false,()->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cb.setPrimaryClip(android.content.ClipData.newPlainText("SonicWorks report",metrics.getText()+"\n\n"+detailScan.getText()+"\n\n"+report.getText()));Toast.makeText(this,"Report copied",Toast.LENGTH_SHORT).show();}),46);
        copyRelease=button("Copy short release report",false,()->{if(rendered!=null&&evidenceAudio==rendered.audio())copyText("SonicWorks release",shortReleaseReport());});add(q,copyRelease,46);
        LinearLayout ex=panel(delivery,"EXPORT");
        add(ex,text("24-bit lossless • Native sample rate • TPDF dither • Export read-back verification",13,MUTED,false),-2);exportFormat=spinner(ex,"File format",new String[]{"WAV","FLAC compatible","FLAC compressed (experimental)"},0);add(ex,text("FLAC compatible is the recommended FLAC option. Compressed FLAC is experimental; Samsung playback may fail. Both retain 24-bit PCM.",11,MUTED,false),-2);gap(ex,10);
        export=button("Export rendered audio",true,this::save);add(ex,export,50);gap(ex,8);exportAlternate=button("Export alternate master",false,()->saveCandidate(true));add(ex,exportAlternate,46);gap(ex,8);add(ex,text("Alternate export uses verified full-resolution PCM, not the listening preview.",11,MUTED,false),-2);
        LinearLayout codecPanel=panel(delivery,"STREAMING CODEC CHECK");
        add(codecPanel,text("Optional release validation: codec round trips, matched-range playback diagnostics and loaded-reference comparison. Temporary files only; no change to WAV/FLAC.",12,MUTED,false),-2);
        codecCheck=button("Test streaming codecs",false,()->checkStreamingCodecs(false));add(codecPanel,codecCheck,48);
        releaseCheck=button("Run combined release validation",true,()->checkStreamingCodecs(true));add(codecPanel,releaseCheck,50);
        codecCancel=button("Cancel codec test",false,()->{if(codecControl!=null){codecControl.cancelled=true;codecCancel.setEnabled(false);status.setText("Cancelling codec test…");}});add(codecPanel,codecCancel,44);
        LinearLayout batch=panel(delivery,"BATCH MASTERING");
        batchLabel=text("Select recordings to render sequentially. Uses Studio strength, target and peak ceiling; choose batch mode below. Optional batch mode: known memory limitation on consecutive tracks. Prefer individual-track mastering. Full tracks, no trim or manual EQ. Start with no Studio recording loaded; reopen and resume if memory admission fails.",13,MUTED,false);add(batch,batchLabel,-2);gap(batch,8);batchModePicker=spinner(batch,"Batch mode",new String[]{"Auto Studio","Integrated Auto Studio","Intelligent Correction","Correction Arbitration","Normalized Arbitration","Adaptive Arbitration","Adaptive Spectral Correction","Verified High-Frequency Correction","Preservation Master","Restoration Lab","Verified Noise Repair","Impulse Repair Audition","Auto Producer","Auto Producer Pro","Auto Producer Pro v2","Auto Producer Pro v3","Auto Producer Pro v4","Auto Producer Pro v5","Auto Producer Pro v6","Auto Producer Pro v7","Auto Producer Pro v8","Verified Multiband","Oversampled Harmonics","Micro-Impulse Repair","Verified Sections","Verified Resonance","Verified Restore","Spectral Stereo","Auto Master","Natural Master","Enhanced Master","Section Master","Adaptive Sections","Creative Clarity","Creative Warmth","Creative Depth","Presence Focus","Studio Polish","Stereo Precision","Transient Detail","Dynamic Presence","Harshness Control","Bass Focus","Intelligent De-Esser","Dynamic Bass","Multiband Control","Harmonic Detail","Profile Acoustic","Profile Rock","Profile Pop","Profile Vintage","Restore & Master","Smart Restore","Auto Repair"},0);
        batchPick=button("Select audio files",false,()->pickAudio(5,true));add(batch,batchPick,46);gap(batch,8);
        batchRun=button("Choose destination & run batch",true,this::chooseBatchFolder);add(batch,batchRun,50);gap(batch,8);
        batchResume=button("Resume saved batch",true,this::resumeBatch);add(batch,batchResume,48);gap(batch,8);
        batchClear=button("Clear saved batch record",false,this::clearBatchRecord);add(batch,batchClear,46);gap(batch,8);
        copyBatch=button("Copy batch recovery report",false,this::copyBatchReport);add(batch,copyBatch,46);gap(batch,8);
        capacityButton=button("Check recording capacity",false,this::showCapacity);add(batch,capacityButton,46);gap(batch,8);
        pcmStorageTest=button("Test disk-backed PCM storage",false,this::testPcmStorage);add(batch,pcmStorageTest,46);gap(batch,8);
        largePcmTest=button("Benchmark 3-minute disk PCM",false,this::benchmarkPcmStorage);add(batch,largePcmTest,46);gap(batch,8);
        add(batch,text("Recovery uses original queue/settings. Verified existing files are checked by checksum and skipped. Failed or interrupted tracks get new files. No automatic deletion of previous outputs. Keep source files available.",11,MUTED,false),-2);gap(batch,8);batchStop=button("Stop after current track",false,()->{stopBatch=true;batchStop.setEnabled(false);status.setText("Stop requested • current track will finish.");});add(batch,batchStop,46);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);progress.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));progress.setProgressTintList(ColorStateList.valueOf(ACCENT));progress.setVisibility(View.GONE);add(shell,progress,8);
        status=text("Ready. Source files are never overwritten.",12,MUTED,false);add(shell,status,-2);setContentView(shell);showPage(0);refreshBatchRecord();enable();
    }
    private LinearLayout foldout(LinearLayout root,String label){
        LinearLayout card=panel(root,""),content=column();
        Button toggle=button(label+"  +",false,()->{});
        controls.remove(toggle);
        toggle.setOnClickListener(v->{boolean expanded=content.getVisibility()==View.VISIBLE;content.setVisibility(expanded?View.GONE:View.VISIBLE);toggle.setText(label+(expanded?"  +":"  −"));});
        add(card,toggle,48);add(card,content,-2);content.setVisibility(View.GONE);return content;
    }
    private void buildDashboard(LinearLayout studio){
        LinearLayout card=panel(studio,"LOUDNESS / PEAK");
        dashboardKind=text("No recording",11,MUTED,false);add(card,dashboardKind,-2);gap(card,6);
        LinearLayout meters=row(),left=column(),right=column();
        add(left,text("INTEGRATED",10,MUTED,true),-2);
        dashboardLufs=text("— LUFS",25,ACCENT,true);add(left,dashboardLufs,-2);
        add(right,text("EST. TRUE PEAK",10,MUTED,true),-2);
        dashboardPeak=text("— dBTP",25,StudioSkin.VIOLET,true);add(right,dashboardPeak,-2);
        meters.addView(left,new LinearLayout.LayoutParams(0,-2,1));meters.addView(right,new LinearLayout.LayoutParams(0,-2,1));add(card,meters,-2);
    }
    private void buildDeliveryDashboard(LinearLayout studio){
        LinearLayout card=panel(studio,"STREAMING CODEC VALIDATION");
        dashboardCodec=text("NOT RUN",13,MUTED,true);add(card,dashboardCodec,-2);gap(card,5);
        add(card,text("AAC 128 / 256  ·  MP3 128 / 320",11,MUTED,false),-2);gap(card,8);
        dashboardWav=text("WAV: NOT RUN",12,MUTED,false);add(card,dashboardWav,-2);
        dashboardFlac=text("FLAC: NOT RUN",12,MUTED,false);add(card,dashboardFlac,-2);
        add(card,text("Local technical checks, not platform certification or listening approval.",10,MUTED,false),-2);gap(card,8);
        LinearLayout actions=row();weight(actions,button("Play / pause",false,this::togglePlayback));
        dashboardExport=button("Export",true,()->showPage(3));weight(actions,dashboardExport);
        dashboardValidate=button("Validate",false,()->checkStreamingCodecs(true));weight(actions,dashboardValidate);add(card,actions,-2);
    }
    private void refreshDashboard(){
        if(dashboardLufs==null||dashboardCodec==null)return;
        AudioEngine.Metrics current=rendered!=null?rendered.after():sourceMetrics;
        dashboardKind.setText(rendered!=null?"Selected rendered master":current!=null?"Original recording":"No recording");
        dashboardLufs.setText(current!=null&&Double.isFinite(current.lufs())?String.format(Locale.US,"%.1f LUFS",current.lufs()):"— LUFS");
        dashboardPeak.setText(current!=null&&Double.isFinite(current.estimatedPeak())?String.format(Locale.US,"%.1f dBTP",current.estimatedPeak()):"— dBTP");
        boolean matched=rendered!=null&&evidenceAudio==rendered.audio();
        String codec=matched?releaseEvidence:"NOT RUN";if(codec==null||codec.isEmpty())codec="NOT RUN";
        String first=codec.split("\n",2)[0];dashboardCodec.setText(first);
        dashboardCodec.setTextColor(first.startsWith("Codec: PASS")?0xff70e2b1:first.contains("REVIEW")||first.contains("INCOMPLETE")?0xffffca83:MUTED);
        dashboardWav.setText("WAV: "+(matched?wavEvidence:"NOT RUN"));dashboardFlac.setText("FLAC: "+(matched?flacEvidence:"NOT RUN"));
        for(Button action:new Button[]{dashboardExport,dashboardValidate}){action.setEnabled(!busy&&rendered!=null);action.setAlpha(action.isEnabled()?1f:.46f);}
    }
    private String modeDescription(String mode){switch(mode){
        case "Integrated Auto Studio":return "Conservative Restoration Lab, then unchanged Adaptive Arbitration with optional reference guard. Manual edits apply only during mastering. No-op repairs preserve original PCM. Audition restored pre-master when changed.";
        case "Impulse Repair Audition":return "Explicit experimental one/two-sample impulse audition; includes ambiguous candidates that conservative Restoration Lab may refuse. No automatic mastering; listen before exporting.";
        case "Restoration Lab":return "Restoration only: reconstruct short repeated clipped plateaus, isolated impulses, or verify persistent hum/subsonic interference. No loudness normalization. Neutral manual EQ, gain and fades required.";
        case "Verified Noise Repair":return "Explicit conservative quiet-window noise reduction with frozen quiet and active-window verification. No loudness normalization. Audition quiet musical detail.";
        case "Adaptive Arbitration":return "Experimental final decision refinement: up to two normalized high-band candidates and one distinct legacy fallback, with verification margins and bounded alternative complements. Optional comparable reference guard.";
        case "Normalized Arbitration":return "Experimental bandwidth-normalized high-frequency detector with the same correction safeguards. A loaded comparable reference adds a relative spectrum preservation veto; without one the mode works independently. Retains verified winner when heap permits.";
        case "Correction Arbitration":return "Experimental comparison: independently verify multiband, adaptive spectral, high-frequency and fixed tonal candidates. Bounded reduced-strength retries; choose objective coverage then smaller measured drift. At most one verified complementary correction.";
        case "Verified High-Frequency Correction":return "Experimental high-band event correction: 3–10 kHz adaptive selection, onset veto and frozen-region verification. No vocal recognition; compare with original.";
        case "Adaptive Spectral Correction":return "Experimental isolated audition: selects sustained local spectral excess from ten low-mid and upper bands. Uses existing loudness and cumulative safety guards; no vocal recognition.";
        case "Intelligent Correction":return "Correction first: assesses tonal and stereo evidence even at target loudness; near-target level protected with stronger acceptance thresholds. No creative widening or saturation.";
        case "Preservation Master":return "No discretionary correction. Retains clean near-target original samples, otherwise uses conservative gain and peak safety. Manual edits still apply.";
        case "Section Master":return "Slow, local low-mid correction using one-second energy blocks. Not verse/chorus recognition.";
        case "Creative Clarity":return "Intentional center low-mid reduction and presence lift, with technical guards.";
        case "Creative Warmth":return "Intentional center warmth and softer presence, with technical guards.";
        case "Creative Depth":return "Clarity plus restrained side-channel lift above 180 Hz if stereo correlation permits.";
        case "Auto Producer":return "Selects one restrained creative trial from broadband evidence, compares with preservation, and reports the decision. No genre classifier.";
        case "Presence Focus":return "Reduces competing side-channel presence in active half-second blocks. Stereo mix only; not vocal isolation.";
        case "Natural Master":return "Preservation path: level, peak safety and optional manual edits; no adaptive dynamics or tonal changes.";
        case "Enhanced Master":return "More sensitive candidate selection, with the same peak and attack safety limits.";
        case "Clarity Preview":return "Audition a subtle center-channel low-mid cut and presence lift. This affects all centered sounds, not vocals alone.";
        case "Adaptive Preview":return "Audition a technically safe adaptive candidate even if the automatic score prefers preservation.";
        case "Click Repair":return "Explicit isolated single-sample spike repair. May alter legitimate attacks; audition carefully.";
        case "Noise Repair":return "Conservative spectral attenuation using quiet-window estimate; may affect quiet music. Audition before export.";
        case "Rumble Repair":return "Explicit 25 Hz high-pass blend. Check musical sub-bass.";
        case "Hum Repair 50 Hz":case "Hum Repair 60 Hz":return "Explicit narrow hum notches. Confirm unwanted hum by listening.";
        case "Auto Producer Pro v8":return "v7 expansion plus complementary linked band dynamics, dense-master protection, adjacent-band dominance diagnostics and independent 32-tap peak check.";
        case "Verified Multiband":return "Source-defined linked band-event correction with complementary low/mid/high components; verifies target attenuation.";
        case "Oversampled Harmonics":return "Explicit subtle 4x oversampled nonlinear residual audition; technical guards, not a claim of better sound.";
        case "Micro-Impulse Repair":return "Conservative one/two-sample spike repair with density refusal and independent candidate-count verification.";
        case "Auto Producer Pro v7":return "Starts from the v4 candidate and independently verifies full-track resonance, sustained tonal regions and eligible low-band stereo correction.";
        case "Reference Master":return "Requires a loaded reference in Analysis. Fits capped broad EQ and verifies relative spectral distance; no reference loudness copying.";
        case "Verified Sections":return "Full-track region-specific correction with source-fixed target and unaffected-region checks.";
        case "Verified Resonance":return "Persistent resonance correction with measured target reduction and adjacent-band preservation.";
        case "Verified Restore":return "Auditions evidence-gated hum, subsonic rumble and whistle corrections separately; may affect musical tones.";
        case "Spectral Stereo":return "Frequency-dependent low-side correction only when measured low-band excess warrants it.";
        case "Auto Producer Pro v6":return "Tests independently qualified processor strengths and both processing orders to resolve conflicting objectives. Keeps all original benefit and safety thresholds.";
        case "Auto Producer Pro v5":return "Strength-optimized independent trials plus compatible two-processor combinations; both marginal benefits must qualify. Final output verified.";
        case "Auto Producer Pro v4":return "Tests 40 / 70 / 100 percent of allowed processing for evidence-selected processors; verifies one selected processor on the final master.";
        case "Auto Producer Pro v3":return "Screens individual proposed processors and verifies the selected full-render candidate. Retains preservation when benefit is not established.";
        case "Whistle Repair":return "Explicit audition: reduces one persistent narrow high-frequency line if stringent evidence passes. May affect sustained musical tones.";
        case "Auto Producer Pro v2":return "Same evidence-selected production trial as Pro; stricter creative eligibility checks for spectral drift, attack loss and directional benefit.";
        case "Adaptive Sections":return "Two-second tonal regions; sustained excess triggers smooth, bounded local cuts. Not verse/chorus identification.";
        case "Auto Producer Pro":return "Evidence-selected mix and detail processors; compares directional improvement against preservation and safety guards.";
        case "Intelligent De-Esser":return "Linked high-band event attenuation, based on short-term spectral evidence. Not isolated vocal detection.";
        case "Dynamic Bass":return "Modest dynamic bass reinforcement only when existing bass is present and not dominant.";
        case "Multiband Control":return "Bounded independent low and upper band event compression with linked channel control.";
        case "Harmonic Detail":return "Very subtle band-limited saturation residual blend, audition by ear.";
        case "Studio Polish":return "Combined modest stereo, attack, presence and harshness processing. Listen against the preservation candidate.";
        case "Stereo Precision":return "Reduces excessive low-frequency side energy; subtle upper-side lift when correlation permits.";
        case "Transient Detail":return "Linked, bounded high-passed transient enhancement; not transient reconstruction.";
        case "Dynamic Presence":return "Center presence lift during low-mid-heavy passages; not vocal isolation.";
        case "Harshness Control":return "Linked dynamic attenuation around 5.6 kHz when high-band energy is excessive.";
        case "Bass Focus":return "Reduce excessive low-frequency stereo side energy while preserving the center.";
        case "Smart Restore":return "Evidence-gated hum and subsonic correction, with preservation comparison; no loudness targeting. Audition before export.";
        case "Restore & Master":return "Evidence-gated restoration combined with corrective mastering. Noise and clicks remain separate modes.";
        case "Profile Acoustic":return "Gentle warmth, low-mid cleanup and presence. User-selected tonal intent.";
        case "Profile Rock":return "Modest bass weight, center clarity and upper-side definition.";
        case "Profile Pop":return "Balanced bass, presence and subtle upper-side enhancement.";
        case "Profile Vintage":return "Warmer center and softer upper frequencies. No simulated tape or added noise.";
        case "Auto Repair":return "DC correction and peak protection.";
        case "Auto Master":return "Loudness-prioritised mastering with adaptive processing when justified.";
        case "Manual":return "Only manual edits and the final peak guard.";
        default:return "Balanced automatic tonal, resonance, dynamics and peak assessment.";
    }}
    private void showPage(int index){for(int i=0;i<pages.size();i++){pages.get(i).setVisibility(i==index?View.VISIBLE:View.GONE);Button b=tabs.get(i);b.setBackground(StudioSkin.tab(this,i==index));b.setTextColor(i==index?ACCENT:TEXT);}if(studioScroll!=null)studioScroll.scrollTo(0,0);}
    private void enable(){for(View v:controls){boolean enabled=!busy&&(source!=null||v==open||v==freshSession||v==acrWorkbenchButton||v==dsrWorkbenchButton||v==unifiedAuditionButton);v.setEnabled(enabled);v.setAlpha(enabled?1f:.46f);}if(loopButton!=null){loopButton.setEnabled(!busy&&loopStart>=0);loopButton.setAlpha(loopButton.isEnabled()?1f:.46f);}if(timelineStudio!=null&&timelineAnalysis!=null){boolean mapped=!busy&&rendered!=null&&!rendered.timeline().isEmpty();for(Button b:new Button[]{timelineStudio,timelineAnalysis}){b.setEnabled(mapped);b.setAlpha(mapped?1f:.46f);b.setText(mapped?"Correction timeline / audition ("+rendered.timeline().size()+")":"Correction timeline / audition");}}ab.setEnabled(!busy&&rendered!=null);ab.setAlpha(ab.isEnabled()?1f:.46f);alternateButton.setEnabled(!busy&&alternateStorage!=null);exportAlternate.setEnabled(!busy&&alternateStorage!=null);exportAlternate.setAlpha(exportAlternate.isEnabled()?1f:.46f);alternateButton.setAlpha(alternateButton.isEnabled()?1f:.46f);export.setEnabled(!busy&&rendered!=null);export.setAlpha(export.isEnabled()?1f:.46f);if(codecCheck!=null){codecCheck.setEnabled(!busy&&rendered!=null);codecCheck.setAlpha(codecCheck.isEnabled()?1f:.46f);}if(copyRelease!=null){copyRelease.setEnabled(!busy&&rendered!=null&&evidenceAudio==rendered.audio());copyRelease.setAlpha(copyRelease.isEnabled()?1f:.46f);}if(releaseCheck!=null){releaseCheck.setEnabled(!busy&&rendered!=null);releaseCheck.setAlpha(releaseCheck.isEnabled()?1f:.46f);}if(codecCancel!=null){boolean running=codecControl!=null&&!codecControl.cancelled;codecCancel.setEnabled(running);codecCancel.setAlpha(running?1f:.46f);}undoButton.setEnabled(!busy&&!undo.isEmpty());undoButton.setAlpha(undoButton.isEnabled()?1f:.46f);redoButton.setEnabled(!busy&&!redo.isEmpty());redoButton.setAlpha(redoButton.isEnabled()?1f:.46f);
        referenceApply.setEnabled(!busy&&sourceScan!=null&&referenceScan!=null);referenceApply.setAlpha(referenceApply.isEnabled()?1f:.46f);referenceAdvanced.setEnabled(referenceApply.isEnabled());referenceAdvanced.setAlpha(referenceAdvanced.isEnabled()?1f:.46f);if(preferRender!=null)preferRender.setEnabled(!busy&&rendered!=null&&!auditionAlternate);if(preferredMode!=null)preferredMode.setEnabled(!busy&&source!=null&&preferenceMap().length()>0);
        resumeProjectRender.setEnabled(!busy&&recoveredRequest!=null&&source!=null);resumeProjectRender.setAlpha(resumeProjectRender.isEnabled()?1f:.46f);pcmStorageTest.setEnabled(!busy);pcmStorageTest.setAlpha(pcmStorageTest.isEnabled()?1f:.46f);largePcmTest.setEnabled(!busy);largePcmTest.setAlpha(largePcmTest.isEnabled()?1f:.46f);
        checkpointOpen.setEnabled(!busy&&recentProjects().length()>0);checkpointOpen.setAlpha(checkpointOpen.isEnabled()?1f:.46f);checkpointSave.setEnabled(!busy&&source!=null&&sourceHash!=null);checkpointSave.setAlpha(checkpointSave.isEnabled()?1f:.46f);
        batchPick.setEnabled(!busy);batchPick.setAlpha(busy?.46f:1f);batchRun.setEnabled(!busy&&!batchUris.isEmpty());batchRun.setAlpha(batchRun.isEnabled()?1f:.46f);batchStop.setEnabled(batchActive&&!stopBatch);batchStop.setAlpha(batchStop.isEnabled()?1f:.46f);
        boolean saved=getPreferences(0).contains("batchJournalV1");for(Button bb:new Button[]{batchResume,batchClear,copyBatch}){bb.setEnabled(!busy&&saved);bb.setAlpha(bb.isEnabled()?1f:.46f);}
        for(Button bb:new Button[]{restorationControls,capacityButton}){bb.setEnabled(!busy);bb.setAlpha(bb.isEnabled()?1f:.46f);}
        if(source==null&&!busy){for(View v:new View[]{modePicker,strength,target,ceiling,exportFormat,batchModePicker}){v.setEnabled(true);v.setAlpha(1f);}}refreshDashboard();}
    private void setBusy(boolean b,String message){busy=b;status.setText(message);progress.setVisibility(b?View.VISIBLE:View.GONE);progress.setIndeterminate(true);if(b){pause();title.setText(fileName+" • processing");Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}else title.setText(fileName);enable();}
    private void error(Throwable t){if(reportSummary!=null)reportSummary.setText(rendered==null?"Operation failed; no new result.":"Operation failed; last successful render retained.");if(report!=null)report.setVisibility(View.VISIBLE);if(rendered!=null)report.setText("Last successful selected render retained.\n"+rendered.report()+"\nAlternate currently "+(alternateStorage!=null?"available.":"unavailable."));setBusy(false,"Operation failed: "+(t.getMessage()==null?t.getClass().getSimpleName():t.getMessage()));AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Audio operation failed").setMessage(status.getText()).setPositiveButton("OK",null);if(t instanceof AudioEngine.MemoryAdmissionException&&source==null)dialog.setNeutralButton("Fresh session",(d,w)->requestFreshSession(true));dialog.show();}
    private void pick(){
        if(busy)return;
        if(source==null){pickAudio(1,false);return;}
        new AlertDialog.Builder(this).setTitle("Open another recording")
            .setMessage("Save the current project and start a fresh Studio process before choosing the next recording, or keep the current recording loaded until the new import succeeds. Export any master you want to keep before closing. Saved project settings are recoverable; in-memory masters and undo history are not.")
            .setNegativeButton("Cancel",null)
            .setNeutralButton("Keep loaded",(d,w)->pickAudio(1,false))
            .setPositiveButton("Save & open next",(d,w)->closeStudioRecording(true)).show();
    }
    private void confirmCloseRecording(){
        if(busy||source==null)return;
        new AlertDialog.Builder(this).setTitle("Save and close recording?")
            .setMessage("Saves project settings and local exclusions, then releases this recording, its in-memory master, alternate, previews, reference and undo history. Export any master you want to keep first. Original files and existing exports are not deleted. Recent projects can recover settings and re-render.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Save & close",(d,w)->closeStudioRecording(false)).show();
    }
    private void closeStudioRecording(boolean openNext){
        if(busy||source==null)return;
        // Preserve the existing checkpoint policy, but refuse to unload on storage failure.
        boolean saved;
        if(recoveredRequest!=null)saved=saveCheckpoint(true,recoveredRequest.edit(),true,recoveredRequest.exclusions());
        else if(!appliedExclusions.isEmpty())saved=saveCheckpoint(true,applied,false,appliedExclusions);
        else saved=saveCheckpoint(true,null,false,Set.of());
        if(!saved)return;
        long before=AudioEngine.availableHeap();
        releasePlayer();clearAlternateAndMonitor();delete(originalPreview);delete(masterPreview);
        originalPreview=null;masterPreview=null;source=null;rendered=null;applied=null;sourceMetrics=null;
        sourceScan=null;outputScan=null;referenceScan=null;referenceRate=0;
        sourceHistory=null;outputHistory=null;sourceMasking=null;outputMasking=null;
        sourceTranslation=null;outputTranslation=null;sourceWave=null;outputWave=null;
        sourceUri=null;sourceHash=null;checkpointReady=false;recoveredRequest=null;
        appliedExclusions=Set.of();undo.clear();redo.clear();comparisons.clear();comparisonHash="";
        resetReleaseEvidence(null);sourceVolume=1;alternateScale=1;master=false;position=0;
        fileName="No recording loaded";subtitle.setText("Import WAV, FLAC or supported audio");
        wave.data=null;wave.playhead=0;wave.invalidate();spectrum.invalidate();sectionView.invalidate();
        seek.setProgress(0);time.setText("00:00 / 00:00");abLabel.setText("SOURCE");play.setText("Play");
        selection.setText("No recording selected");metrics.setText("Import audio to measure loudness, peaks and stereo integrity.");
        analysisSummary.setText("Open audio to begin.");detailScan.setText("Detailed measurements appear after import.");
        reportSummary.setText("Recording closed. Saved project settings retained.");
        report.setText("No recording loaded.");report.setVisibility(View.GONE);
        referenceLabel.setText("No reference loaded.");modeLabel.setText(modePicker.getSelectedItem()+" • no render yet");refreshComparison();
        setBusy(true,"Releasing previous recording…");
        // Queued after any previous worker operation. No full-length audio is captured here.
        worker.execute(()->{
            try{
                BatchMemory.Snapshot reclaimed=BatchMemory.reclaim(before,true);
                String message=String.format(Locale.US,"Recording closed. Available Java heap %.1f → %.1f MiB. GC requested; not guaranteed.",before/1048576.0,reclaimed.after()/1048576.0);
                runOnUiThread(()->{if(!closed){setBusy(false,message);checkpointLabel.setText(message+" Recent projects retained.");if(openNext)requestFreshSession(true);}});
            }catch(Exception e){runOnUiThread(()->{if(!closed){setBusy(false,"Recording closed; memory check incomplete.");if(openNext)requestFreshSession(true);}});}
        });
    }
    private void confirmFreshSession(){
        if(busy)return;
        new AlertDialog.Builder(this).setTitle("Start fresh Studio session?")
            .setMessage(source==null?"Reopens Studio in a new process to reclaim the old process heap. Saved projects and exports remain.":"Saves project settings, closes this recording and reopens Studio in a new process. Export any master you want to keep first; in-memory audio and undo history are not saved.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Fresh session",(d,w)->{if(source!=null)closeStudioRecording(true);else requestFreshSession(true);}).show();
    }
    /** Only our own process exits, after a non-exported reset Activity is in the foreground. */
    private void requestFreshSession(boolean openPicker){
        if(busy||source!=null||closed||resetLifetime!=null)return;
        setBusy(true,"Starting a fresh Studio process…");
        android.os.Binder lifetime=new android.os.Binder();
        resetLifetime=lifetime;
        android.os.ResultReceiver receiver=new android.os.ResultReceiver(handler){
            @Override protected void onReceiveResult(int code,Bundle ignored){
                if(code!=SessionResetActivity.READY||resetLifetime!=lifetime||closed)return;
                // Drain earlier work (including import finally blocks) before ending the process.
                worker.execute(()->runOnUiThread(()->{
                    if(resetLifetime!=lifetime||closed)return;
                    releasePlayer();clearAlternateAndMonitor();delete(originalPreview);delete(masterPreview);
                    closed=true;handler.removeCallbacks(ticker);
                    android.os.Process.killProcess(android.os.Process.myPid());
                }));
            }
        };
        Bundle handoff=new Bundle();handoff.putBinder(SessionResetActivity.LIFETIME,lifetime);
        handoff.putParcelable(SessionResetActivity.RECEIVER,receiver);
        handoff.putBoolean(SessionResetActivity.OPEN_PICKER,openPicker);
        Intent intent=new Intent(this,SessionResetActivity.class);
        intent.putExtra(SessionResetActivity.HANDOFF,handoff);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
        try{startActivity(intent);}
        catch(RuntimeException failed){resetLifetime=null;setBusy(false,"Fresh-session launch failed. Force stop SonicWorks in Android settings and reopen.");return;}
        // If the reset Activity could not acknowledge, do not leave the Studio locked.
        handler.postDelayed(()->{
            if(resetLifetime==lifetime&&!closed){resetLifetime=null;setBusy(false,"Fresh-session handoff did not complete. Retry or force stop and reopen.");}
        },20000);
    }
    private void pickAudio(int request,boolean multi){if(busy)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"audio/*","application/octet-stream"});i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multi);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,request);}
    private void checkStreamingCodecs(boolean combined){
        if(busy||rendered==null)return;
        AudioEngine.Audio a=rendered.audio(),original=source;double limit=applied.ceiling();
        int selectedStart=applied.start(),selectedEnd=applied.end(),refRate=referenceRate;StudioDiagnostics.Scan refScan=referenceScan;
        StreamingCodecCheck.Control control=new StreamingCodecCheck.Control(message->runOnUiThread(()->{if(!closed&&codecControl!=null&&!codecControl.cancelled)status.setText(message);}));
        codecControl=control;releaseEvidence="INCOMPLETE — validation running";setBusy(true,"Testing streaming codec round trips…");
        worker.execute(()->{try{
            long started=android.os.SystemClock.elapsedRealtime();String beforeHash=PcmFingerprint.sha256(a);
            StringBuilder result=new StringBuilder(StreamingCodecCheck.run(getCacheDir(),a,limit,control));
            String playbackStatus="NOT RUN",referenceStatus="NOT RUN";
            if(combined){
                control.update("Validating playback translation…");
                ReleaseValidation.Check translation=ReleaseValidation.translationCheck(original,selectedStart,selectedEnd,a,control);
                playbackStatus=translation.status();result.append("\n\n").append(translation.detail());
                control.update("Validating loaded reference…");
                ReleaseValidation.Check reference=ReleaseValidation.referenceCheck(original,selectedStart,selectedEnd,a,refScan,refRate);
                referenceStatus=reference.status();result.append("\n\n").append(reference.detail());
            }
            control.check();String afterHash=PcmFingerprint.sha256(a);
            if(!beforeHash.equals(afterHash))throw new IOException("Validation PCM fingerprint mismatch");
            result.append("\n\nValidation render PCM unchanged: ").append(afterHash);
            String finishedReport=result.toString();
            String summary="Codec: "+control.summary.describe(limit)+"\nPlayback: "+playbackStatus+"\nReference: "+referenceStatus+"\nPCM unchanged: "+afterHash+String.format(Locale.US,"\nValidation elapsed %.1f s.",(android.os.SystemClock.elapsedRealtime()-started)/1000.0);
            runOnUiThread(()->{if(!closed){codecControl=null;releaseEvidence=summary;report.append("\n\n"+finishedReport);report.setVisibility(View.VISIBLE);setBusy(false,"Codec advisory complete; see report.");showPage(2);}});
        }catch(Exception e){runOnUiThread(()->{if(!closed){codecControl=null;releaseEvidence="INCOMPLETE — "+ReleaseSummary.line(e.getMessage());report.append("\n\nStreaming codec test incomplete: "+e.getMessage());report.setVisibility(View.VISIBLE);setBusy(false,"Codec test incomplete; master retained.");showPage(2);}});}});
    }
    private void save(){saveCandidate(false);}
    private void saveCandidate(boolean alt){if(rendered==null||busy||(alt&&alternateStorage==null))return;boolean flac=exportFormat.getSelectedItemPosition()!=0;boolean compatible=exportFormat.getSelectedItemPosition()==1;
        AlternateStorage storage=alt?alternateStorage:null;AudioEngine.Audio selected=rendered.audio();Object identity=alt?storage:selected;double ceiling=applied.ceiling();checkedExportAudio=null;checkedExportIdentity=null;setBusy(true,"Checking export peak before creating file…");
        worker.execute(()->{try{AudioEngine.Audio a=alt?storage.load():selected;double peak=ExportGuard.verify(a,ceiling);runOnUiThread(()->{if(!closed){checkedExportAudio=a;checkedExportIdentity=identity;checkedExportPeak=peak;checkedCompatible=compatible;setBusy(false,"Peak check passed. Choose export destination.");openExportPicker(alt,flac);}});}
            catch(Throwable e){runOnUiThread(()->{if(!closed)error(e);});}});
    }
    private void openExportPicker(boolean alt,boolean flac){Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(flac?"audio/flac":"audio/wav");i.putExtra(Intent.EXTRA_TITLE,fileName.replaceFirst("(?i)[.][a-z0-9]+$","")+" - SonicWorks"+(alt?" - "+alternateName:"")+"."+(flac?"flac":"wav"));startActivityForResult(i,alt?(flac?8:7):(flac?3:2));}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request==12||request==13){if(refinementDialog!=null)refinementDialog.exportResult(result==RESULT_OK&&data!=null?data.getData():null,request==13);return;}if(request==10||request==11){if(hissDialog!=null)hissDialog.exportResult(result==RESULT_OK&&data!=null?data.getData():null,request==11);return;}if(result!=RESULT_OK||data==null){if(request==9)pendingRecovery=null;checkedExportAudio=null;return;}
        if(request==5){batchUris.clear();android.content.ClipData clip=data.getClipData();if(clip!=null){for(int i=0;i<clip.getItemCount()&&i<50;i++){Uri u=clip.getItemAt(i).getUri();if(u!=null&&!batchUris.contains(u))batchUris.add(u);}}else if(data.getData()!=null)batchUris.add(data.getData());for(Uri input:batchUris)retainSourcePermission(input,data);batchLabel.setText(batchUris.size()+" selected (maximum 50 per batch). Existing studio recording stays unchanged. "+(getPreferences(0).contains("batchJournalV1")?"A saved batch still exists.":""));enable();return;}
        Uri uri=data.getData();if(uri==null)return;
        if(request==1){retainSourcePermission(uri,data);importAudio(uri); }else if(request==9){org.json.JSONObject j=pendingRecovery;pendingRecovery=null;if(j!=null){retainSourcePermission(uri,data);importAudio(uri,j);}}else if((request==2||request==3||request==7||request==8)&&rendered!=null){if(uri.equals(sourceUri)){checkedExportAudio=null;error(new IOException("Choose a new destination, not the source file."));return;}exportAudio(uri,request==3||request==8,request==7||request==8);}
        else if(request==4)loadReference(uri);else if(request==6){try{getContentResolver().takePersistableUriPermission(uri,data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION));}catch(Exception ignored){}runBatch(uri);}
    }
    private String name(Uri u){try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())return c.getString(0);}catch(Exception ignored){}return "Recording.wav";}
    private void importAudio(Uri uri){importAudio(uri,null);}
    private void importAudio(Uri uri,org.json.JSONObject checkpoint){String n=name(uri);setBusy(true,"Importing and analysing source…");worker.execute(()->{
        File tmp=null,preview=null;try{
            java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
            tmp=File.createTempFile("source-",".wav",getCacheDir());
            try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){if(in==null)throw new IOException("Cannot open file");byte[] b=new byte[65536];long total=0;int got;while((got=in.read(b))!=-1){AudioEngine.interrupt();total+=got;if(total>AudioEngine.MAX_IMPORT_BYTES)throw new IOException("File exceeds import limit (240 MB)");out.write(b,0,got);digest.update(b,0,got);}}
            String hash=hex(digest.digest());if(checkpoint!=null&&!hash.equals(checkpoint.getString("sha256")))throw new IOException("Saved source has changed; project not reopened.");
            long importHeapBefore=AudioEngine.availableHeap();AudioImporter.Imported imported;
            try{imported=AudioImporter.read(tmp);}catch(AudioEngine.MemoryAdmissionException pressure){BatchMemory.reclaim(importHeapBefore,true);imported=AudioImporter.read(tmp);}
            final String importDetail=imported.detail();AudioEngine.Audio audio=imported.audio();AudioEngine.Metrics m=AudioEngine.analyse(audio);StudioDiagnostics.Scan scan=StudioDiagnostics.scan(audio);QualityIntelligence.Translation translation=QualityIntelligence.translation(audio);MeterHistory.Reading meter=MeterHistory.measure(audio);ProDynamics.Masking masking=ProDynamics.masking(audio);preview=preview(audio,Math.min(1,AudioEngine.amp(-.2-m.estimatedPeak())));float[][] w=AudioEngine.waveform(audio,512);AudioEngine.Edit restored=checkpoint==null?null:decodeEdit(checkpoint,audio);RepairEditState restoredState=restored==null?null:RepairEditState.decode(restored,checkpoint.optString("localExclusions",""));File p=preview;
            runOnUiThread(()->{if(closed){p.delete();return;}releasePlayer();delete(originalPreview);delete(masterPreview);clearAlternateAndMonitor();checkpointReady=false;checkedExportAudio=null;source=audio;sourceVolume=1;sourceUri=uri;sourceHash=hash;if(!hash.equals(comparisonHash)){comparisons.clear();comparisonHash=hash;}sourceMetrics=m;sourceScan=scan;sourceTranslation=translation;sourceHistory=meter;sourceMasking=masking;outputHistory=null;outputMasking=null;outputScan=null;outputTranslation=null;sourceWave=w;outputWave=null;rendered=null;resetReleaseEvidence(null);originalPreview=p;masterPreview=null;fileName=n;master=false;position=0;appliedExclusions=Set.of();recoveredRequest=restoredState;applied=AudioEngine.Edit.initial(audio);mode="Manual";undo.clear();redo.clear();setWidgets(applied);modePicker.setSelection(0);mode="Auto Studio";modeLabel.setText("Auto Studio • ready");if(restored!=null){setWidgets(restored);exportFormat.setSelection("FLAC compressed (experimental)".equals(checkpoint.optString("format"))?2:checkpoint.optString("format").startsWith("FLAC")?1:0);modeLabel.setText(restored.mode()+" • recovered, not rendered");}wave.data=w;wave.invalidate();subtitle.setText(String.format(Locale.US,"%d Hz  •  %s  •  %.1f seconds",audio.rate(),audio.channels()==2?"Stereo":"Mono",audio.seconds()));metrics.setText(ReportIdentity.header(fileName,sourceHash,audio,null)+"\n\n"+format(m));refreshScan();reportSummary.setText("Source ready. Choose a processing mode.");report.setVisibility(View.VISIBLE);report.setText(importDetail+String.format(Locale.US,"\nAvailable Java heap before import %.1f MiB; after source analysis %.1f MiB (snapshots, not peak usage).",importHeapBefore/1048576.0,AudioEngine.availableHeap()/1048576.0)+"\nSource analysed. Choose an automatic mode or apply manual edits.");setBusy(false,restored==null?"Ready to edit.":"Project recovered. Run selected mode to regenerate master.");checkpointReady=true;if(restored==null)saveCheckpoint(false);else saveCheckpoint(false,restored,checkpoint.optBoolean("renderPending",false),restoredState.exclusions());if(restored!=null)status.setText("Recovered "+restoredState.exclusions().size()+" local exclusions. Tap Re-render recovered project to regenerate exact saved request.");preparePlayer(0,false);});preview=null;
        }catch(Throwable e){delete(preview);runOnUiThread(()->{if(!closed){error(e);if(checkpoint!=null)checkpointLabel.setText("Recovery failed: "+e.getMessage()+". Tap Recent projects to retry or locate original.");}});}finally{delete(tmp);}
    });}
    private static String hex(byte[] bytes){StringBuilder s=new StringBuilder(bytes.length*2);for(byte b:bytes)s.append(String.format(Locale.US,"%02x",b&255));return s.toString();}
    private void retainSourcePermission(Uri uri,Intent data){try{getContentResolver().takePersistableUriPermission(uri,data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}}
    private boolean hasSourcePermission(Uri uri){for(android.content.UriPermission perm:getContentResolver().getPersistedUriPermissions())if(perm.getUri().equals(uri)&&perm.isReadPermission())return true;return false;}
    private void saveCheckpoint(){saveCheckpoint(true);}
    private void saveCheckpoint(boolean manual){saveCheckpoint(manual,null,false);}
    private void saveCheckpoint(boolean manual,AudioEngine.Edit pending,boolean interruptedRender){
        if(pending!=null){saveCheckpoint(manual,pending,interruptedRender,Set.of());return;}
        // Do not round a recovered/excluded selection through the 1000-step trim UI.
        if(recoveredRequest!=null){saveCheckpoint(manual,recoveredRequest.edit(),true,recoveredRequest.exclusions());return;}
        if(!appliedExclusions.isEmpty()){saveCheckpoint(manual,applied,false,appliedExclusions);return;}
        saveCheckpoint(manual,null,interruptedRender,Set.of());
    }
    private boolean saveCheckpoint(boolean manual,AudioEngine.Edit pending,boolean interruptedRender,Set<CorrectionTimeline.Region> exclusions){
        if(source==null||busy||sourceUri==null||sourceHash==null||!checkpointReady||pendingRecovery!=null)return false;
        try{
            boolean granted=hasSourcePermission(sourceUri);
            AudioEngine.Edit e=pending==null?requested(modePicker.getSelectedItem().toString()):pending;
            if(e.start()>=e.end())throw new IOException("Invalid trim range");
            org.json.JSONObject j=new org.json.JSONObject();j.put("version",1);j.put("uri",sourceUri.toString());j.put("name",fileName);j.put("persistent",granted);j.put("sha256",sourceHash);j.put("rate",source.rate());j.put("channels",source.channels());j.put("frames",source.frames());j.put("mode",e.mode());j.put("format",exportFormat.getSelectedItem().toString());
            org.json.JSONArray values=new org.json.JSONArray();for(double v:new double[]{e.start(),e.end(),e.fadeIn(),e.fadeOut(),e.bass(),e.treble(),e.gain(),e.strength(),e.target(),e.ceiling(),e.bellHz(),e.bellDb(),e.bellQ(),e.bell2Hz(),e.bell2Db(),e.bell2Q(),e.bell3Hz(),e.bell3Db(),e.bell3Q()})values.put(v);
            j.put("edit",values);j.put("renderPending",interruptedRender);j.put("localExclusions",new RepairEditState(e,exclusions).encode());
            org.json.JSONArray old=recentProjects(),next=new org.json.JSONArray();j.put("savedAt",System.currentTimeMillis());next.put(j);
            for(int k=0;k<old.length()&&next.length()<12;k++){org.json.JSONObject entry=old.optJSONObject(k);if(entry!=null&&!sourceHash.equals(entry.optString("sha256")))next.put(entry);}
            if(!getPreferences(0).edit().putString("checkpoint",j.toString()).putString("recentProjects",next.toString()).commit())throw new IOException("Checkpoint storage failed");
            checkpointLabel.setText("Saved: "+fileName+" • "+exclusions.size()+" local exclusions • "+next.length()+" recent project(s)"+(granted?".":"; reselect original if needed."));enable();if(manual)status.setText("Project checkpoint saved.");return true;
        }catch(Exception e){checkpointLabel.setText("Checkpoint not saved: "+e.getMessage());if(manual)error(e);return false;}
    }
    private AudioEngine.Edit decodeEdit(org.json.JSONObject j,AudioEngine.Audio a)throws Exception{
        if(j.getInt("version")!=1||j.getInt("rate")!=a.rate()||j.getInt("channels")!=a.channels()||j.getInt("frames")!=a.frames())throw new IOException("Checkpoint source format mismatch");
        org.json.JSONArray v=j.getJSONArray("edit");if(v.length()!=19)throw new IOException("Invalid checkpoint");
        double[] d=new double[19];for(int i=0;i<19;i++){d[i]=v.getDouble(i);if(!Double.isFinite(d[i]))throw new IOException("Invalid edit value");}
        if(d[0]<0||d[1]>a.frames()||d[0]>=d[1])throw new IOException("Invalid checkpoint trim");
        return new AudioEngine.Edit((int)d[0],(int)d[1],d[2],d[3],d[4],d[5],d[6],d[7],d[8],d[9],j.getString("mode"),d[10],d[11],d[12],d[13],d[14],d[15],d[16],d[17],d[18]);
    }
    private org.json.JSONArray recentProjects(){
        try{
            String list=getPreferences(0).getString("recentProjects",null);
            if(list!=null)return new org.json.JSONArray(list);
            String legacy=getPreferences(0).getString("checkpoint",null);
            org.json.JSONArray result=new org.json.JSONArray();if(legacy!=null)result.put(new org.json.JSONObject(legacy));return result;
        }catch(Exception ignored){return new org.json.JSONArray();}
    }
    private void recoverCheckpoint(){
        if(busy)return;
        try{org.json.JSONArray projects=recentProjects();if(projects.length()==0){status.setText("No saved projects.");return;}
            String[] labels=new String[projects.length()];
            for(int i=0;i<labels.length;i++){org.json.JSONObject j=projects.getJSONObject(i);labels[i]=j.optString("name","Saved recording")+"\n"+j.optString("mode","Manual");}
            new AlertDialog.Builder(this).setTitle("Recent projects").setItems(labels,(d,i)->{
                try{showRecovery(projects.getJSONObject(i));}catch(Exception e){error(e);}
            }).setNegativeButton("Cancel",null).show();
        }catch(Exception e){error(e);}
    }
    private void showRecovery(org.json.JSONObject j){
        Uri uri=Uri.parse(j.optString("uri"));
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Recover saved project").setMessage(j.optString("name","Saved recording")+"\nRestores exact settings and local exclusions, verifies the original file. Use Re-render recovered project after recovery.").setNegativeButton("Cancel",null).setNeutralButton("Locate original",(d,w)->locateRecovery(j));
        if(hasSourcePermission(uri))dialog.setPositiveButton("Recover",(d,w)->importAudio(uri,j));else dialog.setMessage(j.optString("name","Saved recording")+"\nFile access is not persistent. Locate the same original audio to recover settings.");
        dialog.show();
    }
    private void locateRecovery(org.json.JSONObject j){pendingRecovery=j;pickAudio(9,false);}
    @Override protected void onPause(){if(!busy&&pendingRecovery==null)saveCheckpoint(false);super.onPause();}
    private File preview(AudioEngine.Audio audio,double scale)throws IOException{File f=File.createTempFile("preview-",".wav",getCacheDir());try(OutputStream o=new FileOutputStream(f)){AudioEngine.writeWav(o,audio,16,scale,true);}catch(IOException|RuntimeException e){f.delete();throw e;}return f;}
    private record VerifiedExport(double peak,long bytes,String sha,DeliveryReadback.Result decoded,double renderLufs){}
    private static boolean deliveryLoudnessAgrees(double a,double b){return (a< -70&&b< -70)||Math.abs(a-b)<=.10;}
    private static String deliveryLevel(double x){return x<=-299?"below gate":String.format(Locale.US,"%.3f",x);}
    private VerifiedExport writeVerified(Uri uri,AudioEngine.Audio a,boolean flac,boolean compatible,double peak,double ceiling)throws Exception{
        java.security.MessageDigest written=java.security.MessageDigest.getInstance("SHA-256");File encoded=null;
        try{if(flac){encoded=File.createTempFile("export-",".flac",getCacheDir());FlacWriter.writeFile(encoded,a,compatible);}
        try(OutputStream dest=getContentResolver().openOutputStream(uri,"w")){
            if(dest==null)throw new IOException("Cannot open destination");
            java.security.DigestOutputStream stream=new java.security.DigestOutputStream(dest,written);
            if(flac){try(InputStream in=new BufferedInputStream(new FileInputStream(encoded))){byte[] buffer=new byte[65536];int got;while((got=in.read(buffer))!=-1){AudioEngine.interrupt();stream.write(buffer,0,got);}}}else AudioEngine.writeWav(stream,a,24,1,true);
            stream.flush();
        }
        byte[] expected=written.digest();
        java.security.MessageDigest read=java.security.MessageDigest.getInstance("SHA-256");
        DeliveryReadback.Result decoded;
        try(InputStream in=getContentResolver().openInputStream(uri)){
            if(in==null)throw new IOException("Written file cannot be reopened for verification");
            decoded=DeliveryReadback.verify(new java.security.DigestInputStream(in,read),a,flac);
        }
        if(decoded.bytes()==0||!java.security.MessageDigest.isEqual(expected,read.digest()))throw new IOException("Export read-back checksum mismatch");
        double delivered=decoded.meter().truePeakDb();
        double renderLufs=AudioEngine.analyse(a,false).lufs();
        if(!Double.isFinite(delivered)||!Double.isFinite(decoded.meter().lufs())||delivered>ceiling+.01)
            throw new IOException("Delivered peak exceeds ceiling or meter is nonfinite");
        if(Math.abs(Math.pow(10,delivered/20)-Math.pow(10,peak/20))>2e-6 && Math.abs(delivered-peak)>.01)
            throw new IOException("Delivered peak differs from render preflight");
        return new VerifiedExport(peak,decoded.bytes(),hex(expected),decoded,renderLufs);
        }finally{delete(encoded);}
    }
    private void exportAudio(Uri uri,boolean flac,boolean alt){
        Object identity=alt?alternateStorage:rendered.audio();AudioEngine.Audio a=checkedExportAudio;
        if(identity==null||a==null||checkedExportIdentity!=identity){checkedExportAudio=null;checkedExportIdentity=null;error(new IOException("Export preflight no longer matches candidate; retry export."));return;}double peak=checkedExportPeak;boolean compatible=checkedCompatible;checkedExportAudio=null;checkedExportIdentity=null;setBusy(true,"Writing and verifying export…");
        worker.execute(()->{try{VerifiedExport v=writeVerified(uri,a,flac,compatible,peak,applied.ceiling());
            runOnUiThread(()->{if(!closed){if(!alt&&evidenceAudio==a){String evidence=ReleaseSummary.delivery(v.renderLufs(),v.decoded().meter().lufs(),v.decoded().meter().shortTrack())+String.format(Locale.US,"; exact PCM; %s LUFS; %.3f dBTP; PCM SHA-256 %s",deliveryLevel(v.decoded().meter().lufs()),v.decoded().meter().truePeakDb(),v.decoded().pcmSha256());if(flac)flacEvidence=evidence;else wavEvidence=evidence;}String info=String.format(Locale.US,"Export verified • %s • exact decoded 24-bit PCM • render preflight peak %.2f dBTP (estimate) • %,d bytes",flac?(compatible?"FLAC compatible":"FLAC compressed (experimental)"):"WAV",v.peak(),v.bytes());report.append("\n\n"+info+"\nFile SHA-256: "+v.sha()+"\nDecoded PCM SHA-256: "+v.decoded().pcmSha256()+String.format(Locale.US,"\nRead-back: 24-bit, %d Hz, %d ch, %,d frames; sample peak %.3f dBFS. Quantized samples match intended render exactly.",v.decoded().rate(),v.decoded().channels(),v.decoded().frames(),v.decoded().samplePeakDb())+String.format(Locale.US,"\nDelivery meter (decoded PCM): %s LUFS; %.3f dBTP (4x 32-tap estimate).\nRender loudness: %s LUFS; render preflight peak: %.3f dBTP.\nLoudness comparison: %s. Peak comparison and delivery ceiling: passed.%s",deliveryLevel(v.decoded().meter().lufs()),v.decoded().meter().truePeakDb(),deliveryLevel(v.renderLufs()),v.peak(),deliveryLoudnessAgrees(v.renderLufs(),v.decoded().meter().lufs())?"within 0.10 LU or both below gate":"WARNING — differs by more than 0.10 LU; investigate",v.decoded().meter().shortTrack()?" Short-clip loudness fallback; not standard gated integrated loudness.":""));setBusy(false,info);}});
        }catch(Throwable e){runOnUiThread(()->{if(!closed){if(!alt&&evidenceAudio==a){if(flac)flacEvidence="INCOMPLETE — latest export failed";else wavEvidence="INCOMPLETE — latest export failed";}error(new IOException("Export not verified. Check destination for an incomplete file. "+e.getMessage(),e));}});}});
    }
    private static String runtimeDelta(String before,String after){try{return Long.toString(Long.parseLong(after)-Long.parseLong(before));}catch(RuntimeException unavailable){return "unavailable";}}
    private static String db(double x){return x<=-299?"−∞":String.format(Locale.US,"%.1f",x);}
    private static String format(AudioEngine.Metrics m){return "Integrated loudness   "+db(m.lufs())+" LUFS\nSample peak   "+db(m.samplePeak())+" dBFS\nEstimated intersample peak   "+db(m.estimatedPeak())+" dBTP*\nRMS   "+db(m.rms())+" dBFS\nStereo correlation   "+String.format(Locale.US,"%.3f",m.correlation())+"\nDC offset (max)   "+String.format(Locale.US,"%.5f",m.dc())+"\nNear-full-scale samples   "+m.clips()+"\n*4× estimate; not a certified meter.";}
    private void updateSelection(){if(eqView!=null)eqView.invalidate();if(source==null||start==null||end==null||selection==null)return;selection.setText(String.format(Locale.US,"Selected: %.2f – %.2f seconds",source.seconds()*start.getProgress()/1000,source.seconds()*end.getProgress()/1000));if(wave!=null)wave.invalidate();}
    private static double frequency(int v){return 40*Math.pow(300,v/1000.0);}
    private static int frequencyPosition(double hz){return (int)Math.round(1000*Math.log(hz/40)/Math.log(300));}
    private AudioEngine.Edit requested(String m){int n=source.frames(),s=(int)((long)n*start.getProgress()/1000),e=(int)((long)n*end.getProgress()/1000);return new AudioEngine.Edit(s,e,fadeIn.getProgress()/10.0,fadeOut.getProgress()/10.0,(bass.getProgress()-60)/10.0,(treble.getProgress()-60)/10.0,(gain.getProgress()-120)/10.0,strength.getProgress()/100.0,Double.parseDouble(target.getSelectedItem().toString()),Double.parseDouble(ceiling.getSelectedItem().toString()),m,frequency(bellFrequency.getProgress()),(bellGain.getProgress()-60)/10.0,.3+bellQ.getProgress()/10.0,frequency(bell2Frequency.getProgress()),(bell2Gain.getProgress()-60)/10.0,.3+bell2Q.getProgress()/10.0,frequency(bell3Frequency.getProgress()),(bell3Gain.getProgress()-60)/10.0,.3+bell3Q.getProgress()/10.0);}
    private void setWidgets(AudioEngine.Edit e){setting=true;start.setProgress((int)Math.round(e.start()*1000.0/source.frames()));end.setProgress((int)Math.round(e.end()*1000.0/source.frames()));fadeIn.setProgress((int)Math.round(e.fadeIn()*10));fadeOut.setProgress((int)Math.round(e.fadeOut()*10));bass.setProgress(60+(int)Math.round(e.bass()*10));treble.setProgress(60+(int)Math.round(e.treble()*10));gain.setProgress(120+(int)Math.round(e.gain()*10));strength.setProgress((int)Math.round(e.strength()*100));bellFrequency.setProgress(frequencyPosition(e.bellHz()));bellGain.setProgress(60+(int)Math.round(e.bellDb()*10));bellQ.setProgress((int)Math.round((e.bellQ()-.3)*10));bell2Frequency.setProgress(frequencyPosition(e.bell2Hz()));bell2Gain.setProgress(60+(int)Math.round(e.bell2Db()*10));bell2Q.setProgress((int)Math.round((e.bell2Q()-.3)*10));bell3Frequency.setProgress(frequencyPosition(e.bell3Hz()));bell3Gain.setProgress(60+(int)Math.round(e.bell3Db()*10));bell3Q.setProgress((int)Math.round((e.bell3Q()-.3)*10));if(eqView!=null)eqView.invalidate();double[] t={-19,-16,-14,-12,-11},c={-1,-1.5,-2,-3};for(int i=0;i<t.length;i++)if(t[i]==e.target())target.setSelection(i);for(int i=0;i<c.length;i++)if(c[i]==e.ceiling())ceiling.setSelection(i);mode=e.mode();String[] modes={"Auto Studio","Integrated Auto Studio","Intelligent Correction","Correction Arbitration","Normalized Arbitration","Adaptive Arbitration","Adaptive Spectral Correction","Verified High-Frequency Correction","Preservation Master","Restoration Lab","Verified Noise Repair","Impulse Repair Audition","Auto Producer","Auto Producer Pro","Auto Producer Pro v2","Auto Producer Pro v3","Auto Producer Pro v4","Auto Producer Pro v5","Auto Producer Pro v6","Auto Producer Pro v7","Auto Producer Pro v8","Verified Multiband","Oversampled Harmonics","Micro-Impulse Repair","Verified Sections","Verified Resonance","Verified Restore","Spectral Stereo","Reference Master","Auto Master","Natural Master","Enhanced Master","Section Master","Adaptive Sections","Creative Clarity","Creative Warmth","Creative Depth","Presence Focus","Studio Polish","Stereo Precision","Transient Detail","Dynamic Presence","Harshness Control","Bass Focus","Intelligent De-Esser","Dynamic Bass","Multiband Control","Harmonic Detail","Profile Acoustic","Profile Rock","Profile Pop","Profile Vintage","Restore & Master","Smart Restore","Adaptive Preview","Clarity Preview","Auto Repair","Click Repair","Whistle Repair","Noise Repair","Rumble Repair","Hum Repair 50 Hz","Hum Repair 60 Hz","Manual"};for(int i=0;i<modes.length;i++)if(modes[i].equals(mode))modePicker.setSelection(i);modeLabel.setText(mode+" • applied settings");setting=false;updateSelection();}
    private void openUnifiedAudition(){
        if(closed||busy||hissDialog!=null||refinementDialog!=null||batchActive)return;
        android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);
        if(am==null){status.setText("Research audition: memory admission unavailable.");return;}
        android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();am.getMemoryInfo(mem);
        // Keep both established research launch guards and never send live Studio audio or edits.
        boolean active=source!=null||rendered!=null||alternateStorage!=null;
        String rejection=AcrLaunchPolicy.rejection(android.os.Build.VERSION.SDK_INT,active,mem.lowMemory,mem.availMem,mem.threshold);
        if(rejection==null)rejection=DsrLaunchPolicy.rejection(android.os.Build.VERSION.SDK_INT,active,mem.lowMemory,mem.availMem,mem.threshold);
        if(rejection!=null){new AlertDialog.Builder(this).setTitle("Research Audition").setMessage(rejection).setPositiveButton("OK",null).show();return;}
        pause();releasePlayer();
        try{startActivity(new Intent(this,UnifiedAuditionActivity.class));}
        catch(RuntimeException e){new AlertDialog.Builder(this).setTitle("Research Audition unavailable").setMessage("No Studio recording or processing changed. "+e.getClass().getSimpleName()).setPositiveButton("OK",null).show();}
    }
    private void openAcrWorkbench(){
        if(closed||busy||hissDialog!=null||refinementDialog!=null||batchActive)return;
        // Do not move live PCM, unsaved edits or master results across the process boundary.
        android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();
        if(am==null){status.setText("ACR: memory admission unavailable.");return;}
        am.getMemoryInfo(mem);
        String rejection=AcrLaunchPolicy.rejection(android.os.Build.VERSION.SDK_INT,source!=null||rendered!=null||alternateStorage!=null,mem.lowMemory,mem.availMem,mem.threshold);
        if(rejection!=null){new AlertDialog.Builder(this).setTitle("ACR Workbench").setMessage(rejection).setPositiveButton("OK",null).show();return;}
        pause();releasePlayer();
        try{startActivity(new Intent(this,com.sonicworks.studio.acr.WorkbenchActivity.class));}
        catch(RuntimeException e){new AlertDialog.Builder(this).setTitle("ACR Workbench unavailable").setMessage("No Studio processing or recording changed. "+e.getClass().getSimpleName()).setPositiveButton("OK",null).show();}
    }
    private void openDsrWorkbench(){
        if(closed||busy||hissDialog!=null||refinementDialog!=null||batchActive)return;
        android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);
        if(am==null){status.setText("DSR: memory admission unavailable.");return;}
        android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();am.getMemoryInfo(mem);
        String rejection=DsrLaunchPolicy.rejection(android.os.Build.VERSION.SDK_INT,source!=null||rendered!=null||alternateStorage!=null,mem.lowMemory,mem.availMem,mem.threshold);
        if(rejection!=null){new AlertDialog.Builder(this).setTitle("DSR Workbench").setMessage(rejection).setPositiveButton("OK",null).show();return;}
        pause();releasePlayer();
        try{startActivity(new Intent(this,DsrWorkbenchActivity.class));}
        catch(RuntimeException e){new AlertDialog.Builder(this).setTitle("DSR Workbench unavailable").setMessage("No Studio recording or processing changed. "+e.getClass().getSimpleName()).setPositiveButton("OK",null).show();}
    }
    private void openRefinement(){
        if(source==null||busy||closed||refinementDialog!=null||hissDialog!=null)return;
        if(source.channels()!=2){new AlertDialog.Builder(this).setTitle("Stereo research only").setMessage("Adaptive Refinement currently requires stereo audio. Ordinary Studio processing remains available.").setPositiveButton("OK",null).show();return;}
        setBusy(true,"Song-specific EQ session open");releasePlayer();
        final Uri originalUri=sourceUri;
        refinementDialog=new RefinementDialog(this,worker,new RefinementDialog.Host(){
            public void chooseExport(boolean flac,boolean streaming){
                Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(flac?"audio/flac":"audio/wav");
                i.putExtra(Intent.EXTRA_TITLE,fileName.replaceFirst("[.][^.]+$","")+(streaming?" - EQ Streaming Finish 24bit.":" - Song-specific EQ 24bit.")+(flac?"flac":"wav"));startActivityForResult(i,flac?13:12);
            }
            public String verifyExport(Uri uri,AudioEngine.Audio audio,boolean flac,double peak,double ceiling)throws Exception{
                if(uri==null||originalUri==null||uri.equals(originalUri))throw new IOException("Choose a new destination, not the source.");
                if(java.util.Objects.equals(uri.getAuthority(),originalUri.getAuthority())&&android.provider.DocumentsContract.isDocumentUri(MainActivity.this,uri)&&android.provider.DocumentsContract.isDocumentUri(MainActivity.this,originalUri)&&android.provider.DocumentsContract.getDocumentId(uri).equals(android.provider.DocumentsContract.getDocumentId(originalUri)))throw new IOException("Destination aliases the source document.");
                Uri canonicalSource=getContentResolver().canonicalize(originalUri),canonicalTarget=getContentResolver().canonicalize(uri);
                if(canonicalSource!=null&&canonicalSource.equals(canonicalTarget))throw new IOException("Destination aliases the source.");
                VerifiedExport v=writeVerified(uri,audio,flac,true,peak,ceiling);
                if(!deliveryLoudnessAgrees(v.renderLufs(),v.decoded().meter().lufs()))throw new IOException("Delivery loudness differs from candidate; export not admitted.");
                return String.format(Locale.US,"Verified %s • 24-bit • exact decoded PCM • %.3f LUFS • %.3f dBTP\nFile SHA-256: %s\nDecoded PCM SHA-256: %s",flac?"FLAC":"WAV",v.decoded().meter().lufs(),v.decoded().meter().truePeakDb(),v.sha(),v.decoded().pcmSha256());
            }
            public void closed(){refinementDialog=null;if(!closed){setBusy(false,"Refinement session closed; existing Studio source and result unchanged.");preparePlayer(0,false);}}
        },source,sourceHash,fileName);
        try{refinementDialog.show();}catch(RuntimeException failure){refinementDialog.destroy();refinementDialog=null;if(!closed)error(failure);}
    }
    private void openHissRestoration(){
        if(source==null||busy||closed||hissDialog!=null)return;
        if(source.rate()!=48000){new AlertDialog.Builder(this).setTitle("48 kHz research preview").setMessage("This restoration preview currently accepts 48 kHz mono/stereo recordings only. Ordinary Studio processing still supports your recording.").setPositiveButton("OK",null).show();return;}
        AudioEngine.Audio a=source;
        AudioEngine.Edit e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,strength.getProgress()/100.0,Double.parseDouble(target.getSelectedItem().toString()),Double.parseDouble(ceiling.getSelectedItem().toString()),IntegratedStudio.MODE);
        setBusy(true,"Pre-master restoration session open");releasePlayer();
        hissDialog=new HissPreviewDialog(this,worker,new HissPreviewDialog.Host(){
            public void chooseExport(boolean flac){
                Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(flac?"audio/flac":"audio/wav");
                String baseName=fileName.replaceFirst("\\.[^.]+$","");
                i.putExtra(Intent.EXTRA_TITLE,baseName+"_Restored_Master_24bit."+(flac?"flac":"wav"));startActivityForResult(i,flac?11:10);
            }
            public String verifyExport(Uri uri,AudioEngine.Audio audio,boolean flac,double peak,double ceiling)throws Exception{
                if(uri.equals(sourceUri))throw new IOException("Choose a new destination, not the original source");
                VerifiedExport v=writeVerified(uri,audio,flac,true,peak,ceiling);
                return String.format(Locale.US,"Verified %s • 24-bit • exact decoded PCM • %.3f LUFS • %.3f dBTP\nFile SHA-256: %s\nDecoded PCM SHA-256: %s",flac?"FLAC":"WAV",v.decoded().meter().lufs(),v.decoded().meter().truePeakDb(),v.sha(),v.decoded().pcmSha256());
            }
            public void closed(){hissDialog=null;if(!closed){setBusy(false,"Restoration session closed; original Studio recording unchanged.");preparePlayer(0,false);}}
        },a,e,fileName);
        try{hissDialog.show();}catch(RuntimeException failure){hissDialog.destroy();hissDialog=null;if(!closed)error(failure);}
    }
    private void renderMode(String m){if(source!=null&&!busy){AudioEngine.Edit e=requested(m);if(e.start()>=e.end()){error(new IOException("Trim end must be after trim start."));return;}startRender(e,0);}}
    private void history(boolean forward){if(busy)return;ArrayDeque<RepairEditState> stack=forward?redo:undo;if(!stack.isEmpty()){var state=stack.peek();startRender(state.edit(),forward?2:1,state.exclusions());}}
    private void resumeProjectRender(){if(busy||recoveredRequest==null)return;var state=recoveredRequest;startRender(state.edit(),0,state.exclusions());}
    private void startRender(AudioEngine.Edit edit,int history){startRender(edit,history,Set.of());}
    private void startRender(AudioEngine.Edit edit,int history,Set<CorrectionTimeline.Region> exclusions){if(source==null||busy)return;AudioEngine.Audio a=source;AudioEngine.Metrics original=sourceMetrics;MasterExpansion.Reference reference=referenceScan==null?null:new MasterExpansion.Reference(referenceScan,referenceRate);if(edit.mode().equals("Reference Master")&&reference==null){error(new IOException("Load a comparable reference recording in Analysis first."));return;}try{new RepairEditState(edit,exclusions);}catch(IllegalArgumentException invalid){error(invalid);return;}
        saveCheckpoint(false,edit,true,exclusions);setBusy(true,"Rendering "+edit.mode()+"…");if(auditionAlternate){master=true;wave.data=outputWave;wave.invalidate();}releasePlayer();clearAlternateAndMonitor();progress.setIndeterminate(false);progress.setMax(100);progress.setProgress(0);reportSummary.setText("Processing current request; previous result retained until verification succeeds.");report.setVisibility(View.VISIBLE);report.setText("Processing current request. Previous selected render is retained until verification succeeds; old alternate released.");worker.execute(()->{
        File mp=null;AlternateStorage pendingAlternate=null;try{long began=android.os.SystemClock.elapsedRealtime();
            long cpuBegan=android.os.Debug.threadCpuTimeNanos(),processBegan=android.os.Process.getElapsedCpuTime();
            long heapBegan=AudioEngine.availableHeap();String gcBegan=android.os.Debug.getRuntimeStat("art.gc.gc-count"),gcTimeBegan=android.os.Debug.getRuntimeStat("art.gc.gc-time");
            java.util.function.BiConsumer<Integer,String> renderProgress=(percent,stage)->runOnUiThread(()->{if(!closed&&busy){progress.setProgress(percent);status.setText(percent+"% • "+stage);title.setText(stage+" • "+percent+"%");}});
            AudioEngine.Result r=exclusions.isEmpty()?AudioEngine.renderForStudio(a,edit,renderProgress,original,reference):edit.mode().equals(IntegratedStudio.MODE)?IntegratedStudio.render(a,edit,renderProgress,original,true,reference,exclusions):RestorationLab.render(a,edit,renderProgress,original,null,exclusions);double before=r.before().lufs(),after=r.after().lufs();boolean match=before>-70&&after>-70;
            double al=r.alternateMetrics()==null?-300:r.alternateMetrics().lufs();
            double common=match?Math.min(before,after):-300;if(match&&al>-70)common=Math.min(common,al);
            double og=match?Math.min(1,AudioEngine.amp(common-before)):1,mg=match?Math.min(1,AudioEngine.amp(common-after)):1;
            double ag=match&&al>-70?Math.min(1,AudioEngine.amp(common-al)):1;
            long engineDone=android.os.SystemClock.elapsedRealtime();
            long cpuDone=android.os.Debug.threadCpuTimeNanos(),processDone=android.os.Process.getElapsedCpuTime();
            long heapDone=AudioEngine.availableHeap();String gcDone=android.os.Debug.getRuntimeStat("art.gc.gc-count"),gcTimeDone=android.os.Debug.getRuntimeStat("art.gc.gc-time");
            long fingerprintStart=android.os.SystemClock.elapsedRealtime();String pcmHash=PcmFingerprint.sha256(r.audio());
            double fingerprintSeconds=(android.os.SystemClock.elapsedRealtime()-fingerprintStart)/1000.0;
            String runtimeReport=String.format(Locale.US,"\nRendered PCM SHA-256 (raw float LE + rate/channels/frames): %s\nPCM fingerprint time %.2f s.\nEngine runtime: elapsed %.2f s; render-thread CPU %s; app-process CPU %.2f s.\nAvailable Java heap before/after engine %.1f / %.1f MiB (snapshots, not peak usage).\nART process-wide GC count change %s; GC time change %s ms (includes other app threads).",pcmHash,fingerprintSeconds,(engineDone-began)/1000.0,cpuBegan>=0&&cpuDone>=cpuBegan?String.format(Locale.US,"%.2f s",(cpuDone-cpuBegan)/1e9):"unavailable",(processDone-processBegan)/1000.0,heapBegan/1048576.0,heapDone/1048576.0,runtimeDelta(gcBegan,gcDone),runtimeDelta(gcTimeBegan,gcTimeDone));
            long previewStart=android.os.SystemClock.elapsedRealtime();
            double originalScale=Math.min(1,AudioEngine.amp(-.2-original.estimatedPeak()));
            final double sourceAttenuation=Math.min(1,og/originalScale);
            mp=preview(r.audio(),mg);
            long previewDone=android.os.SystemClock.elapsedRealtime();
            boolean identical=edit.start()==0&&edit.end()==a.frames()&&sourceScan!=null&&sourceTranslation!=null&&sourceHistory!=null&&sourceMasking!=null&&sourceWave!=null&&java.util.Arrays.equals(a.pcm(),r.audio().pcm());
            StudioDiagnostics.Scan outScan=identical?sourceScan:StudioDiagnostics.scan(r.audio());QualityIntelligence.Translation outTranslation=identical?sourceTranslation:QualityIntelligence.translation(r.audio());MeterHistory.Reading meter=identical?sourceHistory:MeterHistory.measure(r.audio());ProDynamics.Masking masking=identical?sourceMasking:ProDynamics.masking(r.audio());float[][] w=identical?sourceWave:AudioEngine.waveform(r.audio(),512);double elapsed=(android.os.SystemClock.elapsedRealtime()-began)/1000.0;
            double previewSeconds=(previewDone-previewStart)/1000.0,diagnosticSeconds=(android.os.SystemClock.elapsedRealtime()-previewDone)/1000.0;
            File f2=mp;String altName=r.alternateName();AudioEngine.Metrics altMeasured=r.alternateMetrics();
            String summary=ResultSummary.describe(r,edit.mode());long storageStart=android.os.SystemClock.elapsedRealtime();
            pendingAlternate=AlternateStorage.retain(getCacheDir(),r.alternate());AlternateStorage stored=pendingAlternate;
            String storageReport=stored==null?"\nAlternate storage: no alternate candidate.":String.format(Locale.US,"\n%s Storage preparation %.2f s (after engine and analysis timing).",stored.detail(),(android.os.SystemClock.elapsedRealtime()-storageStart)/1000.0);
            AudioEngine.Result selected=new AudioEngine.Result(r.audio(),r.before(),r.after(),r.report(),null,null,null,r.timeline());
            r=null; // No full Result retained by the UI; selected and stored alternate own the survivors.
            long storageDone=android.os.SystemClock.elapsedRealtime();long heapAfterStorage=AudioEngine.availableHeap();
            String storageTiming=String.format(Locale.US,"\nAvailable Java heap after storage preparation %.1f MiB (no forced GC). Total worker time including storage %.2f s.",heapAfterStorage/1048576.0,(storageDone-began)/1000.0);
            runOnUiThread(()->{if(closed){f2.delete();AlternateStorage.dispose(stored);return;}
                releasePlayer();delete(masterPreview);clearAlternateAndMonitor();masterPreview=f2;sourceVolume=sourceAttenuation;alternateStorage=stored;alternateMetrics=altMeasured;alternateScale=ag;alternateName=altName==null?"":altName;alternateButton.setText("Audition alternate candidate"+(altName==null?"":" • "+altName));
                RepairEditState previous=new RepairEditState(applied,appliedExclusions),next=new RepairEditState(edit,exclusions);
                if(history==1){undo.pop();redo.push(previous);}else if(history==2){redo.pop();undo.push(previous);}else if(!next.equals(previous)){undo.push(previous);redo.clear();}
                recoveredRequest=null;
                rendered=selected;resetReleaseEvidence(selected.audio());outputScan=outScan;outputTranslation=outTranslation;outputHistory=meter;outputMasking=masking;outputWave=w;applied=edit;appliedExclusions=Set.copyOf(exclusions);if(exclusions.isEmpty())rememberComparison(edit,selected.after(),outScan,outTranslation,elapsed);refreshScan();setWidgets(edit);master=true;position=0;wave.data=w;wave.invalidate();metrics.setText(ReportIdentity.header(fileName,sourceHash,a,edit)+"\n\nBEFORE (selected source)   "+db(before)+" LUFS\nAFTER\n"+format(selected.after()));report.setText(selected.report()+runtimeReport+storageReport+storageTiming+String.format(Locale.US,"\nRender and analysis time %.1f seconds.\nSelected preview %.2f s; output diagnostics %.2f s. Alternate preview generated on demand.",elapsed,previewSeconds,diagnosticSeconds)+"\nA/B: "+(match?"loudness matched by attenuation (subject to preview peak safety).":"not matched; source too quiet.")+"\nExport uses full rendered level, not preview attenuation."+(identical?"\nOutput diagnostics reused: full source and rendered PCM verified identical.":""));reportSummary.setText(summary);report.setVisibility(View.GONE);setBusy(false,exclusions.isEmpty()?"Render complete. Listen and compare before export.":"Verified saved exclusions active • "+exclusions.size()+" local target groups.");saveCheckpoint(false);showPage(2);preparePlayer(0,false);
            });mp=null;pendingAlternate=null;
        }catch(Throwable e){delete(mp);AlternateStorage.dispose(pendingAlternate);runOnUiThread(()->{if(!closed){error(e);preparePlayer(0,false);}});}
    });}
    private void preparePlayer(int pos,boolean playNow){releasePlayer();File f=monitorPreview!=null?monitorPreview:basePreview();abLabel.setText((auditionAlternate?"ALT "+alternateName:master?"RENDERED":"SOURCE")+(monitorPreview!=null?" • "+monitorPicker.getSelectedItem():""));if(f==null)return;try{player=new MediaPlayer();player.setDataSource(f.getAbsolutePath());player.prepare();float volume=(float)(!master&&!auditionAlternate?sourceVolume:1);player.setVolume(volume,volume);player.seekTo(Math.max(0,Math.min(pos,player.getDuration())));player.setOnSeekCompleteListener(p->{loopSeeking=false;});player.setOnCompletionListener(p->{if(loopStart>=0&&!busy){p.seekTo(loopStart+loopOffset());p.start();play.setText("Pause");}else play.setText("Play");refreshTransport();});loopSeeking=false;if(playNow){player.start();play.setText("Pause");}else play.setText("Play");refreshTransport();}catch(Exception e){releasePlayer();status.setText("Preview unavailable: "+e.getMessage());}}
    private void togglePlayback(){if(player==null||busy)return;try{if(player.isPlaying()){player.pause();play.setText("Play");}else{if(player.getCurrentPosition()>=player.getDuration()-30)player.seekTo(0);player.start();play.setText("Pause");}}catch(Exception e){status.setText("Playback error: "+e.getMessage());}}
    private void pause(){if(player!=null)try{if(player.isPlaying())player.pause();}catch(Exception ignored){}if(play!=null)play.setText("Play");}
    private void releasePlayer(){if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}}
    private void switchAB(){if(rendered==null||busy)return;boolean playing=player!=null&&player.isPlaying();int pos=player==null?0:player.getCurrentPosition();int offset=(int)(applied.start()*1000.0/source.rate());clearMonitor();if(auditionAlternate){auditionAlternate=false;master=true;}master=!master;alternateButton.setText("Audition alternate • "+alternateName);pos=master?Math.max(0,pos-offset):pos+offset;wave.data=master?outputWave:sourceWave;wave.invalidate();preparePlayer(pos,playing);}
    private File basePreview(){return auditionAlternate?alternatePreview:master?masterPreview:originalPreview;}
    private void clearMonitor(){delete(monitorPreview);monitorPreview=null;if(monitorPicker!=null)monitorPicker.setSelection(0);}
    private void clearAlternateAndMonitor(){clearTargetLoop();clearMonitor();delete(alternatePreview);alternatePreview=null;AlternateStorage.dispose(alternateStorage);alternateStorage=null;checkedExportAudio=null;checkedExportIdentity=null;alternateMetrics=null;alternateWave=null;auditionAlternate=false;alternateName="";if(alternateButton!=null)alternateButton.setText("Audition alternate candidate");}
    private void switchAlternate(){
        if(busy||alternateStorage==null)return;clearTargetLoop();boolean playing=player!=null&&player.isPlaying();int pos=player==null?0:player.getCurrentPosition();
        if(!master&&!auditionAlternate)pos=Math.max(0,pos-(int)(applied.start()*1000.0/source.rate()));
        if(!auditionAlternate&&alternatePreview==null){prepareAlternate(pos,playing);return;}
        clearMonitor();auditionAlternate=!auditionAlternate;master=true;wave.data=auditionAlternate?alternateWave:outputWave;wave.invalidate();
        alternateButton.setText(auditionAlternate?"Return to selected master":"Audition alternate • "+alternateName);preparePlayer(pos,playing);
    }
    private void prepareAlternate(int pos,boolean playing){
        AlternateStorage storage=alternateStorage;double scale=alternateScale;setBusy(true,"Preparing alternate preview…");
        worker.execute(()->{File f=null;try{f=File.createTempFile("alternate-preview-",".wav",getCacheDir());try(OutputStream out=new FileOutputStream(f)){storage.preview(out,scale);}File ready=f;float[][] w=storage.waveform();
            runOnUiThread(()->{if(closed){ready.delete();return;}releasePlayer();clearMonitor();alternatePreview=ready;alternateWave=w;auditionAlternate=true;master=true;wave.data=w;wave.invalidate();alternateButton.setText("Return to selected master");setBusy(false,"Alternate candidate • audition only unless explicitly exported");preparePlayer(pos,playing);});f=null;
        }catch(Throwable e){delete(f);runOnUiThread(()->{if(!closed)error(e);});}});
    }
    private void applyMonitor(){
        if(busy||basePreview()==null)return;String choice=monitorPicker.getSelectedItem().toString();int pos=player==null?0:player.getCurrentPosition();
        if(choice.equals("Full range")){releasePlayer();clearMonitor();preparePlayer(pos,false);return;}
        if(choice.equals("Delta (master - source)")){prepareDelta(pos);return;}
        if(choice.equals("Delta (master - restored)")){
            if(!master||auditionAlternate||rendered==null||alternateStorage==null||!alternateName.equals("Restored pre-master (not mastered)")){status.setText("Select integrated master with a changed restored pre-master first.");monitorPicker.setSelection(0);return;}
            prepareDeltaStored(pos,alternateStorage,rendered.audio(),true,0,"Master minus restored");return;
        }
        File base=basePreview();setBusy(true,"Preparing listening monitor…");
        worker.execute(()->{File tmp=null;try{
            AudioEngine.Audio audio=MonitorAudio.apply(AudioEngine.readWav(base),choice);AudioEngine.Metrics m=AudioEngine.analyse(audio);
            tmp=preview(audio,Math.min(1,AudioEngine.amp(-.3-m.estimatedPeak())));File ready=tmp;
            runOnUiThread(()->{if(closed){ready.delete();return;}releasePlayer();delete(monitorPreview);monitorPreview=ready;setBusy(false,"Monitor active • preview only");preparePlayer(pos,false);});tmp=null;
        }catch(Throwable e){delete(tmp);runOnUiThread(()->{if(!closed)error(e);});}});
    }
    private void prepareDelta(int pos){
        if(rendered==null||applied==null||(!master&&!auditionAlternate)){status.setText("Select rendered master or alternate before delta listening.");monitorPicker.setSelection(0);return;}
        if(auditionAlternate){if(alternateStorage==null)return;prepareDeltaStored(pos,alternateStorage,source,false,applied.start(),"Alternate minus source");}
        else prepareDeltaPair(pos,source,rendered.audio(),applied.start(),"Master minus source");
    }
    private void prepareDeltaStored(int pos,AlternateStorage stored,AudioEngine.Audio other,boolean storedIsSource,int startFrame,String label){
        prepareDeltaWork(pos,storedIsSource?null:other,storedIsSource?other:null,stored,storedIsSource,startFrame,label);
    }
    private void prepareDeltaPair(int pos,AudioEngine.Audio original,AudioEngine.Audio targetAudio,int startFrame,String label){
        prepareDeltaWork(pos,original,targetAudio,null,false,startFrame,label);
    }
    private void prepareDeltaWork(int pos,AudioEngine.Audio original,AudioEngine.Audio targetAudio,AlternateStorage stored,boolean storedIsSource,int startFrame,String label){
        double requestedGain=deltaGainPicker==null?0:6.0*deltaGainPicker.getSelectedItemPosition();setBusy(true,"Preparing gain-aligned delta monitor…");
        worker.execute(()->{File tmp=null;try{
            DeltaMonitor.Result d=stored==null?DeltaMonitor.create(original,targetAudio,startFrame,requestedGain):DeltaMonitor.createStored(stored,storedIsSource?targetAudio:original,storedIsSource,startFrame,requestedGain);tmp=preview(d.audio(),d.previewGain());File ready=tmp;
            runOnUiThread(()->{if(closed){ready.delete();return;}releasePlayer();delete(monitorPreview);monitorPreview=ready;
                setBusy(false,String.format(Locale.US,"%s • preview only • residual RMS %.1f dBFS • fitted source gain %+.2f dB • actual preview gain %+.1f dB",label,d.residualRms(),AudioEngine.db(d.sourceGain()),AudioEngine.db(d.previewGain())));preparePlayer(pos,false);});tmp=null;
        }catch(Throwable e){delete(tmp);runOnUiThread(()->{if(!closed){monitorPicker.setSelection(0);error(e);}});}});
    }
    private void benchmarkDetector(){
        if(busy)return;setBusy(true,"Benchmarking local detector");
        worker.execute(()->{try{String result=DetectorBenchmark.run();runOnUiThread(()->{if(!closed){setBusy(false,"Detector benchmark complete");new AlertDialog.Builder(this).setTitle("Local detector benchmark").setMessage(result).setNegativeButton("Close",null).setPositiveButton("Copy",(d,w)->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cb.setPrimaryClip(android.content.ClipData.newPlainText("Detector benchmark",result));}).show();}});}catch(Throwable e){runOnUiThread(()->{if(!closed)error(e);});}});
    }
    private void runRestorationControls(){
        if(busy)return;setBusy(true,"Running known-reference restoration controls…");
        worker.execute(()->{try{String result=RestorationTestLab.report();runOnUiThread(()->{if(closed)return;setBusy(false,"Synthetic controls complete • source unchanged");new AlertDialog.Builder(this).setTitle("Restoration test laboratory").setMessage(result).setNeutralButton("Copy report",(d,w)->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cb.setPrimaryClip(android.content.ClipData.newPlainText("Restoration controls",result));}).setPositiveButton("Close",null).show();});}catch(Throwable e){runOnUiThread(()->{if(!closed)error(e);});}});
    }
    private void correctionManager(){
        if(busy||rendered==null||applied==null)return;
        String[] options={"Re-render mastering only (no restoration)","Re-render restoration only (neutral manual settings)","Re-render preservation master (no discretionary correction)","Manage individual local repair exclusions"};
        new AlertDialog.Builder(this).setTitle("Correction manager • stage controls").setItems(options,(d,i)->{
            if(i==3){manageLocalExclusions();return;}
            AudioEngine.Edit e=applied;
            AudioEngine.Edit next=i==0?MasterExpansion.withMode(e,"Adaptive Arbitration"):i==1?new AudioEngine.Edit(e.start(),e.end(),0,0,0,0,0,e.strength(),e.target(),e.ceiling(),"Restoration Lab"):MasterExpansion.withMode(e,"Preservation Master");
            new AlertDialog.Builder(this).setTitle("Verified re-render from original").setMessage("This excludes whole processing stages, not individual target intervals. The previous selected master is retained until verification succeeds.").setNegativeButton("Cancel",null).setPositiveButton("Re-render",(x,y)->startRender(next,0)).show();
        }).setNegativeButton("Close",null).show();
    }
    private void manageLocalExclusions(){
        if(busy||rendered==null||applied==null)return;
        if(!Set.of(IntegratedStudio.MODE,"Restoration Lab","Impulse Repair Audition").contains(applied.mode())){
            new AlertDialog.Builder(this).setTitle("Local repair exclusions").setMessage("Available for Restoration Lab, Impulse Repair Audition and Integrated Auto Studio. Mastering-band correction masks are not editable here yet.").setPositiveButton("Close",null).show();return;
        }
        LinkedHashSet<CorrectionTimeline.Region> keys=new LinkedHashSet<>(appliedExclusions);
        for(var region:rendered.timeline()){var key=RestorationSelection.localKey(region);if(key!=null)keys.add(key);}
        if(keys.isEmpty()){status.setText("No accepted sparse waveform repair regions to exclude.");return;}
        var list=new ArrayList<>(keys);String[] labels=new String[list.size()];boolean[] excluded=new boolean[list.size()];
        for(int i=0;i<list.size();i++){labels[i]=list.get(i).label(source.rate(),applied.start());excluded[i]=appliedExclusions.contains(list.get(i));}
        new AlertDialog.Builder(this).setTitle("Exclude checked local repair targets").setMultiChoiceItems(labels,excluded,(d,i,on)->excluded[i]=on)
            .setNeutralButton("Restore all",(d,w)->startRender(applied,0)).setNegativeButton("Cancel",null).setPositiveButton("Review",(d,w)->{
                Set<CorrectionTimeline.Region> chosen=new LinkedHashSet<>();for(int i=0;i<list.size();i++)if(excluded[i])chosen.add(list.get(i));
                new AlertDialog.Builder(this).setTitle("Re-render from original").setMessage(chosen.size()+" repair groups excluded (same type/time in both channels grouped). Global restoration deferred when exclusions are active. Mastering and peak safety can still affect these samples. Exclusions are saved with the exact render settings and supported by Undo/Redo. A normal processing-mode render clears exclusions; use the recovered-project button after reopening.").setNegativeButton("Cancel",null).setPositiveButton("Re-render",(x,y)->startRender(applied,0,Set.copyOf(chosen))).show();
            }).show();
    }
    private void openTimeline(){
        if(busy||rendered==null||applied==null||rendered.timeline().isEmpty())return;
        LinkedHashSet<String> names=new LinkedHashSet<>();for(var r:rendered.timeline())names.add(r.stage());
        String[] stages=names.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Accepted correction targets").setItems(stages,(d,i)->chooseTimelineRegion(stages[i])).setNegativeButton("Close",null).show();
    }
    private void chooseTimelineRegion(String stage){
        if(busy||rendered==null||applied==null)return;
        ArrayList<CorrectionTimeline.Region> regions=new ArrayList<>();
        for(var r:rendered.timeline())if(stage.equals(r.stage()))regions.add(r);
        String[] labels=new String[regions.size()];
        for(int i=0;i<labels.length;i++)labels[i]=regions.get(i).label(source.rate(),applied.start());
        new AlertDialog.Builder(this).setTitle(stage+" • source time").setItems(labels,(d,i)->chooseTimelineAudition(regions.get(i))).setNegativeButton("Close",null).show();
    }
    private void chooseTimelineAudition(CorrectionTimeline.Region r){
        if(busy||rendered==null||applied==null)return;
        String[] choices={"Play corrected (1 s lead-in)","Play original (1 s lead-in)","Prepare gain-aligned delta at target","Loop corrected (1 s context)","Loop original (1 s context)","Prepare delta loop (1 s context)","Manage local repair exclusions"};
        new AlertDialog.Builder(this).setTitle(r.label(source.rate(),applied.start())).setItems(choices,(d,i)->{if(i==6)manageLocalExclusions();else auditionRegion(r,i);}).setNegativeButton("Close",null).show();
    }
    private void auditionRegion(CorrectionTimeline.Region r,int choice){
        if(busy||rendered==null||applied==null||!rendered.timeline().contains(r))return;
        releasePlayer();clearMonitor();clearTargetLoop();auditionAlternate=false;alternateButton.setText("Audition alternate • "+alternateName);boolean looping=choice>=3;choice=choice%3;master=choice!=1;
        int relative=(int)Math.max(0,Math.round(1000.0*r.startFrame()/source.rate())-1000);
        int offset=(int)Math.round(1000.0*applied.start()/source.rate());
        wave.data=master?outputWave:sourceWave;wave.invalidate();showPage(0);
        if(looping){loopStart=relative;loopEnd=(int)Math.min(Math.round(rendered.audio().seconds()*1000),Math.round(1000.0*r.endFrame()/source.rate())+1000);if(loopEnd<=loopStart)clearTargetLoop();else{loopButton.setText("Target loop: on • stop loop");enable();}}
        preparePlayer(master?relative:relative+offset,choice!=2);
        if(choice==2){monitorPicker.setSelection(4);prepareDelta(relative);}
        else status.setText("Target audition • "+r.label(source.rate(),applied.start())+(looping?" • loop active; A/B to compare.":" • playback continues; A/B to compare."));
    }
    private void clearTargetLoop(){loopStart=loopEnd=-1;loopSeeking=false;if(loopButton!=null){loopButton.setText("Target loop: off");loopButton.setEnabled(false);loopButton.setAlpha(.46f);}}
    private int loopOffset(){return !master&&!auditionAlternate&&applied!=null&&source!=null?(int)(applied.start()*1000.0/source.rate()):0;}
    private void seekFraction(double x){if(player!=null&&!busy)try{clearTargetLoop();player.seekTo((int)(Math.max(0,Math.min(1,x))*player.getDuration()));}catch(Exception ignored){}}
    private String clock(int ms){int s=Math.max(0,ms/1000);return String.format(Locale.US,"%02d:%02d",s/60,s%60);}
    private void refreshTransport(){if(player==null)return;try{position=player.getCurrentPosition();int duration=player.getDuration();if(loopStart>=0&&!busy&&player.isPlaying()&&!loopSeeking&&position>=Math.min(duration,loopEnd+loopOffset())){loopSeeking=true;player.seekTo(loopStart+loopOffset());}time.setText(clock(position)+" / "+clock(duration));if(duration>0){seek.setProgress((int)(position*10000L/duration));wave.playhead=position/(float)duration;wave.invalidate();}}catch(Exception ignored){}}
    private void inspectRestoration(){
        if(source==null||busy)return;var a=source;var e=requested("Restoration Lab");
        if(e.start()>=e.end()){error(new IOException("Invalid selection"));return;}
        setBusy(true,"Inspecting potential restoration defects");
        worker.execute(()->{try{String reading=RestorationLab.inspect(a,e.start(),e.end());runOnUiThread(()->{if(closed)return;setBusy(false,"Inspection complete. Original and previous render unchanged.");
            new AlertDialog.Builder(this).setTitle("Restoration inspection").setMessage(reading).setNegativeButton("Close",null).setPositiveButton("Copy",(d,w)->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cb.setPrimaryClip(android.content.ClipData.newPlainText("Restoration inspection",reading));}).show();
        });}catch(Exception ex){runOnUiThread(()->{if(!closed)error(ex);});}});
    }
    private void visualAnalysis(boolean output){
        if(source==null||busy)return;if(output&&rendered==null){status.setText("Render audio first.");return;}
        AudioEngine.Audio a=output?rendered.audio():source;var e=requested("Manual");int from=output?0:e.start(),to=output?a.frames():e.end();
        if(from>=to){error(new IOException("Invalid selection"));return;}
        String caption=output?"Rendered range":"Selected original range";
        setBusy(true,"Calculating sampled visual analysis");
        worker.execute(()->{try{var v=VisualAnalysis.measure(a,from,to);runOnUiThread(()->{if(closed)return;setBusy(false,"Visual analysis complete. Audio unchanged.");showVisuals(v,caption);});}
        catch(Exception ex){runOnUiThread(()->{if(!closed)error(ex);});}});
    }
    private void showVisuals(VisualAnalysis.Reading reading,String caption){
        ScrollView scroll=new ScrollView(this);LinearLayout body=column();body.setPadding(dp(12),dp(10),dp(12),dp(10));scroll.addView(body);
        add(body,text(caption+" • "+String.format(Locale.US,"%.2f s / %d Hz",reading.frames()/(double)reading.rate(),reading.rate()),14,TEXT,true),-2);
        add(body,text("LOG FREQUENCY SPECTROGRAM",12,ACCENT,true),-2);add(body,new VisualPlot(reading,false),230);
        add(body,text("Peak FFT-bin RMS power in each sampled time/frequency cell, −90 to 0 dBFS. Three windows per column; short events may be missed. Not a continuous STFT.",11,MUTED,false),-2);
        gap(body,12);add(body,text("STEREO MID / SIDE DENSITY",12,ACCENT,true),-2);
        if(reading.channels()==2){add(body,new VisualPlot(reading,true),260);add(body,text("Vertical: mid (L+R)/2 • Horizontal: side (L−R)/2. Fixed ±1 scale; "+reading.points()+" distributed sample pairs. Vertical concentration suggests mono-compatible material; horizontal concentration suggests opposite-polarity content.",11,MUTED,false),-2);}
        else add(body,text("Vectorscope unavailable: mono recording.",12,MUTED,false),-2);
        body.setBackgroundColor(BG);new AlertDialog.Builder(this).setTitle("Visual analysis").setView(scroll).setPositiveButton("Close",null).show();
    }
    private final class VisualPlot extends View {
        final VisualAnalysis.Reading reading;final boolean scope;final Bitmap bitmap;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        VisualPlot(VisualAnalysis.Reading r,boolean scope){super(MainActivity.this);reading=r;this.scope=scope;int w=scope?VisualAnalysis.SCOPE:VisualAnalysis.WIDTH,h=scope?VisualAnalysis.SCOPE:VisualAnalysis.ROWS;int[] pixels=new int[w*h];
            if(scope){int max=1;for(int n:r.density())max=Math.max(max,n);for(int i=0;i<pixels.length;i++){double v=Math.log1p(r.density()[i])/Math.log1p(max);pixels[i]=r.density()[i]==0?0xff101720:Color.rgb((int)(25+85*v),(int)(60+195*v),(int)(70+160*v));}}
            else for(int i=0;i<pixels.length;i++)pixels[i]=VisualAnalysis.spectrumColor(r.spectrum()[i]);
            bitmap=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);setContentDescription(scope?"Sampled stereo mid side density plot":"Sampled logarithmic spectrogram");
        }
        @Override protected void onDraw(Canvas c){super.onDraw(c);float w=getWidth(),h=getHeight();paint.setFilterBitmap(false);paint.setColor(TEXT);paint.setTextSize(dp(10));paint.setTextAlign(Paint.Align.LEFT);
            if(scope){float size=Math.min(w-dp(35),h-dp(36)),x=(w-size)/2,y=dp(14);RectF rect=new RectF(x,y,x+size,y+size);c.drawBitmap(bitmap,null,rect,paint);paint.setColor(0x668ca2b4);c.drawLine(x+size/2,y,x+size/2,y+size,paint);c.drawLine(x,y+size/2,x+size,y+size/2,paint);paint.setColor(MUTED);paint.setTextAlign(Paint.Align.CENTER);c.drawText("+ Mid",w/2,dp(11),paint);c.drawText("− Mid",w/2,y+size+dp(13),paint);paint.setTextAlign(Paint.Align.LEFT);c.drawText("−S",x,y+size+dp(13),paint);paint.setTextAlign(Paint.Align.RIGHT);c.drawText("+S",x+size,y+size+dp(13),paint);}
            else{float l=dp(40),t=dp(10),b=h-dp(36),r=w-dp(8);RectF rect=new RectF(l,t,r,b);c.drawBitmap(bitmap,null,rect,paint);paint.setColor(MUTED);paint.setTextAlign(Paint.Align.RIGHT);
                for(double f:new double[]{50,100,250,500,1000,2000,5000,10000,20000})if(f>=reading.lowHz()&&f<=reading.highHz()){float y=b-(b-t)*(float)(Math.log(f/reading.lowHz())/Math.log(reading.highHz()/reading.lowHz()));c.drawText(f>=1000?String.format(Locale.US,"%.0fk",f/1000):String.format(Locale.US,"%.0f",f),l-dp(3),y+dp(3),paint);}
                paint.setTextAlign(Paint.Align.LEFT);c.drawText("0 s",l,b+dp(13),paint);paint.setTextAlign(Paint.Align.RIGHT);c.drawText(String.format(Locale.US,"%.1f s",reading.frames()/(double)reading.rate()),r,b+dp(13),paint);
                for(int i=0;i<90;i++){paint.setColor(VisualAnalysis.spectrumColor(-90+i));float x=l+(r-l)*i/90;c.drawRect(x,b+dp(19),l+(r-l)*(i+1)/90,b+dp(24),paint);}paint.setColor(MUTED);paint.setTextAlign(Paint.Align.LEFT);c.drawText("−90",l,b+dp(34),paint);paint.setTextAlign(Paint.Align.RIGHT);c.drawText("0 dBFS",r,b+dp(34),paint);
            }
        }
    }
    private void refreshScan(){
        if(sourceScan==null)return;
        analysisSummary.setText(outputScan==null?"Source analysed":String.format(Locale.US,"Crest %.1f → %.1f dB | Mono loss %.2f dB",sourceScan.crest(),outputScan.crest(),outputTranslation==null?0:outputTranslation.monoLoss()));
        detailScan.setText("SOURCE (full recording)\n"+sourceScan.summary()+(sourceTranslation!=null?"\n"+sourceTranslation.describe():"")+(sourceHistory!=null?"\n"+sourceHistory.describe():"")+(sourceMasking!=null?"\n"+sourceMasking.describe():"")+(outputScan!=null?"\n\nRENDERED (selected range)\n"+outputScan.summary()+(outputTranslation!=null?"\n"+outputTranslation.describe():"")+(outputHistory!=null?"\n"+outputHistory.describe():"")+(outputMasking!=null?"\n"+outputMasking.describe():""):""));
        spectrum.invalidate();sectionView.invalidate();refreshComparison();
    }
    private File copyAudioUri(Uri uri)throws IOException{
        File tmp=File.createTempFile("studio-import-",".audio",getCacheDir());boolean complete=false;
        try{try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){
            if(in==null)throw new IOException("Cannot open audio");byte[] b=new byte[65536];long bytes=0;int n;
            while((n=in.read(b))!=-1){AudioEngine.interrupt();bytes+=n;if(bytes>AudioEngine.MAX_IMPORT_BYTES)throw new IOException("Input exceeds 240 MB import limit");out.write(b,0,n);}
        }complete=true;return tmp;}finally{if(!complete)tmp.delete();}
    }
    private AudioImporter.Imported readUri(Uri uri)throws IOException{
        File tmp=copyAudioUri(uri);try{return AudioImporter.read(tmp);}finally{tmp.delete();}
    }
    private ReferenceReader.Profile readReferenceUri(Uri uri)throws IOException{
        File tmp=copyAudioUri(uri);
        try{
            boolean wav;try(RandomAccessFile f=new RandomAccessFile(tmp,"r")){wav=f.length()>=4&&f.readInt()==0x52494646;}
            if(wav)return ReferenceReader.wav(tmp);
            // Existing platform decode path for compressed references; still subject to heap admission.
            AudioEngine.Audio ref=AudioImporter.read(tmp).audio();
            return new ReferenceReader.Profile(StudioDiagnostics.scan(ref),ref.rate(),ref.frames(),"Decoded reference spectrum");
        }finally{tmp.delete();}
    }
    private void loadReference(Uri uri){
        if(busy||source==null)return;String n=name(uri);setBusy(true,"Analysing reference…");
        worker.execute(()->{try{ReferenceReader.Profile profile=readReferenceUri(uri);StudioDiagnostics.Scan s=profile.scan();int rate=profile.rate();
            runOnUiThread(()->{if(closed)return;referenceScan=s;referenceRate=rate;referenceLabel.setText(n+" • "+profile.detail()+" • "+s.fftWindows()+" FFT windows. Reference loaded for this session. Run verified reference master.");setBusy(false,"Reference analysed.");});
        }catch(Throwable t){runOnUiThread(()->{if(!closed)error(t);});}});
    }
    private void applyReference(){
        if(sourceScan==null||referenceScan==null||busy)return;double[] eq=StudioDiagnostics.referenceShelves(sourceScan,referenceScan);
        bass.setProgress(60+(int)Math.round(eq[0]*10));treble.setProgress(60+(int)Math.round(eq[1]*10));
        referenceLabel.setText(String.format(Locale.US,"Suggested low / high shelves %+.1f / %+.1f dB. Not yet rendered.",eq[0],eq[1]));showPage(1);
    }
    private void applyAdvancedReference(){
        if(sourceScan==null||referenceScan==null||source==null||busy)return;
        ReferenceMatch.Plan plan=ReferenceMatch.fit(sourceScan,referenceScan,source.rate(),referenceRate,strength.getProgress()/100.0);
        if(!plan.eligible()){referenceLabel.setText("Insufficient shared broadband energy or strength is zero; existing EQ unchanged.");return;}
        String message=String.format(Locale.US,"Low shelf %+.1f dB\n250 Hz %+.1f dB\n1 kHz %+.1f dB\n3.2 kHz %+.1f dB\nHigh shelf %+.1f dB\n%d shared bands. This is approximate reference fitting, not an exact tonal match. Existing EQ will be replaced. Render and listen.",plan.low(),plan.bell1(),plan.bell2(),plan.bell3(),plan.high(),plan.bands());
        new AlertDialog.Builder(this).setTitle("Apply reference EQ?").setMessage(message).setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,w)->{
            bass.setProgress(60+(int)Math.round(plan.low()*10));treble.setProgress(60+(int)Math.round(plan.high()*10));
            SeekBar[] freq={bellFrequency,bell2Frequency,bell3Frequency},g={bellGain,bell2Gain,bell3Gain},q={bellQ,bell2Q,bell3Q};double[] hz={250,1000,3200},gain={plan.bell1(),plan.bell2(),plan.bell3()};
            for(int k=0;k<3;k++){freq[k].setProgress(frequencyPosition(hz[k]));g[k].setProgress(60+(int)Math.round(gain[k]*10));q[k].setProgress(5);}
            referenceLabel.setText(message+"\nSettings applied, not rendered.");showPage(1);
        }).show();
    }
    private record ComparisonRow(AudioEngine.Edit edit,AudioEngine.Metrics metrics,double crest,double attack,double mono,double seconds){}
    private void rememberComparison(AudioEngine.Edit edit,AudioEngine.Metrics m,StudioDiagnostics.Scan scan,QualityIntelligence.Translation translation,double seconds){
        comparisons.removeIf(row->row.edit().equals(edit));comparisons.add(0,new ComparisonRow(edit,m,scan.crest(),translation.transientIndex(),translation.monoLoss(),seconds));while(comparisons.size()>10)comparisons.remove(comparisons.size()-1);
    }
    private org.json.JSONObject preferenceMap(){
        try{return new org.json.JSONObject(getPreferences(0).getString("listeningPreferences","{}"));}catch(Exception ignored){return new org.json.JSONObject();}
    }
    private void recordPreference(){
        if(busy||rendered==null||applied==null||sourceHash==null||auditionAlternate)return;
        try{org.json.JSONObject map=preferenceMap();String key=sourceHash+":"+applied.start()+":"+applied.end();
            if(!map.has(key)&&map.length()>=50){String first=map.keys().next();map.remove(first);}
            map.put(key,applied.mode());getPreferences(0).edit().putString("listeningPreferences",map.toString()).apply();refreshComparison();status.setText("Listening preference recorded: "+applied.mode());enable();
        }catch(Exception e){error(e);}
    }
    private void suggestPreferredMode(){
        if(busy||source==null)return;org.json.JSONObject map=preferenceMap();AudioEngine.Edit range=requested(modePicker.getSelectedItem().toString());
        String exact=map.optString(sourceHash+":"+range.start()+":"+range.end(),"");String suggestion=exact;String why="Saved choice for this exact recording and range.";
        if(suggestion.isEmpty()){
            java.util.HashMap<String,Integer> votes=new java.util.HashMap<>();java.util.Iterator<String> keys=map.keys();
            while(keys.hasNext()){String v=map.optString(keys.next(),"");if(!v.isEmpty())votes.merge(v,1,Integer::sum);}
            int best=0,second=0;for(var e:votes.entrySet()){int n=e.getValue();if(n>best){second=best;best=n;suggestion=e.getKey();}else second=Math.max(second,n);}
            if(best<3||best<=second){status.setText("Need at least three consistent saved choices or a saved choice for this range.");return;}
            why="Most frequently preferred mode across saved ranges ("+best+" choices). Not source-dependent learning.";
        }
        final String modeName=suggestion;int found=-1;for(int i=0;i<modePicker.getCount();i++)if(modeName.equals(modePicker.getItemAtPosition(i).toString()))found=i;
        if(found<0){status.setText("Saved mode is unavailable.");return;}final int index=found;
        new AlertDialog.Builder(this).setTitle("Suggested preferred mode").setMessage(modeName+"\n"+why+"\nChanges mode selection only; render and compare.").setNegativeButton("Cancel",null).setPositiveButton("Select",(d,w)->{modePicker.setSelection(index);showPage(0);}).show();
    }
    private void refreshComparison(){
        if(comparisonSummary==null)return;StringBuilder b=new StringBuilder();
        if(comparisons.isEmpty())b.append("No rendered comparisons for this source in this session.");
        else{
            AudioEngine.Edit range=applied;int count=0;
            for(ComparisonRow row:comparisons){AudioEngine.Edit edit=row.edit();if(range==null||edit.start()!=range.start()||edit.end()!=range.end())continue;count++;
                var m=row.metrics();b.append(String.format(Locale.US,"%s • %.0f%% • target %.0f / ceiling %.1f\n%.2f LUFS | %.2f dBTP* | crest %.2f dB\nAttack %.2f dB | mono %+.2f dB | %.1f s\n\n",edit.mode(),edit.strength()*100,edit.target(),edit.ceiling(),m.lufs(),m.estimatedPeak(),row.crest(),row.attack(),row.mono(),row.seconds()));}
            if(count==0)b.append("No results for the current selected range.");
            b.append("\nSame source/range, up to ten in-session renders; other edit settings may differ. *Estimated peak.");
        }
        org.json.JSONObject map=preferenceMap();if(sourceHash!=null&&applied!=null){String chosen=map.optString(sourceHash+":"+applied.start()+":"+applied.end(),"");if(!chosen.isEmpty())b.append("\n\nYour preference for this range: ").append(chosen);}
        java.util.HashMap<String,Integer> counts=new java.util.HashMap<>();java.util.Iterator<String> keys=map.keys();while(keys.hasNext()){String mode=map.optString(keys.next(),"");if(!mode.isEmpty())counts.merge(mode,1,Integer::sum);}
        if(!counts.isEmpty()){b.append("\n\nSaved listening choices: ");counts.entrySet().stream().sorted((x,y)->Integer.compare(y.getValue(),x.getValue())).limit(5).forEach(e->b.append("\n").append(e.getKey()).append(": ").append(e.getValue()));}
        comparisonSummary.setText(b.toString());
    }
    private static final String BATCH_KEY="batchJournalV1";
    private static final String BATCH_HEADER="Source,Output,Status,Before LUFS,After LUFS,Independent estimated peak dBTP,Mode,Rendered PCM SHA-256,Decision summary,Export SHA-256,Bytes,Output URI,Delivered LUFS,Delivered estimated dBTP,Delivery loudness check,Short clip fallback,Decoded PCM SHA-256\n";
    private static final class BatchJournalFailure extends IOException {
        BatchJournalFailure(String message){super(message);}
    }
    private void saveBatchJournal(org.json.JSONObject j)throws IOException{
        if(!getPreferences(0).edit().putString(BATCH_KEY,j.toString()).commit())throw new BatchJournalFailure("Batch recovery record could not be saved; stopped to avoid losing track of exports.");
    }
    private org.json.JSONObject loadBatchJournal()throws Exception{
        String value=getPreferences(0).getString(BATCH_KEY,null);
        if(value==null)throw new IOException("No saved batch.");
        org.json.JSONObject j=new org.json.JSONObject(value);org.json.JSONArray tracks=j.getJSONArray("tracks");
        if(j.getInt("version")!=1||tracks.length()<1||tracks.length()>50)throw new IOException("Unsupported batch record.");
        double strength=j.getDouble("strength"),target=j.getDouble("target"),ceiling=j.getDouble("ceiling");
        if(!Double.isFinite(strength)||strength<0||strength>1||!Double.isFinite(target)||target<-19||target>-11||!Double.isFinite(ceiling)||ceiling<-3||ceiling>-1)throw new IOException("Invalid saved batch settings.");
        if(j.getString("folder").isEmpty()||j.getString("mode").isEmpty())throw new IOException("Invalid batch folder or mode.");
        for(int i=0;i<tracks.length();i++){org.json.JSONObject track=tracks.getJSONObject(i);if(track.getString("source").isEmpty()||!BatchRecoveryPolicy.valid(track.getString("state")))throw new IOException("Invalid saved track.");}
        return j;
    }
    private void copyText(String label,String value){
        android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        cb.setPrimaryClip(android.content.ClipData.newPlainText(label,value));Toast.makeText(this,"Report copied",Toast.LENGTH_SHORT).show();
    }
    private void copyBatchReport(){
        if(busy)return;
        try{
            var j=loadBatchJournal();var tracks=j.getJSONArray("tracks");StringBuilder b=new StringBuilder("SONICWORKS "+ReportIdentity.VERSION+" BATCH RECOVERY REPORT\nRecorded state only; Resume rechecks actual files.\nMode: "+j.getString("mode")+" | target "+j.getDouble("target")+" | ceiling "+j.getDouble("ceiling")+"\n");
            int verified=0,failed=0,pending=0,warnings=0;
            for(int i=0;i<tracks.length();i++){
                var t=tracks.getJSONObject(i);String state=t.getString("state");
                if(state.equals("verified")){verified++;if(!t.optString("deliveryLoudnessCheck").equals("PASS")||t.optBoolean("deliveryShort",false))warnings++;}
                else if(state.equals("failed"))failed++;else pending++;
                b.append(i+1).append(". ").append(ReleaseSummary.line(t.optString("name"))).append(" | ").append(state);
                if(state.equals("verified"))b.append(" | ").append(t.optString("deliveryLufs","not recorded")).append(" LUFS | ").append(t.optString("deliveryPeak","not recorded")).append(" dBTP | meter ").append(t.optString("deliveryLoudnessCheck","not recorded"));
                else if(state.equals("failed"))b.append(" | ").append(ReleaseSummary.line(t.optString("failure","see saved CSV")));
                if(t.has("batchMemory"))b.append(" | memory ").append(ReleaseSummary.line(t.optString("batchMemory")));
                if(t.has("memoryRetry"))b.append(" | admission retries ").append(t.optInt("memoryRetry"));
                if(t.has("postTrackHeapMiB"))b.append(String.format(Locale.US," | after track %.1f MiB available",t.optDouble("postTrackHeapMiB")));
                b.append("\n");
            }
            if(j.has("lastRunReused"))b.append("Last run: ").append(j.optInt("lastRunReused")).append(" checksum-verified reused, ").append(j.optInt("lastRunAttempted")).append(" attempted; ").append(j.optInt("lastRunGcRequests")).append(" GC requests, ").append(j.optInt("lastRunMemoryRetries")).append(" admission retries. ").append(j.optString("lastRunStatus")).append("\n");
            b.append("Recorded verified ").append(verified).append("/").append(tracks.length()).append("; failed ").append(failed).append("; pending/running ").append(pending).append("; verified delivery advisories ").append(warnings).append(".\nRecovery journal retained. Codec and listening validation are not part of batch export.");
            copyText("SonicWorks batch",b.toString());
        }catch(Exception e){new AlertDialog.Builder(this).setTitle("Batch report unavailable").setMessage(e.getMessage()).setPositiveButton("OK",null).show();}
    }
    private void refreshBatchRecord(){
        if(!getPreferences(0).contains(BATCH_KEY))return;
        try{var j=loadBatchJournal();var tracks=j.getJSONArray("tracks");int done=0;for(int i=0;i<tracks.length();i++)if(tracks.getJSONObject(i).getString("state").equals("verified"))done++;
            batchLabel.setText("Saved batch • "+done+"/"+tracks.length()+" recorded verified • "+j.getString("mode")+". Resume rechecks completed files and continues remaining tracks.");
        }catch(Exception e){batchLabel.setText("Saved batch record unreadable. Clear it only if you no longer need recovery.");}
    }
    private void clearBatchRecord(){
        if(busy)return;
        new AlertDialog.Builder(this).setTitle("Clear saved batch record?").setMessage("Removes recovery metadata only. Exported audio files and source files are not deleted.").setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{if(getPreferences(0).edit().remove(BATCH_KEY).commit()){batchLabel.setText("Saved record cleared. "+batchUris.size()+" selected.");enable();}else error(new IOException("Could not clear recovery record."));}).show();
    }
    private void chooseBatchFolder(){
        if(busy||batchUris.isEmpty())return;
        if(getPreferences(0).contains(BATCH_KEY)){new AlertDialog.Builder(this).setTitle("Start a new batch?").setMessage("This replaces the saved recovery record after you choose a folder. Existing exports will not be deleted. Resume instead to continue the old queue.").setNegativeButton("Cancel",null).setPositiveButton("New batch",(d,w)->openBatchFolder()).show();}else openBatchFolder();
    }
    private void openBatchFolder(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,6);}
    private void runBatch(Uri tree){
        if(busy||batchUris.isEmpty())return;
        try{
            org.json.JSONObject j=new org.json.JSONObject();j.put("version",1);j.put("folder",tree.toString());j.put("stamp",Long.toString(System.currentTimeMillis()));j.put("strength",strength.getProgress()/100.0);j.put("target",Double.parseDouble(target.getSelectedItem().toString()));j.put("ceiling",Double.parseDouble(ceiling.getSelectedItem().toString()));j.put("mode",batchModePicker.getSelectedItem().toString());j.put("flac",exportFormat.getSelectedItemPosition()!=0);j.put("compatible",exportFormat.getSelectedItemPosition()==1);
            org.json.JSONArray tracks=new org.json.JSONArray();int nonPersistent=0;for(Uri input:batchUris){var track=new org.json.JSONObject();track.put("source",input.toString());track.put("name",name(input));track.put("state","pending");tracks.put(track);if(!hasSourcePermission(input))nonPersistent++;}
            j.put("tracks",tracks);saveBatchJournal(j);
            boolean folderPersistent=false;for(android.content.UriPermission permission:getContentResolver().getPersistedUriPermissions())if(permission.getUri().equals(tree)&&permission.isReadPermission()&&permission.isWritePermission())folderPersistent=true;
            if(nonPersistent>0||!folderPersistent){final int n=nonPersistent;new AlertDialog.Builder(this).setTitle("Limited recovery permissions").setMessage(n+" source(s) lack persistent access; destination persistent read/write: "+folderPersistent+". The current batch may run, but after restart inaccessible files may require a new queue.").setNegativeButton("Cancel",null).setPositiveButton("Run batch",(d,w)->executeBatch(j)).show();refreshBatchRecord();enable();}else executeBatch(j);
        }catch(Exception e){error(e);}
    }
    private void resumeBatch(){
        if(busy)return;
        try{var j=loadBatchJournal();new AlertDialog.Builder(this).setTitle("Resume saved batch").setMessage("Use original queue, mode, strength, target, format and destination. Previously verified outputs are re-read and checked. Missing, changed, failed or interrupted outputs are retried as new files; older copies remain. Source files must still be the intended originals.").setNegativeButton("Cancel",null).setPositiveButton("Resume",(d,w)->executeBatch(j)).show();}catch(Exception e){error(e);}
    }
    private boolean verifySavedOutput(org.json.JSONObject track)throws Exception{
        if(!track.getString("state").equals("verified"))return false;
        Uri uri=Uri.parse(track.getString("output"));String expected=track.getString("sha");long expectedBytes=track.getLong("bytes");
        java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");long bytes=0;
        try(InputStream in=getContentResolver().openInputStream(uri)){
            if(in==null)return false;byte[] buffer=new byte[65536];int got;while((got=in.read(buffer))!=-1){AudioEngine.interrupt();md.update(buffer,0,got);bytes+=got;}
        }catch(java.io.InterruptedIOException e){throw e;}catch(Exception e){return false;}
        return BatchRecoveryPolicy.skip("verified",expected,expectedBytes,hex(md.digest()),bytes);
    }
    private record BatchPrepared(AudioEngine.Audio audio,double before,double after,double peak,String pcmHash,String decision){}
    /** Full-length source and candidate temporaries cannot escape this preparation scope. */
    private BatchPrepared prepareBatchTrack(Uri input,org.json.JSONObject track,org.json.JSONObject journal,double amount,double target,double ceiling,String batchMode,java.util.function.BiConsumer<Integer,String> progress)throws Exception{
        AudioEngine.Audio audio=readUri(input).audio();String sourcePcm=PcmFingerprint.sha256(audio);
        if(!ReleaseSummary.sourceMatches(track.optString("sourcePcmSha",""),sourcePcm))throw new IOException("Source decoded PCM changed since previous attempt; start a new batch to use changed audio.");
        track.put("sourcePcmSha",sourcePcm);saveBatchJournal(journal);
        AudioEngine.Edit edit=new AudioEngine.Edit(0,audio.frames(),0,0,0,0,0,amount,target,ceiling,batchMode);
        AudioEngine.Result result=AudioEngine.render(audio,edit,progress);
        String pcmHash=PcmFingerprint.sha256(result.audio()),decision=ResultSummary.decision(result);
        double peak=ExportGuard.verify(result.audio(),ceiling);
        return new BatchPrepared(result.audio(),result.before().lufs(),result.after().lufs(),peak,pcmHash,decision);
    }
    /** Only the verified candidate enters delivery; this frame ends before the next track. */
    private void processBatchTrack(Uri input,Uri folder,String outName,org.json.JSONObject track,org.json.JSONObject journal,HashSet<Uri> protectedUris,double amount,double target,double ceiling,String batchMode,boolean flac,boolean compatible,java.util.function.BiConsumer<Integer,String> progress,long baseline)throws Exception{
        BatchPrepared prepared;
        try{prepared=prepareBatchTrack(input,track,journal,amount,target,ceiling,batchMode,progress);}
        catch(AudioEngine.MemoryAdmissionException pressure){
            // The entire first preparation frame has unwound; no document created yet.
            if(!BatchMemory.retryAllowed(pressure,track.optInt("memoryRetry"),false))throw pressure;
            progress.accept(0,"Reclaiming memory • one safe retry");
            BatchMemory.Snapshot snapshot=BatchMemory.reclaim(baseline,true);
            track.put("memoryRetry",1);track.put("batchMemory",track.optString("batchMemory")+"; retry "+snapshot.describe());saveBatchJournal(journal);
            prepared=prepareBatchTrack(input,track,journal,amount,target,ceiling,batchMode,progress);
        }
        Uri output=android.provider.DocumentsContract.createDocument(getContentResolver(),folder,flac?"audio/flac":"audio/wav",outName);
        if(output==null||protectedUris.contains(output))throw new IOException("Destination did not create a distinct new document");
        protectedUris.add(output);track.put("output",output.toString());saveBatchJournal(journal);
        VerifiedExport v=writeVerified(output,prepared.audio(),flac,compatible,prepared.peak(),ceiling);
        track.put("sha",v.sha());track.put("bytes",v.bytes());track.put("decodedPcmSha",v.decoded().pcmSha256());track.put("decodedSamplePeak",v.decoded().samplePeakDb());
        track.put("deliveryLufs",v.decoded().meter().lufs());track.put("deliveryPeak",v.decoded().meter().truePeakDb());track.put("deliveryShort",v.decoded().meter().shortTrack());track.put("deliveryLoudnessCheck",deliveryLoudnessAgrees(v.renderLufs(),v.decoded().meter().lufs())?"PASS":"WARNING");
        track.put("renderedPcm",prepared.pcmHash());track.put("beforeLufs",prepared.before());track.put("afterLufs",prepared.after());track.put("preflightPeak",v.peak());track.put("decision",prepared.decision());track.put("outputName",name(output));track.put("state","verified");
    }
    private void executeBatch(org.json.JSONObject j){
        if(busy)return;stopBatch=false;batchActive=true;checkedExportAudio=null;checkedExportIdentity=null;setBusy(true,"Batch processing • saved settings");progress.setIndeterminate(false);progress.setMax(100);progress.setProgress(0);
        worker.execute(()->{
            int success=0,attempted=0,skipped=0,gcRequests=0,memoryRetries=0;String runStamp=Long.toString(System.currentTimeMillis());
            long baseline=AudioEngine.availableHeap();boolean allocationFailure=false;
            try{
                var tracks=j.getJSONArray("tracks");Uri tree=Uri.parse(j.getString("folder")),folder=android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,android.provider.DocumentsContract.getTreeDocumentId(tree));
                final double amount=j.getDouble("strength"),target=j.getDouble("target"),ceiling=j.getDouble("ceiling");final boolean flac=j.getBoolean("flac"),compatible=j.getBoolean("compatible");final String batchMode=j.getString("mode");
                j.put("lastRunReused",0);j.put("lastRunAttempted",0);j.put("lastRunGcRequests",0);j.put("lastRunMemoryRetries",0);j.put("lastRunStatus","Running or interrupted");saveBatchJournal(j);
                HashSet<Uri> protectedUris=new HashSet<>();for(int i=0;i<tracks.length();i++){var track=tracks.getJSONObject(i);protectedUris.add(Uri.parse(track.getString("source")));String old=track.optString("output","");if(!old.isEmpty())protectedUris.add(Uri.parse(old));}
                for(int i=0;i<tracks.length();i++){
                    if(stopBatch)break;AudioEngine.interrupt();final int index=i,total=tracks.length();var track=tracks.getJSONObject(i);Uri input=Uri.parse(track.getString("source"));String n=track.getString("name");
                    runOnUiThread(()->{if(!closed){status.setText("Batch "+(index+1)+"/"+total+" • checking "+n);progress.setProgress(index*100/total);}});
                    boolean valid=false;try{valid=verifySavedOutput(track);}catch(java.io.InterruptedIOException e){throw e;}catch(Exception ignored){}
                    if(valid){success++;skipped++;j.put("lastRunReused",skipped);saveBatchJournal(j);continue;}
                    attempted++;j.put("lastRunAttempted",attempted);
                    String outName=n.replaceFirst("(?i)[.][a-z0-9]+$","")+" - SonicWorks "+j.getString("stamp")+"-"+(i+1)+"-"+runStamp+(flac?".flac":".wav");
                    // Checkpoint before any file creation. Interrupted output is never treated as verified.
                    track.put("state","running");track.put("attemptName",outName);track.remove("output");track.remove("sha");track.remove("bytes");track.remove("row");for(String key:new String[]{"decodedPcmSha","decodedSamplePeak","deliveryLufs","deliveryPeak","deliveryShort","deliveryLoudnessCheck","failure","renderedPcm","beforeLufs","afterLufs","preflightPeak","decision","outputName","batchMemory","memoryRetry","postTrackHeapMiB"})track.remove(key);saveBatchJournal(j);
                    BatchMemory.Snapshot memory=BatchMemory.reclaim(baseline,false);
                    if(memory.requested())gcRequests++;
                    track.put("batchMemory",memory.describe());track.put("memoryRetry",0);
                    j.put("lastRunGcRequests",gcRequests);saveBatchJournal(j);
                    try{
                        processBatchTrack(input,folder,outName,track,j,protectedUris,amount,target,ceiling,batchMode,flac,compatible,
                            (percent,stage)->runOnUiThread(()->{if(!closed&&batchActive){status.setText("Batch "+(index+1)+"/"+total+" • "+stage);progress.setProgress((index*100+Math.max(0,Math.min(99,percent)))/total);}}),baseline);
                    }catch(java.io.InterruptedIOException|BatchJournalFailure e){throw e;}
                    catch(OutOfMemoryError oom){
                        // Real allocation failure is not an admission refusal: stop safely, never auto-retry.
                        track.put("state","failed");track.put("failure","Actual allocation failure; batch stopped. Reopen without loading Studio audio and resume.");
                        allocationFailure=true;
                    }catch(Exception err){
                        track.put("state","failed");track.put("failure",String.valueOf(err.getMessage()));
                        // Wrapped allocation failures also stop the run, rather than repeatedly allocating.
                        for(Throwable cause=err;cause!=null;cause=cause.getCause())if(cause instanceof OutOfMemoryError){allocationFailure=true;break;}
                    }
                    int retry=track.optInt("memoryRetry");memoryRetries+=retry;gcRequests+=retry;
                    track.put("postTrackHeapMiB",AudioEngine.availableHeap()/1048576.0);
                    j.put("lastRunMemoryRetries",memoryRetries);j.put("lastRunGcRequests",gcRequests);
                    // Durable per-track record before advancing. Storage failure stops the whole queue.
                    saveBatchJournal(j);if(track.getString("state").equals("verified"))success++;
                    if(allocationFailure)break;
                }
                j.put("lastRunStatus",allocationFailure?"Stopped after allocation failure":stopBatch?"Stopped on request":"Queue scan completed");
                saveBatchJournal(j);
                StringBuilder summary=new StringBuilder(BATCH_HEADER);for(int i=0;i<tracks.length();i++){
                    var track=tracks.getJSONObject(i);String state=track.getString("state");boolean verified=state.equals("verified");
                    if(verified&&!track.has("renderedPcm")&&track.has("row")){
                        // Preserve legacy verified CSV rows and their recorded delivery fields.
                        String old=track.getString("row");summary.append(old.endsWith("\n")?old.substring(0,old.length()-1):old).append(",").append(track.optString("deliveryLufs","")).append(",").append(track.optString("deliveryPeak","")).append(",").append(track.optString("deliveryLoudnessCheck","")).append(",").append(track.optString("deliveryShort","")).append(",").append(track.optString("decodedPcmSha","")).append("\n");
                    }else{
                        summary.append(ReleaseSummary.csv(track.optString("name"),verified?track.optString("outputName"):track.optString("attemptName"),verified?"OK":state.toUpperCase(Locale.US)+(state.equals("failed")?": "+track.optString("failure"):""),
                            verified?track.optString("beforeLufs"):"",verified?track.optString("afterLufs"):"",verified?track.optString("preflightPeak"):"",batchMode,verified?track.optString("renderedPcm"):"",verified?track.optString("decision"):"",verified?track.optString("sha"):"",verified?track.optString("bytes"):"",track.optString("output"),verified?track.optString("deliveryLufs"):"",verified?track.optString("deliveryPeak"):"",verified?track.optString("deliveryLoudnessCheck"):"",verified?track.optString("deliveryShort"):"",verified?track.optString("decodedPcmSha"):""));
                    }
                }
                String message;
                try{Uri log=android.provider.DocumentsContract.createDocument(getContentResolver(),folder,"text/csv","SonicWorks batch "+j.getString("stamp")+"-"+runStamp+".csv");if(log==null||protectedUris.contains(log))throw new IOException("CSV unavailable");try(OutputStream stream=getContentResolver().openOutputStream(log,"w")){if(stream==null)throw new IOException("CSV unavailable");stream.write(summary.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}message="CSV saved.";}catch(Exception e){message="CSV not saved: "+e.getMessage();}
                final String done=success+"/"+tracks.length()+" verified this run • "+skipped+" reused • "+attempted+" attempted • "+(allocationFailure?"Stopped after allocation failure. ":stopBatch?"Stopped. ":"")+message+" Recovery record retained.";
                runOnUiThread(()->{if(!closed){batchActive=false;batchLabel.setText(done);setBusy(false,done);}});
            }catch(Throwable e){runOnUiThread(()->{if(!closed){batchActive=false;refreshBatchRecord();error(e);}});}
        });
    }
    private void testPcmStorage(){
        if(busy)return;setBusy(true,"Testing exact disk-backed PCM storage");
        worker.execute(()->{try{
            String result=DiskPcmStore.selfTest(getCacheDir());
            runOnUiThread(()->{if(!closed){setBusy(false,"Disk PCM storage test complete. Original unchanged.");new AlertDialog.Builder(this).setTitle("Disk-backed PCM verification").setMessage(result).setNegativeButton("Close",null).setPositiveButton("Copy",(d,w)->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cb.setPrimaryClip(android.content.ClipData.newPlainText("PCM storage test",result));}).show();}});
        }catch(Throwable e){runOnUiThread(()->{if(!closed)error(e);});}});
    }
    private void benchmarkPcmStorage(){
        if(busy)return;setBusy(true,"Benchmarking 3-minute disk PCM");
        worker.execute(()->{try{String result=DiskPcmStore.benchmark(getCacheDir());runOnUiThread(()->{if(!closed){setBusy(false,"Large PCM benchmark complete");new AlertDialog.Builder(this).setTitle("Disk PCM benchmark").setMessage(result).setNegativeButton("Close",null).setPositiveButton("Copy",(d,w)->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cb.setPrimaryClip(android.content.ClipData.newPlainText("PCM benchmark",result));}).show();}});}catch(Throwable e){runOnUiThread(()->{if(!closed)error(e);});}});
    }
    private void showCapacity(){
        if(busy)return;long available=AudioEngine.availableHeap(),max=Runtime.getRuntime().maxMemory();int wav=AudioEngine.sampleBudget(max,available,false),decoder=AudioEngine.sampleBudget(max,available,true);
        String message=String.format(Locale.US,"Java heap max %.1f MiB; currently available %.1f MiB.\n\nCurrent import budget (48 kHz stereo):\nWAV/native: %s\nPlatform decoder: %s\nAbsolute ceiling: %s\n\nBudgets are snapshots, not guarantees. Additional render buffers, previews and verification need memory. Batch processes one recording at a time, requests reclamation under pressure and retries an admission refusal once before creating output. Loaded Studio audio still occupies heap. Reopen with no Studio recording for large batches. Inactive alternates may be stored on verified private disk. Preview and alternate delta input are block-based; delta residual and alternate export still require heap buffers. Full-length mastering DSP is still heap-based.",max/1048576.0,available/1048576.0,AudioEngine.durationLimit(wav,48000,2),AudioEngine.durationLimit(decoder,48000,2),AudioEngine.durationLimit(AudioEngine.MAX_SAMPLES,48000,2));
        new AlertDialog.Builder(this).setTitle("Recording capacity").setMessage(message).setPositiveButton("Close",null).show();
    }
    private static String csv(String s){return "\""+s.replace("\"","\"\"")+"\"";}
    private final class EqView extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        EqView(){super(MainActivity.this);setBackground(shape(0xff101720,12,LINE));setContentDescription("Combined parametric EQ response");}
        double response(double f,double center,double db,double q,int rate){
            if(db==0||center>rate*.42)return 0;
            double A=Math.pow(10,db/40),w=2*Math.PI*center/rate,alpha=Math.sin(w)/(2*q),z=2*Math.PI*f/rate;
            double b0=1+alpha*A,b1=-2*Math.cos(w),b2=1-alpha*A,a0=1+alpha/A,a2=1-alpha/A;
            double c=Math.cos(z),s=Math.sin(z),c2=Math.cos(2*z),s2=Math.sin(2*z);
            return 20*Math.log10(Math.max(1e-20,Math.hypot(b0+b1*c+b2*c2,b1*s+b2*s2))/Math.max(1e-20,Math.hypot(a0+b1*c+a2*c2,b1*s+a2*s2)));
        }
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);if(bell3Q==null)return;int rate=source==null?48000:source.rate();float left=dp(26),right=getWidth()-dp(9),top=dp(10),bottom=getHeight()-dp(22),height=bottom-top;
            double max=Math.min(12000,rate*.42);if(max<=40)return;
            paint.setTextSize(dp(9));paint.setTextAlign(Paint.Align.RIGHT);paint.setStrokeWidth(dp(1));
            for(int d=-18;d<=18;d+=6){float y=top+height*(18-d)/36;paint.setColor(LINE);canvas.drawLine(left,y,right,y,paint);paint.setColor(MUTED);canvas.drawText(Integer.toString(d),left-dp(4),y+dp(3),paint);}
            for(int f:new int[]{40,100,500,1000,5000,12000})if(f<=max){float x=(float)(left+(right-left)*Math.log(f/40.0)/Math.log(max/40));paint.setColor(LINE);canvas.drawLine(x,top,x,bottom,paint);paint.setTextAlign(Paint.Align.CENTER);paint.setColor(MUTED);canvas.drawText(f>=1000?(f/1000)+"k":Integer.toString(f),x,getHeight()-dp(6),paint);}
            SeekBar[] fs={bellFrequency,bell2Frequency,bell3Frequency},gs={bellGain,bell2Gain,bell3Gain},qs={bellQ,bell2Q,bell3Q};
            Path path=new Path();
            for(int i=0;i<=160;i++){double f=40*Math.pow(max/40,i/160.0),db=0;for(int b=0;b<3;b++)db+=response(f,frequency(fs[b].getProgress()),(gs[b].getProgress()-60)/10.0,.3+qs[b].getProgress()/10.0,rate);
                float x=left+(right-left)*i/160f,y=top+height*(float)((18-AudioEngine.clamp(db,-18,18))/36);if(i==0)path.moveTo(x,y);else path.lineTo(x,y);}
            paint.setColor(ACCENT);paint.setStrokeWidth(dp(2));paint.setStyle(Paint.Style.STROKE);canvas.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);
        }
    }
    private final class SectionView extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        SectionView(){super(MainActivity.this);setBackground(shape(0xff101720,12,LINE));setContentDescription("Three-second RMS timeline");}
        private void trace(Canvas c,double[] values,int color,float left,float top,float width,float height){if(values.length==0)return;Path p=new Path();
            for(int i=0;i<values.length;i++){float x=left+width*(i+.5f)/values.length,y=top+height*(1-(float)AudioEngine.clamp((values[i]+60)/60,0,1));if(i==0)p.moveTo(x,y);else p.lineTo(x,y);if(values.length==1){paint.setColor(color);c.drawCircle(x,y,dp(2),paint);}}
            paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));c.drawPath(p,paint);paint.setStyle(Paint.Style.FILL);}
        @Override protected void onDraw(Canvas c){super.onDraw(c);if(sourceScan==null)return;float l=dp(8),t=dp(8),w=getWidth()-2*l,h=getHeight()-2*t;paint.setColor(LINE);paint.setStrokeWidth(dp(1));for(int i=0;i<=3;i++)c.drawLine(l,t+h*i/3,l+w,t+h*i/3,paint);trace(c,sourceScan.sections(),ACCENT,l,t,w,h);if(outputScan!=null)trace(c,outputScan.sections(),0xff77a9e5,l,t,w,h);}
    }
    private final class SpectrumView extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        SpectrumView(){super(MainActivity.this);setBackground(shape(0xff101720,12,LINE));setContentDescription("Source and rendered spectrum energy distribution");}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);if(sourceScan==null)return;float w=getWidth(),h=getHeight(),left=dp(8),top=dp(15),bottom=h-dp(22),bw=(w-left*2)/sourceScan.bands().length;
            String[] label={"20","60","120","250","500","1k","2k","4k","8k","16k"};
            for(int i=0;i<label.length;i++){
                float x=left+i*bw;double s=sourceScan.bands()[i],r=outputScan==null?0:outputScan.bands()[i];float sh=(float)AudioEngine.clamp((10*Math.log10(Math.max(1e-6,s))+45)/45,0,1)*(bottom-top);
                paint.setColor(ACCENT);canvas.drawRect(x+2,bottom-sh,x+bw*.43f,bottom,paint);
                if(outputScan!=null){float rh=(float)AudioEngine.clamp((10*Math.log10(Math.max(1e-6,r))+45)/45,0,1)*(bottom-top);paint.setColor(0xff77a9e5);canvas.drawRect(x+bw*.49f,bottom-rh,x+bw-2,bottom,paint);}
                paint.setColor(MUTED);paint.setTextSize(dp(9));paint.setTextAlign(Paint.Align.CENTER);canvas.drawText(label[i],x+bw*.5f,h-dp(7),paint);
            }
        }
    }
    private void delete(File f){if(f!=null)f.delete();}
    @Override protected void onStart(){super.onStart();studioVisible=true;RestorationProcessingService.setStudioVisible(true);handler.removeCallbacks(ticker);handler.post(ticker);if(hissDialog!=null)hissDialog.resumeUi();if(refinementDialog!=null)refinementDialog.resumeUi();}
    @Override protected void onStop(){studioVisible=false;RestorationProcessingService.setStudioVisible(false);handler.removeCallbacks(ticker);pause();if(hissDialog!=null)hissDialog.suspendUi();if(refinementDialog!=null)refinementDialog.suspendUi();super.onStop();}
    @Override protected void onDestroy(){closed=true;if(hissDialog!=null)hissDialog.destroy();if(refinementDialog!=null)refinementDialog.destroy();handler.removeCallbacks(ticker);worker.shutdownNow();releasePlayer();delete(originalPreview);delete(masterPreview);clearAlternateAndMonitor();super.onDestroy();}
    private final class WaveView extends View {
        float[][] data;float playhead;Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        WaveView(){super(MainActivity.this);setBackground(StudioSkin.glass(MainActivity.this,false));setContentDescription("Audio waveform. Tap to seek.");}
        @Override protected void onDraw(Canvas c){super.onDraw(c);float w=getWidth(),h=getHeight();p.setStrokeWidth(dp(1));p.setColor(LINE);for(int i=1;i<8;i++)c.drawLine(w*i/8,0,w*i/8,h,p);
            if(data==null){p.setColor(MUTED);p.setTextSize(dp(13));p.setTextAlign(Paint.Align.CENTER);c.drawText("Waveform appears after import",w/2,h/2,p);return;}
            if(!master&&start!=null&&end!=null){p.setColor(0x3862d8bf);c.drawRect(w*start.getProgress()/1000f,0,w*end.getProgress()/1000f,h,p);}
            if(rendered!=null&&applied!=null&&!auditionAlternate&&source!=null){
                int duration=master?rendered.audio().frames():source.frames(),offset=master?0:applied.start();
                p.setColor(0x48e7ac50);
                for(var r:rendered.timeline()){float x1=w*(r.startFrame()+(long)offset)/Math.max(1,duration),x2=w*(r.endFrame()+(long)offset)/Math.max(1,duration);c.drawRect(x1,0,Math.max(x1+1,x2),h,p);}
            }
            int n=data.length;for(int ch=0;ch<n;ch++){float center=h*(ch+.5f)/n,span=h*.45f/n;p.setColor(LINE);c.drawLine(0,center,w,center,p);p.setShader(new LinearGradient(0,0,Math.max(1,w),0,new int[]{ACCENT,0xff3f8ffc,StudioSkin.VIOLET},null,Shader.TileMode.CLAMP));for(int i=0;i<data[ch].length;i++){float x=w*(i+.5f)/data[ch].length,amp=Math.min(1,data[ch][i])*span;c.drawLine(x,center-amp,x,center+amp,p);}p.setShader(null);}
            p.setColor(TEXT);p.setStrokeWidth(dp(1.5f));c.drawLine(w*playhead,0,w*playhead,h,p);p.setColor(ACCENT);c.drawCircle(w*playhead,dp(5),dp(3),p);}
        @Override public boolean onTouchEvent(android.view.MotionEvent e){if(e.getAction()==MotionEvent.ACTION_DOWN){seekFraction(e.getX()/Math.max(1,getWidth()));return true;}if(e.getAction()==MotionEvent.ACTION_UP){performClick();return true;}return true;}
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
