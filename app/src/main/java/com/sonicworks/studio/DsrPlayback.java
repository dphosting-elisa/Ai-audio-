package com.sonicworks.studio;

import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;

/** Single-worker, bounded Float32 audition transport. No full-track buffers,
 * volume changes or processing beyond the verified per-entry gain. A/B keeps
 * the measured playback frame; restarting the audio device can add a brief gap.
 */
final class DsrPlayback implements AutoCloseable {
    private final DsrWorkbenchSession.Pair pair;
    private final int frames,rate;
    private final float[] pcm=new float[4096];
    private final byte[] bytes=new byte[16384];
    private final ByteBuffer buffer=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    private AudioTrack track;private RandomAccessFile file;
    private int selected,position,start,next,lastHead;
    private long lastAdvance;
    private boolean playing;
    private final FileTime[] modified=new FileTime[2];
    DsrPlayback(DsrWorkbenchSession.Pair pair)throws IOException{
        this.pair=pair;var input=pair.plan().entries().get(0).candidate().input();frames=input.frames();rate=input.rate();
        // Plan has independently hashed both private files. Recheck once when binding playback,
        // then length/mtime on each switch (no full-file scan during an A/B transition).
        for(int i=0;i<2;i++){var x=pair.plan().entries().get(i).candidate().input();if(!x.equals(com.sonicworks.studio.dsr.DsrGhResearchSession.inspect(x.file(),x.rate())))throw new IOException("Audition candidate changed");modified[i]=Files.getLastModifiedTime(x.file());}
    }
    int frames(){return frames;}int rate(){return rate;}int selected(){return selected;}boolean playing(){return playing;}
    int position(){
        if(track==null)return position;
        return (int)Math.min(next,start+Integer.toUnsignedLong(track.getPlaybackHeadPosition()));
    }
    void play()throws IOException{
        if(playing)return;if(position>=frames)position=0;
        var entry=pair.plan().entries().get(selected);var input=entry.candidate().input();
        if(Files.size(input.file())!=input.frames()*8L||!modified[selected].equals(Files.getLastModifiedTime(input.file())))throw new IOException("Audition candidate changed");
        int min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_FLOAT);
        if(min<=0)throw new IOException("Float32 playback format unsupported");
        try{
            file=new RandomAccessFile(input.file().toFile(),"r");
            track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min,16384*2)).build();
            if(track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IOException("AudioTrack unavailable");
            start=next=position;lastHead=position;lastAdvance=SystemClock.elapsedRealtime();track.play();playing=true;
        }catch(RuntimeException|IOException e){release();throw new IOException("Playback unavailable",e);}
    }
    void pause(){try{position=position();}catch(RuntimeException ignored){}finally{release();}}
    void select(int slot)throws IOException{
        if(slot<0||slot>1)throw new IOException("Invalid audition slot");
        if(slot==selected)return;boolean was=playing;pause();selected=slot;if(was)play();
    }
    void seek(int frame)throws IOException{boolean was=playing;pause();position=Math.max(0,Math.min(frames,frame));if(was&&position<frames)play();}
    /** Called by single HandlerThread at a bounded interval. Partial writes
     * are re-read from the last accepted frame; no queued full-song data. */
    void pump()throws IOException{
        if(!playing)return;
        int head=position();if(head!=lastHead){lastHead=head;lastAdvance=SystemClock.elapsedRealtime();}
        else if(SystemClock.elapsedRealtime()-lastAdvance>5000)throw new IOException("Playback did not advance");
        if(next<frames){
            int n=Math.min(2048,frames-next);file.seek(next*8L);file.readFully(bytes,0,n*8);buffer.clear();
            double gain=Math.pow(10,pair.plan().entries().get(selected).gainDb()/20);
            for(int j=0;j<n*2;j++){pcm[j]=(float)(buffer.getFloat()*gain);if(!Float.isFinite(pcm[j])||Math.abs(pcm[j])>=1)throw new IOException("Playback sample outside verified range");}
            int consumed=track.write(pcm,0,n*2,AudioTrack.WRITE_NON_BLOCKING);
            if(consumed<0||(consumed&1)!=0||consumed>n*2)throw new IOException("AudioTrack write failed");
            next+=consumed/2;
        }else if(head>=frames){position=frames;release();}
    }
    private void release(){
        playing=false;
        if(track!=null){try{track.pause();}catch(RuntimeException ignored){}try{track.flush();}catch(RuntimeException ignored){}try{track.release();}catch(RuntimeException ignored){}track=null;}
        if(file!=null){try{file.close();}catch(IOException ignored){}file=null;}
    }
    @Override public void close(){release();}
}
