package com.sonicworks.studio.acr;
import com.sonicworks.studio.StudioCombinedStage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
/** Desktop-only private comparison; never compiled into CI's synthetic-only DEX. */
public final class AcrCombinedLongProbe {
    public static void main(String[] args)throws Exception{
        if(args.length!=4)throw new IllegalArgumentException("input.f64 NEW_DIR frames sha256");
        Path src=Path.of(args[0]),dir=Path.of(args[1]);int frames=Integer.parseInt(args[2]);String expected=args[3];
        AcrArtHarness.scan(src,frames,expected);StudioCombinedStage.admit(frames);
        AcrCombinedValidation.require(dir.toAbsolutePath().getParent().toFile().getUsableSpace()>=7L*16*frames+64L*1024*1024,"Insufficient disk");
        Files.createDirectory(dir);boolean complete=false;Properties p=new Properties();
        var heap=new AcrArtHarness.HeapSampler();var t=System.nanoTime();
        try{
            try(heap){
                AcrCombinedValidation.master(src,AcrCombinedValidation.out(dir,"M"),dir.resolve("M.report.txt"),frames,"M",p);
                System.out.println("M outputF32="+p.getProperty("M.outputF32")+" peak="+p.getProperty("M.independentPeak"));
                AcrCombinedValidation.pair(src,AcrCombinedValidation.out(dir,"A_I"),AcrCombinedValidation.out(dir,"A_K"),frames,"A",p);
                System.out.println("A pair complete");
                for(String profile:new String[]{"I","K"}){
                    String label=profile+"_M";
                    AcrCombinedValidation.master(AcrCombinedValidation.out(dir,"A_"+profile),AcrCombinedValidation.out(dir,label),dir.resolve(label+".report.txt"),frames,label,p);
                    System.out.println(label+" outputF32="+p.getProperty(label+".outputF32")+" peak="+p.getProperty(label+".independentPeak"));
                }
                AcrCombinedValidation.pair(AcrCombinedValidation.out(dir,"M"),AcrCombinedValidation.out(dir,"M_I"),AcrCombinedValidation.out(dir,"M_K"),frames,"M_A",p);
                System.out.println("M_A pair complete");
                AcrCombinedValidation.audit(dir,frames,p);
            }
            AcrArtHarness.scan(src,frames,expected);
            p.setProperty("frames",String.valueOf(frames));p.setProperty("sourceSha256",expected);p.setProperty("sourceUnchanged","true");
            p.setProperty("heapLimitBytes",String.valueOf(Runtime.getRuntime().maxMemory()));p.setProperty("sampledUsedHeapBytes",String.valueOf(heap.maximum()));
            p.setProperty("elapsedMs",String.valueOf((System.nanoTime()-t)/1000000));p.setProperty("productionApproved","false");
            AcrCombinedValidation.properties(dir.resolve("pending.properties"),p);
            Files.move(dir.resolve("pending.properties"),dir.resolve("COMPLETE.properties"),StandardCopyOption.ATOMIC_MOVE);
            complete=true;
        }finally{
            if(!complete)AcrCombinedValidation.cleanup(dir);
        }
        System.out.println("PRIVATE_DESKTOP_CAPTURE_COMPLETE");
    }
}
