package com.sonicworks.studio;

import java.io.IOException;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class AstraSessionTest {
    private static final int RATE=48000;
    private static List<AstraProfile.Region> refs(){
        return List.of(new AstraProfile.Region(.4,.9),new AstraProfile.Region(4.4,4.9),
                new AstraProfile.Region(12.4,12.9),new AstraProfile.Region(16.4,16.9));
    }
    private static AudioEngine.Audio mix(boolean broadband){
        float[] x=new float[RATE*20*2];Random r=new Random(216);
        for(int i=0;i<x.length/2;i++){
            double t=i/(double)RATE;boolean gap=t%4<1.3;
            double tone=.05*Math.sin(2*Math.PI*375*t)+(gap?0:.02*Math.sin(2*Math.PI*6000*t));
            for(int c=0;c<2;c++)x[2*i+c]=(float)(tone+(broadband?.001*r.nextGaussian():0));
        }
        return new AudioEngine.Audio(x,RATE,2);
    }
    @Test public void manualAstraRequiresAcknowledgementAndPreservesSourceThroughMastering()throws Exception{
        var a=mix(true);String hash=PcmFingerprint.sha256(a);var s=new HissSession(a);
        try{
            var p=s.render(HissSession.Mode.MODERATE,0,HissSession.Method.ASTRA_MANUAL,refs());
            assertTrue(p.detail(),p.handoffEligible());assertTrue(p.needsReview());assertNotNull(p.astra());
            assertEquals(HissSession.Method.ASTRA_MANUAL,p.astra().method());
            assertEquals(4,p.astra().references().size());assertTrue(p.astra().band().available());
            assertTrue(p.astra().band().medianDb()>1);
            assertNotEquals(hash,p.candidateHash());assertEquals(hash,PcmFingerprint.sha256(a));
            try{s.approve(p.revision());fail("Astra audition acknowledgement mandatory");}catch(IOException expected){}
            s.approve(p.revision(),true);
            assertSame(p.audio(),s.approvedForMaster(p.revision()));
            var edit=new AudioEngine.Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,IntegratedStudio.MODE);
            var receipt=HissMasterHandoff.run(s,p.revision(),edit,(n,m)->{});
            assertEquals(p.candidateHash(),receipt.restoredHash());
            assertTrue(receipt.result().report().contains("ASTRA_MANUAL"));
            assertTrue(receipt.result().report().contains("Before mastering: Selected-reference"));
            assertTrue(receipt.result().report().contains("Final master: Selected-reference"));
            assertTrue(receipt.independentPeakDb()<=-.99);
            assertEquals(hash,PcmFingerprint.sha256(a));
            var off=s.render(HissSession.Mode.OFF,0);
            assertNull(off.astra());assertSame(a,off.audio());
            try{s.approvedForMaster(p.revision());fail();}catch(IOException expected){}
        }finally{s.close();}
    }
    @Test public void cleanToneSilenceAndWrongExactRecordingCannotSilentlyBecomeAstraCandidate()throws Exception{
        var clean=mix(false);var s=new HissSession(clean);
        try{
            var p=s.render(HissSession.Mode.STRONG,0,HissSession.Method.ASTRA_DISCOVERED,List.of());
            assertFalse(p.handoffEligible());assertSame(clean,p.audio());
            try{s.approve(p.revision(),true);fail();}catch(IOException expected){}
            try{s.render(HissSession.Mode.STRONG,0,HissSession.Method.ASTRA_EXACT,List.of());fail();}
            catch(IOException expected){}
            assertNull(s.current());
            try{s.render(HissSession.Mode.STRONG,0,HissSession.Method.ASTRA_UNLOCKED_TRIAL,List.of());fail();}
            catch(IOException expected){assertTrue(expected.getMessage().contains("fixed timestamps"));}
            assertNull(s.current());
            var bypass=s.render(HissSession.Mode.OFF,0);
            s.approve(bypass.revision());assertSame(clean,s.approvedForMaster(bypass.revision()));
        }finally{s.close();}
        var silent=new AudioEngine.Audio(new float[2*RATE*20],RATE,2);var t=new HissSession(silent);
        try{
            var p=t.render(HissSession.Mode.STRONG,0,HissSession.Method.ASTRA_MANUAL,refs());
            assertFalse(p.handoffEligible());assertSame(silent,p.audio());
        }finally{t.close();}
    }
    @Test public void intendedBroadbandTextureIsNotAutomaticallyApprovedEvenIfProfileExists()throws Exception{
        // Mathematically the same kind of energy as hiss, but treated as intentional material.
        // No detector is entitled to infer the artist's intent.
        var a=mix(true);var s=new HissSession(a);
        try{
            var off=s.render(HissSession.Mode.OFF,0);s.approve(off.revision());
            for(var method:new HissSession.Method[]{HissSession.Method.ASTRA_EXACT,HissSession.Method.ASTRA_DISCOVERED,HissSession.Method.ASTRA_MANUAL,HissSession.Method.ASTRA_UNLOCKED_TRIAL}){
                var p=s.render(HissSession.Mode.ADAPTIVE,0,method,method==HissSession.Method.ASTRA_MANUAL?refs():List.of());
                assertFalse(p.handoffEligible());assertSame(a,p.audio());
                try{s.approve(p.revision(),true);fail();}catch(IOException expected){}
            }
            try{s.approvedForMaster(off.revision());fail();}catch(IOException expected){}
        }finally{s.close();}
    }
}
