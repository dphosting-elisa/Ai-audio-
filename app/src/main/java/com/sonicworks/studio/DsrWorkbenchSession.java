package com.sonicworks.studio;

import com.sonicworks.studio.dsr.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Isolated, file-backed research workflow. No changes to any DSP or Studio render.
 * All candidates are unmatched until the two-entry audition plan is verified.
 */
final class DsrWorkbenchSession implements AutoCloseable {
    static final int MAX_FRAMES=15_000_000,MIN_SECONDS=3;
    static final long MAX_WAV=6L*MAX_FRAMES+16L*1024*1024,RESERVE=64L*1024*1024;
    enum Profile {
        E("E — Reconstruction only","Original → E"),
        D("D — Dehiss only","Original → D (historical DSR01 dehiss)"),
        C("C — Expressive Clean","Original → E → historical DSR01 dehiss"),
        G("G — Noise Fingerprint","Original → E → G (pre-delivery)"),
        H("H — Musical Protection","Original → E, E → G, H protects E − G (pre-delivery)");
        final String title,route;Profile(String title,String route){this.title=title;this.route=route;}
    }
    record Wav(int rate,int channels,int bits,int frames,long offset){}
    record Pair(Profile profile,DsrAuditionMatch.Plan plan,String dependencies,long elapsedMs){}
    record Export(Path path,String wavSha,String pcmSha,long bytes,int frames,double lufs,double peakDb,double maxError){}
    interface Progress{void update(String text);}
    final Path root,originalWav;
    final String wavSha;
    final Wav wav;
    final DsrGhResearchSession.Input original;
    private final Dsr01ResearchSession first;
    private DsrGhResearchSession later;
    private DsrGhResearchSession.Input e,g;
    private Pair current;
    private boolean closed;

