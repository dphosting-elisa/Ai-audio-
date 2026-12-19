package com.sonicworks.studio.acr;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Desktop-only historical Java-anchor audition session diagnostic, not trust admission. */
public final class AcrAuditionContinuityCheck {
    private static final int N=AcrAuditionSession.MAX_READ;
    private record Fixture(int frames,String source,String valve,String tape){}
    private static final Map<String,Fixture> FIXTURES=Map.of(
        "id",new Fixture(10314240,"e87bda50a8dadf43e442c4739185f2c77b1e28bd42066deb68ada04689d39740",
         "825f48dd70b73411a97ef8601066c66c396c23c9f56931ced3e1a247543b333c","a1cad9b485747708d79f66d072ff3866e9641e56c306ebdac1141cbf4701cc03"),
        "one",new Fixture(13198080,"8e7f3e03ac78766f3d822c2d8c14dd782096a7fd381d8dc552bd0916807756cc",
         "bdfba7bd3afb9d4bdf51b788f27ce0c11a23542ed842f534e83e9cf58186520b","92c9c6681cbe52cf60fd0bf94c38a4ff6085a388f07c47151b0964f21aabe96f"),
        "synthetic",new Fixture(768137,"07a17753fb77d88566fb34febb859dc30e29940f825b947a3b7abe487959e7c3",
         "59617c2dc1580523f2d3e4ae8a14c5f47164bcf7a1b12edf82dfa21f7a0a97ec","bcb88b96877c6c105e391776886dc262dc2f462701be80d635ec3091c15081e0"));
    private static void need(boolean yes,String message)throws IOException{if(!yes)throw new IOException(message);}
    private static String sha(Path path)throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");byte[] b=new byte[1<<20];
        try(InputStream in=Files.newInputStream(path)){for(int n;(n=in.read(b))!=-1;)d.update(b,0,n);}
        return HexFormat.of().formatHex(d.digest());
    }
    private static void compare(RandomAccessFile raw,int frame,int count,double gain,float[] actual,byte[] bytes)throws IOException{
        raw.seek(16L*frame);raw.readFully(bytes,0,16*count);
        ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for(int i=0;i<2*count;i++){
            float expected=(float)(b.getDouble()*gain);
            need(Float.floatToRawIntBits(expected)==Float.floatToRawIntBits(actual[i]),
                 "Playback sample mismatch frame "+(frame+i/2)+" channel "+(i%2));
        }
    }
    public static void main(String[] args)throws Exception{
        need(args.length==3,"fixture source.f64 completed-capture-directory");
        String vm=System.getProperty("java.vm.name","").toLowerCase(Locale.ROOT);
        need(!vm.contains("dalvik"),"Desktop-only diagnostic; no Android or trust admission");
        Fixture f=FIXTURES.get(args[0]);need(f!=null,"Unknown pinned fixture");
        Path source=Path.of(args[1]),run=Path.of(args[2]);
        Path[] paths={source,run.resolve("valve.f64"),run.resolve("tape.f64")};
        String[] hashes={f.source(),f.valve(),f.tape()};
        Properties props=new Properties();
        try(InputStream in=Files.newInputStream(run.resolve("COMPLETE.properties"))){props.load(in);}
        need(props.getProperty("vm","").toLowerCase(Locale.ROOT).contains("openjdk"),
             "Expected recorded desktop origin; never stage this");
        for(int i=0;i<3;i++)need(sha(paths[i]).equals(hashes[i]),"Historical Java anchor/source identity mismatch");
        long start=System.nanoTime();float[] out=new float[N*2];byte[] bytes=new byte[N*16];
        try(AcrAuditionSession s=AcrAuditionSession.open(source,run,f.frames(),hashes[0],hashes[1],hashes[2])){
            var m=s.measurements();
            double shift=s.commonGainDb(),gain=Math.pow(10,shift/20);
            System.out.println("FIXTURE "+args[0]+" "+f.frames()+" frames; "+m+" sharedGainDb="+shift);
            String[] names={"ORIGINAL","VALVE_I","HYBRID_K"};
            // Scan every delivered float sample at exact source frame. No playback sink or export.
            for(int slot=0;slot<3;slot++){
                need(s.label(slot).equals(names[slot]),"Unexpected named order");
                try(RandomAccessFile raw=new RandomAccessFile(paths[slot].toFile(),"r")){
                    for(int a=0;a<f.frames();a+=N){
                        int count=Math.min(N,f.frames()-a);
                        need(s.read(slot,a,out,count)==count,"Short audition source read");
                        compare(raw,a,count,slot==0?gain:1.,out,bytes);
                    }
                }
                need(s.read(slot,f.frames(),out,N)==0,"EOF mismatch");
                System.out.println("FULL_READ_EXACT "+names[slot]+" values="+(2L*f.frames()));
            }
            // A fixed seed makes the blind mapping diagnostic reproducible, not a listening trial.
            s.beginBlind(new Random(1729));
            int frame=720000-32,count=64;
            float[][] blind=new float[3][count*2];
            for(int slot=0;slot<3;slot++){
                need(s.label(slot).equals(""+(char)('A'+slot)),"Blind profile identity exposed");
                need(s.read(slot,frame,blind[slot],count)==count,"Blind boundary read mismatch");
            }
            boolean rejected=false;try{s.measurements();}catch(IllegalStateException e){rejected=true;}
            need(rejected,"Blind measurements exposed");
            rejected=false;try{s.commonGainDb();}catch(IllegalStateException e){rejected=true;}
            need(rejected,"Blind common gain exposed");
            s.reveal();
            for(int slot=0;slot<3;slot++){
                int original=Arrays.asList(names).indexOf(s.label(slot));need(original>=0,"Reveal label mismatch");
                try(RandomAccessFile raw=new RandomAccessFile(paths[original].toFile(),"r")){
                    compare(raw,frame,count,original==0?gain:1.,blind[slot],bytes);
                }
            }
            s.resetOrder();for(int i=0;i<3;i++)need(s.label(i).equals(names[i]),"Named order reset mismatch");
            System.out.println("BLIND_BOUNDARY_POSITION_AND_REVEAL_PASS");
        }
        for(int i=0;i<3;i++)need(sha(paths[i]).equals(hashes[i]),"Source/candidate changed");
        System.out.println("DESKTOP_AUDITION_SESSION_DIAGNOSTIC_PASS values="+(6L*f.frames())+
            " elapsedMs="+((System.nanoTime()-start)/1000000)+"; no staging, audio export, device or production approval");
    }
}
