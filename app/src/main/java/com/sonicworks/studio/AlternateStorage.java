package com.sonicworks.studio;
import java.io.*;
import static com.sonicworks.studio.AudioEngine.*;
/** Retain inactive alternate on verified private disk, fallback to the original heap buffer. */
final class AlternateStorage implements Closeable{
    private final DiskPcmStore disk;private final Audio heap;private final String detail;
    private AlternateStorage(DiskPcmStore disk,Audio heap,String detail){this.disk=disk;this.heap=heap;this.detail=detail;}
    static AlternateStorage retain(File dir,Audio a)throws IOException{
        if(a==null)return null;
        try{var disk=DiskPcmStore.write(dir,a);return new AlternateStorage(disk,null,String.format(java.util.Locale.US,"Alternate storage: verified disk PCM; %.2f MiB of full-length alternate samples not retained in Java heap.",a.pcm().length*4/1048576.0));}
        catch(IOException e){interrupt();return new AlternateStorage(null,a,"Alternate storage: heap fallback; "+e.getMessage());}
    }
    String detail(){return detail;}
    boolean onDisk(){return disk!=null;}
    Audio load()throws IOException{return disk!=null?disk.materialize():heap;}
    int rate(){return disk!=null?disk.rate():heap.rate();}int channels(){return disk!=null?disk.channels():heap.channels();}int frames(){return disk!=null?disk.frames():heap.frames();}
    void verifyRead()throws IOException{if(disk!=null)disk.verify();}
    void readFrames(int start,int count,float[] out)throws IOException{
        if(disk!=null)disk.readFrames(start,count,out);
        else {if(start<0||count<0||(long)start+count>heap.frames()||(long)count*heap.channels()>out.length)throw new IOException("Invalid alternate range");System.arraycopy(heap.pcm(),start*heap.channels(),out,0,count*heap.channels());}
    }
    void preview(OutputStream out,double scale)throws IOException{if(disk!=null)disk.writeWav(out,16,scale,true);else AudioEngine.writeWav(out,heap,16,scale,true);}
    float[][] waveform()throws IOException{return disk!=null?disk.waveform(512):AudioEngine.waveform(heap,512);}
    @Override public void close()throws IOException{if(disk!=null)disk.close();}
    static void dispose(AlternateStorage storage){if(storage!=null)try{storage.close();}catch(IOException ignored){}}
}
