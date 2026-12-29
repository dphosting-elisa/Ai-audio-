package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.file.*;

public class DsrWorkbenchSessionTest {
    @Test public void fiveProfilesAndVerifiedWav()throws Exception{
        Path cache=Files.createTempDirectory("dsr-workbench-test-"),fixture=cache.resolve("fixture.wav");
        try{
            DsrWorkbenchSession.synthetic(fixture);String sha=DsrWorkbenchSession.hash(fixture);Path privateDir;
            try(InputStream in=Files.newInputStream(fixture);var s=DsrWorkbenchSession.open(in,cache,x->{})){
                privateDir=s.root;assertEquals(sha,s.wavSha);DsrWorkbenchSession.Pair old=null;
                for(var profile:DsrWorkbenchSession.Profile.values()){
                    var pair=s.prepare(profile,x->{});var a=pair.plan().entries().get(0);var b=pair.plan().entries().get(1);
                    assertEquals(a.after().lufs(),b.after().lufs(),.05);
                    if(old!=null)try{s.export24(old);fail("Stale pair admitted");}catch(IOException expected){}
                    var e=s.export24(pair);assertEquals(e.wavSha(),DsrWorkbenchSession.hash(e.path()));assertEquals(s.wav.frames(),e.frames());assertTrue(e.peakDb()<=-1.0);assertTrue(e.maxError()<=.5/8388608.0+1e-15);
                    if(profile==DsrWorkbenchSession.Profile.C)try(InputStream w=Files.newInputStream(e.path());var again=DsrWorkbenchSession.open(w,cache,x->{})){
                        assertEquals(24,again.wav.bits());assertEquals(s.wav.frames(),again.wav.frames());assertEquals(s.wav.rate(),again.wav.rate());again.verifySource();
                    }
                    Files.delete(e.path());s.verifySource();old=pair;
                }
            }
            assertFalse(Files.exists(privateDir));assertEquals(sha,DsrWorkbenchSession.hash(fixture));
            try(var children=Files.list(cache)){assertEquals(1,children.count());}
        }finally{DsrWorkbenchSession.remove(cache);}
    }
    @Test public void blindMappingAndSubjectiveReport(){
        for(boolean aOriginal:new boolean[]{true,false}){
            var trial=new DsrBlindTrial(aOriginal);
            assertEquals(aOriginal?0:1,trial.physical(0));
            assertEquals(aOriginal?1:0,trial.physical(1));
            for(int i=0;i<2;i++)assertEquals(i,trial.visible(trial.physical(i)));
            assertEquals(aOriginal?"Original":"Processed",trial.preferred(DsrBlindTrial.Choice.A));
            assertEquals(aOriginal?"Processed":"Original",trial.preferred(DsrBlindTrial.Choice.B));
            assertEquals("No preference",trial.preferred(DsrBlindTrial.Choice.NO_PREFERENCE));
            assertEquals("Not recorded",trial.preferred(DsrBlindTrial.Choice.REVEAL_ONLY));
            String report=trial.report(DsrBlindTrial.Choice.A);
            assertTrue(report.contains("blind.A="+trial.name(0)));
            assertTrue(report.contains("blind.B="+trial.name(1)));
            assertTrue(report.contains("blind.choice=A"));
            assertTrue(report.contains("not technical or production approval"));
        }
    }
    @Test public void malformedInputCleanupAndAdmission()throws Exception{
        Path cache=Files.createTempDirectory("dsr-bad-input-");
        try{
            try(var ignored=DsrWorkbenchSession.open(new ByteArrayInputStream(new byte[64]),cache,x->{})){fail("Malformed WAV admitted");}catch(IOException expected){}
            try(var children=Files.list(cache)){assertEquals(0,children.count());}
            long mib=1024L*1024;
            assertNotNull(DsrLaunchPolicy.rejection(29,false,false,2048*mib,128*mib));
            assertNotNull(DsrLaunchPolicy.rejection(34,true,false,2048*mib,128*mib));
            assertNotNull(DsrLaunchPolicy.rejection(34,false,true,2048*mib,128*mib));
            assertNotNull(DsrLaunchPolicy.rejection(34,false,false,767*mib,128*mib));
            assertNull(DsrLaunchPolicy.rejection(34,false,false,2048*mib,128*mib));
        }finally{DsrWorkbenchSession.remove(cache);}
    }
}
