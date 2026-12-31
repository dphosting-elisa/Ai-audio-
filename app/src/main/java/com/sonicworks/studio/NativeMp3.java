package com.sonicworks.studio;
import java.io.*;
/** Local LAME CBR encoding. Only bounded PCM chunks cross JNI. */
final class NativeMp3 {
    private static final boolean LOADED;
    static {
        boolean ok=false;
        try{System.loadLibrary("studio_mp3");ok=true;}catch(LinkageError|SecurityException unavailable){}
        LOADED=ok;
    }
    static boolean supports(int rate,int ch){return LOADED&&(ch==1||ch==2)&&(rate==32000||rate==44100||rate==48000);}
    private static native long open(int rate,int channels,int bitrate);
    private static native int encode(long h,float[] pcm,int frames,int channels,byte[] bytes);
    private static native int flush(long h,byte[] bytes);
    private static native void close(long h);
    static void write(File file,AudioEngine.Audio a,int bitrate,StreamingCodecCheck.Control control)throws IOException{
        if(!supports(a.rate(),a.channels()))throw new IOException("Bundled MP3 unavailable for ABI/rate/layout");
        long h=open(a.rate(),a.channels(),bitrate);
        if(h==0)throw new IOException("LAME initialization failed");
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(file))){
            final int block=4096,ch=a.channels();float[] pcm=new float[block*ch];byte[] bytes=new byte[16384];
            for(int start=0;start<a.frames();){
                control.check();int n=Math.min(block,a.frames()-start);
                System.arraycopy(a.pcm(),start*ch,pcm,0,n*ch);
                int len=encode(h,pcm,n,ch,bytes);
                if(len<0||len>bytes.length)throw new IOException("LAME encode failed: "+len);
                out.write(bytes,0,len);start+=n;
            }
            control.check();int len=flush(h,bytes);
            if(len<0||len>bytes.length)throw new IOException("LAME flush failed: "+len);
            out.write(bytes,0,len);
        }finally{close(h);}
        if(file.length()==0)throw new IOException("Empty LAME output");
    }
}
