package com.sonicworks.studio;

import com.sonicworks.studio.acr.OrderAcrBridge;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProcessingOrderAuditionTest {
    private static void dense(Path wav)throws IOException{
        int rate=48000,frames=5*rate;
        double[] hz={250,315,400,500,560,630,710,800,1000,1250,1600,2000,2500,3150};
        double[] phase=new double[hz.length];Random random=new Random(921875);for(int j=0;j<phase.length;j++)phase[j]=random.nextDouble()*2*Math.PI;
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(wav)))){
            DsrWorkbenchSession.header(out,frames,rate,16);
            for(int j=0;j<frames;j++){
                double m=0,s=0;for(int k=0;k<hz.length;k++){double amp=hz[k]>=500&&hz[k]<=800?.065:.018,p=2*Math.PI*hz[k]*j/rate+phase[k];m+=amp*Math.sin(p);s+=amp*.43*Math.cos(p);}
                for(double x:new double[]{m+s,m-s})out.writeShort(Short.reverseBytes((short)Math.round(x*32768)));
            }
        }
    }
    private static void noOrderScratch(Path cache)throws IOException{
        try(var files=Files.walk(cache)){assertFalse(files.anyMatch(p->p.getFileName().toString().startsWith("processing-order-private-")||p.getFileName().toString().startsWith("order-acr-pair-")||p.getFileName().toString().equals("selected-analogue.f32")));}
    }
    private static void matched(UnifiedAuditionSession.Prepared p)throws Exception{
        assertEquals(5,p.plan().clips().size());assertTrue(p.report().contains("Order scratch cleanup: PASS"));
        assertTrue(p.report().contains("Matched playback order residual:"));assertTrue(p.report().contains("Source snapshot unchanged: PASS"));
        for(var c:p.plan().clips()){
            assertEquals(c.sha(),DsrWorkbenchSession.hash(c.path()));
            assertTrue(c.gainDb()<=0);assertTrue(c.peakDb()<=UnifiedAuditionMatch.CEILING+.02);assertTrue(Math.abs(c.lufs()-p.plan().targetLufs())<=UnifiedAuditionMatch.TOLERANCE);
            var w=DsrWorkbenchSession.parse(c.path());assertEquals(24,w.bits());assertEquals(p.range().frames(),w.frames());
        }
        assertNotEquals(p.plan().clips().get(3).sha(),p.plan().clips().get(4).sha());
    }
    @Test public void eqOrderUsesOneFixedPlanAndFullSourceState()throws Exception{
        Path cache=Files.createTempDirectory("order-eq-"),wav=cache.resolve("source.wav");
        try{
            dense(wav);String sha=DsrWorkbenchSession.hash(wav);
            try(var in=Files.newInputStream(wav);var session=UnifiedAuditionSession.open(in,cache,x->{})){
                var original=AudioEngine.readWav(wav.toFile());var proposal=RefinementSession.propose(original,sha);
                assertFalse(proposal.recipe().bypass());
                var p=session.prepareOrder(new ProcessingOrderAudition.Choice(UnifiedAuditionSession.AAR.APPROVED_OR_GUIDED,UnifiedAuditionSession.DSR.NONE,OrderAcrBridge.Profile.VALVE_I),x->{});
                matched(p);assertEquals(List.of("Original","AAR guided trial","ACR Valve I","AAR → ACR Valve I","ACR Valve I → AAR"),p.plan().clips().stream().map(UnifiedAuditionMatch.Clip::name).collect(java.util.stream.Collectors.toList()));
                assertEquals(RefinementExcerpt.select(original.pcm(),48000),p.range());
                // Fixture fits in the common excerpt: the independently existing continuous
                // reference preview must produce exactly the stream stage Float32 bytes.
                var reference=RefinementExcerpt.render(original.pcm(),48000,proposal.recipe(),p.range()).refined();
                ByteBuffer bytes=ByteBuffer.allocate(reference.length*4).order(ByteOrder.LITTLE_ENDIAN);for(float x:reference)bytes.putFloat(x);
                String expected=DsrWorkbenchSession.hex(MessageDigest.getInstance("SHA-256").digest(bytes.array()));
                assertTrue(p.report().contains("Full original-derived AAR guided trial Float32 SHA-256 "+expected));
                assertTrue(p.report().contains("fixed Original-derived EQ on derivative, NOT an identity-matched reference."));
                assertTrue(p.report().contains("Fixed EQ settings for both directions"));
                assertEquals(sha,DsrWorkbenchSession.hash(wav));session.source.verifySource();noOrderScratch(cache);
            }
            try(var files=Files.list(cache)){assertEquals(List.of(wav),files.collect(java.util.stream.Collectors.toList()));}
        }finally{DsrWorkbenchSession.remove(cache);}
    }
    @Test public void dsrOrderAndCancellationReuseOriginalAndCleanScratch()throws Exception{
        Path cache=Files.createTempDirectory("order-dsr-"),wav=cache.resolve("source.wav");
        try{
            DsrWorkbenchSession.synthetic(wav);String sha=DsrWorkbenchSession.hash(wav);
            try(var in=Files.newInputStream(wav);var session=UnifiedAuditionSession.open(in,cache,x->{})){
                var choice=new ProcessingOrderAudition.Choice(UnifiedAuditionSession.AAR.NONE,UnifiedAuditionSession.DSR.EXPRESSIVE_CLEAN,OrderAcrBridge.Profile.HYBRID_K);
                var p=session.prepareOrder(choice,x->{});matched(p);
                assertEquals(List.of("Original","DSR C","ACR Hybrid Tape K","DSR C → ACR Hybrid Tape K","ACR Hybrid Tape K → DSR C"),p.plan().clips().stream().map(UnifiedAuditionMatch.Clip::name).collect(java.util.stream.Collectors.toList()));
                assertTrue(p.report().contains("Protected DSR route C_EXPRESSIVE_CLEAN in both directions."));
                Path old=p.plan().clips().get(0).path();noOrderScratch(cache);
                // Invalid selection must not erase the last valid audition or start work.
                var invalid=new ProcessingOrderAudition.Choice(UnifiedAuditionSession.AAR.APPROVED_OR_GUIDED,UnifiedAuditionSession.DSR.EXPRESSIVE_CLEAN,OrderAcrBridge.Profile.HYBRID_K);
                try{session.prepareOrder(invalid,x->fail("invalid selection started work"));fail("invalid selection admitted");}catch(IOException expected){}
                assertTrue(Files.exists(old));
                try{
                    session.prepareOrder(choice,msg->{if(msg.equals("Preparing DSR C → ACR Hybrid Tape K"))Thread.currentThread().interrupt();});
                    fail("cancelled order completed");
                }catch(InterruptedIOException expected){}finally{Thread.interrupted();}
                assertFalse(Files.exists(old));noOrderScratch(cache);session.source.verifySource();assertEquals(sha,DsrWorkbenchSession.hash(wav));
                // Same imported source can resume independent audition after cancellation.
                var independent=session.prepare(new UnifiedAuditionSession.Choices(UnifiedAuditionSession.AAR.NONE,UnifiedAuditionSession.DSR.RECONSTRUCTION,false),x->{});
                assertEquals(2,independent.plan().clips().size());assertTrue(independent.report().contains("not stacked"));
            }
            try(var files=Files.list(cache)){assertEquals(List.of(wav),files.collect(java.util.stream.Collectors.toList()));}
        }finally{DsrWorkbenchSession.remove(cache);}
    }
    @Test public void fullLengthChosenOrderReproducesAuditionAndVerifiesDelivery()throws Exception{
        Path cache=Files.createTempDirectory("order-export-"),wav=cache.resolve("source.wav");
        try{
            dense(wav);String sourceSha=DsrWorkbenchSession.hash(wav);
            try(var in=Files.newInputStream(wav);var session=UnifiedAuditionSession.open(in,cache,x->{})){
                var selection=new ProcessingOrderAudition.Choice(UnifiedAuditionSession.AAR.APPROVED_OR_GUIDED,UnifiedAuditionSession.DSR.NONE,OrderAcrBridge.Profile.HYBRID_K);
                var admitted=session.prepareOrder(selection,x->{});
                for(int slot:new int[]{3,4}){
                    var delivery=session.exportOrder(selection,admitted,slot,x->{});
                    assertEquals(sourceSha,delivery.sourceSha());assertEquals(delivery.sha(),DsrWorkbenchSession.hash(delivery.path()));
                    assertEquals(session.frames(),delivery.frames());assertEquals(24,DsrWorkbenchSession.parse(delivery.path()).bits());
                    assertTrue(delivery.peakDb()<=-1.0);assertTrue(delivery.maxError()<=.5/8388608.0+1e-15);
                    assertTrue(Files.exists(admitted.plan().clips().get(slot).path()));
                    Files.delete(delivery.path());assertEquals(sourceSha,DsrWorkbenchSession.hash(wav));
                }
                noOrderScratch(cache);
                try{session.exportOrder(selection,admitted,5,x->fail("invalid export started"));fail("invalid slot accepted");}
                catch(IOException expected){}
            }
            try(var entries=Files.list(cache)){assertEquals(List.of(wav),entries.collect(java.util.stream.Collectors.toList()));}
        }finally{DsrWorkbenchSession.remove(cache);}
    }
    @Test public void independentAarOnlyReproducesAuditionBeforeDestinationExists()throws Exception{
        Path cache=Files.createTempDirectory("independent-aar-export-"),wav=cache.resolve("source.wav");
        try{
            dense(wav);String sourceSha=DsrWorkbenchSession.hash(wav);
            try(var in=Files.newInputStream(wav);var session=UnifiedAuditionSession.open(in,cache,x->{})){
                var choice=new UnifiedAuditionSession.Choices(UnifiedAuditionSession.AAR.APPROVED_OR_GUIDED,UnifiedAuditionSession.DSR.NONE,false);
                var admitted=session.prepare(choice,x->{});
                assertEquals(List.of("Original","AAR guided trial"),admitted.plan().clips().stream().map(UnifiedAuditionMatch.Clip::name).collect(java.util.stream.Collectors.toList()));
                Path destination=cache.resolve("user-chosen-destination.wav");
                var verified=session.exportIndependent(choice,admitted,1,x->{});
                assertFalse("Save picker should follow private verification",Files.exists(destination));
                assertEquals(sourceSha,verified.sourceSha());assertEquals(verified.sha(),DsrWorkbenchSession.hash(verified.path()));
                assertEquals(session.frames(),verified.frames());assertEquals(24,DsrWorkbenchSession.parse(verified.path()).bits());
                assertTrue(verified.peakDb()<=-1.0);
                assertEquals(sourceSha,DsrWorkbenchSession.hash(wav));session.source.verifySource();
                Files.delete(verified.path());
                try{session.exportIndependent(choice,admitted,0,x->fail("Original was exported"));fail("Original should not be a processed export");}
                catch(IOException expected){}
            }
            try(var entries=Files.list(cache)){assertEquals(List.of(wav),entries.collect(java.util.stream.Collectors.toList()));}
        }finally{DsrWorkbenchSession.remove(cache);}
    }
    @Test public void independentDsrExportKeepsSourceAndRejectsWrongSelection()throws Exception{
        Path cache=Files.createTempDirectory("independent-dsr-export-"),wav=cache.resolve("source.wav");
        try{
            DsrWorkbenchSession.synthetic(wav);String sourceSha=DsrWorkbenchSession.hash(wav);
            try(var in=Files.newInputStream(wav);var session=UnifiedAuditionSession.open(in,cache,x->{})){
                var choice=new UnifiedAuditionSession.Choices(UnifiedAuditionSession.AAR.NONE,UnifiedAuditionSession.DSR.EXPRESSIVE_CLEAN,false);
                var admitted=session.prepare(choice,x->{});
                var verified=session.exportIndependent(choice,admitted,1,x->{});
                assertEquals(verified.sha(),DsrWorkbenchSession.hash(verified.path()));
                assertEquals(24,DsrWorkbenchSession.parse(verified.path()).bits());
                assertEquals(sourceSha,DsrWorkbenchSession.hash(wav));session.source.verifySource();
                Files.delete(verified.path());
                try{session.exportIndependent(new UnifiedAuditionSession.Choices(UnifiedAuditionSession.AAR.APPROVED_OR_GUIDED,UnifiedAuditionSession.DSR.NONE,false),admitted,1,x->fail("wrong route rendered"));
                    fail("wrong route admitted");}catch(IOException expected){}
            }
            try(var entries=Files.list(cache)){assertEquals(List.of(wav),entries.collect(java.util.stream.Collectors.toList()));}
        }finally{DsrWorkbenchSession.remove(cache);}
    }

}
