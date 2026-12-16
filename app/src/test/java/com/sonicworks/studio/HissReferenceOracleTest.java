package com.sonicworks.studio;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class HissReferenceOracleTest {
    private static final int[] IDX={0,1,17,127,255,256,1023,2048,2499,2500,3000,5555,10000,11499,11500,14321,16000,16320};
    private static final float[] MOD={-0.0001979870431f,0.0005200992455f,0.0003453624086f,0.0002577680862f,0.0004135746276f,0.0004959720536f,-0.0005737847532f,-2.705492079e-06f,-0.0003926810459f,-4.38108691e-06f,0.0007435124717f,-0.0001921394723f,0.0006059172447f,-8.681288455e-05f,0.000519255409f,0.0004047295952f,0.0002331101859f,-0.0003418884589f,0.0002388435241f,-3.055542766e-05f,0.05678258464f,0.04567556828f,0.1075077578f,0.08523900062f,0.1064722613f,0.08581579477f,0.0001588374143f,-2.555556421e-05f,0.0005338568008f,-6.931921234e-06f,-4.648864706e-05f,-0.0001994968043f,-0.0001195067016f,0.0001962372335f,0.0002760022762f,-0.0006187806721f};
    private static final float[] STR={-9.367318125e-05f,0.0003393036895f,0.0002413415932f,0.000182120566f,0.0002583348542f,0.0002453412162f,-0.0003858305863f,-8.309801342e-05f,-0.0001384082716f,4.562002141e-05f,0.0005273312563f,-3.792298958e-05f,0.0004709638306f,-4.009463009e-05f,0.0003403932787f,0.0002999857825f,0.0003175387683f,-0.0002812652965f,0.0003219935461f,-0.0001191457559f,0.05703929812f,0.0456992276f,0.1073827967f,0.08543393016f,0.1065860987f,0.08566711098f,-2.85966089e-05f,-0.0001083859242f,0.0002390771406f,-0.0001260766585f,-2.344998575e-05f,-0.0001637820678f,7.184280548e-06f,-4.181975964e-05f,0.000161393953f,-0.0004542338429f};
    // Independently generated with the SciPy reference (scripts/abhr-reference-fixture.py).
    @Test public void fixedProfileMatchesPythonAcousticCore()throws Exception{
        float[] x=new float[16321*2];long state=216;
        for(int i=0;i<16321;i++){
            double t=i/48000.0,env=Math.max(0,Math.min(1,Math.min((i-2500)/500.0,(11500-i)/1200.0)));
            double tone=env*(.15*Math.sin(2*Math.PI*375*t)+.025*Math.sin(2*Math.PI*6000*t));
            for(int c=0;c<2;c++){state=(1664525L*state+1013904223L)&0xffffffffL;double noise=(state/4294967296.0-.5)*.003;x[2*i+c]=(float)(tone*(c==0?1:.8)+noise);}
        }
        HissSpectralCore.Profile p=(t,b)->-33+2*Math.sin((b*48000.0/2048)/2400)+3*t;
        for(int strength:new int[]{8,13}){
            var r=HissSpectralCore.render(x,48000,2,strength,p,37);
            float[] expected=strength==8?MOD:STR;
            for(int j=0;j<IDX.length;j++)for(int c=0;c<2;c++)assertEquals("strength="+strength+" frame="+IDX[j],expected[2*j+c],r.pcm()[2*IDX[j]+c],2e-7);
            double sum=0;for(int i=0;i<x.length;i++){double d=(double)x[i]-r.pcm()[i];sum+=d*d;}
            assertEquals(strength==8?.00046736852390886455:.0006122908684288978,Math.sqrt(sum/x.length),2e-8);
            assertEquals(strength,r.maximumMaskDb(),1e-6);
        }
    }
    @Test public void anchorFitClampsAndFreezes()throws Exception{
        double[] times={5,15,25,35,45};float[][] a=new float[5][1025];
        float[] values={-40,-39,-38,-37,-10};for(int i=0;i<5;i++)Arrays.fill(a[i],values[i]);
        var p=HissProfileCandidate.fit(times,a);
        assertEquals(-40,p.db(-100,200),1e-6);assertEquals(-39.5,p.db(10,200),1e-6);
        assertEquals(-35.3,p.db(100,200),2e-6);
        a[0][200]=100;times[0]=-100;assertEquals(-40,p.db(5,200),1e-6);
    }
    @Test public void constantPowerAnchorMatchesAnalyticValue()throws Exception{
        float[][] p=new float[25][1025];for(float[] row:p)Arrays.fill(row,1e-4f);
        float[] a=HissProfileCandidate.anchor(p);assertNotNull(a);for(float v:a)assertEquals(-40,v,1e-5);
        for(float[] row:p)Arrays.fill(row,0);assertNull(HissProfileCandidate.anchor(p));
    }
    @Test public void shortOrDigitalSilenceCannotProduceCandidate()throws Exception{
        assertFalse(HissProfileCandidate.estimate(new float[48000],48000,1).available());
        var e=HissProfileCandidate.estimate(new float[48000*40],48000,1);
        assertFalse(e.available());assertEquals(0,e.anchors());assertEquals(4,e.examined());
    }
}
