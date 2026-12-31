package com.sonicworks.studio.dsr;

import org.junit.Test;
import java.io.IOException;
import java.io.InterruptedIOException;
import static org.junit.Assert.*;

public class Dsr01ReconstructionTest {
    private static Dsr01Reconstruction.Source source(float[] x) {
        return new Dsr01Reconstruction.Source(){
            public int frames(){return x.length/2;}
            public void read(int a,int n,float[] dst,int off){System.arraycopy(x,2*a,dst,off,2*n);}
        };
    }
    private static float[] render(float[] x)throws IOException{
        float[] y=new float[x.length];int[] at={0};
        Dsr01Reconstruction.Report r=Dsr01Reconstruction.render(source(x),(a,n,v)->{
            assertEquals(at[0],a);System.arraycopy(v,0,y,a*2,n*2);at[0]+=n;
        },48000);
        assertEquals(x.length/2,at[0]);assertEquals(at[0],r.frames());return y;
    }
    @Test public void silenceAndShortSources()throws Exception{
        for(int n:new int[]{1,1025,10001})assertArrayEquals(new float[n*2],render(new float[n*2]),0f);
    }
    @Test public void channelSwapAndPreservation()throws Exception{
        float[] a=new float[20002],b=new float[a.length];
        for(int i=0;i<a.length/2;i++){
            a[2*i]=(float)(.13*Math.sin(i*.028)+.06*Math.cos(i*.17));
            a[2*i+1]=(float)(.11*Math.sin(i*.041)-.03*Math.sin(i*.37));
            b[2*i]=a[2*i+1];b[2*i+1]=a[2*i];
        }
        float[] original=a.clone(),u=render(a),v=render(b);
        assertArrayEquals(original,a,0f);
        for(int i=0;i<a.length/2;i++){assertEquals(u[2*i],v[2*i+1],0f);assertEquals(u[2*i+1],v[2*i],0f);}
    }
    @Test public void invalidAndCancellation()throws Exception{
        Dsr01Reconstruction.Sink impossible=(a,n,v)->fail("No output expected");
        for(int rate:new int[]{0,192000})try{
            Dsr01Reconstruction.render(source(new float[20]),impossible,rate);fail("Expected invalid rate rejection");
        }catch(IOException expected){}
        try{Dsr01Reconstruction.render(source(new float[0]),impossible,48000);fail("Expected empty rejection");}catch(IOException expected){}
        try{Dsr01Reconstruction.render(source(new float[]{Float.NaN,0}),impossible,48000);fail("Expected nonfinite rejection");}catch(IOException expected){}
        Thread.currentThread().interrupt();
        try{Dsr01Reconstruction.render(source(new float[20]),impossible,48000);fail("Expected cancellation");}
        catch(InterruptedIOException expected){}finally{Thread.interrupted();}
    }
}
