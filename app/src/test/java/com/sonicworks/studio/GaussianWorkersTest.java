package com.sonicworks.studio;

import org.junit.Test;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class GaussianWorkersTest {
    private static void raw(float[] a,float[] b){
        assertEquals(a.length,b.length);
        for(int i=0;i<a.length;i++)assertEquals("sample "+i,Float.floatToRawIntBits(a[i]),Float.floatToRawIntBits(b[i]));
    }
    @Test public void workerChoiceNeverExceedsAvailableProcessors(){
        assertEquals(3,GaussianWorkers.lanesForChoice(0,8));
        assertEquals(2,GaussianWorkers.lanesForChoice(1,8));
        assertEquals(1,GaussianWorkers.lanesForChoice(2,8));
        assertEquals(2,GaussianWorkers.lanesForChoice(0,2));
        assertEquals(1,GaussianWorkers.lanesForChoice(1,1));
        assertEquals(1,GaussianWorkers.lanesForChoice(0,0));
    }
    @Test public void parallelPassesMatchProtectedArithmetic()throws Exception{
        float[][] x=new float[137][1025];Random r=new Random(617);
        for(float[] row:x)for(int b=0;b<row.length;b++)row[b]=(float)(r.nextGaussian()*Math.pow(10,r.nextInt(12)-6));
        for(int n:new int[]{2,3}){
            try(var scope=GaussianWorkers.open(n,()->-1)){
                for(double[] k:new double[][]{{1.8,1.8},{3.3,6},{4,5},{.55,1.25},{2.6,1.5}}){
                    var a=ProtectedHissRenderer.gaussian(x,k[0],k[1]);var b=HissSpectralCore.gaussian(x,k[0],k[1]);
                    for(int i=0;i<a.length;i++)raw(a[i],b[i]);
                }
                assertTrue(scope.report().contains("parallel passes: 10"));
            }
        }
    }
    @Test public void completeAstraRenderIsBitExactWithParallelWorkers()throws Exception{
        int frames=48000*3+137;float[] x=new float[2*frames];Random r=new Random(216);
        for(int i=0;i<frames;i++)for(int c=0;c<2;c++)
            x[2*i+c]=(float)((i%24000<12000?.15:0)*Math.sin(2*Math.PI*(c==0?440:661)*i/48000)+r.nextGaussian()*.0009);
        float[] saved=x.clone();
        var a=ProtectedHissRenderer.renderAstra(x,x,48000,2,13,(t,b)->-35+2*Math.sin(b*.01)+t);
        try(var scope=GaussianWorkers.open(3,()->-1)){
            var b=HissSpectralCore.renderAstra(x,x,48000,2,13,(t,k)->-35+2*Math.sin(k*.01)+t);
            raw(a.pcm(),b.pcm());raw(saved,x);
            assertEquals(Double.doubleToRawLongBits(a.maximumMaskDb()),Double.doubleToRawLongBits(b.maximumMaskDb()));
        }
    }
    @Test public void helperFailureJoinsAndAllowsNewScope()throws Exception{
        AtomicInteger running=new AtomicInteger();
        try(var scope=GaussianWorkers.open(3,()->-1)){
            try{
                GaussianWorkers.rows(90,1025,(from,to)->{
                    running.incrementAndGet();
                    try{if(from>0)throw new IOException("helper failed");}
                    finally{running.decrementAndGet();}
                });fail("Expected failure");
            }catch(IOException expected){assertEquals("helper failed",expected.getMessage());}
            assertEquals(0,running.get());
        }
        try(var scope=GaussianWorkers.open(2,()->0)){
            int[] seen=new int[128];GaussianWorkers.rows(seen.length,1025,(a,b)->{for(int i=a;i<b;i++)seen[i]++;});
            for(int count:seen)assertEquals(1,count);
        }
    }
    @Test public void preCancelledOwnerDoesNotStartWork()throws Exception{
        try(var scope=GaussianWorkers.open(3,()->-1)){
            Thread.currentThread().interrupt();
            try{GaussianWorkers.rows(100,1025,(a,b)->fail("Cancelled task ran"));fail();}
            catch(InterruptedIOException expected){assertTrue(Thread.currentThread().isInterrupted());}
            finally{Thread.interrupted();}
        }
    }
}
