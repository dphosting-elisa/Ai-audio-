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
        void chooseExport(boolean flac);
        String verifyExport(Uri uri,AudioEngine.Audio audio,boolean flac,double peak,double ceiling)throws Exception;
        void closed();
    }
    private final Activity activity;
    private final ExecutorService worker;
    private final Host host;
    private final AudioEngine.Audio source;
    private final String rawHash,name;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private TextView status,report,time;
    private Button generate,original,refined,play,wav,flac,close;
    private SeekBar seek;
    private RefinementSession.Proposal proposal;
    private RefinementSession.Result result;
    private File a,b;
    private MediaPlayer player;
    private boolean working,picker,exporting,refinedSelected,visible=true,seekDragging,hostClosed;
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
        root.addView(label(name+" • recording-specific research",16));status=label("Analysing original…",14);root.addView(status);
        generate=button(root,"Generate matched audition",this::render);
        original=button(root,"Original",()->select(false));refined=button(root,"Refined",()->select(true));
        seek=new SeekBar(activity);seek.setMax(1000);root.addView(seek);time=label("00:00 / 00:00",13);root.addView(time);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar v){seekDragging=true;}
            public void onProgressChanged(SeekBar v,int p,boolean user){if(user)position=(int)(source.seconds()*1000*p/1000.0);}
            public void onStopTrackingTouch(SeekBar v){seekDragging=false;if(player!=null)player.seekTo(position);}
        });
        play=button(root,"Play",this::toggle);wav=button(root,"Export verified 24-bit WAV",()->choose(false));flac=button(root,"Export verified 24-bit FLAC",()->choose(true));
        button(root,"Copy refinement report",()->{android.content.ClipboardManager cm=(android.content.ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);cm.setPrimaryClip(ClipData.newPlainText("SonicWorks refinement",report.getText()));});
        close=button(root,"Close audition",this::closeRequested);
        report=label("Dynamic EQ off. No changes to your original recording.",13);report.setTextIsSelectable(true);root.addView(report);
        ScrollView scroll=new ScrollView(activity);scroll.addView(root);
        dialog=new AlertDialog.Builder(activity).setTitle("Adaptive Audio Refinement 0.1").setView(scroll).create();
        dialog.setCancelable(false);dialog.setCanceledOnTouchOutside(false);dialog.show();refresh();
        launch("Analysing original…",()->{
            var p=RefinementSession.propose(source,rawHash);
            ui(()->{proposal=p;report.setText(p.describe());status.setText(p.recipe().bypass()?"No justified correction — original retained.":(p.anchor()?"Reference recipe ready.":"Conservative proposal ready; audition before deciding."));});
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
    private void render(){
        if(working||proposal==null||proposal.recipe().bypass()||result!=null)return;
        final RefinementSession.Proposal p=proposal;
        launch("Rendering Float64 refinement and verifying…",()->{
            RefinementSession.Result r=RefinementSession.render(source,p);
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
                activity.runOnUiThread(()->{if(stopped||destroyed){xx.delete();yy.delete();return;}a=xx;b=yy;result=r;report.setText(r.report());status.setText("Matched audition ready. Listen to Original and Refined.");refresh();});
                x=null;y=null;
            }finally{if(x!=null)x.delete();if(y!=null)y.delete();}
        });
    }
    private void choose(boolean isFlac){
        if(working||picker||result==null||!result.exportable()||stopped)return;
        pause();picker=true;refresh();
        try{host.chooseExport(isFlac);}catch(RuntimeException e){picker=false;status.setText("Unable to open destination picker.");refresh();}
    }
    void exportResult(Uri uri,boolean isFlac){
        if(!picker||stopped)return;picker=false;
        if(uri==null){status.setText("Export cancelled.");refresh();return;}
        RefinementSession.Result r=result;
        if(r==null||!r.exportable()){status.setText("No eligible candidate.");refresh();return;}
        exporting=true;
        launch("Writing and verifying delivery…",()->{
            RefinementSession.verifyIdentity(source,r);
            double peak=ExportGuard.verify(r.audio(),RefinementSession.CEILING_DB);
            String receipt=host.verifyExport(uri,r.audio(),isFlac,peak,RefinementSession.CEILING_DB);
            RefinementSession.verifyIdentity(source,r);
            ui(()->{report.append("\n\n"+receipt+"\nSource PCM unchanged after export: PASS.");status.setText("Verified research export complete.");});
        });
    }
    private void select(boolean useRefined){
        if(result==null||working||picker)return;
        boolean wasPlaying=player!=null&&player.isPlaying();savePosition();refinedSelected=useRefined;release();
        if(wasPlaying)start();refresh();
    }
    private void toggle(){if(result==null||working||picker)return;if(player!=null&&player.isPlaying())pause();else start();refresh();}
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
        boolean ready=result!=null&&!working&&!picker;
        generate.setEnabled(!working&&!picker&&proposal!=null&&!proposal.recipe().bypass()&&result==null);
        original.setEnabled(ready);refined.setEnabled(ready);play.setEnabled(ready);seek.setEnabled(ready);
        original.setText(refinedSelected?"Original":"▶ Original");refined.setText(refinedSelected?"▶ Refined":"Refined");
        play.setText(player!=null&&player.isPlaying()?"Pause":"Play");
        if(!seekDragging&&source.seconds()>0)seek.setProgress((int)(position/(source.seconds()*1000)*1000));
        time.setText(clock(position)+" / "+clock((int)(source.seconds()*1000)));
        wav.setEnabled(ready&&result.exportable());flac.setEnabled(ready&&result.exportable());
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
        release();if(a!=null)a.delete();if(b!=null)b.delete();a=null;b=null;result=null;proposal=null;
        if(dialog!=null&&dialog.isShowing())dialog.dismiss();
        if(!destroyed&&!hostClosed){hostClosed=true;host.closed();}
    }
    static void cleanupOld(File dir){
        File[] files=dir.listFiles((d,n)->(n.startsWith("refine-original-")||n.startsWith("refine-candidate-"))&&n.endsWith(".wav"));
        if(files!=null)for(File f:files)if(System.currentTimeMillis()-f.lastModified()>24L*60*60*1000)f.delete();
    }
    void destroy(){destroyed=true;stopped=true;Thread t=active;if(t!=null)t.interrupt();finishClose();}
}
