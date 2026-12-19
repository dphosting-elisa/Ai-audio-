package com.sonicworks.studio.acr;

import com.sonicworks.studio.StudioCombinedStage;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Desktop-only private recording probe. Isolate heap by exiting after each stage.
 * Never included in the synthetic Android DEX. No production calls or export. */
public final class AcrCombinedStageWorker {
    public static void main(String[] args)throws Exception{
        if(args.length!=5)throw new IllegalArgumentException("master|pair|audit input.f64 NEW_DIR frames sha256");
        String stage=args[0];Path src=Path.of(args[1]),dir=Path.of(args[2]);int frames=Integer.parseInt(args[3]);String source=args[4];
        AcrCombinedValidation.require(Set.of("master","pair","audit").contains(stage),"Unknown operation");
        AcrArtHarness.scan(src,frames,source);
        if(!stage.equals("pair"))StudioCombinedStage.admit(frames);
        long needed=(stage.equals("pair")?2L:stage.equals("master")?1L:0L)*16*frames+64L*1024*1024;
        AcrCombinedValidation.require(dir.toAbsolutePath().getParent().toFile().getUsableSpace()>=needed,"Insufficient scratch space");
        Files.createDirectory(dir);Properties p=new Properties();boolean complete=false;
        long t=System.nanoTime();var heap=new AcrArtHarness.HeapSampler();
        try{
            try(heap){
                switch(stage){
                    case "master" -> AcrCombinedValidation.master(src,dir.resolve("output.f64"),dir.resolve("master.report.txt"),frames,"master",p);
                    case "pair" -> AcrCombinedValidation.pair(src,dir.resolve("I.f64"),dir.resolve("K.f64"),frames,"pair",p);
                    case "audit" -> {
                        try(var input=new AcrArtHarness.Disk(src,frames,false,false)){
                            double l=AcrReference.loudness(input),peak=AcrReference.peak(input);
                            double projected=StudioCombinedStage.independentFloatProjectionPeak(input);
                            AcrCombinedValidation.require(Double.isFinite(l)&&Double.isFinite(peak)&&peak<=-.99&&Double.isFinite(projected)&&projected<=-.99,"Final diagnostic failed");
                            p.setProperty("lufs",Double.toString(l));p.setProperty("acrPeak",Double.toString(peak));p.setProperty("floatProjectionPeak",Double.toString(projected));
                        }
                    }
                }
            }
            AcrArtHarness.scan(src,frames,source);
            p.setProperty("sourceSha256",source);
            for(String f:new String[]{"output.f64","I.f64","K.f64"}){
                Path output=dir.resolve(f);
                if(Files.exists(output))p.setProperty(f+".sha256",AcrArtHarness.scan(output,frames,null));
            }
            p.setProperty("frames",String.valueOf(frames));p.setProperty("stage",stage);p.setProperty("sourceUnchanged","true");
            p.setProperty("productionApproved","false");p.setProperty("heapLimitBytes",String.valueOf(Runtime.getRuntime().maxMemory()));p.setProperty("sampledUsedHeapBytes",String.valueOf(heap.maximum()));p.setProperty("elapsedMs",String.valueOf((System.nanoTime()-t)/1000000));
            AcrCombinedValidation.properties(dir.resolve("pending.properties"),p);
            Files.move(dir.resolve("pending.properties"),dir.resolve("COMPLETE.properties"),StandardCopyOption.ATOMIC_MOVE);complete=true;
        }finally{if(!complete)AcrCombinedValidation.cleanup(dir);}
        System.out.println(stage+" COMPLETE; input="+source+" elapsedMs="+p.getProperty("elapsedMs")+" heap="+p.getProperty("sampledUsedHeapBytes"));
        if(stage.equals("master"))System.out.println("master.outputF32="+p.getProperty("master.outputF32"));
    }
}
