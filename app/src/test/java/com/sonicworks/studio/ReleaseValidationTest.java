package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReleaseValidationTest {
    @Test public void monoCancellationAndRange()throws Exception{
        int rate=48000;float[] p=new float[rate*4];
        for(int i=0;i<rate*2;i++){float x=(float)(.25*Math.sin(i*.1));p[i*2]=x;p[i*2+1]=i<rate?x:-x;}
        AudioEngine.Audio a=new AudioEngine.Audio(p,rate,2);
        var good=ReleaseValidation.playback(a,0,rate,null);
        var bad=ReleaseValidation.playback(a,rate,rate*2,null);
        assertEquals(0,good.monoLoss(),1e-8);assertTrue(bad.monoLoss()<-100);
        assertEquals(0,good.severeWindows());assertTrue(bad.severeWindows()>0);
    }
    @Test public void frozenReferenceBands() {
        double[] s={.01,.03,.09,.22,.20,.16,.12,.10,.06,.01};
        double[] r={.02,.04,.10,.18,.18,.14,.16,.12,.05,.01};
        var better=ReleaseValidation.referenceDistance(s,r,r,48000,48000);
        assertTrue(better.bands()>=5);assertTrue(better.before()>0);assertEquals(0,better.after(),0);
        var missing=ReleaseValidation.referenceDistance(new double[10],r,r,48000,48000);
        assertTrue(Double.isNaN(missing.before()));
    }
    @Test public void detectsTruePeakWithoutSampleOvers()throws Exception{
        CodecMetrics m=new CodecMetrics(48000,1);
        for(int i=0;i<48000;i++)m.put(.99*Math.sin(Math.PI*i/2+Math.PI/4)/Math.sqrt(.5));
        CodecMetrics.Result r=m.finish();
        assertEquals(0,r.overs());assertTrue(r.interpolatedOvers()>0);assertTrue(r.meter().truePeakDb()>0);
        assertTrue(r.firstInterpolatedOver()>=0);assertTrue(r.truePeakFrame()>=0);
    }
}
