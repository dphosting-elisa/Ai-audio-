package com.sonicworks.studio;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.List;
import static com.sonicworks.studio.RefinementDsp.*;

public final class StreamingFinishTest {
    private static AudioEngine.Audio source(){
        int rate=48000,frames=rate*9;float[] samples=new float[frames*2];
        for(int i=0;i<frames;i++){
            double t=i/(double)rate,env=.7+.16*Math.sin(2*Math.PI*.31*t);
            samples[2*i]=(float)(env*(.12*Math.sin(2*Math.PI*330*t)+.035*Math.sin(2*Math.PI*800*t)));
            samples[2*i+1]=(float)(env*(.11*Math.sin(2*Math.PI*330*t)+.028*Math.cos(2*Math.PI*800*t)));
        }
        return new AudioEngine.Audio(samples,rate,2);
    }
    private static RefinementSession.Result eq(AudioEngine.Audio source)throws Exception{
        Recipe recipe=new Recipe("Synthetic EQ",List.of(new Filter(Kind.PEAK,800,1.15,-.75)),List.of(),0,0);
        var advice=new RefinementAdvisor.Advice(recipe,"Synthetic control",List.of(),List.of(),0);
        var proposal=new RefinementSession.Proposal(recipe,false,advice,PcmFingerprint.sha256(source),"synthetic");
        return RefinementSession.render(source,proposal);
    }
    @Test public void eqThenNeutralFinishPreservesOriginalAndFinalPeak()throws Exception{
        var original=source();String hash=PcmFingerprint.sha256(original);var tonal=eq(original);
        var finalResult=StreamingFinish.render(original,tonal,-14,-1);
        RefinementSession.verifyIdentity(original,tonal);
        RefinementSession.verifyIdentity(original,finalResult);
        assertEquals(hash,PcmFingerprint.sha256(original));
        assertEquals(original.frames(),finalResult.audio().frames());
        assertEquals(-1,finalResult.ceilingDb(),0);
        assertTrue(finalResult.exportable());
        assertTrue(ExportGuard.verify(finalResult.audio(),-1)<=-1);
        assertTrue(finalResult.report().contains("No second tonal EQ"));
    }
    @Test public void peakCeilingCanLeaveLoudnessBelowGoal()throws Exception{
        var original=source();var tonal=eq(original);
        var finalResult=StreamingFinish.render(original,tonal,-9,-2);
        assertTrue(finalResult.outLufs()< -9);
        assertTrue(ExportGuard.verify(finalResult.audio(),-2)<=-2);
        assertEquals(PcmFingerprint.sha256(original),tonal.sourcePcm());
    }
    @Test public void staleEqAndInvalidGoalsAreRefused()throws Exception{
        var original=source();var tonal=eq(original);
        try{StreamingFinish.render(original,tonal,-8,-1);fail("Invalid goal admitted");}catch(java.io.IOException expected){}
        tonal.audio().pcm()[5]+=.01f;
        try{StreamingFinish.render(original,tonal,-14,-1);fail("Changed EQ admitted");}catch(java.io.IOException expected){}
    }
}
