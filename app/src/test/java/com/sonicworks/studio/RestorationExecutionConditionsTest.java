package com.sonicworks.studio;

import org.junit.Test;
import static org.junit.Assert.*;

public class RestorationExecutionConditionsTest {
    @Test public void disjointDwellAndOverlappingPowerSave(){
        var c=new RestorationExecutionConditions();
        c.sample(1000,true,true,false,0);
        c.sample(3000,false,true,true,1);
        c.sample(6000,false,false,true,2);
        c.sample(10000,true,true,false,0);
        c.sample(11000,true,true,false,0);
        String s=c.report();
        assertTrue(s.contains("visible + interactive 3.00 s"));
        assertTrue(s.contains("hidden + interactive 3.00 s"));
        assertTrue(s.contains("noninteractive 4.00 s"));
        assertTrue(s.contains("power saver 7.00 s"));
        assertTrue(s.contains("visibility changes 2"));
        assertTrue(s.contains("interactive changes 2"));
        assertTrue(s.contains("samples 5"));
        assertTrue(s.contains("highest sampled OS thermal moderate"));
    }
    @Test public void emptyAndUnavailableThermal(){
        var c=new RestorationExecutionConditions();
        c.sample(0,true,true,false,-1);
        c.sample(500,true,true,false,-1);
        assertTrue(c.report().contains("visible + interactive 0.50 s"));
        assertTrue(c.report().contains("highest sampled OS thermal unavailable"));
    }
}
