package com.sonicworks.studio;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.File;
import java.util.Locale;
import java.util.function.Consumer;

/** Session-only marker editor. Owns only its temporary original-audition WAV.
 * No processing, approval or export happens here.
 */
final class AstraMarkerDialog implements AutoCloseable {
    private final Activity activity;
    private final Dialog dialog;
    private final File audio;
    private final AstraMarkerModel model;
    private final float[] peaks;
    private final Consumer<String> apply;
    private final Runnable onClosed;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final TextView current,listed,message;
    private final Wave overview,zoom;
    private final SeekBar full,fine,length;
    private MediaPlayer player;
    private int stopAt;
    private final Runnable playbackTimeout=this::playbackTimedOut;
    private boolean closed,refreshing;
    private final Runnable watch=new Runnable(){public void run(){
        if(closed||player==null)return;
        try{if(!player.isPlaying()||player.getCurrentPosition()>=stopAt){stop();return;}}
        catch(RuntimeException e){stop();return;}
        handler.postDelayed(this,35);
    }};
    AstraMarkerDialog(Activity a,AstraMarkerModel.Envelope e,File audio,String initial,Consumer<String> apply,Runnable onClosed){
        activity=a;this.audio=audio;this.apply=apply;this.onClosed=onClosed;
        peaks=e.peaks();model=new AstraMarkerModel(e.durationMs());
        String initialMessage="Tap the overview, then fine-tune in the 5-second view. Listen before marking.";
        if(initial!=null&&!initial.trim().isEmpty())try{
            model.load(AstraRegionText.parse(initial,e.durationMs()/1000.0));
        }catch(IllegalArgumentException ex){initialMessage="Existing text could not be imported. Cancel to keep it, or mark a new complete set.";}
        dialog=new Dialog(a);dialog.setCancelable(true);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout shell=new LinearLayout(a);shell.setOrientation(LinearLayout.VERTICAL);shell.setPadding(dp(12),dp(8),dp(12),dp(8));shell.setBackground(StudioSkin.backdrop());
        add(shell,label("Astra • mark reference gaps",20,StudioSkin.CYAN));
        ScrollView scroll=new ScrollView(a);LinearLayout root=new LinearLayout(a);root.setOrientation(LinearLayout.VERTICAL);scroll.addView(root);
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        message=label(initialMessage,13,0xffaebed0);add(root,message);
        add(root,label("Whole recording • tap to navigate",13,0xffedf4ff));
        overview=new Wave(false);root.addView(overview,new LinearLayout.LayoutParams(-1,dp(76)));
        full=new SeekBar(a);full.setMax(model.duration());full.setContentDescription("Full recording position");add(root,full);
        full.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){stop();}
            public void onProgressChanged(SeekBar s,int p,boolean user){if(user&&!refreshing){stop();model.navigate(p);refresh(true);}}
            public void onStopTrackingTouch(SeekBar s){}
        });
        add(root,label("Zoomed waveform • tap or drag to fine-tune",13,0xffedf4ff));
        zoom=new Wave(true);root.addView(zoom,new LinearLayout.LayoutParams(-1,dp(100)));
        fine=new SeekBar(a);fine.setMax(5000);fine.setContentDescription("Fine position within the fixed five second view");add(root,fine);
        fine.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){stop();}
            public void onProgressChanged(SeekBar s,int p,boolean user){if(user&&!refreshing){stop();model.fineCursor(model.zoomStart()+p);refresh(true);}}
            public void onStopTrackingTouch(SeekBar s){}
        });
        LinearLayout nudge=row(root);
        button(nudge,"− 0.1 s",()->{stop();model.fineCursor(model.cursor()-100);refresh(true);});
        button(nudge,"+ 0.1 s",()->{stop();model.fineCursor(model.cursor()+100);refresh(true);});
        current=label("",14,StudioSkin.CYAN);add(root,current);
        add(root,label("Reference length • 0.25–1.20 s",12,0xffaebed0));
        length=new SeekBar(a);length.setMax(95);length.setProgress(25);add(root,length);
        length.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int p,boolean user){if(user){stop();model.length(250+p*10);refresh(true);}}
            public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}
        });
        LinearLayout hear=row(root);
        button(hear,"Listen to gap",()->{var m=model.current();listen(m.startMs(),m.endMs());});
        button(hear,"Listen to context",()->listen(model.zoomStart(),model.zoomEnd()));
        button(root,"Stop playback",this::stop);
        button(root,"Mark selected gap",()->{stop();try{model.add();message.setText("Reference marked. Select another gap.");refresh(true);}catch(IllegalArgumentException ex){message.setText(ex.getMessage());}});
        listed=label("",13,0xffedf4ff);add(root,listed);
        LinearLayout edits=row(root);button(edits,"Undo last",()->{model.undo();refresh(true);});button(edits,"Clear marks",()->{model.clear();refresh(true);});
        LinearLayout actions=row(shell);
        button(actions,"Cancel",()->close());
        button(actions,"Use references",()->{try{String text=model.validatedText();stop();apply.accept(text);close();}catch(IllegalArgumentException ex){message.setText(ex.getMessage());new android.app.AlertDialog.Builder(activity).setTitle("Reference selection").setMessage(ex.getMessage()).setPositiveButton("OK",null).show();}});
        dialog.setContentView(shell);dialog.setOnDismissListener(d->dispose());
        refresh(true);
    }
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private TextView label(String s,int size,int c){TextView t=new TextView(activity);t.setText(s);t.setTextSize(size);t.setTextColor(c);return t;}
    private void add(LinearLayout p,View v){var lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(5);p.addView(v,lp);}
    private LinearLayout row(LinearLayout parent){LinearLayout r=new LinearLayout(activity);r.setOrientation(LinearLayout.HORIZONTAL);add(parent,r);return r;}
    private void button(LinearLayout parent,String title,Runnable action){
        Button b=new Button(activity);b.setAllCaps(false);b.setText(title);b.setTextSize(13);b.setTextColor(0xffedf4ff);b.setBackground(StudioSkin.button(activity,false));b.setMinimumHeight(dp(48));b.setMinHeight(dp(48));b.setPadding(dp(6),dp(3),dp(6),dp(3));b.setOnClickListener(v->action.run());
        if(parent.getOrientation()==LinearLayout.HORIZONTAL){var lp=new LinearLayout.LayoutParams(0,-2,1);lp.rightMargin=dp(4);parent.addView(b,lp);}else add(parent,b);
    }
    void show(){dialog.show();if(dialog.getWindow()!=null)dialog.getWindow().setLayout(-1,-1);}
    private void refresh(boolean updateFine){
        var m=model.current();
        current.setText(String.format(Locale.US,"Selected %.3f–%.3f s • %.2f s",m.startMs()/1000.0,m.endMs()/1000.0,model.length()/1000.0));
        listed.setText(model.marks().size()+"/7 marked\n"+model.text());
        if(updateFine){refreshing=true;full.setProgress(model.cursor());fine.setMax(model.zoomEnd()-model.zoomStart());fine.setProgress(model.cursor()-model.zoomStart());refreshing=false;}
        overview.invalidate();zoom.invalidate();
    }
    private void playbackTimedOut(){stop();message.setText("Original audition did not start. Try again.");}
    private void listen(int start,int end){
        if(closed)return;
        stop();try{
            MediaPlayer active=new MediaPlayer();player=active;
            active.setDataSource(audio.getAbsolutePath());
            active.setOnErrorListener((p,what,extra)->{
                if(player==active){stop();message.setText("Original audition failed ("+what+"/"+extra+").");}
                return true;
            });
            active.setOnCompletionListener(p->{if(player==active)stop();});
            active.setOnSeekCompleteListener(p->{
                if(closed||player!=active)return;
                handler.removeCallbacks(playbackTimeout);
                try{p.start();handler.post(watch);}catch(RuntimeException e){stop();message.setText("Original audition unavailable.");}
            });
            active.setOnPreparedListener(p->{
                if(closed||player!=active)return;
                try{
                    stopAt=Math.min(end,p.getDuration());
                    if(stopAt<=start){stop();return;}
                    p.seekTo((long)start,MediaPlayer.SEEK_CLOSEST);
                }catch(RuntimeException e){stop();message.setText("Original audition seek failed.");}
            });
            active.prepareAsync();handler.postDelayed(playbackTimeout,10000);
        }catch(Exception ex){stop();message.setText("Original audition unavailable: "+ex.getMessage());}
    }
    void stop(){handler.removeCallbacks(watch);handler.removeCallbacks(playbackTimeout);MediaPlayer old=player;player=null;if(old!=null){try{old.release();}catch(RuntimeException ignored){}}}
    void pause(){stop();}
    @Override public void close(){if(dialog.isShowing())dialog.dismiss();dispose();}
    private void dispose(){if(closed)return;closed=true;stop();audio.delete();onClosed.run();}
    private final class Wave extends View{
        private final boolean closeup;
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private int dragStart,dragEnd;
        Wave(boolean closeup){super(activity);this.closeup=closeup;setContentDescription(closeup?"Zoomed source waveform; use fine-position slider for accessible adjustment":"Full source waveform; tap to navigate");}
        private int start(){return closeup?model.zoomStart():0;}
        private int end(){return closeup?model.zoomEnd():model.duration();}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);int w=getWidth(),h=getHeight(),a=start(),b=end();
            if(w<=0||h<=0||b<=a)return;
            c.drawColor(0xff111b29);
            for(var m:model.marks())shade(c,m,a,b,0x667f65d8);
            shade(c,model.current(),a,b,0x6650d9ee);
            p.setColor(0xff71869c);c.drawLine(0,h*.5f,w,h*.5f,p);
            p.setColor(0xff50d9ee);
            for(int x=0;x<w;x++){
                int first=Math.max(0,(int)((a+(b-a)*(double)x/w)/AstraMarkerModel.BIN_MS));
                int last=Math.min(peaks.length,Math.max(first+1,(int)Math.ceil((a+(b-a)*(double)(x+1)/w)/AstraMarkerModel.BIN_MS)));
                float max=0;for(int i=first;i<last;i++)max=Math.max(max,peaks[i]);
                float height=(float)(Math.min(1,Math.sqrt(max))*h*.47);
                c.drawLine(x,h*.5f-height,x,h*.5f+height,p);
            }
            p.setColor(Color.WHITE);float x=(model.cursor()-a)*w/(float)(b-a);c.drawLine(x,0,x,h,p);
        }
        private void shade(Canvas c,AstraMarkerModel.Mark m,int a,int b,int color){
            if(m.endMs()<=a||m.startMs()>=b)return;
            p.setColor(color);float x0=(Math.max(a,m.startMs())-a)*getWidth()/(float)(b-a),x1=(Math.min(b,m.endMs())-a)*getWidth()/(float)(b-a);
            c.drawRect(x0,0,x1,getHeight(),p);
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){stop();dragStart=start();dragEnd=end();getParent().requestDisallowInterceptTouchEvent(true);}
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN||e.getActionMasked()==MotionEvent.ACTION_MOVE||e.getActionMasked()==MotionEvent.ACTION_UP){
                double f=Math.max(0,Math.min(1,e.getX()/Math.max(1,getWidth())));
                int target=dragStart+(int)Math.round(f*(dragEnd-dragStart));
                if(closeup)model.fineCursor(target);else model.navigate(target);
                refresh(true);
                if(e.getActionMasked()==MotionEvent.ACTION_UP){getParent().requestDisallowInterceptTouchEvent(false);performClick();}
                return true;
            }
            if(e.getActionMasked()==MotionEvent.ACTION_CANCEL){getParent().requestDisallowInterceptTouchEvent(false);return true;}
            return true;
        }
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
