package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
public class RestorationGlobalControlsTest {
    @Test public void generatedGlobalFixturesAreDeterministicAndHaveKnownDamage()throws Exception{
        for(String kind:new String[]{"hum","rumble","noise"}){
            var a=RestorationTestLab.globalFixture(kind);var b=RestorationTestLab.globalFixture(kind);
            assertTrue(RestorationTestLab.error(a.clean(),a.damaged())>0);
            assertEquals(PcmFingerprint.sha256(a.damaged()),PcmFingerprint.sha256(b.damaged()));
            String report=RestorationTestLab.globalReport(a);assertTrue(report.contains("Full-track RMSE"));assertFalse(report.contains("NaN"));
        }
    }
}
