package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.util.List;
import static com.sonicworks.studio.RefinementDsp.*;

public class RefinementSessionTest {
    private static AudioEngine.Audio source(){
        int rate=48000,n=rate*9;float[] x=new float[n*2];
        for(int i=0;i<n;i++){double t=i/(double)rate,e=.7+.16*Math.sin(2*Math.PI*.31*t);
            x[2*i]=(float)(e*(.12*Math.sin(2*Math.PI*330*t)+.035*Math.sin(2*Math.PI*800*t)));
            x[2*i+1]=(float)(e*(.11*Math.sin(2*Math.PI*330*t)+.028*Math.cos(2*Math.PI*800*t)));
        }return new AudioEngine.Audio(x,rate,2);
    }
    private static RefinementSession.Proposal proposal(AudioEngine.Audio x,Recipe r)throws Exception{
        var advice=new RefinementAdvisor.Advice(r,"Synthetic control",List.of(),List.of(),0);
        return new RefinementSession.Proposal(r,false,advice,PcmFingerprint.sha256(x),"synthetic-not-an-anchor");
    }
    @Test public void verifiedApplicationBoundary()throws Exception{
        var x=source();String old=PcmFingerprint.sha256(x);
        var p=proposal(x,new Recipe("Synthetic",List.of(new Filter(Kind.PEAK,800,1.15,-.75)),List.of(),0,0));
        var r=RefinementSession.render(x,p);
        assertEquals(old,PcmFingerprint.sha256(x));assertEquals(x.frames(),r.audio().frames());
        assertEquals(x.rate(),r.audio().rate());assertEquals(x.channels(),r.audio().channels());
        assertNotEquals(old,r.outputPcm());assertTrue(Math.abs(r.srcLufs()-r.outLufs())<=RefinementSession.MATCH_LU);
        assertTrue(r.exportable());RefinementSession.verifyIdentity(x,r);
        ByteArrayOutputStream wav=new ByteArrayOutputStream();
        AudioEngine.writeWav(wav,r.audio(),24,1,true);
        var rd=DeliveryReadback.verify(new ByteArrayInputStream(wav.toByteArray()),r.audio(),false);
        assertEquals(x.frames(),rd.frames());assertEquals(x.rate(),rd.rate());assertEquals(2,rd.channels());
        assertTrue(rd.meter().truePeakDb()<0);assertTrue(Math.abs(rd.meter().lufs()-r.outLufs())<=.10);
        File flac=File.createTempFile("refinement-test-",".flac");
        try{FlacWriter.writeFile(flac,r.audio(),true);try(InputStream in=new FileInputStream(flac)){var rf=DeliveryReadback.verify(in,r.audio(),true);assertEquals(rd.frames(),rf.frames());assertEquals(rd.rate(),rf.rate());assertTrue(rf.meter().truePeakDb()<0);}}
        finally{assertTrue(flac.delete());}
        r.audio().pcm()[10]+=.01f;
        try{RefinementSession.verifyIdentity(x,r);fail("Stale PCM admitted");}catch(IOException expected){}
    }
    @Test public void unapprovedAndStaleSourceRefused()throws Exception{
        var x=source();var none=proposal(x,new Recipe("None",List.of(),List.of(),0,0));
        try{RefinementSession.render(x,none);fail("Bypass rendered");}catch(IOException expected){}
        var p=proposal(x,new Recipe("Synthetic",List.of(new Filter(Kind.PEAK,800,1,-.75)),List.of(),0,0));
        x.pcm()[5]+=.01f;
        try{RefinementSession.render(x,p);fail("Changed source admitted");}catch(IOException expected){}
    }
}
