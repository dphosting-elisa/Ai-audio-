package com.sonicworks.studio;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class AstraReferenceTest {
    @Test public void shortAndLongAnchorsMatchIndependentScipyFixture()throws Exception{
        float[][] p=new float[61][1025];
        for(int t=0;t<p.length;t++)for(int b=0;b<p[t].length;b++)p[t][b]=(float)(((t*17+b*13)%101+1)*1e-6);
        int[] bins={0,1,21,128,256,511,1024};
        float[][] oracle={{-41.74681091f,-41.7461319f,-41.65826035f,-41.63664246f,-41.64450836f,-41.69332504f,-41.68391418f},
                          {-43.01360321f,-43.01295853f,-42.94339752f,-42.93200684f,-42.93894196f,-42.94550323f,-42.97427368f}};
        for(int i=0;i<2;i++){
            float[] a=AstraProfile.anchor(p,i==1);
            for(int b=0;b<bins.length;b++)assertEquals(oracle[i][b],a[bins[b]],2e-5);
        }
    }
    @Test public void selectedReferencesAndAbsoluteCeilingBoundAllAnchors(){
        float[][] a=new float[5][1025];float[] values={-60,-30,-31,-32,-10};
        for(int i=0;i<a.length;i++)Arrays.fill(a[i],values[i]);
        double[] ceiling=new double[1025];Arrays.fill(ceiling,-38);
        var p=AstraProfile.fit(new double[]{1,2,3,4,5},a,new int[]{1,2,3},ceiling);
        assertEquals(-41,p.db(1,500),2e-6);assertEquals(-34.8,p.db(5,500),2e-6);
        assertEquals(-37.9,p.db(1.5,500),2e-6);
    }
    @Test public void originalSmoothingAndSharedMaskMatchPythonOracle()throws Exception{
        int n=16321;float[] x=new float[n*2];long state=216;
        for(int i=0;i<n;i++){
            double t=i/48000.0,env=Math.max(0,Math.min(1,Math.min((i-2500)/500.0,(11500-i)/1200.0)));
            double tone=env*(.15*Math.sin(2*Math.PI*375*t)+.025*Math.sin(2*Math.PI*6000*t));
            for(int c=0;c<2;c++){state=(1664525L*state+1013904223L)&0xffffffffL;x[2*i+c]=(float)(tone*(c==0?1:.8)+(state/4294967296.0-.5)*.003);}
        }
        HissSpectralCore.Profile p=(t,b)->-33+2*Math.sin((b*48000.0/2048)/2400)+3*t;
        int[] idx={0,1,17,127,255,256,1023,2048,2499,2500,3000,5555,10000,11499,11500,14321,16000,16320};
        float[] expected={-9.368450264e-05f,0.0003393112565f,0.0002413444163f,0.0001821086335f,0.0002583421883f,0.0002453278285f,-0.0003858084674f,-8.310930571e-05f,-0.0001383883646f,4.561303649e-05f,0.0005273152492f,-3.790640039e-05f,0.0004709720961f,-4.009978147e-05f,0.0003404065501f,0.0002999941935f,0.000317544298f,-0.0002812683524f,0.0003219860082f,-0.0001191417978f,0.05703931302f,0.04569922388f,0.1073827967f,0.08543393016f,0.1065860912f,0.08566711098f,-2.859253436e-05f,-0.0001083879615f,0.000239071087f,-0.0001260729623f,-2.346695692e-05f,-0.0001637308014f,7.125432603e-06f,-4.173361231e-05f,0.0001614030916f,-0.0004542091046f};
        float[] y=HissSpectralCore.renderAstra(x,x,48000,2,13,p).pcm();
        float[] half=x.clone();for(int i=0;i<half.length;i++)half[i]*=.5f;
        float[] z=HissSpectralCore.renderAstra(x,half,48000,2,13,p).pcm();
        double residual=0;for(int i=0;i<x.length;i++){double d=(double)x[i]-y[i];residual+=d*d;assertEquals(y[i]*.5f,z[i],1e-8);}
        assertEquals(.0006122914381075422,Math.sqrt(residual/x.length),2e-8);
        for(int i=0;i<idx.length;i++)for(int c=0;c<2;c++)assertEquals(expected[2*i+c],y[2*idx[i]+c],2e-7);
    }
    @Test public void unlockedRecipeDurationAndLayoutAreExplicit()throws Exception{
        int frames=(int)Math.ceil(AstraOriginalTrial.MIN_TRIAL_SECONDS*48000);
        assertFalse(AstraOriginalTrial.supportsUnlockedTrial(48000,2,frames-1));
        assertTrue(AstraOriginalTrial.supportsUnlockedTrial(48000,2,frames));
        assertTrue(AstraOriginalTrial.supportsUnlockedTrial(48000,2,48000*261));
        assertFalse(AstraOriginalTrial.supportsUnlockedTrial(44100,2,frames));
        assertFalse(AstraOriginalTrial.supportsUnlockedTrial(48000,1,frames));
        try{AstraOriginalTrial.unlockedProfile(new AudioEngine.Audio(new float[96000],48000,2));fail();}
        catch(java.io.IOException expected){assertTrue(expected.getMessage().contains("fixed timestamps"));}
    }
    @Test public void unlockedRecipeLearnsFromNonReferenceRecording()throws Exception{
        // Full minimum duration, synthetic silence: every anchor is the known
        // power floor, independent of absolute ceilings. No real user audio.
        int frames=(int)Math.ceil(AstraOriginalTrial.MIN_TRIAL_SECONDS*48000);
        var a=new AudioEngine.Audio(new float[frames*2],48000,2);
        try{AstraOriginalTrial.profile(a);fail("Exact source gate must remain");}
        catch(java.io.IOException expected){}
        try(var workers=GaussianWorkers.open(GaussianWorkers.recommendedLanes(),()->-1)){
            var p=AstraOriginalTrial.unlockedProfile(a);
            for(double time:new double[]{0,12,86.9,152.2,213.4,261})
                for(int bin:new int[]{0,21,171,512,1024})assertEquals(-200,p.db(time,bin),1e-4);
        }
        assertEquals(7,AstraOriginalTrial.referenceRegions().size());
    }
    @Test public void recordingSpecificRecipeCannotBeUsedOnArbitraryAudio()throws Exception{
        try{AstraOriginalTrial.profile(new AudioEngine.Audio(new float[48000*2],48000,2));fail();}catch(java.io.IOException expected){}
    }
}
