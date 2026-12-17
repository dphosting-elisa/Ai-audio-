package com.sonicworks.studio;

import org.junit.Test;
import java.io.*;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class HissAuditionHandoffTest {
    private static AudioEngine.Audio source(){
        float[] x=new float[8192*2];for(int i=0;i<x.length;i++)x[i]=(float)(.02*Math.sin(i*.03));
        return new AudioEngine.Audio(x,48000,2);
    }
    @Test public void offAuditionIsIdenticalAndResidualSilent()throws Exception{
        var x=source();var s=new HissSession(x);var p=s.render(HissSession.Mode.OFF,0);
        File dir=Files.createTempDirectory("hiss-audition").toFile();
        File o,r,d;
        try(var files=HissAuditionFiles.prepare(dir,s,p.revision(),24)){
            o=files.original;r=files.restored;d=files.residual;
            byte[] a=Files.readAllBytes(o.toPath()),b=Files.readAllBytes(r.toPath()),z=Files.readAllBytes(d.toPath());
            assertArrayEquals(a,b);assertEquals(44+x.pcm().length*2,z.length);
            for(int i=44;i<z.length;i++)assertEquals(0,z[i]);
            assertEquals(p.revision(),files.revision);
            assertEquals(p.sourceHash(),PcmFingerprint.sha256(x));
        }
        assertFalse(o.exists());assertFalse(r.exists());assertFalse(d.exists());assertTrue(dir.delete());
    }
    @Test public void residualDirectionAndSampleLayout()throws Exception{
        var a=new AudioEngine.Audio(new float[]{.125f,-.25f,.5f,-.5f},48000,2);
        var b=new AudioEngine.Audio(new float[]{.0625f,-.125f,.25f,-.25f},48000,2);
        var bytes=new ByteArrayOutputStream();HissAuditionFiles.writeResidual(bytes,a,b,1);
        byte[] data=bytes.toByteArray();assertEquals(52,data.length);
        int[] expected={2048,-4096,8192,-8192};
        for(int i=0;i<4;i++)assertEquals(expected[i],(short)((data[44+2*i]&255)|data[45+2*i]<<8));
    }
    @Test public void staleAuditionAndUnapprovedHandoffRefused()throws Exception{
        var x=source();var s=new HissSession(x);var p=s.render(HissSession.Mode.OFF,0);
        var e=new AudioEngine.Edit(0,x.frames(),0,0,0,0,0,.8,-14,-1,IntegratedStudio.MODE);
        try{HissMasterHandoff.run(s,p.revision(),e,(n,m)->{});fail();}catch(IOException expected){}
        s.approve(p.revision());s.reset();
        File dir=Files.createTempDirectory("hiss-stale").toFile();
        try{HissAuditionFiles.prepare(dir,s,p.revision(),0);fail();}catch(IOException expected){}
        assertEquals(0,dir.list().length);assertTrue(dir.delete());
        try{HissMasterHandoff.run(s,p.revision(),e,(n,m)->{});fail();}catch(IOException expected){}
    }
    @Test public void checkedInputsRefuseUnapprovedAndTamperedSources()throws Exception{
        var x=source();var s=new HissSession(x);var p=s.render(HissSession.Mode.OFF,0);
        assertSame(p,s.checkedInputs(p.revision(),false).preview());
        try{s.checkedInputs(p.revision(),true);fail();}catch(IOException expected){}
        s.approve(p.revision());assertSame(x,s.checkedInputs(p.revision(),true).original());
        x.pcm()[5]=.3f;
        try{s.checkedInputs(p.revision(),true);fail();}catch(IOException expected){}
    }
    @Test public void auditionValidatesExactlyAtTransactionBoundaries()throws Exception{
        var s=new HissSession(source());var p=s.render(HissSession.Mode.OFF,0);
        File dir=Files.createTempDirectory("hiss-boundaries").toFile();
        try(var trace=RestorationTrace.begin(()->-1);
            var files=HissAuditionFiles.prepare(dir,s,p.revision(),24)){
            assertTrue(trace.report().contains("PCM fingerprints (all calls):"));
            assertTrue(trace.report().contains("calls 4"));
        }finally{assertEquals(0,dir.list().length);assertTrue(dir.delete());}
    }
    @Test public void handoffRefusesSourceMutationDuringProgress()throws Exception{
        var x=source();var s=new HissSession(x);var p=s.render(HissSession.Mode.OFF,0);s.approve(p.revision());
        var e=new AudioEngine.Edit(0,x.frames(),0,0,0,0,0,.8,-14,-1,IntegratedStudio.MODE);
        boolean[] called={false};
        try{HissMasterHandoff.run(s,p.revision(),e,(n,m)->{if(!called[0]){called[0]=true;x.pcm()[3]=.3f;}});fail("Mutated source accepted");}
        catch(IOException expected){assertTrue(called[0]);}
        try{s.approvedForMaster(p.revision());fail();}catch(IOException expected){}
    }
    @Test public void auditionMetricsAreExactAndRevisionLocal()throws Exception{
        var x=source();var s=new HissSession(x);var p=s.render(HissSession.Mode.OFF,0);
        var expected=AudioEngine.analyse(x);
        File dir=Files.createTempDirectory("hiss-metric-reuse").toFile();
        try(var files=HissAuditionFiles.prepare(dir,s,p.revision(),24)){
            s.approve(p.revision());
            synchronized(s){
                var inputs=s.checkedInputs(p.revision(),true);
                try(var trace=RestorationTrace.begin(()->-1)){
                    var actual=s.measureChecked(inputs,true);
                    assertEquals(expected,actual);assertSame(actual,s.measureChecked(inputs,false));
                    assertTrue(trace.report().contains("Revision-local render metrics reuse"));
                    assertFalse(trace.report().contains("Full render metrics measurement"));
                }
                s.checkedInputs(p.revision(),true);
            }
            var next=s.render(HissSession.Mode.OFF,0);
            synchronized(s){
                var inputs=s.checkedInputs(next.revision(),false);
                try(var trace=RestorationTrace.begin(()->-1)){
                    assertEquals(expected,s.measureChecked(inputs,true));
                    assertTrue(trace.report().contains("Full render metrics measurement"));
                }
            }
        }finally{assertEquals(0,dir.list().length);assertTrue(dir.delete());}
    }
    @Test public void cachedMetricsCannotBypassTamperOrApprovalChecks()throws Exception{
        var x=source();var s=new HissSession(x);var p=s.render(HissSession.Mode.OFF,0);
        HissSession.CheckedInputs old;
        synchronized(s){
            old=s.checkedInputs(p.revision(),false);s.measureChecked(old,true);
        }
        try{s.measureChecked(old,true);fail();}catch(IllegalStateException expected){}
        try{s.checkedInputs(p.revision(),true);fail();}catch(IOException expected){}
        s.approve(p.revision());s.render(HissSession.Mode.OFF,0);
        synchronized(s){try{s.measureChecked(old,true);fail();}catch(IOException expected){}}
        var next=s.current();x.pcm()[0]=.3f;
        try{s.checkedInputs(next.revision(),false);fail();}catch(IOException expected){}
    }
    @Test public void approvedButWrongRangeOrModeRefused()throws Exception{
        var x=source();var s=new HissSession(x);var p=s.render(HissSession.Mode.OFF,0);s.approve(p.revision());
        var e=new AudioEngine.Edit(1,x.frames(),0,0,0,0,0,.8,-14,-1,IntegratedStudio.MODE);
        try{HissMasterHandoff.run(s,p.revision(),e,(n,m)->{});fail();}catch(IOException expected){}
        try{HissMasterHandoff.run(s,p.revision(),AudioEngine.Edit.initial(x),(n,m)->{});fail();}catch(IOException expected){}
    }
}
