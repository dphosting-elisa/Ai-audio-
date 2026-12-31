package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;

public class CodecMetricsTest {
    @Test public void floatOversRemainUnclamped()throws Exception{
        CodecMetrics m=new CodecMetrics(48000,1);
        for(int i=0;i<48000;i++)m.put(i==2450?1.15:.2*Math.sin(i*.1));
        CodecMetrics.Result r=m.finish();
        assertEquals(48000,r.frames());assertEquals(1,r.overs());assertEquals(1,r.rails());
        assertEquals(20*Math.log10(1.15),r.samplePeak(),1e-10);
        assertTrue(r.meter().truePeakDb()>=r.samplePeak());
    }
    @Test public void streamingMetricsMatchReferenceRender()throws Exception{
        float[] x=new float[48000*2+22];for(int i=0;i<x.length/2;i++){x[2*i]=(float)(.3*Math.sin(i*.12));x[2*i+1]=(float)(.3*Math.sin(i*.12+.1));}
        AudioEngine.Audio a=new AudioEngine.Audio(x,48000,2);
        CodecMetrics.Result r=CodecMetrics.measure(a);
        assertEquals(AudioEngine.analyse(a,false).lufs(),r.meter().lufs(),1e-8);
        assertEquals(ExportGuard.peak(a),r.meter().truePeakDb(),1e-8);
        assertEquals(AudioEngine.analyse(a,false).correlation(),r.correlation(),1e-8);
        assertEquals(QualityIntelligence.attackCrest(a),r.attack(),1e-8);
        assertEquals(0,r.overs());assertEquals(0,r.rails());
        assertTrue(CodecMetrics.describe(r,r,-1,false,48000).contains("integer decoder may conceal"));
    }
}
