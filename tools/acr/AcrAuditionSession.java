package com.sonicworks.studio.acr;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Research-only, read-only audition of a completed paired ACR render. */
public final class AcrAuditionSession implements AutoCloseable {
    public static final int RATE=48000, CHANNELS=2, MAX_READ=4096;
    public static final double LOUDNESS_TOLERANCE_LU=.05, PEAK_LIMIT_DB=-1.01;
    public enum Variant { ORIGINAL, VALVE_I, HYBRID_K }
    public record Measurements(double originalLufs,double valveLufs,double tapeLufs,
                               double originalPeakDb,double valvePeakDb,double tapePeakDb) {}
    private static final class Pcm implements AcrReference.Store,AutoCloseable {
        final RandomAccessFile file; final int frames; final double gain;
        final byte[] bytes=new byte[48000*16];
        Pcm(Path path,int frames,double gain)throws IOException {
            this.frames=frames;this.gain=gain;file=new RandomAccessFile(path.toFile(),"r");
            if(file.length()!=16L*frames){file.close();throw new IOException("Length mismatch");}
        }
        public int frames(){return frames;}
        public void read(int frame,double[] out,int count)throws IOException {
            if(frame<0||count<0||(long)frame+count>frames||out.length<2L*count)throw new IOException("PCM bounds");
            file.seek(16L*frame);int done=0;
            while(done<count){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Audition cancelled");
                int n=Math.min(48000,count-done);file.readFully(bytes,0,n*16);
                ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
                for(int j=0;j<2*n;j++){double x=b.getDouble()*gain;if(!Double.isFinite(x))throw new IOException("Nonfinite PCM");out[2*done+j]=x;}
                done+=n;
            }
        }
        public void write(int a,double[] b,int n)throws IOException{throw new IOException("Audition store is read-only");}
        public void close()throws IOException{file.close();}
    }
    private final Pcm[] pcm;private final int frames;private final double commonDb;
    private final Measurements measurements;private boolean closed;
    private final double[] buffer=new double[MAX_READ*2];
    private Variant[] slots=Variant.values();private boolean blind;
    private AcrAuditionSession(Pcm[] pcm,int frames,double commonDb,Measurements m){this.pcm=pcm;this.frames=frames;this.commonDb=commonDb;measurements=m;}
    private static String sha(Path p)throws IOException {
        try{MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];
            try(InputStream in=Files.newInputStream(p)){for(int n;(n=in.read(b))!=-1;){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Hash cancelled");md.update(b,0,n);}}
            StringBuilder s=new StringBuilder();for(byte x:md.digest())s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();
        }catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    private static void require(boolean b,String message)throws IOException{if(!b)throw new IOException(message);}
    private static double metric(Properties p,String key)throws IOException{
        try{double d=Double.parseDouble(p.getProperty(key));require(Double.isFinite(d),"Nonfinite metric: "+key);return d;}
        catch(NullPointerException|NumberFormatException e){throw new IOException("Missing/invalid metric: "+key,e);}
    }
    private static void identity(Path path,String expected,int frames)throws IOException{
        require(expected!=null&&expected.matches("[a-fA-F0-9]{64}"),"Invalid expected SHA-256");
        require(Files.isRegularFile(path)&&Files.size(path)==16L*frames,"Wrong PCM size/type");
        require(sha(path).equalsIgnoreCase(expected),"PCM identity mismatch: "+path.getFileName());
    }
    /** Expected hashes come from independently verified captures, not from the receipt alone.
     * Call on a worker thread. The caller owns a private, immutable scratch directory. */
    public static AcrAuditionSession open(Path source,Path run,int frames,String sourceSha,String valveSha,String tapeSha)throws IOException{
        require(frames>=19200&&frames<=RATE*1800,"Unsupported duration");
        Properties p=new Properties();try(InputStream in=Files.newInputStream(run.resolve("COMPLETE.properties"))){p.load(in);}
        require("48000".equals(p.getProperty("rate"))&&"2".equals(p.getProperty("channels"))&&Integer.toString(frames).equals(p.getProperty("frames")),"Unsupported capture metadata");
        Path[] paths={source,run.resolve("valve.f64"),run.resolve("tape.f64")};String[] hashes={sourceSha,valveSha,tapeSha};String[] keys={"sourceSha256","valveSha256","tapeSha256"};
        for(int j=0;j<3;j++){require(hashes[j]!=null&&hashes[j].equalsIgnoreCase(p.getProperty(keys[j])),"Receipt identity mismatch");identity(paths[j],hashes[j],frames);for(int k=0;k<j;k++)require(!Files.isSameFile(paths[j],paths[k]),"Aliased PCM files");}
        double shift=metric(p,"commonGainDb"),refPeak=metric(p,"referencePeakDb"),iPeak=metric(p,"valveMatchedPeakDb"),kPeak=metric(p,"tapeMatchedPeakDb");
        require(shift<=0&&Math.abs(shift-Math.min(0,PEAK_LIMIT_DB-Math.max(refPeak,Math.max(iPeak,kPeak))))<=1e-9,"Invalid common headroom gain");
        double common=Math.pow(10,shift/20);require(common>0&&common<=1,"Invalid common playback factor");
        Pcm[] stores=new Pcm[3];boolean ok=false;
        try{
            for(int j=0;j<3;j++)stores[j]=new Pcm(paths[j],frames,j==0?common:1);
            double[] l=new double[3],peak=new double[3];double[] samples=new double[MAX_READ*2];
            for(int j=0;j<3;j++){
                l[j]=AcrReference.loudness(stores[j]);peak[j]=AcrReference.peak(stores[j]);
                require(Double.isFinite(l[j])&&Double.isFinite(peak[j]),"Nonfinite audition measurement");
                require(peak[j]<=PEAK_LIMIT_DB+1e-8,"Reference peak estimate exceeds audition ceiling");
                double expectedPeak=(j==0?refPeak:j==1?iPeak:kPeak)+shift;
                require(Math.abs(peak[j]-expectedPeak)<=1e-8,"Receipt peak does not match capture");
                for(int a=0;a<frames;a+=MAX_READ){int n=Math.min(MAX_READ,frames-a);stores[j].read(a,samples,n);for(int t=0;t<2*n;t++)require(Math.abs(samples[t])<=1,"Playback would clip");}
                identity(paths[j],hashes[j],frames);
            }
            require(Math.max(l[0],Math.max(l[1],l[2]))-Math.min(l[0],Math.min(l[1],l[2]))<=LOUDNESS_TOLERANCE_LU,"Audition loudness mismatch; no automatic correction");
            AcrAuditionSession session=new AcrAuditionSession(stores,frames,shift,new Measurements(l[0],l[1],l[2],peak[0],peak[1],peak[2]));ok=true;return session;
        }finally{if(!ok)for(Pcm s:stores)if(s!=null)try{s.close();}catch(IOException ignored){}}
    }
    private void ready(){if(closed)throw new IllegalStateException("Closed audition session");}
    public int frames(){return frames;}
    public synchronized boolean isBlind(){ready();return blind;}
    /** No per-track metrics or profile names while blind. */
    public synchronized Measurements measurements(){ready();if(blind)throw new IllegalStateException("Blind audition active");return measurements;}
    public synchronized double commonGainDb(){ready();if(blind)throw new IllegalStateException("Blind audition active");return commonDb;}
    public synchronized void beginBlind(Random random){ready();if(blind)throw new IllegalStateException("Already blind");List<Variant> v=new ArrayList<>(Arrays.asList(Variant.values()));Collections.shuffle(v,Objects.requireNonNull(random));slots=v.toArray(new Variant[0]);blind=true;}
    public synchronized String label(int slot){ready();Objects.checkIndex(slot,3);return blind?""+(char)('A'+slot):slots[slot].name();}
    /** Reveal only after listening; preserve the actual mapping until explicit reset. */
    public synchronized void reveal(){ready();blind=false;}
    public synchronized void resetOrder(){ready();if(blind)throw new IllegalStateException("Reveal first");slots=Variant.values();}
    /** Stateless sample-frame addressing: no independent track cursors and no alignment correction.
     * The playback adapter owns one audible cursor; do not equate queued writes with audible position. */
    public synchronized int read(int slot,int frame,float[] out,int requested)throws IOException{
        ready();Objects.checkIndex(slot,3);if(frame<0||frame>frames||requested<0||requested>MAX_READ||out.length<2L*requested)throw new IllegalArgumentException("Read bounds");
        int n=Math.min(requested,frames-frame);pcm[slots[slot].ordinal()].read(frame,buffer,n);
        for(int j=0;j<2*n;j++){if(Math.abs(buffer[j])>1)throw new IOException("Playback would clip");out[j]=(float)buffer[j];}return n;
    }
    public synchronized void close()throws IOException{if(closed)return;closed=true;IOException failure=null;for(Pcm s:pcm)try{s.close();}catch(IOException e){if(failure==null)failure=e;else failure.addSuppressed(e);}if(failure!=null)throw failure;}
}
