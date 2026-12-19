package com.sonicworks.studio.acr;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public class WorkbenchTest {
    static void assertTrue(boolean b,String msg){if(!b)throw new AssertionError(msg);}
    interface Test{void run()throws Exception;}
    static void reject(Test t)throws Exception{try{t.run();throw new AssertionError("Expected rejection");}catch(IOException expected){}}
    static void wav(Path p,int bits,int n)throws IOException{
        try(DataOutputStream d=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(p)))){
            WorkbenchIo.header(d,n,bits);
            for(int i=0;i<n*2;i++){
                int v=((i*117)%18191)-9095;
                WorkbenchIo.writeSample(d,bits==24?v*256+(i%127):v,bits);
            }
        }
    }
    public static void main(String[] a)throws Exception{
        Path root=Files.createDirectories(Path.of(a[0])),input=root.resolve("ACR_workbench_fixture.wav");
        wav(input,24,48001);
        for(int bits:new int[]{16,24}){
            Path p=root.resolve("test"+bits+".wav");wav(p,bits,19201);
            Path w=Files.createDirectory(root.resolve("decode"+bits));
            String sha=WorkbenchIo.hash(p);WorkbenchIo.Imported m;
            try(InputStream in=Files.newInputStream(p)){m=WorkbenchIo.importWav(in,w);}
            assertTrue(m.bits()==bits&&m.frames()==19201&&m.wavSha().equals(sha),"format");
            double[] samples=new double[19201*2];
            try(AcrArtHarness.Disk d=new AcrArtHarness.Disk(w.resolve("source.f64"),19201,false,false)){d.read(0,samples,19201);}
            for(int i=0;i<samples.length;i++){
                int v=((i*117)%18191)-9095;
                assertTrue(samples[i]==(bits==16?v/32768.0:(v*256+(i%127))/8388608.0),"decode");
            }
            assertTrue(WorkbenchIo.hash(p).equals(sha),"source unchanged");
            WorkbenchIo.remove(w);
            try(RandomAccessFile f=new RandomAccessFile(p.toFile(),"rw")){f.seek(24);f.writeInt(Integer.reverseBytes(44100));}
            reject(()->WorkbenchIo.parse(p));
            try(RandomAccessFile f=new RandomAccessFile(p.toFile(),"rw")){f.setLength(30);}
            reject(()->WorkbenchIo.parse(p));
        }
        assertTrue(WorkbenchIo.quantise(0.5/8388608)==0&&WorkbenchIo.quantise(1.5/8388608)==2&&WorkbenchIo.quantise(-1.5/8388608)==-2,"ties even");
        reject(()->WorkbenchIo.quantise(1));reject(()->WorkbenchIo.quantise(Double.NaN));
        Path w=Files.createDirectory(root.resolve("pair"));Path fixture=root.resolve("anchor.wav");WorkbenchFixtures.generate(fixture);
        WorkbenchIo.Imported m;
        try(InputStream in=Files.newInputStream(fixture)){m=WorkbenchIo.importWav(in,w);}
        assertTrue(m.f64Sha().equals(WorkbenchFixtures.SOURCE),"pinned fixture");
        Path source=w.resolve("source.f64"),run=w.resolve("run");AcrArtHarness.render(source,run,48000,2,m.frames(),m.f64Sha(),false);
        AcrArtHarness.scan(run.resolve("valve.f64"),m.frames(),WorkbenchFixtures.VALVE);
        AcrArtHarness.scan(run.resolve("tape.f64"),m.frames(),WorkbenchFixtures.TAPE);
        try(AcrAuditionSession s=AcrAuditionSession.open(source,run,m.frames(),m.f64Sha(),WorkbenchFixtures.VALVE,WorkbenchFixtures.TAPE)){
            var ms=s.measurements();
            for(boolean valve:new boolean[]{true,false}){
                Path dst=w.resolve(valve?"I.wav":"K.wav"),raw=run.resolve(valve?"valve.f64":"tape.f64");
                var proof=WorkbenchIo.export24(raw,valve?WorkbenchFixtures.VALVE:WorkbenchFixtures.TAPE,m.frames(),dst,valve?ms.valveLufs():ms.tapeLufs(),valve?ms.valvePeakDb():ms.tapePeakDb());
                assertTrue(proof.sha().equals(WorkbenchIo.hash(dst)),"export hash");
                System.out.print(proof.report());
            }
            reject(()->WorkbenchIo.export24(run.resolve("valve.f64"),WorkbenchFixtures.TAPE,m.frames(),w.resolve("invalid.wav"),ms.valveLufs(),ms.valvePeakDb()));
            assertTrue(!Files.exists(w.resolve("invalid.wav")),"bad hash leaves no export");
        }
        AcrArtHarness.scan(source,m.frames(),m.f64Sha());
        Thread.currentThread().interrupt();
        try{reject(()->WorkbenchIo.hash(fixture));}finally{Thread.interrupted();}
        WorkbenchIo.remove(w);
        System.out.println("PCM16_PCM24_DECODE=PASS\nFORMAT_REJECTION=PASS\nANCHOR_HASHES=PASS\nPAIR_EXPORT_READBACK=PASS\nHASH_REJECTION=PASS\nCANCELLATION=PASS");
    }
}
