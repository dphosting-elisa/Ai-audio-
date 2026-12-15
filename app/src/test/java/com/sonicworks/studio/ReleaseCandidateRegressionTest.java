package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReleaseCandidateRegressionTest{
    @Test public void matchedRangeTranslationReadOnly()throws Exception{
        int rate=44100;float[] x=new float[rate*2*3];
        for(int i=0;i<x.length/2;i++){x[2*i]=(float)(.2*Math.sin(i*.14));x[2*i+1]=(float)(.2*Math.sin(i*.14+.2));}
        AudioEngine.Audio a=new AudioEngine.Audio(x,rate,2);
        float[] y=java.util.Arrays.copyOfRange(x,rate*2,rate*4);
        for(int i=0;i<y.length;i++)y[i]*=1.25f;
        AudioEngine.Audio b=new AudioEngine.Audio(y,rate,2);
        String before=PcmFingerprint.sha256(b),original=PcmFingerprint.sha256(a);
        var check=ReleaseValidation.translationCheck(a,rate,rate*2,b,null);
        assertTrue(check.status(),check.status().startsWith("PASS"));
        assertEquals(before,PcmFingerprint.sha256(b));assertEquals(original,PcmFingerprint.sha256(a));
        assertTrue(ReleaseValidation.referenceCheck(a,rate,rate*2,b,null,rate).status().startsWith("SKIPPED"));
        assertTrue(ReleaseValidation.translationCheck(a,0,rate*2,b,null).status().startsWith("INCOMPLETE"));
    }
    @Test public void referenceActualSpectrumReadOnly()throws Exception{
        int rate=48000;float[] x=new float[rate*2];java.util.Random r=new java.util.Random(421);
        for(int i=0;i<x.length;i++)x[i]=(r.nextFloat()-.5f)*.2f;
        AudioEngine.Audio a=new AudioEngine.Audio(x,rate,1);
        StudioDiagnostics.Scan scan=StudioDiagnostics.scan(a);
        String hash=PcmFingerprint.sha256(a);
        var result=ReleaseValidation.referenceCheck(a,0,a.frames(),a,scan,rate);
        assertTrue(result.status(),result.status().startsWith("MEASURED"));
        assertEquals(hash,PcmFingerprint.sha256(a));
    }
}
