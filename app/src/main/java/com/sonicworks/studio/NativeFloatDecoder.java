package com.sonicworks.studio;
import java.io.*;
/** Independent native float decoder for our generated AAC/MP3 files. No normalization/clamping. */
final class NativeFloatDecoder {
    private static final boolean LOADED;
    static {
        boolean ok=false;
        try{System.loadLibrary("studio_float_decoder");ok=true;}catch(LinkageError|SecurityException e){}
        LOADED=ok;
    }
    static boolean available(){return LOADED;}
    private static native long open(String path,int rate,int ch);
    private static native int read(long h,float[] samples);
    private static native void close(long h);
    record Result(CodecMetrics.Result metrics,CodecAlignment.Result aligned){}
    static Result decode(File file,AudioEngine.Audio a,StreamingCodecCheck.Control control)throws IOException{
        if(!LOADED)throw new IOException("Independent native float decoder unavailable");
        long h=open(file.getAbsolutePath(),a.rate(),a.channels());
        if(h==0)throw new IOException("Independent decoder could not open generated file");
        try{
            CodecMetrics meter=new CodecMetrics(a.rate(),a.channels());
            CodecAlignment alignment=new CodecAlignment(a);
            float[] chunk=new float[16384];long frames=0;
            while(true){
                control.check();int n=read(h,chunk);
                if(n<0)throw new IOException("Independent decode failed: "+n);
                if(n==0)break;
                frames+=n;
                if(frames>a.frames()+8192L)throw new IOException("Unexpected independent decoded duration");
                for(int i=0;i<n*a.channels();i++){meter.put(chunk[i]);alignment.put(chunk[i]);}
            }
            if(frames==0||Math.abs(frames-a.frames())>8192||frames<a.frames()*.90)
                throw new IOException("Independent decoded duration mismatch");
            return new Result(meter.finish(),alignment.finish());
        }finally{close(h);}
    }
}
