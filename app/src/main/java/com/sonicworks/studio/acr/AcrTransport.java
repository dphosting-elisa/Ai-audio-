package com.sonicworks.studio.acr;

import java.io.IOException;
import java.util.Random;

/** Single-owner research transport. Positions refer to sink-consumed frames, not queued writes. */
public final class AcrTransport implements AutoCloseable {
    public interface Source extends AutoCloseable {
        int frames(); int read(int slot,int frame,float[] out,int count)throws IOException;
        String label(int slot); boolean isBlind(); void beginBlind(Random random); void reveal(); void resetOrder();
        void close()throws IOException;
    }
    public interface Sink extends AutoCloseable {
        void play()throws IOException;
        void pause()throws IOException;
        long consumed()throws IOException;
        /** Drop all queued frames, reset consumed counter to zero; called paused. */
        void flush()throws IOException;
        /** Nonblocking stereo frame write; returns accepted frame count. */
        int write(float[] samples,int frames)throws IOException;
        void close();
    }
    public record State(int frame,int total,int slot,boolean playing,boolean blind,String a,String b,String c){}
    private final Source source; private final Sink sink; private final float[] samples=new float[512*2];
    private int base,queued,slot; private boolean playing,closed;
    public AcrTransport(Source source,Sink sink){this.source=source;this.sink=sink;}
    private void ready(){if(closed)throw new IllegalStateException("Transport closed");}
    private int position()throws IOException {
        long h=sink.consumed();
        if(h<0||h>queued)throw new IOException("Invalid playback head: "+h+" / "+queued);
        return base+(int)h;
    }
    private void stopAtHead()throws IOException{
        sink.pause();int p=position();sink.flush();base=p;queued=0;playing=false;
    }
    public void play()throws IOException{ready();if(playing)return;if(base==source.frames()){base=0;queued=0;}sink.play();playing=true;}
    public void pause()throws IOException{ready();if(playing)stopAtHead();}
    public void seek(int frame)throws IOException{ready();if(frame<0||frame>source.frames())throw new IllegalArgumentException("Seek bounds");boolean resume=playing;if(playing)stopAtHead();base=frame;if(resume&&frame<source.frames())play();}
    public void select(int next)throws IOException{ready();if(next<0||next>2)throw new IllegalArgumentException("Slot");if(slot==next)return;boolean resume=playing;if(playing)stopAtHead();slot=next;if(resume&&base<source.frames())play();}
    public void beginBlind(Random random)throws IOException{ready();if(source.isBlind())throw new IllegalStateException("Already blind");pause();source.beginBlind(random);slot=0;}
    public void reveal(){ready();source.reveal();}
    public void resetOrder()throws IOException{ready();if(source.isBlind())throw new IllegalStateException("Reveal first");pause();source.resetOrder();slot=0;}
    /** Called repeatedly on owner thread, never blocks on sink capacity. No DSP/crossfade. */
    public void pump()throws IOException{
        ready();if(!playing)return;
        int p=position();
        if(p==source.frames()){stopAtHead();return;}
        int n=Math.min(512,source.frames()-base-queued);
        if(n<=0)return; // wait for queued tail to drain
        if(source.read(slot,base+queued,samples,n)!=n)throw new IOException("Short source read");
        int written=sink.write(samples,n);
        if(written<0||written>n)throw new IOException("Invalid sink write");
        queued+=written; // partial writes re-read remainder at exact next frame
    }
    public State state()throws IOException{ready();return new State(position(),source.frames(),slot,playing,source.isBlind(),source.label(0),source.label(1),source.label(2));}
    public void close()throws IOException{if(closed)return;closed=true;playing=false;try{sink.close();}finally{source.close();}}
}
