package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.List;
import static com.sonicworks.studio.RefinementDsp.*;
public final class RefinementBroadAdvisorTest {
    @Test public void syntheticDecisions()throws Exception{RefinementBroadSelfTest.run();}
    @Test public void editedReferenceCannotRetainAnchorOrFixedGains(){
        var r=new Recipe("Reference",List.of(new Filter(Kind.PEAK,630,.9,-1)),List.of(),.1,.2);
        var narrow=new RefinementAdvisor.Advice(r,"Synthetic reference",List.of(),List.of(),0);
        var p=new RefinementSession.Proposal(r,true,narrow,"pcm","wav");
        var edited=p.trial(r,"Custom");
        assertTrue(!edited.anchor());assertTrue(edited.recipe().preDb()==0);assertTrue(edited.recipe().postDb()==0);
        assertEquals(r.eq(),edited.recipe().eq());assertEquals(p.sourcePcm(),edited.sourcePcm());
        assertTrue(p.anchor());assertTrue(p.recipe().preDb()==.1);
    }
}
