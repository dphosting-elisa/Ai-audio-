package com.sonicworks.studio;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;

public class HissFinalEvidenceTest {
    @Test public void gainCompensatedTargetProofDistinguishesGainFromChange()throws Exception{
        int f=HissEvidence.FRAMES;float[] x=new float[f*24];Random r=new Random(216);
        for(int i=0;i<x.length;i++){int w=i/f;x[i]=(float)(r.nextGaussian()*.001+(w%4>=2?.08*Math.sin(2*Math.PI*375*i/48000.0):0));}
        var a=new AudioEngine.Audio(x,48000,1);
        var evidence=HissEvidence.inspect(x,48000,1,(t,b)->10*Math.log10(.001*.001*2048*.375));
        assertTrue(evidence.supported());
        float[] y=x.clone(),z=x.clone();
        for(var window:evidence.regions())if(window.kind()==HissEvidence.Kind.QUIET_BROADBAND)for(int i=window.start();i<window.start()+f;i++)y[i]*=.5f;
        for(int i=0;i<z.length;i++)z[i]=2*y[i];
        var b=new AudioEngine.Audio(y,48000,1);var c=new AudioEngine.Audio(z,48000,1);
        String result=HissFinalEvidence.compare(a,b,c,evidence,-20,-20+20*Math.log10(2));
        assertTrue(result,result.contains("restored 6.02 dB; final 6.02 dB"));
        assertTrue(HissFinalEvidence.compare(a,b,c,null,-20,-14).contains("not measured"));
    }
    @Test public void approvedOffHandoffActuallyRunsExistingEngine()throws Exception{
        float[] x=new float[48000];for(int i=0;i<x.length;i++)x[i]=(float)(.08*Math.sin(2*Math.PI*375*i/48000.0));
        var a=new AudioEngine.Audio(x,48000,1);var s=new HissSession(a);var p=s.render(HissSession.Mode.OFF,0);s.approve(p.revision());
        var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,IntegratedStudio.MODE);
        var receipt=HissMasterHandoff.run(s,p.revision(),e,(n,m)->{});
        assertEquals(p.sourceHash(),receipt.originalHash());assertEquals(p.sourceHash(),receipt.restoredHash());
        assertEquals(PcmFingerprint.sha256(receipt.result().audio()),receipt.finalHash());
        assertTrue(receipt.independentPeakDb()<=-1+.01);assertEquals(a.frames(),receipt.result().audio().frames());
        assertEquals(p.sourceHash(),PcmFingerprint.sha256(a));assertNull(receipt.result().alternate());
    }
}
