package com.sonicworks.studio;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;

public class HissEvidenceTest {
    private static float[] fixture(boolean addNoise,boolean addMusic){
        int n=HissEvidence.FRAMES*24;float[] x=new float[n];Random r=new Random(216);
        for(int i=0;i<n;i++){
            int w=i/HissEvidence.FRAMES;
            double noise=addNoise?r.nextGaussian()*.001:0;
            // Alternating two quiet windows and two active musical windows.
            double tone=addMusic&&w%4>=2?.08*Math.sin(2*Math.PI*375*i/48000.0):0;
            x[i]=(float)(noise+tone);
        }
        return x;
    }
    private static final HissSpectralCore.Profile NOISE=(t,b)->10*Math.log10(.001*.001*2048*.375);
    @Test public void distributedNoiseWithMusicSupportsTrial()throws Exception{
        float[] x=fixture(true,true);var e=HissEvidence.inspect(x,48000,1,NOISE);
        assertTrue(e.detail(),e.supported());assertEquals(12,e.targets());assertEquals(12,e.protectedCount());
        assertEquals(3,e.occupiedThirds());assertTrue(e.activeContrastDb()>12);
        try{e.regions().clear();fail();}catch(UnsupportedOperationException expected){}
    }
    @Test public void cleanToneAndDigitalSilenceCannotSupportAdaptive()throws Exception{
        var e=HissEvidence.inspect(fixture(false,true),48000,1,NOISE);
        assertFalse(e.supported());assertEquals(0,e.targets());
        var s=HissEvidence.inspect(new float[HissEvidence.FRAMES*4],48000,1,NOISE);
        assertFalse(s.supported());assertEquals(0,s.targets());
    }
    @Test public void stationaryNoiseAloneDoesNotProveUnwantedNoise()throws Exception{
        var e=HissEvidence.inspect(fixture(true,false),48000,1,NOISE);
        assertFalse(e.supported());assertEquals(0,e.protectedCount());
    }
    @Test public void mismatchedProfileFailsEvidence()throws Exception{
        var e=HissEvidence.inspect(fixture(true,true),48000,1,(t,b)->-80);
        assertFalse(e.supported());assertEquals(0,e.targets());
    }
    @Test public void isolatedHighFrequencyToneIsNotBroadband()throws Exception{
        float[] x=new float[HissEvidence.FRAMES*8];for(int i=0;i<x.length;i++)x[i]=(float)(.002*Math.sin(2*Math.PI*6000*i/48000.0));
        var e=HissEvidence.inspect(x,48000,1,NOISE);
        assertFalse(e.supported());assertEquals(0,e.targets());assertEquals(8,e.protectedCount());
    }
    @Test public void cancellationAndInvalidSourceFailClosed()throws Exception{
        float[] x=new float[HissEvidence.FRAMES];x[0]=Float.NaN;
        try{HissEvidence.inspect(x,48000,1,NOISE);fail();}catch(java.io.IOException expected){}
        x[0]=0;Thread.currentThread().interrupt();
        try{HissEvidence.inspect(x,48000,1,NOISE);fail();}catch(java.io.InterruptedIOException expected){}finally{Thread.interrupted();}
    }
}
