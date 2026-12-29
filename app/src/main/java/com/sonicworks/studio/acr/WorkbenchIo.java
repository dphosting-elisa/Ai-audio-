package com.sonicworks.studio.acr;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Application boundary only: no signal processing other than exact integer decoding and explicit export quantisation. */
final class WorkbenchIo {
    static final int RATE=48000, MIN=19200, MAX=13198080, CHUNK=8192;
    static final long RESERVE=64L*1024*1024, MAX_WAV=6L*MAX+16L*1024*1024;
    static void check()throws InterruptedIOException {if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");}
    static void require(boolean ok,String why)throws IOException{if(!ok)throw new IOException(why);}
    static void remove(Path p)throws IOException{
        if(!Files.exists(p,LinkOption.NOFOLLOW_LINKS))return;
        try(var paths=Files.walk(p)){for(Path x:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.delete(x);}
    }
    private static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    private static String hex(byte[] a){StringBuilder b=new StringBuilder();for(byte x:a)b.append(String.format(Locale.ROOT,"%02x",x&255));return b.toString();}
    static String hash(InputStream in,long max)throws IOException{
        MessageDigest d=digest();byte[] b=new byte[65536];long total=0;
        for(int n;(n=in.read(b))!=-1;){check();total+=n;require(total<=max,"Input exceeded expected size");d.update(b,0,n);}
        return hex(d.digest());
    }
    static String hash(Path p)throws IOException{try(InputStream in=Files.newInputStream(p)){return hash(in,Files.size(p));}}
    static void copy(InputStream in,OutputStream out,long max)throws IOException{
        byte[] b=new byte[65536];long total=0;
        for(int n;(n=in.read(b))!=-1;){check();total+=n;require(total<=max,"WAV exceeds research size limit");out.write(b,0,n);}
    }
    static long u32(RandomAccessFile f)throws IOException{return Integer.toUnsignedLong(Integer.reverseBytes(f.readInt()));}
    static int u16(RandomAccessFile f)throws IOException{return Short.toUnsignedInt(Short.reverseBytes(f.readShort()));}
    static String id(RandomAccessFile f)throws IOException{byte[] b=new byte[4];f.readFully(b);return new String(b,java.nio.charset.StandardCharsets.US_ASCII);}
    record Wav(int frames,int bits,long offset){}
    static Wav parse(Path path)throws IOException{
        try(RandomAccessFile f=new RandomAccessFile(path.toFile(),"r")){
            long size=f.length();require(size>=44&&size<=MAX_WAV,"Unsupported WAV size");
            require(id(f).equals("RIFF")&&u32(f)==size-8&&id(f).equals("WAVE"),"Expected complete little-endian RIFF/WAVE");
            int bits=0,align=0;long offset=-1,data=-1;boolean fmt=false;
            while(f.getFilePointer()<size){
                check();require(size-f.getFilePointer()>=8,"Truncated chunk");
                String key=id(f);long n=u32(f),start=f.getFilePointer(),end=start+n+(n&1);
                require(end<=size,"Truncated WAV chunk");
                if(key.equals("fmt ")){
                    require(!fmt&&n>=16,"Duplicate/invalid format");fmt=true;
                    int tag=u16(f),ch=u16(f);long rate=u32(f),byteRate=u32(f);align=u16(f);bits=u16(f);
                    require(ch==2&&rate==RATE&&(bits==16||bits==24)&&align==2*(bits/8)&&byteRate==RATE*align,"Only 48 kHz stereo PCM16/PCM24 WAV supported");
                    if(tag==0xfffe){
                        require(n>=40,"Invalid extensible format");
                        int extra=u16(f),valid=u16(f);long mask=u32(f);byte[] guid=new byte[16];f.readFully(guid);
                        byte[] pcm={1,0,0,0,0,0,16,0,(byte)128,0,0,(byte)170,0,56,(byte)155,113};
                        require(extra>=22&&18L+extra<=n&&valid==bits&&(mask==0||mask==3)&&Arrays.equals(guid,pcm),"Unsupported extensible PCM");
                    }else require(tag==1,"Only integer PCM is supported");
                }else if(key.equals("data")){
                    require(offset<0,"Duplicate data chunk");offset=start;data=n;
                }
                f.seek(end);
            }
            require(fmt&&offset>=0&&data%align==0,"Missing format/data or incomplete frame");
            long frames=data/align;require(frames>=MIN&&frames<=MAX,"Duration must be 0.4–274.96 seconds");
            return new Wav((int)frames,bits,offset);
        }
    }
    static int sample(byte[] b,int j,int bits){
        int q=(b[j]&255)|((b[j+1]&255)<<8);
        return bits==16?(short)q:(q|(b[j+2]<<16));
    }
    static final class WavStore implements AcrReference.Store,AutoCloseable{
        final RandomAccessFile f;final Wav w;final byte[] b=new byte[CHUNK*6];
        WavStore(Path p,Wav w)throws IOException{this.w=w;f=new RandomAccessFile(p.toFile(),"r");}
        public int frames(){return w.frames;}
        public void read(int a,double[] o,int n)throws IOException{
            require(a>=0&&n>=0&&(long)a+n<=w.frames&&o.length>=2L*n,"WAV bounds");
            int bytes=w.bits/8;double scale=w.bits==16?32768.0:8388608.0;
            f.seek(w.offset+a*2L*bytes);
            for(int done=0;done<n;){check();int count=Math.min(CHUNK,n-done);f.readFully(b,0,count*2*bytes);
                for(int j=0;j<count*2;j++)o[2*done+j]=sample(b,j*bytes,w.bits)/scale;done+=count;}
        }
        public void write(int a,double[] o,int n)throws IOException{throw new IOException("Read-only WAV");}
        public void close()throws IOException{f.close();}
    }
    record Imported(int frames,int bits,String wavSha,String f64Sha){}
    /** Source is opened for reading only. A bounded private snapshot is decoded without resampling or gain. */
    static Imported importWav(InputStream in,Path work)throws Exception{
        Path wav=work.resolve("import.wav"),raw=work.resolve("source.f64");
        require(work.toFile().getUsableSpace()>=MAX_WAV+RESERVE,"Insufficient private scratch space for import");
        try{
            try(OutputStream out=Files.newOutputStream(wav,StandardOpenOption.CREATE_NEW)){copy(in,out,MAX_WAV);}
            String sha=hash(wav);Wav w=parse(wav);
            require(work.toFile().getUsableSpace()>=54L*w.frames+RESERVE,"Insufficient scratch space for pair and export");
            double[] buf=new double[CHUNK*2];
            try(WavStore s=new WavStore(wav,w);AcrArtHarness.Disk d=new AcrArtHarness.Disk(raw,w.frames,true,false)){
                for(int a=0;a<w.frames;a+=CHUNK){check();int n=Math.min(CHUNK,w.frames-a);s.read(a,buf,n);d.write(a,buf,n);}d.sync();
            }
            require(hash(wav).equals(sha),"Private source snapshot changed");
            return new Imported(w.frames,w.bits,sha,AcrArtHarness.scan(raw,w.frames,null));
        }finally{Files.deleteIfExists(wav);}
    }
    static void le16(DataOutputStream d,int x)throws IOException{d.writeShort(Short.reverseBytes((short)x));}
    static void le32(DataOutputStream d,int x)throws IOException{d.writeInt(Integer.reverseBytes(x));}
    static void header(DataOutputStream d,int frames,int bits)throws IOException{
        int align=bits/4,bytes=frames*align;
        d.writeBytes("RIFF");le32(d,36+bytes);d.writeBytes("WAVEfmt ");le32(d,16);le16(d,1);le16(d,2);le32(d,RATE);le32(d,RATE*align);le16(d,align);le16(d,bits);d.writeBytes("data");le32(d,bytes);
    }
    static void writeSample(DataOutputStream d,int q,int bits)throws IOException{d.writeByte(q);d.writeByte(q>>8);if(bits==24)d.writeByte(q>>16);}
    /** Experimental export only: round-to-nearest ties-to-even, no dither, no clamp, no additional gain. */
    static int quantise(double x)throws IOException{
        double q=Math.rint(x*8388608.0);require(Double.isFinite(q)&&q>=-8388608&&q<=8388607,"PCM24 export would clip");return (int)q;
    }
    record Export(String sha,double maxError,double lufs,double peak,int frames){
        String report(){return "export.wavSha256="+sha+"\nexport.frames="+frames+"\nexport.bits=24\nexport.quantisation=nearest-even; no dither; no clamp\nexport.maxAbsError="+maxError+"\nexport.lufs="+lufs+"\nexport.referencePeakEstimateDb="+peak+"\nexport.localReadback=PASS\n";}
    }
    static Export export24(Path candidate,String expected,int frames,Path wav,double expectedLufs,double expectedPeak)throws Exception{
        AcrArtHarness.scan(candidate,frames,expected);
        require(wav.getParent().toFile().getUsableSpace()>=6L*frames+RESERVE,"Insufficient export scratch space");
        double[] b=new double[CHUNK*2],read=new double[CHUNK*2];double maxError=0;boolean ok=false;
        try{
            try(AcrArtHarness.Disk d=new AcrArtHarness.Disk(candidate,frames,false,false);DataOutputStream out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(wav,StandardOpenOption.CREATE_NEW)))){
                header(out,frames,24);
                for(int a=0;a<frames;a+=CHUNK){check();int n=Math.min(CHUNK,frames-a);d.read(a,b,n);for(int j=0;j<n*2;j++)writeSample(out,quantise(b[j]),24);}
            }
            Wav w=parse(wav);require(w.frames==frames&&w.bits==24&&w.offset==44,"Export format mismatch");
            double lufs,peak;
            try(AcrArtHarness.Disk d=new AcrArtHarness.Disk(candidate,frames,false,false);WavStore s=new WavStore(wav,w)){
                for(int a=0;a<frames;a+=CHUNK){check();int n=Math.min(CHUNK,frames-a);d.read(a,b,n);s.read(a,read,n);
                    for(int j=0;j<2*n;j++){require(read[j]*8388608.0==quantise(b[j]),"PCM24 read-back mismatch");maxError=Math.max(maxError,Math.abs(read[j]-b[j]));}}
                lufs=AcrReference.loudness(s);peak=AcrReference.peak(s);
            }
            require(maxError<=0.5/8388608.0&&Double.isFinite(lufs)&&Double.isFinite(peak)&&Math.abs(lufs-expectedLufs)<=.05&&Math.abs(peak-expectedPeak)<=.01&&peak<=-1.0,"Export verification failed");
            AcrArtHarness.scan(candidate,frames,expected);String sha=hash(wav);ok=true;return new Export(sha,maxError,lufs,peak,frames);
        }finally{if(!ok)Files.deleteIfExists(wav);}
    }
}
