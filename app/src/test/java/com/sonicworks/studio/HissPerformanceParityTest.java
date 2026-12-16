package com.sonicworks.studio;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;

public class HissPerformanceParityTest {
    private static void bits(float[] expected,float[] actual){
        assertEquals(expected.length,actual.length);
        for(int i=0;i<expected.length;i++){
            if(Float.floatToRawIntBits(expected[i])!=Float.floatToRawIntBits(actual[i]))
                fail("Float PCM differs at "+i+": "+expected[i]+" vs "+actual[i]);
        }
    }
    @Test public void gaussianMatchesProtectedRendererIncludingRepeatedReflection()throws Exception{
        Random r=new Random(20261217);
        for(int[] shape:new int[][]{{1,1},{3,7},{13,19},{61,1025},{376,1025}}){
            float[][] x=new float[shape[0]][shape[1]];
            for(float[] row:x)for(int i=0;i<row.length;i++)row[i]=(float)(r.nextGaussian()*Math.pow(10,r.nextInt(14)-7));
            for(double[] sigma:new double[][]{{1.8,1.8},{3.3,6},{4,5},{.55,1.25},{2.6,1.5}}){
                float[][] before=ProtectedHissRenderer.gaussian(x,sigma[0],sigma[1]);
                float[][] after=HissSpectralCore.gaussian(x,sigma[0],sigma[1]);
                for(int i=0;i<x.length;i++)bits(before[i],after[i]);
            }
        }
    }
    @Test public void fullAstraRenderBitExactAcrossBlockBoundaries()throws Exception{
        int frames=48000*3+137;float[] x=new float[frames*2];
        Random r=new Random(216);
        for(int i=0;i<frames;i++){
            double env=(i%24000<12000)?.15:0;
            for(int c=0;c<2;c++)x[2*i+c]=(float)(env*Math.sin(2*Math.PI*(c==0?440:661)*i/48000)+r.nextGaussian()*.0009);
        }
        float[] saved=x.clone();
        for(double strength:new double[]{8,13}){
            float[] target=x;
            if(strength==8){target=x.clone();for(int i=0;i<target.length;i++)target[i]*=.5f;}
            long start=System.nanoTime();
            var before=ProtectedHissRenderer.renderAstra(x,target,48000,2,strength,(t,b)->-35+2*Math.sin(b*.01)+t);
            long mid=System.nanoTime();
            var after=HissSpectralCore.renderAstra(x,target,48000,2,strength,(t,b)->-35+2*Math.sin(b*.01)+t);
            long end=System.nanoTime();
            bits(before.pcm(),after.pcm());assertEquals(Double.doubleToRawLongBits(before.maximumMaskDb()),Double.doubleToRawLongBits(after.maximumMaskDb()));
            System.out.printf(java.util.Locale.US,"Astra parity %.0f dB: protected %.3f s, candidate %.3f s (CI CPU, not Android benchmark)%n",strength,(mid-start)/1e9,(end-mid)/1e9);
        }
        bits(saved,x);
    }
    @Test public void legacySmallBlocksRemainBitExact()throws Exception{
        float[] x=new float[256*190+3];Random r=new Random(77);
        for(int i=0;i<x.length;i++)x[i]=(float)(r.nextGaussian()*.001);
        for(int block:new int[]{32,73,128}){
            var before=ProtectedHissRenderer.render(x,48000,1,13,(t,b)->-30+t,block);
            var after=HissSpectralCore.render(x,48000,1,13,(t,b)->-30+t,block);
            bits(before.pcm(),after.pcm());assertEquals(Double.doubleToRawLongBits(before.maximumMaskDb()),Double.doubleToRawLongBits(after.maximumMaskDb()));
        }
    }
}
