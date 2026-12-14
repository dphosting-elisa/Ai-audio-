package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;

public class CandidateReuseTest {
    static Audio fixture() {
        int rate=24000;float[] x=new float[rate*4*2];
        for(int i=0;i<x.length/2;i++){double t=i/(double)rate;
            x[2*i]=(float)(.12*Math.sin(2*Math.PI*220*t)+.03*Math.sin(2*Math.PI*3200*t));
            x[2*i+1]=(float)(.11*Math.sin(2*Math.PI*220*t)+.02*Math.sin(2*Math.PI*3500*t));}
        return new Audio(x,rate,2);
    }
    @Test public void qualifiedScratchReusesExactPcmButRechecksEvidence()throws Exception{
        var source=fixture();var foundation=new Audio(source.pcm().clone(),source.rate(),2);var metrics=analyse(foundation);
        var e=new Edit(0,foundation.frames(),0,0,0,0,0,.8,metrics.lufs(),-1,"Adaptive Arbitration");
        var s=new MasterExpansion.Session(new Result(foundation,metrics,metrics,""),e,false);
        int[] dsp={0},checks={0};
        MasterExpansion.Effect effect=a->{dsp[0]++;for(int i=0;i<a.pcm().length;i++)a.pcm()[i]*=.99f;return "test effect";};
        MasterExpansion.Evidence evidence=(a,sig)->{checks[0]++;return new ExpansionEvidence.Check(true,"test evidence");};
        assertTrue(s.trial("Comparison high-band qualification fixture",effect,evidence));
        var prepared=s.lastPrepared;assertNotNull(prepared);float[] expected=s.current.pcm().clone();var measured=s.metrics;
        MasterExpansion.resetComparison(s,foundation);
        assertTrue(s.trial("Comparison fixture",effect,evidence,prepared));
        assertEquals(1,dsp[0]);assertEquals(2,checks[0]);assertArrayEquals(expected,s.current.pcm(),0);assertEquals(measured,s.metrics);
        MasterExpansion.resetComparison(s,foundation);
        assertTrue(s.trial("Comparison fixture",effect,evidence));
        assertEquals(2,dsp[0]);assertArrayEquals(expected,s.current.pcm(),0);assertEquals(measured,s.metrics);
        assertEquals(3,s.tried);assertArrayEquals(source.pcm(),foundation.pcm(),0);
    }
    @Test public void reusedCandidateCannotBypassNewEvidenceRejection()throws Exception{
        var a=fixture();var m=analyse(a);var e=new Edit(0,a.frames(),0,0,0,0,0,.8,m.lufs(),-1,"Adaptive Arbitration");
        var s=new MasterExpansion.Session(new Result(a,m,m,""),e,false);
        assertTrue(s.trial("Comparison high-band qualification fixture",x->"unchanged",(x,sig)->new ExpansionEvidence.Check(true,"yes")));
        var prepared=s.lastPrepared;MasterExpansion.resetComparison(s,a);
        assertFalse(s.trial("Comparison fixture",x->{fail("must reuse");return "";},(x,sig)->new ExpansionEvidence.Check(false,"new objective failed"),prepared));
        assertSame(a,s.current);assertEquals(0,s.accepted);
    }
    @Test public void staleSnapshotCannotReuseOverwrittenScratch()throws Exception{
        var a=fixture();var m=analyse(a);var e=new Edit(0,a.frames(),0,0,0,0,0,.8,m.lufs(),-1,"Adaptive Arbitration");
        var s=new MasterExpansion.Session(new Result(a,m,m,""),e,false);
        MasterExpansion.Evidence yes=(x,sig)->new ExpansionEvidence.Check(true,"yes");
        assertTrue(s.trial("Comparison high-band qualification fixture",x->"unchanged",yes));
        var stale=s.lastPrepared;MasterExpansion.resetComparison(s,a);
        assertTrue(s.trial("Comparison intervening trial",x->"unchanged",yes));
        MasterExpansion.resetComparison(s,a);
        int[] calls={0};assertTrue(s.trial("Comparison fixture",x->{calls[0]++;return "fresh";},yes,stale));
        assertEquals(1,calls[0]);
    }
    @Test public void fingerprintIsStableAndSensitiveToRawPcmAndFormat()throws Exception{
        var a=new Audio(new float[]{0f,1f,-1f,-0f},48000,2);var b=new Audio(a.pcm().clone(),48000,2);
        String hash=PcmFingerprint.sha256(a);assertEquals(64,hash.length());assertEquals(hash,PcmFingerprint.sha256(b));
        assertNotEquals(hash,PcmFingerprint.sha256(new Audio(b.pcm(),44100,2)));
        assertNotEquals(hash,PcmFingerprint.sha256(new Audio(b.pcm(),48000,1)));
        b.pcm()[3]=0f;assertNotEquals(hash,PcmFingerprint.sha256(b));
    }
}
