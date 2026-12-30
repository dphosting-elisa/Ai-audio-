package com.sonicworks.studio.acr;

import java.io.*;
import java.nio.file.*;

/** Opt-in research adapter. Calls the existing protected capture, anchor gate and audition admission unchanged. */
public final class UnifiedAcrBridge {
    private static boolean deviceGate;
    public record Pair(float[] valve,float[] tape,String sourceF64Sha,String valveSha,String tapeSha,
                       AcrAuditionSession.Measurements wholeTrack,double protectedCommonGainDb) {}
    private UnifiedAcrBridge(){}
    public static boolean supported(int rate,int channels,int bits,int frames){
        return rate==WorkbenchIo.RATE&&channels==2&&(bits==16||bits==24)&&frames>=WorkbenchIo.MIN&&frames<=WorkbenchIo.MAX;
    }
    public interface Progress{void update(String text);}
    private static void require(boolean ok,String reason)throws IOException{if(!ok)throw new IOException(reason);}
    private static Pair capture(Path wav,Path work,String expected,int start,int count,boolean fixture)throws Exception{
        WorkbenchIo.Imported imported;
        try(InputStream in=Files.newInputStream(wav)){imported=WorkbenchIo.importWav(in,work);}
        require(imported.wavSha().equals(expected),"ACR WAV identity mismatch");
        require(start>=0&&count>=1&&(long)start+count<=imported.frames(),"ACR excerpt range");
        Path source=work.resolve("source.f64"),run=work.resolve("run");
        AcrArtHarness.render(source,run,48000,2,imported.frames(),imported.f64Sha(),false);
        String valve=AcrArtHarness.scan(run.resolve("valve.f64"),imported.frames(),fixture?WorkbenchFixtures.VALVE:null);
        String tape=AcrArtHarness.scan(run.resolve("tape.f64"),imported.frames(),fixture?WorkbenchFixtures.TAPE:null);
        AcrArtHarness.scan(source,imported.frames(),fixture?WorkbenchFixtures.SOURCE:imported.f64Sha());
        try(AcrAuditionSession session=AcrAuditionSession.open(source,run,imported.frames(),imported.f64Sha(),valve,tape)){
            float[] i=new float[2*count],k=new float[2*count],buffer=new float[2*AcrAuditionSession.MAX_READ];
            for(int at=0;at<count;){
                WorkbenchIo.check();int n=Math.min(count-at,AcrAuditionSession.MAX_READ);
                require(session.read(1,start+at,buffer,n)==n,"Short Valve audition read");
                System.arraycopy(buffer,0,i,2*at,2*n);
                require(session.read(2,start+at,buffer,n)==n,"Short Tape audition read");
                System.arraycopy(buffer,0,k,2*at,2*n);at+=n;
            }
            return new Pair(i,k,imported.f64Sha(),valve,tape,session.measurements(),session.commonGainDb());
        }
    }
    /** A fresh process runs the same pinned synthetic gate used by the existing ACR Workbench. */
    private static synchronized void gate(Path scratch,Progress progress)throws Exception{
        if(deviceGate)return;
        require(Runtime.getRuntime().maxMemory()>=256L*1024*1024,"At least 256 MiB heap required by ACR");
        Path work=Files.createTempDirectory(scratch,"unified-acr-gate-");
        try{
            progress.update("Running protected ACR synthetic device check (once per process)");
            Path fixture=work.resolve("fixture.wav");
            WorkbenchFixtures.generate(fixture);
            capture(fixture,work,WorkbenchIo.hash(fixture),0,1,true);
            WorkbenchIo.check();
        }finally{WorkbenchIo.remove(work);}
        deviceGate=true;
    }
    public static Pair render(Path wav,String expectedSha,Path scratch,int start,int count,Progress progress)throws Exception{
        WorkbenchIo.Wav w=WorkbenchIo.parse(wav);
        require(supported(48000,2,w.bits(),w.frames()),"Unsupported ACR source");
        require(count<=48000*20&&count>0&&start>=0&&(long)start+count<=w.frames(),"Unsupported ACR excerpt");
        require(expectedSha.equals(WorkbenchIo.hash(wav)),"ACR source snapshot changed");
        gate(scratch,progress);
        Path work=Files.createTempDirectory(scratch,"unified-acr-pair-");
        try{
            progress.update("Rendering full-recording Valve I and Hybrid Tape K");
            Pair pair=capture(wav,work,expectedSha,start,count,false);
            require(expectedSha.equals(WorkbenchIo.hash(wav)),"ACR source snapshot changed");
            return pair;
        }finally{WorkbenchIo.remove(work);}
    }
}
