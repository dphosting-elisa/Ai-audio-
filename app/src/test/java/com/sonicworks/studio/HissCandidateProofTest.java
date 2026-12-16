package com.sonicworks.studio;

import org.junit.Test;
import java.util.Random;
import java.util.List;
import static org.junit.Assert.*;

public class HissCandidateProofTest {
    private static final int F=HissEvidence.FRAMES;
    private static final HissSpectralCore.Profile PROFILE=(t,b)->10*Math.log10(.001*.001*2048*.375);
    private static float[] input(){
        float[] x=new float[F*24];Random r=new Random(216);
        for(int i=0;i<x.length;i++){
            int w=i/F;
            x[i]=(float)(r.nextGaussian()*.001+(w%4>=2?.08*Math.sin(2*Math.PI*375*i/48000.0):0));
        }
        return x;
    }
    @Test public void unchangedCandidateCannotPassObjective()throws Exception{
        float[] x=input();var e=HissEvidence.inspect(x,48000,1,PROFILE);
        assertTrue(e.supported());
        var p=HissCandidateProof.verify(x,x,48000,1,e);
        assertTrue(p.safe());assertFalse(p.objective());assertFalse(p.adaptiveEligible());assertEquals(0,p.changedSamples());
    }
    @Test public void knownQuietReductionAndProtectedMusicPass()throws Exception{
        float[] x=input(),y=x.clone();var e=HissEvidence.inspect(x,48000,1,PROFILE);
        for(var r:e.regions())if(r.kind()==HissEvidence.Kind.QUIET_BROADBAND)
            for(int i=r.start();i<r.start()+F;i++)y[i]*=.5f;
        var p=HissCandidateProof.verify(x,y,48000,1,e);
        assertTrue(p.detail(),p.adaptiveEligible());assertEquals(6.0206,p.medianTargetDb(),.01);
    }
    @Test public void indiscriminateAttenuationFailsProtection()throws Exception{
        float[] x=input(),y=x.clone();var e=HissEvidence.inspect(x,48000,1,PROFILE);
        for(int i=0;i<y.length;i++)y[i]*=.5f;
        var p=HissCandidateProof.verify(x,y,48000,1,e);
        assertTrue(p.objective());assertFalse(p.safe());assertFalse(p.adaptiveEligible());
    }
    @Test public void unsupportedAdaptiveBorrowsOriginalWithoutRendering()throws Exception{
        float[] x=new float[F*4];var e=HissEvidence.inspect(x,48000,1,PROFILE);
        float[][] anchors=new float[4][1025];for(float[] a:anchors)java.util.Arrays.fill(a,-40);
        var profile=HissProfileCandidate.fit(new double[]{1,2,3,4},anchors);
        var result=HissResearchTrial.adaptive(x,48000,1,profile,e);
        assertSame(x,result.pcm());assertFalse(result.changed());assertTrue(result.attempts().isEmpty());
    }
}
