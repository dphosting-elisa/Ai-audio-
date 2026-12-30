package com.sonicworks.studio;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class UnifiedAuditionTest {
    @Test public void chosenRoutesFromOneImmutableSourceAndCleanup()throws Exception{
        Path cache=Files.createTempDirectory("unified-test-"),wav=cache.resolve("source.wav");
        try{
            DsrWorkbenchSession.synthetic(wav);String sha=DsrWorkbenchSession.hash(wav);
            Path firstPath;
            try(var input=Files.newInputStream(wav);var s=UnifiedAuditionSession.open(input,cache,x->{})){
                assertEquals(sha,s.sha());
                var expected=RefinementExcerpt.select(AudioEngine.readWav(wav.toFile()).pcm(),48000);
                var prepared=s.prepare(new UnifiedAuditionSession.Choices(UnifiedAuditionSession.AAR.NONE,UnifiedAuditionSession.DSR.EXPRESSIVE_CLEAN,true),x->{});
                assertEquals(expected,prepared.range());
                assertEquals(List.of("Original","DSR C — Expressive Clean","ACR Valve I","ACR Hybrid Tape K"),
                    prepared.plan().clips().stream().map(UnifiedAuditionMatch.Clip::name).collect(java.util.stream.Collectors.toList()));
                for(var clip:prepared.plan().clips()){
                    assertEquals(clip.sha(),DsrWorkbenchSession.hash(clip.path()));
                    assertTrue(clip.peakDb()<=UnifiedAuditionMatch.CEILING+.02);
                    assertTrue(clip.gainDb()<=0);
                    assertTrue(Math.abs(clip.lufs()-prepared.plan().targetLufs())<=UnifiedAuditionMatch.TOLERANCE);
                    var info=DsrWorkbenchSession.parse(clip.path());assertEquals(24,info.bits());assertEquals(expected.frames(),info.frames());
                }
                assertTrue(prepared.report().contains("synthetic gate and full-track audition admission PASS"));
                assertTrue(prepared.report().contains("All alternatives derived from Original, not stacked"));
                firstPath=prepared.plan().clips().get(0).path();
                var again=s.prepare(new UnifiedAuditionSession.Choices(UnifiedAuditionSession.AAR.NONE,UnifiedAuditionSession.DSR.RECONSTRUCTION,false),x->{});
                assertEquals(2,again.plan().clips().size());
                assertFalse(Files.exists(firstPath));assertEquals(sha,s.sha());assertEquals(sha,DsrWorkbenchSession.hash(wav));s.source.verifySource();
            }
            try(var list=Files.list(cache)){assertEquals(List.of(wav),list.collect(java.util.stream.Collectors.toList()));}
        }finally{DsrWorkbenchSession.remove(cache);}
    }
    @Test public void adaptiveOptionDoesNotRunOtherEngines()throws Exception{
        Path cache=Files.createTempDirectory("unified-aar-"),wav=cache.resolve("source.wav");
        int rate=48000,frames=rate*5;
        try{
            double[] hz={250,315,400,500,560,630,710,800,1000,1250,1600,2000,2500,3150};
            double[] phase=new double[hz.length];Random random=new Random(921875);for(int i=0;i<phase.length;i++)phase[i]=random.nextDouble()*2*Math.PI;
            try(DataOutputStream o=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(wav)))){
                DsrWorkbenchSession.header(o,frames,rate,16);
                for(int i=0;i<frames;i++){
                    double m=0,s=0;for(int k=0;k<hz.length;k++){double amplitude=hz[k]>=500&&hz[k]<=800?.065:.018;double p=2*Math.PI*hz[k]*i/rate+phase[k];m+=amplitude*Math.sin(p);s+=amplitude*.43*Math.cos(p);}
                    for(double v:new double[]{m+s,m-s})o.writeShort(Short.reverseBytes((short)Math.round(v*32768)));
                }
            }
            String hash=DsrWorkbenchSession.hash(wav);
            try(var in=Files.newInputStream(wav);var s=UnifiedAuditionSession.open(in,cache,x->{})){
                List<String> progress=new ArrayList<>();
                var prepared=s.prepare(new UnifiedAuditionSession.Choices(UnifiedAuditionSession.AAR.APPROVED_OR_GUIDED,UnifiedAuditionSession.DSR.NONE,false),progress::add);
                assertEquals(2,prepared.plan().clips().size());
                assertEquals("AAR guided trial",prepared.plan().clips().get(1).name());
                assertFalse(progress.toString().contains("protected full-recording digital"));assertFalse(progress.toString().contains("Valve"));
                assertEquals(hash,DsrWorkbenchSession.hash(wav));
                var combined=s.prepare(new UnifiedAuditionSession.Choices(UnifiedAuditionSession.AAR.APPROVED_OR_GUIDED,UnifiedAuditionSession.DSR.RECONSTRUCTION,true),x->{});
                assertEquals(5,combined.plan().clips().size());
                assertEquals(prepared.range(),combined.range());
                assertEquals(hash,DsrWorkbenchSession.hash(wav));
            }
        }finally{DsrWorkbenchSession.remove(cache);}
    }
    @Test public void matchingAttenuatesAndChecksActualReadback()throws Exception{
        Path dir=Files.createTempDirectory("match-");
        try{
            int frames=3*48000;float[] original=new float[frames*2],loud=new float[frames*2];
            for(int j=0;j<frames;j++){float v=(float)(.75*Math.sin(2*Math.PI*213*j/48000));original[2*j]=original[2*j+1]=v;loud[2*j]=loud[2*j+1]=v*1.2f;}
            var plan=UnifiedAuditionMatch.prepare(List.of(new UnifiedAuditionMatch.Candidate("Original",original,"fixture"),new UnifiedAuditionMatch.Candidate("Candidate",loud,"fixture")),48000,dir);
            assertTrue(plan.clips().get(1).gainDb()<plan.clips().get(0).gainDb());
            assertTrue(Math.abs(plan.clips().get(0).lufs()-plan.clips().get(1).lufs())<=.05);
            assertFalse(Files.isSameFile(plan.clips().get(0).path(),plan.clips().get(1).path()));
        }finally{DsrWorkbenchSession.remove(dir);}
    }
    @Test public void invalidComparisonFailsClosed()throws Exception{
        Path dir=Files.createTempDirectory("match-invalid-");
        try{
            float[] x=new float[3*48000*2];
            try{UnifiedAuditionMatch.prepare(List.of(new UnifiedAuditionMatch.Candidate("Original",x,""),new UnifiedAuditionMatch.Candidate("Different length",new float[2], "")),48000,dir);fail("invalid candidate admitted");}
            catch(IOException expected){assertNotNull(expected.getMessage());}
            try(var children=Files.list(dir)){assertEquals(0,children.count());}
        }finally{DsrWorkbenchSession.remove(dir);}
    }
}
