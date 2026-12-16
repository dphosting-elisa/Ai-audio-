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
    @Test public void gaussianMatchesOriginalLoopExactly()throws Exception{
        Random r=new Random(123);float[][] x=new float[13][19];
        for(float[] row:x)for(int i=0;i<row.length;i++)row[i]=r.nextFloat();
        for(double[] sigma:new double[][]{{1.8,1.8},{3.3,6},{4,5},{.55,1.25},{2.6,1.5}}){
            float[][] expected=referenceGaussian(x,sigma[0],sigma[1]),actual=HissSpectralCore.gaussian(x,sigma[0],sigma[1]);
            for(int i=0;i<x.length;i++)assertArrayEquals(expected[i],actual[i],0);
        }
    }
    private static int reflect(int i,int n){while(i<0||i>=n)i=i<0?-i-1:2*n-i-1;return i;}
    private static double[] kernel(double sigma){
        int r=(int)(4*sigma+.5);double[] k=new double[2*r+1];double sum=0;
        for(int i=-r;i<=r;i++){k[i+r]=Math.exp(-.5*i*i/(sigma*sigma));sum+=k[i+r];}
        for(int i=0;i<k.length;i++)k[i]/=sum;return k;
    }
    private static float[][] referenceGaussian(float[][] x,double ts,double fs){
        int rows=x.length,cols=x[0].length;double[] kt=kernel(ts),kf=kernel(fs);
        int rt=kt.length/2,rf=kf.length/2;float[][] tmp=new float[rows][cols],out=new float[rows][cols];
        for(int t=0;t<rows;t++)for(int b=0;b<cols;b++){
            double v=0;for(int k=-rt;k<=rt;k++)v+=kt[k+rt]*x[reflect(t+k,rows)][b];tmp[t][b]=(float)v;
        }
        for(int t=0;t<rows;t++)for(int b=0;b<cols;b++){
            double v=0;for(int k=-rf;k<=rf;k++)v+=kf[k+rf]*tmp[t][reflect(b+k,cols)];out[t][b]=(float)v;
        }
        return out;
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
