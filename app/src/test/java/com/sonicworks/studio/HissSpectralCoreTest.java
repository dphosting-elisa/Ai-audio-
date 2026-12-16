package com.sonicworks.studio;

import org.junit.Test;
import java.util.Random;
import java.io.IOException;
import static org.junit.Assert.*;

public class HissSpectralCoreTest {
    private static float[] noise(int frames,int ch){
        Random r=new Random(216);float[] x=new float[frames*ch];
        for(int i=0;i<frames;i++){float v=(float)(r.nextGaussian()*.001);for(int c=0;c<ch;c++)x[i*ch+c]=v;}
        return x;
    }
    @Test public void zeroIsBitExactAndSeparate()throws Exception{
        float[] x=noise(2051,2);
        var y=HissSpectralCore.render(x,48000,2,0,null);
        assertArrayEquals(x,y.pcm(),0);assertNotSame(x,y.pcm());assertEquals(0,y.maximumMaskDb(),0);
    }
    @Test public void boundedMaskAndChunkInvariance()throws Exception{
        float[] x=noise(39017,2),saved=x.clone();
        HissSpectralCore.Profile p=(t,b)->-20;
        var m=HissSpectralCore.render(x,48000,2,8,p,64);
        var s=HissSpectralCore.render(x,48000,2,13,p,128);
        var other=HissSpectralCore.render(x,48000,2,13,p,73);
        assertArrayEquals(saved,x,0);assertEquals(x.length,s.pcm().length);
        assertTrue(m.maximumMaskDb()>0&&m.maximumMaskDb()<=8+1e-9);
        assertTrue(s.maximumMaskDb()>m.maximumMaskDb()&&s.maximumMaskDb()<=13+1e-9);
        assertArrayEquals(s.pcm(),other.pcm(),1e-7f);
        double e0=0,e1=0,e2=0;
        for(int i=0;i<x.length;i++){e0+=x[i]*x[i];e1+=m.pcm()[i]*m.pcm()[i];e2+=s.pcm()[i]*s.pcm()[i];if(i%2==0)assertEquals(s.pcm()[i],s.pcm()[i+1],0);}
        assertTrue(e2<e1&&e1<e0);
    }
    @Test public void silentSourceRemainsSilent()throws Exception{
        float[] x=new float[3001];assertArrayEquals(x,HissSpectralCore.render(x,48000,1,13,(t,b)->-80).pcm(),0);
    }
    @Test public void strongSineProtected()throws Exception{
        float[] x=new float[12000];for(int i=0;i<x.length;i++)x[i]=(float)(.3*Math.sin(2*Math.PI*6000*i/48000));
        float[] y=HissSpectralCore.render(x,48000,1,13,(t,b)->-70).pcm();
        double error=0,energy=0;for(int i=2048;i<x.length-2048;i++){error+=Math.pow(x[i]-y[i],2);energy+=x[i]*x[i];}
        assertTrue(error/energy<1e-8);
    }
    @Test public void invalidInputAndCancellationFailClosed()throws Exception{
        float[] x=noise(2048,1);
        try{HissSpectralCore.render(x,44100,1,13,(t,b)->-40);fail();}catch(IllegalArgumentException expected){}
        try{HissSpectralCore.render(x,48000,1,13,(t,b)->Double.NaN);fail();}catch(IOException expected){}
        Thread.currentThread().interrupt();
        try{HissSpectralCore.render(x,48000,1,13,(t,b)->-40);fail();}catch(java.io.InterruptedIOException expected){}finally{Thread.interrupted();}
    }
}
