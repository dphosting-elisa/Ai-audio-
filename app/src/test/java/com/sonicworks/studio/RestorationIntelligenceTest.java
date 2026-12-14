package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;
public class RestorationIntelligenceTest {
    @Test public void actualOverlapAddAtUnityReconstructsEdgesAndPartialHops()throws Exception{
        for(int rate:new int[]{16000,44100,48000})for(int channels:new int[]{1,2})for(int frames:new int[]{1,1023,1024,1025,4099}){
            double err=RestorationTestLab.unityError(rate,channels,frames);assertTrue("unity error "+err,err<=1e-6);
        }
    }
    @Test public void originalNoiseFailureMustImproveOrBuildFails()throws Exception{
        var f=RestorationTestLab.globalFixture("noise");var a=f.damaged();
        var r=RestorationLab.render(a,new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,f.mode()),(p,s)->{},null);
        double before=RestorationTestLab.error(f.clean(),a),after=RestorationTestLab.error(f.clean(),r.audio());
        assertTrue(r.report()+"; RMSE "+before+" -> "+after,after<before*.95);
        assertTrue(r.report(),r.report().contains("global repairs accepted 1"));
    }
    @Test public void rumbleRetriesPreserveOriginalAndNeverRelaxGuards()throws Exception{
        var f=RestorationTestLab.globalFixture("rumble");var a=f.damaged();String hash=PcmFingerprint.sha256(a);
        var r=RestorationLab.render(a,new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,f.mode()),(p,s)->{},null);
        assertEquals(hash,PcmFingerprint.sha256(a));assertTrue(r.report(),r.report().contains("Reduced global retry"));
        assertTrue(r.report(),RestorationTestLab.error(f.clean(),r.audio())<=RestorationTestLab.error(f.clean(),a)+1e-9);
    }
    @Test public void newControlsExerciseAdditionalInputs()throws Exception{
        for(var f:new RestorationTestLab.GlobalFixture[]{RestorationTestLab.globalFixture("noise",44100,2,1234),RestorationTestLab.globalFixture("noise-coloured",48000,2,573),RestorationTestLab.globalFixture("mixed")}){
            assertTrue(RestorationTestLab.error(f.clean(),f.damaged())>0);
            String report=RestorationTestLab.globalReport(f);assertTrue(report.contains("Full-track RMSE"));assertFalse(report.contains("NaN"));
        }
        assertTrue(RestorationTestLab.transientControl().contains("PASS"));
    }
}
