package com.sonicworks.studio.acr;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.*;

/** Fixture admission and verification only. No change to the protected DSP. */
final class AuditionFixtures {
    static final int RATE=48000, CHUNK=48000;
    record Fixture(String label,int frames,String source,String valve,String tape,double[] metrics,String wavSha) {}
    static final Fixture SHORT=new Fixture("16-second synthetic",768137,ValidationRun.HASHES[0],
        "59617c2dc1580523f2d3e4ae8a14c5f47164bcf7a1b12edf82dfa21f7a0a97ec",
        "bcb88b96877c6c105e391776886dc262dc2f462701be80d635ec3091c15081e0",ValidationRun.EXPECTED,null);
    static final Fixture LONG_I=new Fixture("214-second synthetic",10314240,
        "d61e4cd04d1ecdfacedaf926ff0c735c1a3ff57dd8189700f38fd173ccf6732c",
        "7fee1e6e960c7dce620f1ce6120670d0e556249a258a8c47875ffb07177ac1b9",
        "588ce5c8f9dde583429719f87f73471a01a5838249e8dfcf8a7675ed53153cf1",
        new double[]{-8.113840771601113,1.1124921616751848,2.2669880099915325,-2.1939032519065185,1.1839032519065185,-1.2817787755280416,-1.9328859481824887},null);
    static final Fixture LONG_K=new Fixture("274-second synthetic",13198080,
        "94e9141a34755474f12d53fbd7d5943f19e6bfad7e09f468c15881e79992813d",
        "9ce291254a95d9918c434acc826d30fb35b9cba51207da3dad2b97d70764d328",
        "bae381350e978bc733c2c827dc38b39ca24259579457ef8fa61cc00cf63eb30e",
        new double[]{-8.148796938600091,1.1055014576722453,2.253575271611025,-2.1939032519065185,1.1839032519065185,-1.2887694795309814,-1.9462986865629996},null);
    static final Fixture ID=new Fixture("I'd Do It All",10314240,
        "e87bda50a8dadf43e442c4739185f2c77b1e28bd42066deb68ada04689d39740",
        "825f48dd70b73411a97ef8601066c66c396c23c9f56931ced3e1a247543b333c",
        "a1cad9b485747708d79f66d072ff3866e9641e56c306ebdac1141cbf4701cc03",
        new double[]{-14.38916147978143,0.6354365125950068,1.2609306241660079,0,-1.0876959910882702,-2.5992864350606233,-2.924222687128144},
        "56f68627e0077bb54a07c26404ea6a8233b039ff502287059a584515533d9a9b");
    static final Fixture ONE=new Fixture("One Step Closer",13198080,
        "8e7f3e03ac78766f3d822c2d8c14dd782096a7fd381d8dc552bd0916807756cc",
        "bdfba7bd3afb9d4bdf51b788f27ce0c11a23542ed842f534e83e9cf58186520b",
        "92c9c6681cbe52cf60fd0bf94c38a4ff6085a388f07c47151b0964f21aabe96f",
        new double[]{-16.200000098505157,0.22691165465077034,0.5537255604979912,0,-3.5889891875426567,-4.534823440994543,-4.802535044691871},
        "bfc0d74cc60eb823a6d85d08ffcde144872457dc6c14be3c527fc4fcc5f7e02e");
    static void need(boolean b,String m)throws IOException{if(!b)throw new IOException(m);}
    static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");}
    static void space(Path directory,int frames)throws IOException{
        need(directory.toFile().getUsableSpace()>=3L*16*frames+64L*1024*1024,"Insufficient scratch space");
    }
    static String hex(byte[] bytes){StringBuilder s=new StringBuilder(bytes.length*2);for(byte b:bytes)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
    /** Generates only the known dyadic synthetic fixture, not a DSP substitute. */
    static void generateLong(Path out,Fixture f)throws Exception{
        need(f==LONG_I||f==LONG_K,"Unsupported generated fixture");
        int n=f.frames;space(out.getParent(),n);
        byte[] bytes=new byte[CHUNK*16];ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        try(OutputStream s=new BufferedOutputStream(Files.newOutputStream(out,StandardOpenOption.CREATE_NEW))){
            for(int a=0;a<n;a+=CHUNK){
                check();int count=Math.min(CHUNK,n-a);b.clear();
                for(int j=0;j<count;j++){
                    int t=a+j;double l=((t*17L)%256-128)/256.0,r=((t*31L)%512-256)/512.0;
                    if(t<12000){l*=.015625;r*=.015625;}
                    if(t>=n-12345){l*=.125;r*=.125;}
                    if(t>=719997&&t<720003)l=.97;
                    if(t==720001)r=-.98;
                    int block=t/720000, start=block*720000, offset=t-start;
                    double level=switch(block%4){case 0->1;case 1->.25;case 2->.0625;default->.5;};
                    l*=level;r*=level;
                    if(Math.min(n-start,720000)>24000&&offset>=12000&&offset<24000){l*=.015625;r*=.015625;}
                    if((block>0&&offset<3)||(offset>=719997&&start+720000<n))l=.97;
                    if(block>0&&offset==1)r=-.98;
                    b.putDouble(l).putDouble(r);
                }
                s.write(bytes,0,count*16);
            }
        }
        AcrArtHarness.scan(out,n,f.source);
    }
    /** Only canonical, pinned 24-bit stereo WAV files are admitted. No media codec or resampling. */
    static Fixture decodeHistorical(InputStream source,Path out)throws Exception{
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(source))){
            byte[] header=new byte[44];in.readFully(header);
            ByteBuffer h=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            int bytes=h.getInt(40);
            Fixture f=bytes==6L*ID.frames?ID:bytes==6L*ONE.frames?ONE:null;
            need(f!=null,"Select one of the original verified DSR 24-bit source WAVs");
            need(h.getInt(0)==0x46464952&&h.getInt(4)==36+bytes&&h.getInt(8)==0x45564157
                &&h.getInt(12)==0x20746d66&&h.getInt(16)==16&&h.getShort(20)==1
                &&h.getShort(22)==2&&h.getInt(24)==RATE&&h.getInt(28)==RATE*6
                &&h.getShort(32)==6&&h.getShort(34)==24&&h.getInt(36)==0x61746164,"Unsupported original WAV header");
            space(out.getParent(),f.frames);
            MessageDigest sha=MessageDigest.getInstance("SHA-256");sha.update(header);
            byte[] pcm=new byte[CHUNK*6], raw=new byte[CHUNK*16];ByteBuffer b=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
            try(OutputStream dest=new BufferedOutputStream(Files.newOutputStream(out,StandardOpenOption.CREATE_NEW))){
                for(int a=0;a<f.frames;a+=CHUNK){
                    check();int count=Math.min(CHUNK,f.frames-a);in.readFully(pcm,0,6*count);sha.update(pcm,0,6*count);b.clear();
                    for(int j=0;j<count*6;j+=3){int s=(pcm[j]&255)|((pcm[j+1]&255)<<8)|(pcm[j+2]<<16);b.putDouble(s/8388608.0);}
                    dest.write(raw,0,count*16);
                }
            }
            need(in.read()==-1,"Unexpected trailing WAV bytes");
            need(hex(sha.digest()).equals(f.wavSha),"Source WAV does not match the original reference exactly");
            AcrArtHarness.scan(out,f.frames,f.source);
            return f;
        }
    }
    static Properties renderChecked(Path source,Path run,Fixture f)throws Exception{
        check();AcrArtHarness.render(source,run,RATE,2,f.frames,f.source,false);
        Properties p=new Properties();try(InputStream in=Files.newInputStream(run.resolve("COMPLETE.properties"))){p.load(in);}
        need((""+f.frames).equals(p.getProperty("frames"))&&"48000".equals(p.getProperty("rate"))&&"2".equals(p.getProperty("channels")),"Capture metadata mismatch");
        need(f.source.equals(p.getProperty("sourceSha256"))&&f.valve.equals(p.getProperty("valveSha256"))&&f.tape.equals(p.getProperty("tapeSha256")),"Output differs from verified reference capture");
        AcrArtHarness.scan(run.resolve("valve.f64"),f.frames,f.valve);AcrArtHarness.scan(run.resolve("tape.f64"),f.frames,f.tape);
        for(int j=0;j<ValidationRun.METRICS.length;j++){
            double v=Double.parseDouble(p.getProperty(ValidationRun.METRICS[j]));
            need(Double.isFinite(v)&&Math.abs(v-f.metrics[j])<=1e-9,"Reference metric mismatch");
        }
        long used=Long.parseLong(p.getProperty("sampledUsedHeapBytes")),limit=Long.parseLong(p.getProperty("heapLimitBytes")),ms=Long.parseLong(p.getProperty("elapsedMs"));
        need(used>0&&used<=limit&&ms>0,"Invalid resource receipt");
        return p;
    }
    static String receipt(Fixture f,Properties p){StringBuilder b=new StringBuilder("fixture="+f.label+"\n");
        for(String k:new TreeSet<>(p.stringPropertyNames()))b.append(k).append('=').append(p.getProperty(k)).append('\n');
        return b.append("anchorHashMatch=true\ndirectHistoricalPythonComparison=false\nproductionApproved=false\n").toString();
    }
}
