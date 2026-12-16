package com.sonicworks.studio;

import org.junit.Test;
import static org.junit.Assert.*;

public class RestorationPerformanceTest {
    @Test public void thermalCategoriesAreReportedWithoutTemperatureClaims(){
        String[] expected={"none","light","moderate","severe","critical","emergency","shutdown"};
        for(int i=0;i<expected.length;i++)assertEquals(expected[i],RestorationPerformance.thermalLabel(i));
        assertEquals("unavailable",RestorationPerformance.thermalLabel(-1));
        assertEquals("unavailable",RestorationPerformance.thermalLabel(99));
    }
}
