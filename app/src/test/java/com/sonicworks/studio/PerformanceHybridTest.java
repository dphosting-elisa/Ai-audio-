package com.sonicworks.studio;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;
public class PerformanceHybridTest{
 @Rule public TemporaryFolder dir=new TemporaryFolder();
 @Test public void copyOnWriteNoOpAndChangedSources()throws Exception{
    for(var f:new RestorationTestLab.Fixture[]{RestorationTestLab.impulses(),RestorationTestLab.plateaus()}){
      for(Audio a:new Audio[]{f.clean(),f.damaged()}){
        var e=new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab");String hash=PcmFingerprint.sha256(a);
        var x=RestorationLab.render(a,e,(p,s)->{},null,new RestorationProof(),Set.of(),false);
        var y=RestorationLab.render(a,e,(p,s)->{},null,new RestorationProof(),Set.of(),true);
        assertEquals(hash,PcmFingerprint.sha256(a));assertEquals(PcmFingerprint.sha256(x.audio()),PcmFingerprint.sha256(y.audio()));
        if(x.timeline().isEmpty())assertSame(a,y.audio());else assertNotSame(a,y.audio());
      }
    }
    var a=new Audio(new float[]{.99f,.99f,.99f,.99f},48000,1);var e=new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Restoration Lab");String h=PcmFingerprint.sha256(a);
    var out=RestorationLab.render(a,e,(p,s)->{},null,new RestorationProof(),Set.of(),true);
    assertNotSame(a,out.audio());assertEquals(h,PcmFingerprint.sha256(a));
 }
 @Test public void rumbleOnlyEvidenceMatchesFullAssessment()throws Exception{
    for(String k:new String[]{"hum","rumble","mixed","noise"}){var a=RestorationTestLab.globalFixture(k).damaged();assertEquals(Double.doubleToRawLongBits(Restoration.assess(a).rumbleShare()),Double.doubleToRawLongBits(Restoration.rumbleShare(a)));}
 }
 @Test public void blockDeltaMatchesOriginalInBothDirectionsAndOffsets()throws Exception{
    for(int ch:new int[]{1,2}){
      float[] x=new float[17013*ch],y=new float[17003*ch];Random rng=new Random(401);
      for(int i=0;i<x.length;i++)x[i]=(float)(rng.nextDouble()-.5);
      for(int i=0;i<y.length;i++)y[i]=(float)(x[5*ch+i]*.7+.0003*Math.sin(i));
      Audio source=new Audio(x,48000,ch),master=new Audio(y,48000,ch);var expected=DeltaMonitor.create(source,master,5,18);
      try(var a=AlternateStorage.retain(dir.getRoot(),source);var b=AlternateStorage.retain(dir.getRoot(),master)){
        for(var v:new DeltaMonitor.Result[]{DeltaMonitor.createStored(a,master,true,5,18),DeltaMonitor.createStored(b,source,false,5,18)}){
          assertEquals(PcmFingerprint.sha256(expected.audio()),PcmFingerprint.sha256(v.audio()));assertEquals(expected.sourceGain(),v.sourceGain(),0);assertEquals(expected.residualRms(),v.residualRms(),0);assertEquals(expected.previewGain(),v.previewGain(),0);
        }
      }
    }
 }
 @Test public void cleanupOnlyAbandonedOldPrivateCaches()throws Exception{
    File old=new File(dir.getRoot(),"pcm-prototype-abandoned.bin"),unrelated=new File(dir.getRoot(),"keep.wav");assertTrue(old.createNewFile());assertTrue(unrelated.createNewFile());
    long now=System.currentTimeMillis();assertTrue(old.setLastModified(now-8L*86400000));assertTrue(unrelated.setLastModified(now-8L*86400000));
    try(var active=DiskPcmStore.write(dir.getRoot(),new Audio(new float[]{.1f,.2f},48000,2))){
      assertTrue(active.testFile().setLastModified(now-8L*86400000));assertEquals(1,DiskPcmStore.cleanupOld(dir.getRoot(),now));assertFalse(old.exists());assertTrue(unrelated.exists());assertTrue(active.testFile().exists());
    }
 }
}
