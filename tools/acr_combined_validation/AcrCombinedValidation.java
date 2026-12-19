package com.sonicworks.studio.acr;

import com.sonicworks.studio.StudioCombinedStage;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Synthetic-only research CLI; sequential disk PCM, no app integration, no export. */
public final class AcrCombinedValidation {
    static final int RATE=48000, FRAMES=768137;
    static final String FIXTURE_SHA="654d540fb1fc3437ada1c6774c9b08d07e9f232299081155d009edb278463781";
    static final String[] FINALS={"M","I_M","K_M","M_I","M_K"};
    static final String[] ALL={"A_I","A_K","M","I_M","K_M","M_I","M_K"};
    static final long RESERVE=64L*1024*1024;
    static void require(boolean ok,String reason)throws IOException{if(!ok)throw new IOException(reason);}
    static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Combined validation cancelled");}
    static Path out(Path dir,String label){return dir.resolve(label+".f64");}
    static void generate(Path p)throws Exception{
        // All samples are exact binary fractions widened from Float32. Integer-only deterministic
        // waveform/noise, with quiet-only windows, non-integer 15-second boundary and asymmetric channels.
        // Synthetic engineering fixture, not an original-Python reference fixture.
        try(AcrArtHarness.Disk d=new AcrArtHarness.Disk(p,FRAMES,true,false)){
            double[] b=new double[8192];long state=0x4821AC12L;
            for(int at=0;at<FRAMES;at+=4096){
                int n=Math.min(4096,FRAMES-at);
                for(int j=0;j<n;j++){
                    int f=at+j, p4=f%(RATE*4), env=p4<117600?Math.min(480,Math.min(p4,117600-p4)):0;
                    for(int c=0;c<2;c++){
                        state=(1664525L*state+1013904223L)&0xffffffffL;
                        int noise=(int)((state>>>24)&255)-128;
                        int phase=(f*(c==0?11:13))%480;
                        int wave=(phase<240?phase:480-phase)-120;
                        int phase2=(f*37)%192, wave2=(phase2<96?phase2:192-phase2)-48;
                        int bass=((f%400)<200?f%400:400-f%400)-100;
                        int q=(wave*35+wave2*27+bass*48)*env/480 + noise/3;
                        b[j*2+c]=(double)(q/32768f);
                    }
                }
                d.write(at,b,n);
            }
            d.sync();
        }
        System.out.println("fixture="+AcrArtHarness.scan(p,FRAMES,FIXTURE_SHA));
    }
    static void properties(Path file,Properties p)throws IOException{
        try(FileOutputStream o=new FileOutputStream(file.toFile())){p.store(o,"Research validation only");o.getFD().sync();}
    }
    static void record(Properties p,String key,Object v){p.setProperty(key,String.valueOf(v));}
    static void pair(Path input,Path i,Path k,int frames,String label,Properties p)throws Exception{
        String source=AcrArtHarness.scan(input,frames,null);
        long start=System.nanoTime();AcrReference.Result r;
        try(AcrArtHarness.Disk a=new AcrArtHarness.Disk(input,frames,false,false);
            AcrArtHarness.Disk x=new AcrArtHarness.Disk(i,frames,true,false);
            AcrArtHarness.Disk y=new AcrArtHarness.Disk(k,frames,true,false)){
            r=AcrReference.renderPair(a,x,y);x.sync();y.sync();
        }
        AcrArtHarness.scan(input,frames,source);
        record(p,label+".input",source);record(p,label+".I",AcrArtHarness.scan(i,frames,null));record(p,label+".K",AcrArtHarness.scan(k,frames,null));
        record(p,label+".referenceLufs",r.referenceLufs());record(p,label+".commonGainDb",r.commonGainDb());
        record(p,label+".valveGainDb",r.valveGainDb());record(p,label+".tapeGainDb",r.tapeGainDb());record(p,label+".elapsedMs",(System.nanoTime()-start)/1000000);
    }
    static void master(Path input,Path output,Path report,int frames,String label,Properties p)throws Exception{
        check();String before=AcrArtHarness.scan(input,frames,null);
        long t=System.nanoTime();StudioCombinedStage.Receipt r;
        try(AcrArtHarness.Disk a=new AcrArtHarness.Disk(input,frames,false,false);AcrArtHarness.Disk b=new AcrArtHarness.Disk(output,frames,true,false)){
            r=StudioCombinedStage.master(a,b,report);b.sync();
        }
        AcrArtHarness.scan(input,frames,before);
        record(p,label+".input",before);record(p,label+".inputF32",r.inputF32());record(p,label+".outputF32",r.outputF32());
        record(p,label+".lufs",r.lufs());record(p,label+".estimatedPeak",r.estimatedPeak());record(p,label+".independentPeak",r.independentPeak());record(p,label+".clips",r.clips());
        record(p,label+".restoration",r.restoration());record(p,label+".decisions",r.decisions());
        record(p,label+".elapsedMs",(System.nanoTime()-t)/1000000);
    }
    static void audit(Path dir,int frames,Properties p)throws Exception{
        for(String label:ALL){
            Path file=out(dir,label);record(p,label+".sha256",AcrArtHarness.scan(file,frames,null));
        }
        for(String label:FINALS){
            try(AcrArtHarness.Disk a=new AcrArtHarness.Disk(out(dir,label),frames,false,false)){
                double l=AcrReference.loudness(a),peak=AcrReference.peak(a);
                require(Double.isFinite(l)&&Double.isFinite(peak)&&peak<=-0.99,"Unsafe ACR meter estimate: "+label);
                record(p,label+".finalLufs",l);record(p,label+".finalAcrPeak",peak);
                double independently=StudioCombinedStage.independentFloatProjectionPeak(a);
                record(p,label+".finalFloatProjectionPeak",independently);
                require(Double.isFinite(independently)&&independently<=-0.99,"Independent projected peak failure");
            }
        }
    }
    static void cleanup(Path dir)throws IOException{
        try(var list=Files.list(dir)){for(Path p:(Iterable<Path>)list::iterator)Files.deleteIfExists(p);}
        Files.deleteIfExists(dir);
    }
    static void run(Path input,Path dir,String expected,boolean cancel)throws Exception{
        require(FIXTURE_SHA.equals(expected),"Only the pinned synthetic fixture is admitted");
        String source=AcrArtHarness.scan(input,FRAMES,expected);
        StudioCombinedStage.admit(FRAMES);
        require(dir.toAbsolutePath().getParent().toFile().getUsableSpace()>=7L*16*FRAMES+RESERVE,"Insufficient private scratch");
        Files.createDirectory(dir);boolean complete=false;Properties p=new Properties();
        record(p,"schema","acr-combined-art-v1");record(p,"frames",FRAMES);record(p,"rate",RATE);record(p,"channels",2);
        record(p,"sourceSha256",source);record(p,"vm",System.getProperty("java.vm.name"));record(p,"arch",System.getProperty("os.arch"));
        record(p,"heapLimitBytes",Runtime.getRuntime().maxMemory());record(p,"explicitDehiss",false);record(p,"productionApproved",false);
        long t=System.nanoTime();AcrArtHarness.HeapSampler heap=new AcrArtHarness.HeapSampler();
        try{
            try(heap){
                master(input,out(dir,"M"),dir.resolve("M.report.txt"),FRAMES,"M",p);
                if(cancel){Thread.currentThread().interrupt();check();}
                pair(input,out(dir,"A_I"),out(dir,"A_K"),FRAMES,"A",p);
                master(out(dir,"A_I"),out(dir,"I_M"),dir.resolve("I_M.report.txt"),FRAMES,"I_M",p);
                master(out(dir,"A_K"),out(dir,"K_M"),dir.resolve("K_M.report.txt"),FRAMES,"K_M",p);
                pair(out(dir,"M"),out(dir,"M_I"),out(dir,"M_K"),FRAMES,"M_A",p);
                audit(dir,FRAMES,p);
            }
            record(p,"sampledUsedHeapBytes",heap.maximum());record(p,"elapsedMs",(System.nanoTime()-t)/1000000);
            AcrArtHarness.scan(input,FRAMES,source);record(p,"sourceUnchanged",true);record(p,"complete",true);
            properties(dir.resolve("pending.properties"),p);
            Files.move(dir.resolve("pending.properties"),dir.resolve("COMPLETE.properties"),StandardCopyOption.ATOMIC_MOVE);complete=true;
        }finally{
            if(!complete)cleanup(dir);
        }
    }
    static void admission(){
        System.out.println("heapLimitBytes="+Runtime.getRuntime().maxMemory());
        for(int frames:new int[]{FRAMES,2880000,10314240,13198080}){
            var a=StudioCombinedStage.admission(frames);
            System.out.println("frames="+frames+" seconds="+frames/(double)RATE+" samples="+a.samples()+" budget="+a.budget()+" studioImportPermittedNow="+a.permitted());
        }
        System.out.println("importAdmissionOnly=true; no full-song processing claim");
    }
    public static void main(String[] args)throws Exception{
        if(args.length==2&&args[0].equals("generate")){generate(Path.of(args[1]));return;}
        if(args.length==1&&args[0].equals("admission")){admission();return;}
        if(args.length==4&&args[0].equals("replay-master-acr")){
            Path src=Path.of(args[1]),dir=Path.of(args[2]);AcrArtHarness.scan(src,FRAMES,args[3]);Files.createDirectory(dir);
            pair(src,out(dir,"M_I"),out(dir,"M_K"),FRAMES,"M_A",new Properties());return;
        }
        if(args.length!=4&&args.length!=5)throw new IllegalArgumentException("run fixture newDir sha [cancel]");
        require(args[0].equals("run"),"Unknown command");
        boolean cancel=args.length==5&&args[4].equals("cancel");require(args.length==4||cancel,"Unknown option");
        try{run(Path.of(args[1]),Path.of(args[2]),args[3],cancel);}
        catch(InterruptedIOException e){
            if(!cancel)throw e;Thread.interrupted();require(!Files.exists(Path.of(args[2])),"Cancellation left scratch");System.out.println("CANCELLATION_PASS");return;
        }
        require(!cancel,"Cancellation did not stop run");
        System.out.println("COMBINED_CAPTURE_COMPLETE (host comparison pending; productionApproved=false)");
    }
}
