package com.sonicworks.studio;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;

public class HissTransformParityTest {
    private static void bits(float[] a,float[] b){
        assertEquals(a.length,b.length);
        for(int i=0;i<a.length;i++)if(Float.floatToRawIntBits(a[i])!=Float.floatToRawIntBits(b[i]))
            fail("PCM difference at "+i+": "+a[i]+" vs "+b[i]);
    }
    @Test public void parallelTransformsPreserveBothAstraInputsAndAllSamples()throws Exception{
        // 3 blocks plus incomplete tail. Different channel content and aligned target.
        int n=256*641+117;float[] mask=new float[n*2],target=new float[mask.length];
        Random r=new Random(818);
        for(int i=0;i<n;i++){
            double envelope=i%32000<16000?.14:0;
            for(int c=0;c<2;c++){
                mask[2*i+c]=(float)(envelope*Math.sin(2*Math.PI*(c==0?321:523)*i/48000)+r.nextGaussian()*.001);
                target[2*i+c]=(float)(mask[2*i+c]*.65+(c==0?.0001:-.0001)*Math.sin(i*.18));
            }
        }
        float[] savedMask=mask.clone(),savedTarget=target.clone();
        var expected=ProtectedHissRenderer.renderAstra(mask,target,48000,2,8,(t,b)->-36+2*Math.sin(b*.012)+t);
        for(int lanes:new int[]{1,2,3}){
            try(var workers=GaussianWorkers.open(lanes,()->-1)){
                var actual=HissSpectralCore.renderAstra(mask,target,48000,2,8,(t,b)->-36+2*Math.sin(b*.012)+t);
                bits(expected.pcm(),actual.pcm());assertEquals(Double.doubleToRawLongBits(expected.maximumMaskDb()),Double.doubleToRawLongBits(actual.maximumMaskDb()));
            }
        }
        bits(savedMask,mask);bits(savedTarget,target);
    }
    @Test public void profileCallbackRemainsSerialAndOrdered()throws Exception{
        float[] x=new float[256*260+3];Thread owner=Thread.currentThread();
        long[] calls={0};double[] last={Double.NEGATIVE_INFINITY};int[] backwards={0};
        HissSpectralCore.Profile p=new HissSpectralCore.Profile(){
            public double db(double t,int b){return -35;}
            public void fill(double t,float[] row){
                assertSame(owner,Thread.currentThread());
                if(t<last[0])backwards[0]++;
                last[0]=t;calls[0]++;java.util.Arrays.fill(row,-35f);
            }
        };
        try(var workers=GaussianWorkers.open(3,()->-1)){
            HissSpectralCore.render(x,48000,1,13,p);
        }
        assertTrue(calls[0]>260);assertEquals(1,backwards[0]);
    }
}
