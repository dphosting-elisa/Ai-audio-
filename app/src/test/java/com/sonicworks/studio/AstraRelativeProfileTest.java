package com.sonicworks.studio;

import org.junit.Test;
import java.util.Arrays;
import java.util.Random;
import static org.junit.Assert.*;

public class AstraRelativeProfileTest {
    @Test public void ceilingIsRecordingRelativeAndNeverRaisesMedian()throws Exception{
        float[][] a=new float[5][1025],b=new float[5][1025];
        for(int i=0;i<a.length;i++)for(int k=0;k<1025;k++){
            a[i][k]=(k<171?-5:-45)+i; b[i][k]=a[i][k]-18;
        }
        var x=AstraRelativeProfile.ceiling(a);var y=AstraRelativeProfile.ceiling(b);
        assertTrue(x.supported());assertTrue(y.supported());assertEquals(-43,x.baselineDb(),0);
        assertEquals(18,x.baselineDb()-y.baselineDb(),0);
        double[] cx=x.db(),cy=y.db();
        for(int k=0;k<1025;k++){assertEquals(18,cx[k]-cy[k],1e-10);assertTrue(cx[k]<=a[2][k]);}
        assertTrue(cx[42]<-40);cx[42]=100;assertTrue(x.db()[42]<-40);
    }
    @Test public void inconsistentReferencesAndNearFloorRefuseProfile()throws Exception{
        float[][] a=new float[5][1025];
        for(int i=0;i<5;i++)Arrays.fill(a[i],-80+10*i);
        assertFalse(AstraRelativeProfile.ceiling(a).supported());
        for(float[] row:a)Arrays.fill(row,-150);
        assertFalse(AstraRelativeProfile.ceiling(a).supported());
    }
    @Test public void silenceCannotGenerateGeneralizedProfile()throws Exception{
        var a=new AudioEngine.Audio(new float[48000*8],48000,2);
        assertFalse(AstraRelativeProfile.estimate(a).available());
    }
    @Test public void exposedNoiseUnderLowToneProvidesBoundedProfile()throws Exception{
        int n=28*48000;float[] x=new float[n*2];Random r=new Random(216);
        for(int i=0;i<n;i++){
            double t=i/48000.0;boolean gap=t%4>=1&&t%4<1.8;
            double low=.05*Math.sin(2*Math.PI*375*t),high=gap?0:.025*Math.sin(2*Math.PI*6000*t);
            for(int c=0;c<2;c++)x[2*i+c]=(float)(low+high+.001*r.nextGaussian());
        }
        var a=new AudioEngine.Audio(x,48000,2);String before=PcmFingerprint.sha256(a);
        var result=AstraRelativeProfile.estimate(a);
        assertTrue(result.detail(),result.available());
        assertTrue(result.references().size()>=4);assertTrue(result.spreadDb()<=8);
        assertTrue(result.anchors()>=result.references().size());assertEquals(before,PcmFingerprint.sha256(a));
        for(double t:new double[]{0,10,28})for(int b=0;b<1025;b++)assertTrue(Double.isFinite(result.profile().db(t,b)));
    }
}
