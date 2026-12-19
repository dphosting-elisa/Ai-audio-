package com.sonicworks.studio.acr;

import com.sonicworks.studio.AudioEngine;
import com.sonicworks.studio.AudioEngine.Audio;
import com.sonicworks.studio.AudioEngine.Edit;
import com.sonicworks.studio.AudioEngine.Result;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Desktop-only placement experiment. No production entry point and no DSP changes. */
public final class AcrMasterOrder {
    static final int RATE=48000, CH=2;
    static final String MASTER="Integrated Auto Studio";
    static final double STRENGTH=.8,TARGET=-14,CEILING=-1;
    static void log(String s){System.out.println(s);System.out.flush();}
    static void require(boolean ok,String s)throws IOException{if(!ok)throw new IOException(s);}
    static final class F32 implements AcrReference.Store {
        final Audio audio;
        F32(Audio audio){this.audio=audio;}
        public int frames(){return audio.frames();}
        public void read(int start,double[] out,int count){
            for(int i=0;i<count*CH;i++)out[i]=audio.pcm()[start*CH+i];
        }
        public void write(int start,double[] in,int count){throw new UnsupportedOperationException();}
    }
    static final class F64 implements AcrReference.Store {
        final double[] samples;
        F64(int frames){samples=new double[Math.multiplyExact(frames,CH)];}
        public int frames(){return samples.length/CH;}
        public void read(int start,double[] out,int count){System.arraycopy(samples,start*CH,out,0,count*CH);}
        public void write(int start,double[] in,int count){System.arraycopy(in,0,samples,start*CH,count*CH);}
        Audio toStudio()throws IOException{
            float[] out=new float[samples.length];
            for(int i=0;i<out.length;i++){out[i]=(float)samples[i];require(Float.isFinite(out[i]),"Invalid float boundary");}
            return new Audio(out,RATE,CH);
        }
    }
    static final class Scaled implements AcrReference.Store {
        final AcrReference.Store source;final double gain;
        Scaled(AcrReference.Store source,double db){this.source=source;gain=Math.pow(10,db/20);}
        public int frames(){return source.frames();}
        public void read(int start,double[] out,int count)throws IOException{
            source.read(start,out,count);for(int i=0;i<count*CH;i++)out[i]*=gain;
        }
        public void write(int start,double[] in,int count){throw new UnsupportedOperationException();}
    }
    static String sha(AcrReference.Store a,boolean f32)throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");
        ByteBuffer b=ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN);
        double[] buffer=new double[2*4096];
        int size=f32?4:8;
        for(int n=0;n<a.frames();n+=4096){
            int frames=Math.min(4096,a.frames()-n);a.read(n,buffer,frames);
            for(int i=0;i<2*frames;i++){
                double x=buffer[i];require(Double.isFinite(x),"Nonfinite sample");
                if(b.remaining()<size){d.update(b.array(),0,b.position());b.clear();}
                if(f32)b.putFloat((float)x);else b.putDouble(x);
            }
        }
        d.update(b.array(),0,b.position());return HexFormat.of().formatHex(d.digest());
    }
    static Audio master(Audio a,String label,Path directory)throws Exception{
        String input=sha(new F32(a),true);long t=System.nanoTime();
        Edit e=new Edit(0,a.frames(),0,0,0,0,0,STRENGTH,TARGET,CEILING,MASTER);
        Result r=AudioEngine.render(a,e);
        require(input.equals(sha(new F32(a),true)),"Input mutation at "+label);
        require(r.audio().rate()==RATE&&r.audio().channels()==CH&&r.audio().frames()==a.frames(),"Format changed at "+label);
        String output=sha(new F32(r.audio()),true);
        Files.writeString(directory.resolve(label+".report.txt"),r.report(),StandardOpenOption.CREATE_NEW);
        log("master="+label+" elapsedMs="+(System.nanoTime()-t)/1000000+" outputF32="+output+" lufs="+r.after().lufs()+" estimatedPeak="+r.after().estimatedPeak()+" clips="+r.after().clips());
        for(String line:r.report().split("\n"))
            if(line.startsWith("Integrated restoration:")||line.startsWith("Integrated final verification:")||line.startsWith("Integrated restoration re-verification:")||line.contains("corrective stages"))log(label+": "+line);
        return r.audio();
    }
    static F64[] pair(Audio a,String label)throws Exception{
        F32 input=new F32(a);String original=sha(input,true);long t=System.nanoTime();
        F64 i=new F64(a.frames()),k=new F64(a.frames());
        AcrReference.Result r=AcrReference.renderPair(input,i,k);
        require(original.equals(sha(input,true)),"Input mutated by ACR");
        log("acr="+label+" elapsedMs="+(System.nanoTime()-t)/1000000+" "+r);
        log("acr="+label+" I_f64="+sha(i,false)+" K_f64="+sha(k,false));
        return new F64[]{i,k};
    }
    record Candidate(String id,AcrReference.Store audio,double lufs,double peak,String sha){}
    static Candidate measure(String id,AcrReference.Store audio)throws Exception{
        double l=AcrReference.loudness(audio),p=AcrReference.peak(audio);
        require(Double.isFinite(l)&&Double.isFinite(p),"Invalid measurement "+id);
        return new Candidate(id,audio,l,p,sha(audio,audio instanceof F32));
    }
    static void residual(Candidate a,Candidate b,double target)throws Exception{
        Scaled x=new Scaled(a.audio,target-a.lufs),y=new Scaled(b.audio,target-b.lufs);
        double[] ax=new double[8192],by=new double[8192];double ss=0,max=0;
        for(int n=0;n<x.frames();n+=4096){int count=Math.min(4096,x.frames()-n);x.read(n,ax,count);y.read(n,by,count);
            for(int j=0;j<count*2;j++){double z=ax[j]-by[j];ss+=z*z;max=Math.max(max,Math.abs(z));}}
        log(String.format(Locale.ROOT,"delta=%s:%s matchedRms=%.12g matchedMax=%.12g",a.id,b.id,Math.sqrt(ss/(x.frames()*2.0)),max));
    }
    // Final comparison only: do not feed audition gain or quantised samples into either DSP.
    static double audit(List<Candidate> candidates)throws Exception{
        double target=Double.POSITIVE_INFINITY;
        for(Candidate c:candidates)target=Math.min(target,c.lufs-Math.max(0,c.peak+1.02));
        log("auditionTarget="+target);
        for(Candidate c:candidates){
            double gain=target-c.lufs;Scaled a=new Scaled(c.audio,gain);
            double l=AcrReference.loudness(a),p=AcrReference.peak(a);
            require(Math.abs(l-target)<=.02&&p<=-.99&&gain<=1e-8,"Audition matching/headroom failed "+c.id);
            log(String.format(Locale.ROOT,"candidate=%s storage=%s nativeLufs=%.9f nativePeak=%.9f auditionGain=%.9f matchedLufs=%.9f matchedPeak=%.9f sha256=%s",c.id,c.audio instanceof F32?"f32":"f64",c.lufs,c.peak,gain,l,p,c.sha));
        }
        for(int i=0;i<candidates.size();i++)for(int j=i+1;j<candidates.size();j++)residual(candidates.get(i),candidates.get(j),target);
        return target;
    }
    static Audio synth(){
        int frames=RATE*12+137;float[] a=new float[2*frames];Random r=new Random(0xAC2121);
        for(int n=0;n<frames;n++){double t=n/(double)RATE, pos=t%4;
            double env=pos<2.6?Math.min(1,Math.min(pos,2.6-pos)*40):0;
            for(int c=0;c<2;c++)a[2*n+c]=(float)(env*(.14*Math.sin(2*Math.PI*120*t)+.11*Math.sin(2*Math.PI*(440+2*c)*t)+.03*Math.sin(2*Math.PI*3000*t))+.0015*(r.nextDouble()*2-1));}
        return new Audio(a,RATE,CH);
    }
    // Optional blinded listening extract after FULL source processing. Common gain was
    // established on all complete candidates, not on the excerpt. 24-bit conversion is
    // delivery only and never used for validation or processing.
    static void audition(List<Candidate> candidates,double target,Path dir,int start,int seconds)throws Exception{
        int frames=Math.multiplyExact(seconds,RATE);require(start>=0&&frames>0&&start+frames<=candidates.get(0).audio.frames(),"Invalid excerpt");
        ArrayList<Candidate> blind=new ArrayList<>(candidates);Collections.shuffle(blind,new SecureRandom());
        StringBuilder map=new StringBuilder("Private decoding key; reveal only after listening.\n");
        double[] buffer=new double[frames*CH];
        for(int i=0;i<blind.size();i++){
            Candidate c=blind.get(i);String letter=String.valueOf((char)('A'+i));
            new Scaled(c.audio,target-c.lufs).read(start,buffer,frames);
            // Separate delivery fade (10 ms only) to avoid excerpt-cut clicks.
            float[] out=new float[buffer.length];
            for(int n=0;n<frames;n++){double env=Math.min(1,Math.min(n,frames-1-n)/480.0);
                for(int ch=0;ch<CH;ch++)out[2*n+ch]=(float)(buffer[2*n+ch]*env);}
            Path dest=dir.resolve("Audition_"+letter+".wav");
            try(OutputStream os=new BufferedOutputStream(Files.newOutputStream(dest,StandardOpenOption.CREATE_NEW))){
                AudioEngine.writeWav(os,new Audio(out,RATE,CH),24,1,false);
            }
            map.append(letter).append('=').append(c.id).append('\n');
        }
        Files.writeString(dir.resolve("private-decoding-key.txt"),map,StandardOpenOption.CREATE_NEW);
        log("auditionExcerptStartFrame="+start+" auditionExcerptFrames="+frames+" candidates="+blind.size());
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=2&&args.length!=4)throw new IllegalArgumentException("SYNTH|input.wav NEW_OUT_DIR [excerptStartSeconds excerptSeconds]");
        Path dir=Path.of(args[1]);Files.createDirectory(dir);
        Audio original=args[0].equals("SYNTH")?synth():AudioEngine.readWav(Path.of(args[0]).toFile());
        require(original.rate()==RATE&&original.channels()==CH&&original.frames()>=2*RATE,"48 kHz stereo, >=2 sec required");
        String fingerprint=sha(new F32(original),true);
        log("schema=acr-master-order-v1 frames="+original.frames()+" rate="+RATE+" channels="+CH+" sourceF32="+fingerprint+" masterMode="+MASTER+" strength="+STRENGTH+" target="+TARGET+" ceiling="+CEILING+" explicitDehiss=false");
        // M is the actual Integrated Auto Studio, including its existing restoration checks.
        Audio m=master(original,"M",dir);
        F64[] before=pair(original,"A");
        Audio im=master(before[0].toStudio(),"I_M",dir),km=master(before[1].toStudio(),"K_M",dir);
        // No conversion of ACR final outputs to float: compare their actual Float64 values.
        F64[] after=pair(m,"M_A");
        List<Candidate> candidates=List.of(measure("M",new F32(m)),measure("I_M",new F32(im)),measure("K_M",new F32(km)),measure("M_I",after[0]),measure("M_K",after[1]));
        double target=audit(candidates);
        if(args.length==4)audition(candidates,target,dir,Math.multiplyExact(Integer.parseInt(args[2]),RATE),Integer.parseInt(args[3]));
        require(fingerprint.equals(sha(new F32(original),true)),"Original changed");
        log("sourceUnchanged=true\nproductionApproved=false\nresearchRun=COMPLETE");
    }
}
