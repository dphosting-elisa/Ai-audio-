package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;

public class RestorationProofTest {
    @Test public void knownDefectsImproveAndOutsideSamplesRemainExact()throws Exception{
        for(var f:new RestorationTestLab.Fixture[]{RestorationTestLab.impulses(),RestorationTestLab.plateaus()}){
            var r=RestorationTestLab.run(f);assertTrue(r.toString(),r.pass());assertEquals(0,r.outsideChanges());
        }
    }
    @Test public void localProofSurvivesUniformGainButRejectsReintroducedDefect()throws Exception{
        var f=RestorationTestLab.impulses();var a=f.damaged();var m=analyse(a);var p=new RestorationProof();
        var r=RestorationLab.render(a,new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab"),(x,y)->{},m,p);
        assertTrue(p.local.size()>0);
        float[] x=r.audio().pcm().clone();for(int i=0;i<x.length;i++)x[i]*=.5f;
        var gained=new Audio(x,a.rate(),a.channels());var check=p.verify(gained,m,analyse(gained));
        assertTrue(check.detail(),check.pass());assertFalse(p.verify(a,m,m).pass());
    }
    @Test public void integratedChangedRepairChecksFinalObjectives()throws Exception{
        var f=RestorationTestLab.impulses();var a=f.damaged();
        var e=new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,IntegratedStudio.MODE);
        var r=renderForStudio(a,e,(x,y)->{},null);
        assertTrue(r.report(),r.report().contains("Integrated restoration re-verification: passed"));
        assertNotNull(r.alternate());assertTrue(r.timeline().stream().anyMatch(x->x.stage().startsWith("Restore: ")));
    }
    @Test public void cleanControlRemainsExactAndNoRepairProofIsNotApplicable()throws Exception{
        var a=RestorationTestLab.impulses().clean();var p=new RestorationProof();
        var r=RestorationLab.render(a,new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab"),(x,y)->{},null,p);
        assertTrue(p.empty());assertTrue(IntegratedStudio.sameSelection(a,0,r.audio()));assertTrue(p.verify(r.audio(),r.before(),r.after()).pass());
    }
}
