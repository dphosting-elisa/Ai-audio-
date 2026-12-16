package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
public class AstraRegionTextTest {
    @Test public void mixedTimestampFormatsSortAndPreservePrecision(){
        var r=AstraRegionText.parse("2:32.0 - 2:32.75\n12 - 13.1\n0:26.5–0:27.0\n3:33 - 3:33.4",214.88);
        assertEquals(4,r.size());assertEquals(12,r.get(0).start(),0);assertEquals(152.75,r.get(2).end(),0);
        try{r.clear();fail();}catch(UnsupportedOperationException expected){}
    }
    @Test public void invalidSelectionsRefuse(){
        for(String input:new String[]{"12 - 13","NaN - 1\n12 - 13\n26 - 27\n152 - 153","0:60 - 61\n12 - 13\n26 - 27\n152 - 153","12 - 13\n12.5 - 13.5\n26 - 27\n152 - 153","12 - 14\n26 - 27\n152 - 153\n213 - 214","12 - 13\n14 - 15\n16 - 17\n18 - 19","12 - 13\n26 - 27\n152 - 153\n214 - 215"}){
            try{AstraRegionText.parse(input,214.88);fail(input);}catch(IllegalArgumentException expected){}
        }
    }
}
