package com.sonicworks.studio;

import org.junit.Test;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import static org.junit.Assert.*;

/** Comparative JVM timing only. Exact PCM equality is a hard gate;
 * elapsed times are observational and must not be treated as Android predictions.
 */
public class RestorationComparativeBenchmarkTest {
    private record Trial(float[] pcm,double max,double elapsed){}
    private static float[] fixture(int frames){
        float[] x=new float[frames*2];Random r=new Random(20261217);
        for(int i=0;i<frames;i++){
            double t=i/48000.0;
            double envelope=(i%48000<32000)?(.11+.025*Math.sin(t*5)):0;
            for(int c=0;c<2;c++){
                double tone=Math.sin(2*Math.PI*(c==0?337:529)*t)
                    +.18*Math.sin(2*Math.PI*(c==0?4900:6200)*t);
                double attack=(i%13703<20)?.035*Math.exp(-(i%13703)*.12):0;
                x[2*i+c]=(float)(envelope*tone+attack+r.nextGaussian()*.00065);
            }
        }
        return x;
    }
    private static Trial run(float[] x,int variant)throws Exception{
        int lanes=variant==0?3:variant;
        long start=System.nanoTime();
        float[] out;double max;
        try(var workers=GaussianWorkers.open(lanes,()->-1)){
            if(variant==0){
                var r=PerformanceOneRenderer.renderAstra(x,x,48000,2,13,(t,b)->-36+2*Math.sin(b*.012)+.3*Math.sin(t));
                out=r.pcm();max=r.maximumMaskDb();
            }else{
                var r=HissSpectralCore.renderAstra(x,x,48000,2,13,(t,b)->-36+2*Math.sin(b*.012)+.3*Math.sin(t));
                out=r.pcm();max=r.maximumMaskDb();
            }
        }
        return new Trial(out,max,(System.nanoTime()-start)/1e9);
    }
    private static void equivalent(Trial expected,Trial actual){
        assertEquals(expected.pcm.length,actual.pcm.length);
        for(int i=0;i<expected.pcm.length;i++){
            if(Float.floatToRawIntBits(expected.pcm[i])!=Float.floatToRawIntBits(actual.pcm[i]))
                fail("PCM differs at "+i);
        }
        assertEquals(Double.doubleToRawLongBits(expected.max),Double.doubleToRawLongBits(actual.max));
    }
    @Test public void comparePerformanceOneWithAllCandidateLaneCounts()throws Exception{
        float[] warm=fixture(48000+137);
        Trial warmExpected=run(warm,0);
        for(int v=1;v<=3;v++)equivalent(warmExpected,run(warm,v));
        float[] x=fixture(48000*6+137),saved=x.clone();
        double[][] times=new double[4][3];Trial expected=null;
        // Rotate execution order to reduce systematic warmup/order bias.
        for(int round=0;round<3;round++){
            for(int i=0;i<4;i++){
                int v=(i+round)%4;
                Trial actual=run(x,v);
                if(expected==null)expected=actual;else equivalent(expected,actual);
                times[v][round]=actual.elapsed;
            }
        }
        assertArrayEquals(saved,x,0);
        String[] labels={"Performance1 3 lanes","Q2 candidate 1 lane","Q2 candidate 2 lanes","Q2 candidate 3 lanes"};
        System.out.printf(Locale.US,"ASTRA BENCHMARK: JVM only; processors=%d; fixture=%.4f s stereo; three timed rounds; all PCM and mask bits identical%n",Runtime.getRuntime().availableProcessors(),x.length/96000.0);
        for(int i=0;i<4;i++){
            double[] sorted=times[i].clone();Arrays.sort(sorted);
            System.out.printf(Locale.US,"ASTRA BENCHMARK: %s: samples %.4f / %.4f / %.4f s; median %.4f s%n",labels[i],times[i][0],times[i][1],times[i][2],sorted[1]);
        }
    }
}
