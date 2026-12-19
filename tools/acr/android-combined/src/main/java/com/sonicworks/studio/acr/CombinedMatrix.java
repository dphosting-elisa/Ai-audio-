package com.sonicworks.studio.acr;

import com.sonicworks.studio.StudioCombinedStage;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Validation orchestration only. All render and diagnostic operations are unchanged Stage/ACR calls. */
final class CombinedMatrix {
    static final String[] NAMES={"M","A_I","A_K","I_M","K_M","M_I","M_K"};
    static final String[] FINALS={"M","I_M","K_M","M_I","M_K"};
    static final String[] SYNTH={
        "8b9e86f542326c39ee1d0b6317bb2eb4966c10a0a3e466134b8b3d7d09b3d2dc",
        "74445c19eccaeaae5bb0ff053ce6e35f1b9e4eaf438b9de02887114614f0f4a3",
        "e4b2fd63d7370e3bb77a3310ec851a6e53a822d3552e88acf519e888eded21e5",
        "fe0ab02fd333eafcc4b3a89fa94b3c5735ae34d8e73125c8aa94fea11ba798c6",
        "654475babe95cacba2e1976ef1fc3efff0a92bd63cd7cf7848c07076ab2ea772",
        "b2e3850bfc842c4012e8ccfc66fec5351e8433e3179b640d6a7dac748505368a",
        "f6281b3aa7ef8b0a20a5ba311148c11fb6733f971d68ebbc01fd0c1c3aa4c8ff"};
    static final String[] HIST={
        "a62b6badb5ce4f04f3b85c6792d73b6212f68caba4184cf5acf8eb6122ee3d87",
        "16e60bf0238c300ae0c7442ad7562cff2b2aae4a1ebd21377f914f3bc47e3f31",
        "10034eaa623bea49d54cedbb802d7adb3a76fa7f677e7e5c2e24bb71a1636f83",
        "c1af192cdb2319f458a06d640669221ac6d2d99c4dcaa268b7c71b41b3c7f871",
        "dab3ea8c62c4b564f8fccff459a0a6d96375f5c1586955c103d41ca941405b80",
        "affb5c1dbe6baf136d40016dc3ad9f3045463695e1e74d861934886832dfed27",
        "3bcec05352d8369e3cef1d167ec07e8e909bb980ff49a243fac506c1f2c9c07a"};
    static final int HIST_FRAMES=13198080;
    static final String HIST_SOURCE="18c1ce46044d63b0f473d51b032761d75e34326de08b365be30a34b6d1e622b7";
    interface Runner { Properties run(String step,String operation,Path input,Path dir,int frames,String sha)throws Exception; }
    interface Progress {void stage(String label);}
    static void require(boolean ok,String why)throws IOException {AcrCombinedValidation.require(ok,why);}
    static Properties read(Path path)throws IOException {Properties p=new Properties();try(InputStream in=Files.newInputStream(path)){p.load(in);}return p;}
    static void put(Properties p,String k,Object value){p.setProperty(k,String.valueOf(value));}
    static void check()throws IOException{AcrCombinedValidation.check();}
    static String expected(boolean historical,String name){
        int i=Arrays.asList(NAMES).indexOf(name);
        if(i<0)throw new IllegalArgumentException(name);
        return (historical?HIST:SYNTH)[i];
    }
    static void remove(Path dir)throws IOException {
        if(!Files.exists(dir))return;
        try(var paths=Files.walk(dir)){for(Path p:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(p);}
    }
    static final class Session {
        final Path root; final boolean historical; final int frames; final String sourceSha; final Runner runner; final Progress progress;
        final Properties report=new Properties(); final Map<String,Path> outputs=new HashMap<>();final Set<String> pids=new HashSet<>();
        Session(Path root,boolean historical,Runner runner,Progress progress){
            this.root=root;this.historical=historical;this.runner=runner;this.progress=progress;
            frames=historical?HIST_FRAMES:AcrCombinedValidation.FRAMES;
            sourceSha=historical?HIST_SOURCE:AcrCombinedValidation.FIXTURE_SHA;
        }
        Properties stage(String name,String op,Path source,String sha)throws Exception{
            check(); progress.stage(name);
            Properties p=runner.run(name,op,source,root.resolve(name),frames,sha);
            check();require("true".equals(p.getProperty("sourceUnchanged")),"Stage source was not preserved");
            require(sha.equals(p.getProperty("sourceSha256")),"Stage input identity mismatch: "+name);
            require(op.equals(p.getProperty("stage"))&&Integer.toString(frames).equals(p.getProperty("frames")),"Stage receipt format mismatch");
            String pid=p.getProperty("pid");require(pid!=null&&pids.add(pid),"Worker PID reused or missing");
            require("true".equals(p.getProperty("workerProcess")),"Stage did not run in separate worker");
            for(String k:p.stringPropertyNames())put(report,name+"."+k,p.getProperty(k));
            return p;
        }
        void admitOutput(String name,Path file,String claimed)throws Exception{
            String target=expected(historical,name);
            put(report,name+".expectedSha256",target);put(report,name+".observedSha256",claimed);
            require(target.equals(claimed),"Anchor mismatch: "+name+" expected="+target+" actual="+claimed);
            AcrArtHarness.scan(file,frames,target);outputs.put(name,file);put(report,name+".sha256",target);
        }
        void master(String step,String src,String result)throws Exception{
            Path input=src.equals("source")?root.resolve("source.f64"):outputs.get(src);
            Properties p=stage(step,"master",input,src.equals("source")?sourceSha:expected(historical,src));
            admitOutput(result,root.resolve(step).resolve("output.f64"),p.getProperty("output.f64.sha256"));
        }
        void pair(String step,String src,String valve,String tape)throws Exception{
            Path input=src.equals("source")?root.resolve("source.f64"):outputs.get(src);
            Properties p=stage(step,"pair",input,src.equals("source")?sourceSha:expected(historical,src));
            admitOutput(valve,root.resolve(step).resolve("I.f64"),p.getProperty("I.f64.sha256"));
            admitOutput(tape,root.resolve(step).resolve("K.f64"),p.getProperty("K.f64.sha256"));
        }
        Properties run()throws Exception{
            long start=System.nanoTime();
            AcrArtHarness.scan(root.resolve("source.f64"),frames,sourceSha);
            require(root.toFile().getUsableSpace()>=7L*16*frames+64L*1024*1024,"Not enough private scratch for seven captures");
            put(report,"schema","acr-combined-phone-v1");put(report,"fixture",historical?"One Step Closer original PCM16":"16-second synthetic");
            put(report,"frames",frames);put(report,"rate",48000);put(report,"channels",2);put(report,"sourceSha256",sourceSha);
            put(report,"studioCommit","e44a3e84652bd172e71bbd8ba0b1f776cb7f1b45");
            put(report,"explicitDehiss",false);put(report,"productionApproved",false);put(report,"directHistoricalPythonComparison",false);
            master("master_base","source","M");pair("acr_pre","source","A_I","A_K");
            master("master_valve","A_I","I_M");master("master_tape","A_K","K_M");pair("acr_post","M","M_I","M_K");
            for(String f:FINALS){
                Properties p=stage("audit_"+f,"audit",outputs.get(f),expected(historical,f));
                double l=Double.parseDouble(p.getProperty("lufs")),a=Double.parseDouble(p.getProperty("acrPeak")),b=Double.parseDouble(p.getProperty("floatProjectionPeak"));
                require(Double.isFinite(l)&&Double.isFinite(a)&&Double.isFinite(b)&&a<=-.99&&b<=-.99,"Final diagnostic failure: "+f);
                put(report,f+".finalLufs",l);put(report,f+".finalAcrPeak",a);put(report,f+".finalFloatProjectionPeak",b);
            }
            for(String name:NAMES)AcrArtHarness.scan(outputs.get(name),frames,expected(historical,name));
            AcrArtHarness.scan(root.resolve("source.f64"),frames,sourceSha);
            put(report,"sourceUnchanged",true);put(report,"anchorHashes","PASS");put(report,"workerLifecycle","PASS");
            put(report,"workerCount",pids.size());put(report,"elapsedMs",(System.nanoTime()-start)/1000000);
            check();return report;
        }
    }
    static Properties work(String operation,Path input,Path dir,int frames,String sha)throws Exception{
        AcrArtHarness.scan(input,frames,sha);
        if(!operation.equals("pair"))StudioCombinedStage.admit(frames);
        long needed=(operation.equals("pair")?2L:operation.equals("master")?1L:0L)*16*frames+64L*1024*1024;
        require(dir.getParent().toFile().getUsableSpace()>=needed,"Worker scratch admission refused");
        Files.createDirectory(dir);Properties p=new Properties();boolean complete=false;
        long start=System.nanoTime();var heap=new AcrArtHarness.HeapSampler();
        try{
            try(heap){
                switch(operation){
                    case "master" -> AcrCombinedValidation.master(input,dir.resolve("output.f64"),dir.resolve("master.report.txt"),frames,"master",p);
                    case "pair" -> AcrCombinedValidation.pair(input,dir.resolve("I.f64"),dir.resolve("K.f64"),frames,"pair",p);
                    case "audit" -> {
                        try(var a=new AcrArtHarness.Disk(input,frames,false,false)){
                            double l=AcrReference.loudness(a),peak=AcrReference.peak(a),proj=StudioCombinedStage.independentFloatProjectionPeak(a);
                            require(Double.isFinite(l)&&Double.isFinite(peak)&&peak<=-.99&&Double.isFinite(proj)&&proj<=-.99,"Final diagnostics refused");
                            put(p,"lufs",l);put(p,"acrPeak",peak);put(p,"floatProjectionPeak",proj);
                        }
                    }
                    default -> throw new IOException("Unknown operation");
                }
            }
            AcrArtHarness.scan(input,frames,sha);
            for(String f:new String[]{"output.f64","I.f64","K.f64"})if(Files.exists(dir.resolve(f)))put(p,f+".sha256",AcrArtHarness.scan(dir.resolve(f),frames,null));
            put(p,"sourceSha256",sha);put(p,"frames",frames);put(p,"stage",operation);put(p,"sourceUnchanged",true);
            put(p,"heapLimitBytes",Runtime.getRuntime().maxMemory());put(p,"sampledUsedHeapBytes",heap.maximum());put(p,"elapsedMs",(System.nanoTime()-start)/1000000);
            put(p,"vm",System.getProperty("java.vm.name"));put(p,"arch",System.getProperty("os.arch"));check();complete=true;return p;
        }finally{if(!complete)remove(dir);}
    }
}