    private DsrWorkbenchSession(Path root,Path originalWav,String wavSha,Wav wav,DsrGhResearchSession.Input original,Dsr01ResearchSession first){
        this.root=root;this.originalWav=originalWav;this.wavSha=wavSha;this.wav=wav;this.original=original;this.first=first;
    }
    static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");}
    static void require(boolean value,String message)throws IOException{if(!value)throw new IOException(message);}
    static String hex(byte[] b){StringBuilder s=new StringBuilder(64);char[] x="0123456789abcdef".toCharArray();for(byte v:b)s.append(x[(v>>>4)&15]).append(x[v&15]);return s.toString();}
    static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    static String hash(InputStream in,long max)throws IOException{
        byte[] b=new byte[65536];long count=0;MessageDigest d=digest();
        for(int n;(n=in.read(b))!=-1;){check();count+=n;require(count<=max,"File exceeds research size limit");d.update(b,0,n);}
        return hex(d.digest());
    }
    static String hash(Path path)throws IOException{try(InputStream in=Files.newInputStream(path)){return hash(in,Files.size(path));}}
    static void copy(InputStream in,OutputStream out,long max)throws IOException{
        byte[] b=new byte[65536];long count=0;for(int n;(n=in.read(b))!=-1;){check();count+=n;require(count<=max,"File exceeds expected size");out.write(b,0,n);}
    }
    static void remove(Path path)throws IOException{
        if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS))return;
        try(var all=Files.walk(path)){for(Path p:all.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(p);}
    }
    private static long u32(RandomAccessFile f)throws IOException{return Integer.toUnsignedLong(Integer.reverseBytes(f.readInt()));}
    private static int u16(RandomAccessFile f)throws IOException{return Short.toUnsignedInt(Short.reverseBytes(f.readShort()));}
    private static String id(RandomAccessFile f)throws IOException{byte[] b=new byte[4];f.readFully(b);return new String(b,java.nio.charset.StandardCharsets.US_ASCII);}
    static Wav parse(Path path)throws IOException{
        try(RandomAccessFile f=new RandomAccessFile(path.toFile(),"r")){
            long size=f.length();require(size>=44&&size<=MAX_WAV,"Unsupported WAV size");
            require(id(f).equals("RIFF")&&u32(f)==size-8&&id(f).equals("WAVE"),"Expected complete RIFF/WAVE");
            int rate=0,bits=0,align=0;long offset=-1,data=-1;boolean fmt=false;
            while(f.getFilePointer()<size){check();require(size-f.getFilePointer()>=8,"Incomplete WAV chunk");
                String key=id(f);long n=u32(f),start=f.getFilePointer(),end=start+n+(n&1);require(end<=size,"Truncated WAV");
                if(key.equals("fmt ")){
                    require(!fmt&&n>=16,"Duplicate or invalid format");fmt=true;
                    int tag=u16(f),ch=u16(f);long hz=u32(f),byteRate=u32(f);align=u16(f);bits=u16(f);
                    require(ch==2&&(hz==44100||hz==48000||hz==96000)&&(bits==16||bits==24)&&align==2*(bits/8)&&byteRate==hz*align,"Use stereo PCM16/PCM24 WAV at 44.1, 48 or 96 kHz");rate=(int)hz;
                    if(tag==0xfffe){
                        require(n>=40,"Invalid extensible PCM");int extra=u16(f),valid=u16(f);long mask=u32(f);byte[] guid=new byte[16];f.readFully(guid);
                        byte[] pcm={1,0,0,0,0,0,16,0,(byte)128,0,0,(byte)170,0,56,(byte)155,113};
                        require(extra>=22&&18L+extra<=n&&valid==bits&&(mask==0||mask==3)&&Arrays.equals(guid,pcm),"Unsupported extensible PCM");
                    }else require(tag==1,"Expected integer PCM");
                }else if(key.equals("data")){require(offset<0,"Duplicate data chunk");offset=start;data=n;}
                f.seek(end);
            }
            require(fmt&&offset>=0&&data%align==0,"Incomplete input frames");long frames=data/align;
            require(frames>=MIN_SECONDS*(long)rate&&frames<=MAX_FRAMES,"Research limit: at least 3 seconds, at most 15 million stereo frames");
            return new Wav(rate,2,bits,(int)frames,offset);
        }
    }
    static int sample(byte[] bytes,int j,int bits){int v=(bytes[j]&255)|((bytes[j+1]&255)<<8);return bits==16?(short)v:v|(bytes[j+2]<<16);}
    static DsrWorkbenchSession open(InputStream input,Path cache,Progress progress)throws IOException{
        // Android app-private storage: avoid Files.getFileStore() mount-table access. Zero is fail-closed.
        require(cache.toFile().getUsableSpace()>MAX_WAV+RESERVE,"Insufficient private scratch for research import");
        Path root=Files.createTempDirectory(cache,"dsr-workbench-private-");boolean ok=false;
        try{
            Path wavFile=root.resolve("source.wav"),raw=root.resolve("source.f32");
            progress.update("Importing read-only WAV snapshot");
            try(OutputStream out=Files.newOutputStream(wavFile,StandardOpenOption.CREATE_NEW)){copy(input,out,MAX_WAV);}
            String sha=hash(wavFile);Wav w=parse(wavFile);
            require(root.toFile().getUsableSpace()>14L*w.frames+RESERVE,"Insufficient scratch for source and one audition");
            byte[] in=new byte[8192*6],out=new byte[8192*8];ByteBuffer b=ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
            try(RandomAccessFile f=new RandomAccessFile(wavFile.toFile(),"r");OutputStream o=new BufferedOutputStream(Files.newOutputStream(raw,StandardOpenOption.CREATE_NEW))){
                f.seek(w.offset);int sampleBytes=w.bits/8;
                for(int a=0;a<w.frames;){check();int n=Math.min(8192,w.frames-a);f.readFully(in,0,n*2*sampleBytes);b.clear();for(int j=0;j<2*n;j++)b.putFloat(sample(in,j*sampleBytes,w.bits)/(w.bits==16?32768f:8388608f));o.write(out,0,n*8);a+=n;}
            }
            require(sha.equals(hash(wavFile)),"WAV snapshot changed");
            var source=DsrGhResearchSession.inspect(raw,w.rate);require(source.frames()==w.frames,"Decode frame count");
            var first=new Dsr01ResearchSession(raw,w.rate,root);require(first.sourceSha256().equals(source.sha256()),"Decoded snapshot identity");
            DsrWorkbenchSession session=new DsrWorkbenchSession(root,wavFile,sha,w,source,first);ok=true;return session;
        }finally{if(!ok)remove(root);}
    }
    void verifySource()throws IOException{require(!closed&&wavSha.equals(hash(originalWav))&&original.equals(DsrGhResearchSession.inspect(original.file(),original.rate())),"Original snapshot changed");}
    private DsrGhResearchSession.Input stage(Dsr01ResearchSession.Mode mode)throws IOException{
        var r=first.render(mode);var input=DsrGhResearchSession.inspect(r.rawFloat32(),r.rate());
        require(input.sha256().equals(r.sha256()),"DSR01 candidate identity");return input;
    }
    private DsrGhResearchSession.Input reconstruction(Progress p)throws IOException{
        if(e==null){p.update("Preparing E • reconstruction");e=stage(Dsr01ResearchSession.Mode.E_RECONSTRUCTION);}
        return e;
    }
    private DsrGhResearchSession.Input fingerprint(Progress p)throws IOException{
        var base=reconstruction(p);if(later==null)later=new DsrGhResearchSession(base,root);
        if(g==null){p.update("Preparing G • noise fingerprint");g=later.fingerprint().raw();}
        return g;
    }
    Pair prepare(Profile profile,Progress p)throws IOException{
        verifySource();long start=System.nanoTime();DsrGhResearchSession.Input result;String dependency="";
        switch(profile){
            case E: result=reconstruction(p);break;
            case D:p.update("Preparing D • historical dehiss");result=stage(Dsr01ResearchSession.Mode.D_DEHISS);break;
            case C:reconstruction(p);p.update("Preparing C • reconstruction and historical dehiss");result=stage(Dsr01ResearchSession.Mode.C_EXPRESSIVE_CLEAN);dependency="E="+e.sha256();break;
            case G:result=fingerprint(p);dependency="E="+e.sha256();break;
            case H:var aligned=fingerprint(p);p.update("Preparing H • residual protection");result=later.protect(aligned).raw();dependency="E="+e.sha256()+"\nG="+aligned.sha256()+"\nH.alignment=same E-derived raw G; no delivery gain";break;
            default:throw new IOException("Missing research profile");
        }
        p.update("Matching loudness and independently checking peaks");
        var plan=DsrAuditionMatch.prepare(List.of(new DsrAuditionMatch.Named("Original",original),new DsrAuditionMatch.Named(profile.title,result)));
        verifySource();check();current=new Pair(profile,plan,dependency,(System.nanoTime()-start)/1_000_000);return current;
    }
    static void header(DataOutputStream o,int frames,int rate,int bits)throws IOException{
        int bytes=frames*2*(bits/8);o.writeBytes("RIFF");o.writeInt(Integer.reverseBytes(bytes+36));o.writeBytes("WAVEfmt ");o.writeInt(Integer.reverseBytes(16));o.writeShort(Short.reverseBytes((short)1));o.writeShort(Short.reverseBytes((short)2));o.writeInt(Integer.reverseBytes(rate));o.writeInt(Integer.reverseBytes(rate*2*(bits/8)));o.writeShort(Short.reverseBytes((short)(2*(bits/8))));o.writeShort(Short.reverseBytes((short)bits));o.writeBytes("data");o.writeInt(Integer.reverseBytes(bytes));
    }
    static void synthetic(Path path)throws IOException{
        int fs=48000,n=fs*4+17;Random rng=new Random(7393);
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(path,StandardOpenOption.CREATE_NEW)))){
            header(out,n,fs,16);
            for(int i=0;i<n;i++){if((i&8191)==0)check();double env=.1+.9*Math.pow(.5+.5*Math.sin(2*Math.PI*.47*i/fs),2);
                for(int c=0;c<2;c++){double y=env*(.16*Math.sin(2*Math.PI*(207+c*38)*i/fs)+.052*Math.sin(2*Math.PI*(6217+c*1001)*i/fs))+.015*(rng.nextDouble()-.5);out.writeShort(Short.reverseBytes((short)Math.round(y*32768)));}
            }
        }
    }
    private static int quant(float sample)throws IOException{
        require(Float.isFinite(sample)&&sample>=-1&&sample<1,"Matched sample exceeds PCM range");long v=(long)Math.rint(sample*8388608.0);require(v>=-8388608&&v<=8388607,"PCM24 rounding exceeded range");return (int)v;
    }
    Export export24(Pair pair)throws IOException{
        require(pair!=null&&pair==current,"Prepare current comparison first");verifySource();
        var entry=pair.plan.entries().get(1);var in=entry.candidate().input();require(in.equals(DsrGhResearchSession.inspect(in.file(),in.rate())),"Candidate changed");
        require(root.toFile().getUsableSpace()>6L*in.frames()+RESERVE,"Insufficient export scratch");
        Path out=root.resolve("export-"+UUID.randomUUID()+".wav");boolean done=false;double gain=Math.pow(10,entry.gainDb()/20);
        try{
            byte[] rb=new byte[8192*8],wb=new byte[8192*6];ByteBuffer b=ByteBuffer.wrap(rb).order(ByteOrder.LITTLE_ENDIAN);
            try(DataInputStream src=new DataInputStream(new BufferedInputStream(Files.newInputStream(in.file())));DataOutputStream dst=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(out,StandardOpenOption.CREATE_NEW)))){
                header(dst,in.frames(),in.rate(),24);
                for(int pos=0;pos<in.frames();){check();int n=Math.min(8192,in.frames()-pos);src.readFully(rb,0,n*8);b.clear();for(int j=0;j<2*n;j++){int q=quant((float)(b.getFloat()*gain));wb[j*3]=(byte)q;wb[j*3+1]=(byte)(q>>>8);wb[j*3+2]=(byte)(q>>>16);}dst.write(wb,0,n*6);pos+=n;}
                require(src.read()==-1,"Candidate length changed");
            }
            Wav parsed=parse(out);require(parsed.rate==in.rate()&&parsed.frames==in.frames()&&parsed.bits==24&&parsed.offset==44,"Export WAV layout");
            DeliveryMeter meter=new DeliveryMeter(in.rate(),2);MessageDigest pcm=digest();double maxError=0;
            try(DataInputStream src=new DataInputStream(new BufferedInputStream(Files.newInputStream(in.file())));RandomAccessFile read=new RandomAccessFile(out.toFile(),"r")){
                read.seek(parsed.offset);
                for(int pos=0;pos<in.frames();){check();int n=Math.min(8192,in.frames()-pos);src.readFully(rb,0,n*8);read.readFully(wb,0,n*6);pcm.update(wb,0,n*6);b.clear();
                    for(int j=0;j<2*n;j++){float x=(float)(b.getFloat()*gain);int q=sample(wb,j*3,24);require(q==quant(x),"PCM24 readback differs");maxError=Math.max(maxError,Math.abs(x-q/8388608.0));meter.put(q);}pos+=n;}
                require(src.read()==-1&&read.read()==-1,"Export readback length");
            }
            var m=meter.finish();require(maxError<=.5/8388608.0+1e-15&&Math.abs(m.lufs()-entry.after().lufs())<=.05&&Math.abs(m.truePeakDb()-entry.after().peakDbtpEstimate())<=.01&&m.truePeakDb()<=-1.0,"WAV delivery verification failed");
            require(in.equals(DsrGhResearchSession.inspect(in.file(),in.rate())),"Candidate changed during export");verifySource();String sha=hash(out);done=true;return new Export(out,sha,hex(pcm.digest()),Files.size(out),parsed.frames,m.lufs(),m.truePeakDb(),maxError);
        }finally{if(!done)Files.deleteIfExists(out);}
    }
    @Override public void close()throws IOException{
        if(closed)return;IOException err=null;
        try{if(later!=null)later.close();}catch(IOException e){err=e;}
        try{first.close();}catch(IOException e){if(err==null)err=e;else err.addSuppressed(e);}
        try{remove(root);}catch(IOException e){if(err==null)err=e;else err.addSuppressed(e);}
        closed=true;current=null;if(err!=null)throw err;
    }
}
