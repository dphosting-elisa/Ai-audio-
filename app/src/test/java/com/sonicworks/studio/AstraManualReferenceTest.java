package com.sonicworks.studio;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import static org.junit.Assert.*;

public class AstraManualReferenceTest {
    private static List<AstraProfile.Region> regions(){
        return List.of(new AstraProfile.Region(.4,.9),new AstraProfile.Region(4.4,4.9),
                new AstraProfile.Region(12.4,12.9),new AstraProfile.Region(16.4,16.9));
    }
    @Test public void manualReferenceEstimationUsesSelectedGapsAndOriginalStaysUnchanged()throws Exception{
        float[] x=new float[48000*20*2];Random r=new Random(216);
        for(int i=0;i<x.length/2;i++){
            double t=i/48000.0;boolean gap=t%4<1.3;
            double tone=.05*Math.sin(2*Math.PI*375*t)+(gap?0:.02*Math.sin(2*Math.PI*6000*t));
            for(int c=0;c<2;c++)x[2*i+c]=(float)(tone+.001*r.nextGaussian());
        }
        var a=new AudioEngine.Audio(x,48000,2);String hash=PcmFingerprint.sha256(a);
        var p=AstraRelativeProfile.estimateManual(a,regions());
        assertTrue(p.detail(),p.available());assertEquals(4,p.references().size());assertTrue(p.anchors()>=4);
        assertEquals(hash,PcmFingerprint.sha256(a));
        assertTrue(Double.isFinite(p.profile().db(4,250)));
        try{p.references().clear();fail();}catch(UnsupportedOperationException expected){}
    }
    @Test public void overlapAndInvalidRangeRejectedAndSilenceNotApproved()throws Exception{
        var a=new AudioEngine.Audio(new float[48000*20*2],48000,2);
        assertFalse(AstraRelativeProfile.estimateManual(a,regions()).available());
        var bad=new ArrayList<>(regions());bad.set(1,new AstraProfile.Region(.8,1.3));
        try{AstraRelativeProfile.estimateManual(a,bad);fail();}catch(IllegalArgumentException expected){}
        bad=new ArrayList<>(regions());bad.set(1,new AstraProfile.Region(19.8,20.3));
        try{AstraRelativeProfile.estimateManual(a,bad);fail();}catch(IllegalArgumentException expected){}
        try{AstraRelativeProfile.estimateManual(a,List.of(regions().get(0)));fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void selectedBandEvidenceDistinguishesGainFromReduction()throws Exception{
        int frames=48000*2;float[] x=new float[frames*2],y=x.clone(),z=x.clone();
        for(int i=0;i<frames;i++){
            double t=i/48000.0,l=.1*Math.sin(2*Math.PI*375*t),h=.01*Math.sin(2*Math.PI*6000*t);
            for(int c=0;c<2;c++){int j=2*i+c;x[j]=(float)(l+h);y[j]=(float)(l+.25*h);z[j]=y[j]*2;}
        }
        var a=new AudioEngine.Audio(x,48000,2);var b=new AudioEngine.Audio(y,48000,2);var c=new AudioEngine.Audio(z,48000,2);
        var r=List.of(new AstraProfile.Region(.25,.75),new AstraProfile.Region(1,1.5));
        var first=AstraBandEvidence.compare(a,b,r,0);var finalReport=AstraBandEvidence.compare(a,c,r,20*Math.log10(2));
        assertTrue(first.available());assertEquals(2,first.readings().size());
        assertEquals(12.0412,first.medianDb(),.001);assertEquals(first.medianDb(),finalReport.medianDb(),1e-7);
        assertEquals(0,first.readings().get(0).lowChangeDb(),.001);
        var silence=new AudioEngine.Audio(new float[x.length],48000,2);
        var missing=AstraBandEvidence.compare(silence,silence,r,0);
        assertFalse(missing.available());assertTrue(Double.isNaN(missing.medianDb()));assertTrue(missing.describe().contains("not measured"));
    }
}
