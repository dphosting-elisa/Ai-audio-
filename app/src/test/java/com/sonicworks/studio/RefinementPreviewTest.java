package com.sonicworks.studio;

import java.util.List;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;
import static com.sonicworks.studio.RefinementDsp.*;

public class RefinementPreviewTest {
    private static Audio source(){
        int rate=48000;float[] samples=new float[rate*6*2];Random r=new Random(32);
        for(int i=0;i<samples.length;i+=2){
            double t=(double)(i/2)/rate;float a=(float)(.09*Math.sin(2*Math.PI*700*t)+r.nextGaussian()*.025);
            samples[i]=a;samples[i+1]=(float)(a*.8+r.nextGaussian()*.022);
        }
        return new Audio(samples,rate,2);
    }
    private static RefinementSession.Proposal proposal(Audio audio)throws Exception{
        // Deliberately fixed reference gain differs by more than full-track .2 LU tolerance.
        // Preview may level-match playback but must never change the reference DSP or claim a full export.
        var recipe=new Recipe("Synthetic reference",List.of(new Filter(Kind.PEAK,700,.9,-1.2)),List.of(),0,1.5);
        var analysis=new RefinementAdvisor.Advice(new Recipe("Diagnostic",List.of(),List.of(),0,0),"fixture",List.of(),List.of(),0);
        return new RefinementSession.Proposal(recipe,true,analysis,PcmFingerprint.sha256(audio),"synthetic");
    }
    private static Audio scaled(Audio a,double gain){
        float[] dst=a.pcm().clone();for(int i=0;i<dst.length;i++)dst[i]=(float)(dst[i]*gain);
        return new Audio(dst,a.rate(),a.channels());
    }
    @Test public void previewUsesGainOnlyAndPreservesSource()throws Exception{
        Audio source=source();var plan=proposal(source);
        var preview=RefinementSession.preview(source,plan);
        assertEquals(plan.sourcePcm(),PcmFingerprint.sha256(source));
        assertEquals(source.frames(),preview.range().frames());
        assertArrayEquals(RefinementDsp.render(source.pcm(),source.rate(),plan.recipe()),preview.refined().pcm(),0f);
        assertArrayEquals(source.pcm(),preview.original().pcm(),0f);
        Audio a=scaled(preview.original(),preview.originalGain()),b=scaled(preview.refined(),preview.refinedGain());
        assertTrue(Math.abs(analyse(a,false).lufs()-analyse(b,false).lufs())<=.10);
        assertTrue(ExportGuard.peak(a)<=-.24);
        assertTrue(ExportGuard.peak(b)<=-.24);
        assertTrue(preview.report().contains("QUICK AUDITION ONLY"));
        assertTrue(preview.report().contains("No excerpt export"));
        assertEquals(1.5,plan.recipe().postDb(),0);
        RefinementSession.verifyPreviewIdentity(source,preview);
        source.pcm()[0]+=.01f;
        try{RefinementSession.verifyPreviewIdentity(source,preview);fail("stale source accepted");}
        catch(java.io.IOException expected){assertTrue(expected.getMessage().contains("Stale"));}
    }
    @Test public void staleProposalCannotPreview()throws Exception{
        Audio source=source();var plan=proposal(source);source.pcm()[2]+=.01f;
        try{RefinementSession.preview(source,plan);fail("stale proposal accepted");}
        catch(java.io.IOException expected){assertTrue(expected.getMessage().contains("no longer matches"));}
    }
}
