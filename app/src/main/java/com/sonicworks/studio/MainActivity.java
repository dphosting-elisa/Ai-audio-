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
    private static final int BG=0xff0d1117,PANEL=0xff171f29,LINE=0xff2b3744,TEXT=0xffedf4f7,MUTED=0xffa7b7c6,ACCENT=0xff62d8bf;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ArrayDeque<AudioEngine.Edit> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private final ArrayList<View> controls=new ArrayList<>();
    private AudioEngine.Audio source; private AudioEngine.Metrics sourceMetrics;
    private AudioEngine.Result rendered; private AudioEngine.Edit applied;
    private File originalPreview,masterPreview; private MediaPlayer player;
    private String fileName="No recording loaded", mode="Auto Studio";
    private boolean busy=false,master=false,setting=false,closed=false;
    private TextView title,subtitle,status,metrics,report,time,modeLabel,abLabel,selection;
    private Button play,ab,undoButton,redoButton,export,open,runButton,applyButton; private Spinner modePicker,exportFormat; private final ArrayList<LinearLayout> pages=new ArrayList<>(); private final ArrayList<Button> tabs=new ArrayList<>(); private ScrollView studioScroll;
    private ProgressBar progress; private WaveView wave; private SeekBar seek,start,end,fadeIn,fadeOut,bass,treble,gain,strength;
    private Spinner target,ceiling;
    private int position=0;
    private final Runnable ticker=new Runnable(){public void run(){if(closed)return;refreshTransport();handler.postDelayed(this,150);}};

    @Override public void onCreate(Bundle b){super.onCreate(b);build();handler.post(ticker);}
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
    private GradientDrawable shape(int c,int radius,int border){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView text(String t,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(null,Typeface.BOLD);return v;}
    private void add(LinearLayout l,View v,int h){l.addView(v,new LinearLayout.LayoutParams(-1,h<0?h:dp(h)));}
    private void gap(LinearLayout l,int h){add(l,new Space(this),h);}
    private void weight(LinearLayout l,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(48),1);p.setMargins(dp(3),0,dp(3),0);l.addView(v,p);}
    private LinearLayout panel(LinearLayout root,String heading){LinearLayout l=column();l.setPadding(dp(14),dp(13),dp(14),dp(13));l.setBackground(shape(PANEL,15,LINE));add(root,l,-2);if(!heading.isEmpty()){add(l,text(heading,13,ACCENT,true),-2);gap(l,9);}gap(root,12);return l;}
    private Button button(String label,boolean primary,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(13);b.setTextColor(primary?BG:TEXT);b.setTypeface(null,Typeface.BOLD);b.setBackground(shape(primary?ACCENT:0xff263342,10,primary?0:LINE));b.setPadding(dp(5),0,dp(5),0);b.setMinHeight(0);b.setMinimumHeight(0);b.setOnClickListener(v->action.run());controls.add(b);return b;}
    private SeekBar slider(LinearLayout parent,String name,int max,int initial,java.util.function.IntFunction<String> format){
        LinearLayout r=row();TextView label=text(name,13,TEXT,false),value=text(format.apply(initial),13,ACCENT,true);r.addView(label,new LinearLayout.LayoutParams(0,-2,1));r.addView(value);add(parent,r,-2);
        SeekBar s=new SeekBar(this);s.setMax(max);s.setProgress(initial);s.setProgressTintList(ColorStateList.valueOf(ACCENT));s.setThumbTintList(ColorStateList.valueOf(ACCENT));s.setContentDescription(name);add(parent,s,36);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar bar,int p,boolean user){value.setText(format.apply(p));if(user&&!setting){updateSelection();modeLabel.setText(mode+" • unapplied settings");}}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        controls.add(s);return s;
    }
    private Spinner spinner(LinearLayout parent,String name,String[] values,int initial){
        LinearLayout r=row();TextView label=text(name,13,TEXT,false);r.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        Spinner s=new Spinner(this);ArrayAdapter<String> ad=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(ad);s.setSelection(initial);s.setContentDescription(name);r.addView(s,new LinearLayout.LayoutParams(dp(125),dp(45)));add(parent,r,-2);controls.add(s);return s;
    }
    private void build(){
        LinearLayout shell=column();shell.setBackgroundColor(BG);shell.setPadding(dp(12),dp(10),dp(12),dp(8));
        ScrollView scroll=new ScrollView(this);studioScroll=scroll;scroll.setFillViewport(true);LinearLayout root=column();root.setPadding(dp(3),dp(8),dp(3),dp(12));scroll.addView(root);
        LinearLayout head=row();LinearLayout names=column();add(names,text("SONICWORKS",25,TEXT,true),-2);add(names,text("STUDIO  /  OFFLINE AUDIO ENGINE",11,ACCENT,true),-2);head.addView(names,new LinearLayout.LayoutParams(0,-2,1));TextView version=text("0.3.0 TEST",11,MUTED,true);head.addView(version);add(shell,head,-2);gap(shell,10);LinearLayout nav=row();String[] labels={"Studio","Editor","Analysis","Export"};for(int i=0;i<labels.length;i++){final int index=i;Button tab=button(labels[i],false,()->showPage(index));controls.remove(tab);tabs.add(tab);weight(nav,tab);}add(shell,nav,-2);gap(shell,5);shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout studio=column(),editor=column(),analysis=column(),delivery=column();for(LinearLayout page:new LinearLayout[]{studio,editor,analysis,delivery}){pages.add(page);add(root,page,-2);}LinearLayout p=panel(studio,"SOURCE & TRANSPORT");
        title=text(fileName,18,TEXT,true);title.setMaxLines(2);add(p,title,-2);subtitle=text("Import WAV, FLAC or supported audio",12,MUTED,false);add(p,subtitle,-2);gap(p,12);
        open=button("Open audio",true,this::pick);add(p,open,48);gap(p,12);
        wave=new WaveView();add(p,wave,136);gap(p,5);
        seek=new SeekBar(this);seek.setMax(10000);seek.setThumbTintList(ColorStateList.valueOf(ACCENT));seek.setProgressTintList(ColorStateList.valueOf(ACCENT));seek.setContentDescription("Playback position");add(p,seek,32);controls.add(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int v,boolean user){if(user)seekFraction(v/10000.0);}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        LinearLayout tr=row();time=text("00:00 / 00:00",13,MUTED,true);tr.addView(time,new LinearLayout.LayoutParams(0,-2,1));abLabel=text("SOURCE",12,ACCENT,true);tr.addView(abLabel);add(p,tr,-2);gap(p,7);
        LinearLayout transport=row();weight(transport,button("Restart",false,()->seekFraction(0)));play=button("Play",true,this::togglePlayback);weight(transport,play);ab=button("A / B",false,this::switchAB);weight(transport,ab);add(p,transport,-2);
        LinearLayout m=panel(analysis,"AUDIO DIAGNOSTICS");metrics=text("Import audio to measure loudness, peaks and stereo integrity.",14,TEXT,false);metrics.setLineSpacing(dp(4),1);add(m,metrics,-2);
        LinearLayout auto=panel(studio,"INTELLIGENT PROCESSING");
        modeLabel=text("Auto Studio • no render yet",13,MUTED,false);add(auto,modeLabel,-2);gap(auto,9);
        modePicker=spinner(auto,"Processing mode",new String[]{"Auto Studio","Auto Master","Auto Repair","Adaptive Preview","Manual"},0);
        modePicker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(android.widget.AdapterView<?> p,View v,int i,long id){mode=p.getItemAtPosition(i).toString();modeLabel.setText(mode+" • ready");if(applyButton!=null)applyButton.setText("Apply edits • "+mode);if(runButton!=null)runButton.setText("Run "+mode);}public void onNothingSelected(android.widget.AdapterView<?> p){}});
        runButton=button("Run Auto Studio",true,()->renderMode(modePicker.getSelectedItem().toString()));add(auto,runButton,52);gap(auto,12);
        strength=slider(auto,"Auto strength",100,80,v->v+"%");
        target=spinner(auto,"Target loudness",new String[]{"-19","-16","-14","-12","-11"},2);
        ceiling=spinner(auto,"Estimated peak ceiling",new String[]{"-1","-1.5","-2","-3"},0);
        add(auto,text("Loudness is a goal, not a requirement. Peak safety takes priority. Auto modes compare conservative and adaptive DSP when justified; no neural model.",12,MUTED,false),-2);
        LinearLayout edit=panel(editor,"PRECISION EDITOR");
        selection=text("Full source range",13,MUTED,false);add(edit,selection,-2);gap(edit,8);
        start=slider(edit,"Trim start",1000,0,v->String.format(Locale.US,"%.1f%%",v/10.0));
        end=slider(edit,"Trim end",1000,1000,v->String.format(Locale.US,"%.1f%%",v/10.0));
        fadeIn=slider(edit,"Fade in",100,0,v->String.format(Locale.US,"%.1f s",v/10.0));
        fadeOut=slider(edit,"Fade out",100,0,v->String.format(Locale.US,"%.1f s",v/10.0));
        bass=slider(edit,"Low shelf",120,60,v->String.format(Locale.US,"%+.1f dB",(v-60)/10.0));
        treble=slider(edit,"High shelf",120,60,v->String.format(Locale.US,"%+.1f dB",(v-60)/10.0));
        gain=slider(edit,"Manual gain",240,120,v->String.format(Locale.US,"%+.1f dB",(v-120)/10.0));
        gap(edit,6);applyButton=button("Apply edits • Auto Studio",true,()->renderMode(modePicker.getSelectedItem().toString()));add(edit,applyButton,48);gap(edit,8);
        LinearLayout history=row();undoButton=button("Undo",false,()->history(false));redoButton=button("Redo",false,()->history(true));weight(history,undoButton);weight(history,redoButton);weight(history,button("Reset",false,()->{if(source!=null)startRender(AudioEngine.Edit.initial(source),0);}));add(edit,history,-2);
        LinearLayout q=panel(analysis,"QUALITY REPORT");
        report=text("The original stays untouched. Render to see measured changes and any peak restriction.",13,TEXT,false);report.setLineSpacing(dp(3),1);add(q,report,-2);gap(q,10);add(q,button("Copy analysis report",false,()->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cb.setPrimaryClip(android.content.ClipData.newPlainText("SonicWorks report",metrics.getText()+"\n\n"+report.getText()));Toast.makeText(this,"Report copied",Toast.LENGTH_SHORT).show();}),46);
        LinearLayout ex=panel(delivery,"EXPORT");
        add(ex,text("24-bit lossless • Native sample rate • TPDF dither",13,MUTED,false),-2);exportFormat=spinner(ex,"File format",new String[]{"WAV","FLAC"},0);gap(ex,10);
        export=button("Export rendered audio",true,this::save);add(ex,export,50);gap(ex,8);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);progress.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));progress.setProgressTintList(ColorStateList.valueOf(ACCENT));progress.setVisibility(View.GONE);add(shell,progress,8);
        status=text("Ready. Source files are never overwritten.",12,MUTED,false);add(shell,status,-2);setContentView(shell);showPage(0);enable();
    }
    private void showPage(int index){for(int i=0;i<pages.size();i++){pages.get(i).setVisibility(i==index?View.VISIBLE:View.GONE);Button b=tabs.get(i);b.setBackground(shape(i==index?ACCENT:0xff263342,10,0));b.setTextColor(i==index?BG:TEXT);}if(studioScroll!=null)studioScroll.scrollTo(0,0);}
    private void enable(){for(View v:controls){boolean enabled=!busy&&(source!=null||v==open);v.setEnabled(enabled);v.setAlpha(enabled?1f:.46f);}ab.setEnabled(!busy&&rendered!=null);ab.setAlpha(ab.isEnabled()?1f:.46f);export.setEnabled(!busy&&rendered!=null);export.setAlpha(export.isEnabled()?1f:.46f);undoButton.setEnabled(!busy&&!undo.isEmpty());undoButton.setAlpha(undoButton.isEnabled()?1f:.46f);redoButton.setEnabled(!busy&&!redo.isEmpty());redoButton.setAlpha(redoButton.isEnabled()?1f:.46f);}
    private void setBusy(boolean b,String message){busy=b;status.setText(message);progress.setVisibility(b?View.VISIBLE:View.GONE);progress.setIndeterminate(true);if(b){pause();title.setText(fileName+" • processing");Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}else title.setText(fileName);enable();}
    private void error(Throwable t){if(rendered!=null)report.setText("Last successful render retained.\n"+rendered.report());setBusy(false,"Operation failed: "+(t.getMessage()==null?t.getClass().getSimpleName():t.getMessage()));new AlertDialog.Builder(this).setTitle("Audio operation failed").setMessage(status.getText()).setPositiveButton("OK",null).show();}
    private void pick(){if(busy)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"audio/*","application/octet-stream"});startActivityForResult(i,1);}
    private void save(){if(rendered==null||busy)return;boolean flac=exportFormat.getSelectedItem().toString().equals("FLAC");Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(flac?"audio/flac":"audio/wav");i.putExtra(Intent.EXTRA_TITLE,fileName.replaceFirst("(?i)[.][a-z0-9]+$","")+" - SonicWorks."+(flac?"flac":"wav"));startActivityForResult(i,flac?3:2);}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();if(request==1)importAudio(uri);if((request==2||request==3)&&rendered!=null)exportAudio(uri,request==3);}
    private String name(Uri u){try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())return c.getString(0);}catch(Exception ignored){}return "Recording.wav";}
    private void importAudio(Uri uri){String n=name(uri);setBusy(true,"Importing and analysing source…");worker.execute(()->{
        File tmp=null,preview=null;try{
            tmp=File.createTempFile("source-",".wav",getCacheDir());
            try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){if(in==null)throw new IOException("Cannot open file");byte[] b=new byte[65536];long total=0;int got;while((got=in.read(b))!=-1){AudioEngine.interrupt();total+=got;if(total>120_000_000)throw new IOException("File exceeds test build import limit (120 MB)");out.write(b,0,got);}}
            AudioImporter.Imported imported=AudioImporter.read(tmp);AudioEngine.Audio audio=imported.audio();AudioEngine.Metrics m=AudioEngine.analyse(audio);preview=preview(audio,Math.min(1,AudioEngine.amp(-.2-m.estimatedPeak())));float[][] w=AudioEngine.waveform(audio,512);File p=preview;
            runOnUiThread(()->{if(closed){p.delete();return;}releasePlayer();delete(originalPreview);delete(masterPreview);source=audio;sourceMetrics=m;rendered=null;originalPreview=p;masterPreview=null;fileName=n;master=false;position=0;applied=AudioEngine.Edit.initial(audio);mode="Manual";undo.clear();redo.clear();setWidgets(applied);modePicker.setSelection(0);mode="Auto Studio";modeLabel.setText("Auto Studio • ready");wave.data=w;wave.invalidate();subtitle.setText(String.format(Locale.US,"%d Hz  •  %s  •  %.1f seconds",audio.rate(),audio.channels()==2?"Stereo":"Mono",audio.seconds()));metrics.setText(format(m));report.setText(imported.detail()+"\nSource analysed. Choose an automatic mode or apply manual edits.");setBusy(false,"Ready to edit.");preparePlayer(0,false);});preview=null;
        }catch(Throwable e){delete(preview);runOnUiThread(()->{if(!closed)error(e);});}finally{delete(tmp);}
    });}
    private File preview(AudioEngine.Audio audio,double scale)throws IOException{File f=File.createTempFile("preview-",".wav",getCacheDir());try(OutputStream o=new FileOutputStream(f)){AudioEngine.writeWav(o,audio,16,scale,true);}catch(IOException|RuntimeException e){f.delete();throw e;}return f;}
    private void exportAudio(Uri uri,boolean flac){AudioEngine.Audio a=rendered.audio();setBusy(true,"Exporting 24-bit "+(flac?"FLAC":"WAV")+"…");worker.execute(()->{try(OutputStream o=getContentResolver().openOutputStream(uri,"w")){if(o==null)throw new IOException("Cannot open destination");if(flac)FlacWriter.write(o,a);else AudioEngine.writeWav(o,a,24,1,true);runOnUiThread(()->{if(!closed)setBusy(false,"Export complete • 24-bit "+(flac?"FLAC":"WAV")+".");});}catch(Throwable e){runOnUiThread(()->{if(!closed)error(e);});}});}
    private static String db(double x){return x<=-299?"−∞":String.format(Locale.US,"%.1f",x);}
    private static String format(AudioEngine.Metrics m){return "Integrated loudness   "+db(m.lufs())+" LUFS\nSample peak   "+db(m.samplePeak())+" dBFS\nEstimated intersample peak   "+db(m.estimatedPeak())+" dBTP*\nRMS   "+db(m.rms())+" dBFS\nStereo correlation   "+String.format(Locale.US,"%.3f",m.correlation())+"\nDC offset (max)   "+String.format(Locale.US,"%.5f",m.dc())+"\nNear-full-scale samples   "+m.clips()+"\n*4× estimate; not a certified meter.";}
    private void updateSelection(){if(source==null||start==null||end==null||selection==null)return;selection.setText(String.format(Locale.US,"Selected: %.2f – %.2f seconds",source.seconds()*start.getProgress()/1000,source.seconds()*end.getProgress()/1000));if(wave!=null)wave.invalidate();}
    private AudioEngine.Edit requested(String m){int n=source.frames(),s=(int)((long)n*start.getProgress()/1000),e=(int)((long)n*end.getProgress()/1000);return new AudioEngine.Edit(s,e,fadeIn.getProgress()/10.0,fadeOut.getProgress()/10.0,(bass.getProgress()-60)/10.0,(treble.getProgress()-60)/10.0,(gain.getProgress()-120)/10.0,strength.getProgress()/100.0,Double.parseDouble(target.getSelectedItem().toString()),Double.parseDouble(ceiling.getSelectedItem().toString()),m);}
    private void setWidgets(AudioEngine.Edit e){setting=true;start.setProgress((int)Math.round(e.start()*1000.0/source.frames()));end.setProgress((int)Math.round(e.end()*1000.0/source.frames()));fadeIn.setProgress((int)Math.round(e.fadeIn()*10));fadeOut.setProgress((int)Math.round(e.fadeOut()*10));bass.setProgress(60+(int)Math.round(e.bass()*10));treble.setProgress(60+(int)Math.round(e.treble()*10));gain.setProgress(120+(int)Math.round(e.gain()*10));strength.setProgress((int)Math.round(e.strength()*100));double[] t={-19,-16,-14,-12,-11},c={-1,-1.5,-2,-3};for(int i=0;i<t.length;i++)if(t[i]==e.target())target.setSelection(i);for(int i=0;i<c.length;i++)if(c[i]==e.ceiling())ceiling.setSelection(i);mode=e.mode();String[] modes={"Auto Studio","Auto Master","Auto Repair","Adaptive Preview","Manual"};for(int i=0;i<modes.length;i++)if(modes[i].equals(mode))modePicker.setSelection(i);modeLabel.setText(mode+" • applied settings");setting=false;updateSelection();}
    private void renderMode(String m){if(source!=null&&!busy){AudioEngine.Edit e=requested(m);if(e.start()>=e.end()){error(new IOException("Trim end must be after trim start."));return;}startRender(e,0);}}
    private void history(boolean forward){if(busy)return;ArrayDeque<AudioEngine.Edit> stack=forward?redo:undo;if(!stack.isEmpty())startRender(stack.peek(),forward?2:1);}
    private void startRender(AudioEngine.Edit edit,int history){if(source==null||busy)return;AudioEngine.Audio a=source;AudioEngine.Metrics original=sourceMetrics;setBusy(true,"Rendering "+edit.mode()+"…");progress.setIndeterminate(false);progress.setMax(100);progress.setProgress(0);report.setText("Processing current request. Previous render is retained until verification succeeds.");worker.execute(()->{
        File op=null,mp=null;try{
            AudioEngine.Result r=AudioEngine.render(a,edit,(percent,stage)->runOnUiThread(()->{if(!closed&&busy){progress.setProgress(percent);status.setText(percent+"% • "+stage);title.setText(stage+" • "+percent+"%");}}));double before=r.before().lufs(),after=r.after().lufs();boolean match=before>-70&&after>-70;
            double og=match?Math.min(1,AudioEngine.amp(after-before)):1,mg=match?Math.min(1,AudioEngine.amp(before-after)):1;
            og=Math.min(og,AudioEngine.amp(-.2-original.estimatedPeak()));mp=preview(r.audio(),mg);op=preview(a,og);float[][] w=AudioEngine.waveform(r.audio(),512);
            File f1=op,f2=mp;runOnUiThread(()->{if(closed){f1.delete();f2.delete();return;}
                releasePlayer();delete(originalPreview);delete(masterPreview);originalPreview=f1;masterPreview=f2;
                if(history==1){undo.pop();redo.push(applied);}else if(history==2){redo.pop();undo.push(applied);}else if(!edit.equals(applied)){undo.push(applied);redo.clear();}
                rendered=r;applied=edit;setWidgets(edit);master=true;position=0;wave.data=w;wave.invalidate();metrics.setText("BEFORE (selected source)   "+db(before)+" LUFS\nAFTER\n"+format(r.after()));report.setText(r.report()+"\nA/B: "+(match?"loudness matched by attenuation (subject to preview peak safety).":"not matched; source too quiet.")+"\nExport uses full rendered level, not preview attenuation.");setBusy(false,"Render complete. Listen and compare before export.");showPage(2);preparePlayer(0,false);
            });op=null;mp=null;
        }catch(Throwable e){delete(op);delete(mp);runOnUiThread(()->{if(!closed)error(e);});}
    });}
    private void preparePlayer(int pos,boolean playNow){releasePlayer();File f=master?masterPreview:originalPreview;abLabel.setText(master?"RENDERED":"SOURCE");if(f==null)return;try{player=new MediaPlayer();player.setDataSource(f.getAbsolutePath());player.prepare();player.seekTo(Math.max(0,Math.min(pos,player.getDuration())));player.setOnCompletionListener(p->{play.setText("Play");refreshTransport();});if(playNow){player.start();play.setText("Pause");}else play.setText("Play");refreshTransport();}catch(Exception e){releasePlayer();status.setText("Preview unavailable: "+e.getMessage());}}
    private void togglePlayback(){if(player==null||busy)return;try{if(player.isPlaying()){player.pause();play.setText("Play");}else{if(player.getCurrentPosition()>=player.getDuration()-30)player.seekTo(0);player.start();play.setText("Pause");}}catch(Exception e){status.setText("Playback error: "+e.getMessage());}}
    private void pause(){if(player!=null)try{if(player.isPlaying())player.pause();}catch(Exception ignored){}if(play!=null)play.setText("Play");}
    private void releasePlayer(){if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}}
    private void switchAB(){if(rendered==null||busy)return;boolean playing=player!=null&&player.isPlaying();int pos=player==null?0:player.getCurrentPosition();int offset=(int)(applied.start()*1000.0/source.rate());master=!master;pos=master?Math.max(0,pos-offset):pos+offset;wave.data=AudioEngine.waveform(master?rendered.audio():source,512);wave.invalidate();preparePlayer(pos,playing);}
    private void seekFraction(double x){if(player!=null&&!busy)try{player.seekTo((int)(Math.max(0,Math.min(1,x))*player.getDuration()));}catch(Exception ignored){}}
    private String clock(int ms){int s=Math.max(0,ms/1000);return String.format(Locale.US,"%02d:%02d",s/60,s%60);}
    private void refreshTransport(){if(player==null)return;try{position=player.getCurrentPosition();int duration=player.getDuration();time.setText(clock(position)+" / "+clock(duration));if(duration>0){seek.setProgress((int)(position*10000L/duration));wave.playhead=position/(float)duration;wave.invalidate();}}catch(Exception ignored){}}
    private void delete(File f){if(f!=null)f.delete();}
    @Override protected void onStop(){super.onStop();pause();}
    @Override protected void onDestroy(){closed=true;handler.removeCallbacks(ticker);worker.shutdownNow();releasePlayer();delete(originalPreview);delete(masterPreview);super.onDestroy();}
    private final class WaveView extends View {
        float[][] data;float playhead;Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        WaveView(){super(MainActivity.this);setBackground(shape(0xff101720,12,LINE));setContentDescription("Audio waveform. Tap to seek.");}
        @Override protected void onDraw(Canvas c){super.onDraw(c);float w=getWidth(),h=getHeight();p.setStrokeWidth(dp(1));p.setColor(LINE);for(int i=1;i<8;i++)c.drawLine(w*i/8,0,w*i/8,h,p);
            if(data==null){p.setColor(MUTED);p.setTextSize(dp(13));p.setTextAlign(Paint.Align.CENTER);c.drawText("Waveform appears after import",w/2,h/2,p);return;}
            if(!master&&start!=null&&end!=null){p.setColor(0x3862d8bf);c.drawRect(w*start.getProgress()/1000f,0,w*end.getProgress()/1000f,h,p);}
            int n=data.length;for(int ch=0;ch<n;ch++){float center=h*(ch+.5f)/n,span=h*.45f/n;p.setColor(LINE);c.drawLine(0,center,w,center,p);p.setColor(ch==0?ACCENT:0xff77a9e5);for(int i=0;i<data[ch].length;i++){float x=w*(i+.5f)/data[ch].length,amp=Math.min(1,data[ch][i])*span;c.drawLine(x,center-amp,x,center+amp,p);}}
            p.setColor(TEXT);p.setStrokeWidth(dp(1.5f));c.drawLine(w*playhead,0,w*playhead,h,p);}
        @Override public boolean onTouchEvent(android.view.MotionEvent e){if(e.getAction()==MotionEvent.ACTION_DOWN){seekFraction(e.getX()/Math.max(1,getWidth()));return true;}if(e.getAction()==MotionEvent.ACTION_UP){performClick();return true;}return true;}
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
