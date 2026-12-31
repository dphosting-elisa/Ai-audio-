package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;
public class CumulativeRestorationTest {
    @Test public void mixedCandidateNeverLosesOriginalHumObjective()throws Exception{
        var f=RestorationTestLab.globalFixture("mixed");var a=f.damaged();var proof=new RestorationProof();String hash=PcmFingerprint.sha256(a);
        var r=RestorationLab.render(a,new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab"),(p,s)->{},null,proof);
        assertEquals(hash,PcmFingerprint.sha256(a));assertTrue(r.report(),r.report().contains("Cumulative restoration proof:"));
        assertTrue(r.report(),proof.global.size()>=1&&proof.global.size()<=2);
        assertTrue(proof.verify(r.audio(),r.before(),r.after()).detail(),proof.verify(r.audio(),r.before(),r.after()).pass());
        assertTrue(r.report(),RestorationTestLab.error(f.clean(),r.audio())<RestorationTestLab.error(f.clean(),a));
    }
    @Test public void exactExclusionFiltersLocalEventsAndRetainsOtherRepair()throws Exception{
        assertTrue(RestorationTestLab.exclusionControl(),RestorationTestLab.exclusionControl().contains("PASS"));
    }
    @Test public void complexControlsReportMeasuredOutcome()throws Exception{
        var f=RestorationTestLab.musicalFixture(true);assertTrue(RestorationTestLab.error(f.clean(),f.damaged())>0);
        String s=RestorationTestLab.globalReport(f);assertTrue(s.contains("Full-track RMSE"));assertFalse(s.contains("NaN"));
        var clean=RestorationTestLab.musicalFixture(false);assertEquals(0,RestorationTestLab.error(clean.clean(),clean.damaged()),0);
    }
}
