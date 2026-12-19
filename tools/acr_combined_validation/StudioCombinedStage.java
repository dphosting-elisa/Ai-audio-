package com.sonicworks.studio;

import com.sonicworks.studio.acr.AcrReference;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Locale;

/** Test-only bridge to the actual Studio engine. No production callers. */
public final class StudioCombinedStage {
    public static final double CEILING=-1;
    public record Admission(long frames,long samples,int budget,boolean permitted){}
    public record Receipt(String inputF32,String outputF32,double lufs,double estimatedPeak,double independentPeak,int clips,String restoration,String decisions){}
    public static Admission admission(int frames){
        long n=2L*frames;
        int budget=AudioEngine.importBudget(false);
        return new Admission(frames,n,budget,frames>0&&n<=budget&&n<=AudioEngine.MAX_SAMPLES);
    }
    public static void admit(int frames)throws IOException{
        AudioEngine.checkImport(2L*frames,48000,2,AudioEngine.importBudget(false));
    }
    static String hex(byte[] bytes){
        StringBuilder b=new StringBuilder(2*bytes.length);
        for(byte x:bytes){b.append(Character.forDigit((x&255)>>4,16));b.append(Character.forDigit(x&15,16));}
        return b.toString();
    }
    public static String floatSha(AudioEngine.Audio a)throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");
        ByteBuffer b=ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN);
        for(float x:a.pcm()){
            if(!Float.isFinite(x))throw new IOException("Nonfinite Studio sample");
            if(b.remaining()<4){d.update(b.array(),0,b.position());b.clear();}
            b.putInt(Float.floatToRawIntBits(x));
        }
        d.update(b.array(),0,b.position());return hex(d.digest());
    }
    static AudioEngine.Audio load(AcrReference.Store store)throws IOException{
        int frames=store.frames();admit(frames);
        AudioEngine.checkRender(2L*frames);
        float[] pcm=new float[Math.multiplyExact(2,frames)];
        double[] buf=new double[8192];
        for(int at=0;at<frames;at+=4096){
            AudioEngine.interrupt();int n=Math.min(4096,frames-at);store.read(at,buf,n);
            for(int j=0;j<2*n;j++){
                float x=(float)buf[j];
                if(!Float.isFinite(x)||Math.abs(x)>16)throw new IOException("Invalid Studio boundary sample");
                pcm[2*at+j]=x;
            }
        }
        return new AudioEngine.Audio(pcm,48000,2);
    }
    static void save(AudioEngine.Audio a,AcrReference.Store store)throws IOException{
        if(a.frames()!=store.frames()||a.channels()!=2||a.rate()!=48000)throw new IOException("Stage format changed");
        double[] buf=new double[8192];
        for(int at=0;at<a.frames();at+=4096){
            AudioEngine.interrupt();int n=Math.min(4096,a.frames()-at);
            for(int j=0;j<2*n;j++)buf[j]=a.pcm()[2*at+j]; // exact Float32 widening
            store.write(at,buf,n);
        }
    }
    /** The normal Studio renderer owns all audio mutation. Existing guards stay enabled. */
    public static Receipt master(AcrReference.Store input,AcrReference.Store output,Path report)throws Exception{
        var src=load(input);String before=floatSha(src);
        var edit=new AudioEngine.Edit(0,src.frames(),0,0,0,0,0,.8,-14,CEILING,"Integrated Auto Studio");
        var r=AudioEngine.render(src,edit);
        if(!before.equals(floatSha(src)))throw new IOException("Studio source mutated");
        var a=r.audio();
        double peak=ExportGuard.verify(a,CEILING);
        if(!Double.isFinite(peak)||r.after().clips()!=0||!Double.isFinite(r.after().lufs()))throw new IOException("Master integrity failure");
        String after=floatSha(a);save(a,output);
        Files.write(report,r.report().getBytes(java.nio.charset.StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
        String restoration="unknown";StringBuilder decisions=new StringBuilder();
        for(String line:r.report().split("\n")){
            if(line.startsWith("Integrated restoration:"))restoration=line;
            if(line.startsWith("Corrective stages accepted ")||line.startsWith("Arbitration selected ")||line.startsWith("Integrated restoration re-verification:"))decisions.append(line).append('\n');
        }
        return new Receipt(before,after,r.after().lufs(),r.after().estimatedPeak(),peak,r.after().clips(),restoration,decisions.toString());
    }
    /** Independent existing Studio peak estimator on a TEMPORARY Float32 projection.
     * This is a separate diagnostic and does not quantise or replace final Float64. */
    public static double independentFloatProjectionPeak(AcrReference.Store a)throws IOException{
        return ExportGuard.verify(load(a),CEILING);
    }
}
