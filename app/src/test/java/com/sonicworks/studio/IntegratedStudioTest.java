package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;

public class IntegratedStudioTest {
    static Audio fixture(double amplitude,int frames){
        int rate=16000;float[] pcm=new float[frames*2];
        for(int i=0;i<frames;i++){double t=i/(double)rate;pcm[2*i]=(float)(amplitude*Math.sin(2*Math.PI*440*t));pcm[2*i+1]=(float)(amplitude*.8*Math.sin(2*Math.PI*440*t+.1));}
        return new Audio(pcm,rate,2);
    }
    @Test public void unchangedRestorationMatchesDirectMasteringOnTrimWithManualEdits()throws Exception{
        var a=fixture(.12,12000);float[] original=a.pcm().clone();
        var e=new Edit(123,10123,.01,.02,1,-.5,.3,.8,-14,-1,IntegratedStudio.MODE);
        var integrated=render(a,e);var direct=render(a,MasterExpansion.withMode(e,"Adaptive Arbitration"));
        assertEquals(10000,integrated.audio().frames());assertArrayEquals(original,a.pcm(),0);
        assertEquals(direct.before(),integrated.before());assertEquals(direct.after(),integrated.after());
        assertEquals(PcmFingerprint.sha256(direct.audio()),PcmFingerprint.sha256(integrated.audio()));
        assertTrue(integrated.report().contains("Restoration retained selected source PCM exactly"));
    }
    @Test public void changedRestorationMatchesExplicitSequentialWorkflow()throws Exception{
        var a=fixture(.98,10000);float[] original=a.pcm().clone();
        var e=new Edit(100,9000,0,0,0,0,0,.8,-14,-1,IntegratedStudio.MODE);
        var restore=render(a,MasterExpansion.withMode(e,"Restoration Lab"));
        assertFalse(IntegratedStudio.sameSelection(a,e.start(),restore.audio()));
        var direct=render(restore.audio(),IntegratedStudio.rebase(e,0,restore.audio().frames(),"Adaptive Arbitration"));
        var integrated=renderForStudio(a,e,(p,s)->{},null);
        assertEquals(restore.before(),integrated.before());assertEquals(direct.after(),integrated.after());
        assertEquals(PcmFingerprint.sha256(direct.audio()),PcmFingerprint.sha256(integrated.audio()));
        assertEquals(PcmFingerprint.sha256(restore.audio()),PcmFingerprint.sha256(integrated.alternate()));
        assertEquals("Restored pre-master (not mastered)",integrated.alternateName());
        assertTrue(ExportGuard.within(integrated.audio(),-1+.01));assertArrayEquals(original,a.pcm(),0);
    }
    @Test public void selectionComparisonUsesRawBitsAndOffsets()throws Exception{
        var a=new Audio(new float[]{.5f,-0f,.1f,.2f},16000,1);
        assertTrue(IntegratedStudio.sameSelection(a,1,new Audio(new float[]{-0f,.1f},16000,1)));
        assertFalse(IntegratedStudio.sameSelection(a,1,new Audio(new float[]{0f,.1f},16000,1)));
        assertFalse(IntegratedStudio.sameSelection(a,3,new Audio(new float[]{.2f,.1f},16000,1)));
    }
    @Test public void integratedRejectsInvalidSelection()throws Exception{
        var a=fixture(.1,1000);
        try{render(a,new Edit(0,1001,0,0,0,0,0,.8,-14,-1,IntegratedStudio.MODE));fail("invalid selection");}catch(java.io.IOException expected){}
    }
}
