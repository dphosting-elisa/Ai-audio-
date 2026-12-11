package com.sonicworks.studio;
import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
/** Local/private-runner benchmark, opt in using SONICWORKS_BENCHMARK_DIR. Never commits audio. */
public class MusicBenchmarkTest {
    @Test public void privateWavBenchmark()throws Exception{
        String dir=System.getenv("SONICWORKS_BENCHMARK_DIR");org.junit.Assume.assumeTrue("Opt-in private WAV benchmark",dir!=null&&!dir.isBlank());
        File[] wav=new File(dir).listFiles(f->f.isFile()&&f.getName().toLowerCase(Locale.ROOT).endsWith(".wav"));
        assertNotNull("Benchmark folder unavailable",wav);assertTrue("No WAV files",wav.length>0);Arrays.sort(wav,Comparator.comparing(File::getName));
        File reports=new File(System.getProperty("user.dir"),"build/private-benchmark");reports.mkdirs();
        try(PrintWriter csv=new PrintWriter(new File(reports,"metrics.csv"))){
            csv.println("track,mode,source_lufs,master_lufs,estimated_peak,independent_peak,crest,correlation,attack,seconds");
            for(int i=0;i<wav.length;i++){
                var a=AudioEngine.readWav(wav[i]);var before=AudioEngine.analyse(a);
                for(String mode:new String[]{"Natural Master","Auto Producer Pro v4","Auto Producer Pro v7","Auto Producer Pro v8"}){
                    long start=System.nanoTime();var r=AudioEngine.render(a,new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,mode));var m=r.after();double peak=ExportGuard.peak(r.audio());
                    csv.printf(Locale.US,"%d,%s,%.3f,%.3f,%.3f,%.3f,%.3f,%.5f,%.3f,%.2f%n",i+1,mode,before.lufs(),m.lufs(),m.estimatedPeak(),peak,m.samplePeak()-m.rms(),m.correlation(),QualityIntelligence.attackCrest(r.audio()),(System.nanoTime()-start)/1e9);csv.flush();
                    try(PrintWriter report=new PrintWriter(new File(reports,"track-"+(i+1)+"-"+mode.replace(' ','-')+".txt"))){report.println(r.report());}
                    assertTrue("Engine peak guard",m.estimatedPeak()<=-1+.01);assertEquals(0,m.clips());assertEquals(a.frames(),r.audio().frames());assertEquals(a.rate(),r.audio().rate());
                    if(mode.endsWith("v8"))assertTrue("Independent peak guard",peak<=-1+.01);
                }
            }
        }
    }
}
