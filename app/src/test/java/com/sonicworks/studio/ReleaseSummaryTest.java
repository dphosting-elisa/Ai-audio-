package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReleaseSummaryTest{
    @Test public void incompleteCoverageNeverPasses(){
        assertTrue(new ReleaseSummary.Codec(3,3,3,-2,0,0,0).status(-1).startsWith("INCOMPLETE"));
        assertTrue(new ReleaseSummary.Codec(4,3,4,-2,0,0,0).status(-1).startsWith("INCOMPLETE"));
        assertTrue(new ReleaseSummary.Codec(4,4,4,-2,0,0,0).status(-1).startsWith("PASS"));
    }
    @Test public void overloadAlwaysAdvisory(){
        assertTrue(new ReleaseSummary.Codec(4,4,4,-.9,0,0,0).status(-1).startsWith("REVIEW"));
        assertTrue(new ReleaseSummary.Codec(4,4,4,-2,1,0,0).status(-1).startsWith("REVIEW"));
        assertTrue(new ReleaseSummary.Codec(4,4,4,-2,0,0,1).status(-1).startsWith("REVIEW"));
    }
    @Test public void deliveryStates(){
        assertTrue(ReleaseSummary.delivery(-14,-14.03,false).startsWith("PASS"));
        assertTrue(ReleaseSummary.delivery(-14,-14.2,false).startsWith("REVIEW"));
        assertTrue(ReleaseSummary.delivery(-300,-300,false).startsWith("REVIEW"));
        assertTrue(ReleaseSummary.delivery(-14,-14,true).startsWith("REVIEW"));
        assertTrue(ReleaseSummary.delivery(-14,Double.NaN,false).startsWith("INCOMPLETE"));
    }
    @Test public void sourceFingerprintPolicy(){
        String a="a".repeat(64),b="b".repeat(64);
        assertTrue(ReleaseSummary.sourceMatches("",a));assertTrue(ReleaseSummary.sourceMatches(a,a));
        assertFalse(ReleaseSummary.sourceMatches(a,b));assertFalse(ReleaseSummary.sourceMatches("","invalid"));
    }
    @Test public void csvQuotesAndEmptyColumns(){
        assertEquals("\"a,b\",\"\",\"x\"\"y\",\"\"\n",ReleaseSummary.csv("a,b","","x\"y",""));
    }
}
