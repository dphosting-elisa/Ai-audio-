package com.sonicworks.studio.dsr;

import org.junit.Test;
import java.io.IOException;
import java.io.InterruptedIOException;
import static org.junit.Assert.*;

public class Dsr01DehissTest {
    static Dsr01Reconstruction.Source source(float[] x){
        return new Dsr01Reconstruction.Source(){
            public int frames(){return x.length/2;}
            public void read(int a,int n,float[] dest,int off){System.arraycopy(x,a*2,dest,off,n*2);}
        };
    }
    static float[] render(float[] x)throws IOException{
        int[] at={0};float[] y=new float[x.length];
        var r=Dsr01Dehiss.render(source(x),(a,n,pcm)->{assertEquals(at[0],a);System.arraycopy(pcm,0,y,a*2,n*2);at[0]+=n;},48000);
        assertEquals(x.length/2,at[0]);assertEquals(at[0],r.frames());assertTrue(r.quietFrames()>0);return y;
    }
    @Test public void silenceAndEdgeLength()throws Exception{
        float[] x=new float[2*(3*48000+73)];assertArrayEquals(x,render(x),0);
        x[0]=.2f;x[x.length-1]=-.3f;float[] y=render(x);assertEquals(.2f,y[0],2e-7f);assertEquals(-.3f,y[y.length-1],2e-7f);
    }
    @Test public void sourceUnchangedAndStereoSymmetry()throws Exception{
        float[] x=new float[2*(3*48000+17)],swapped=new float[x.length];for(int i=0;i<x.length/2;i++){x[2*i]=(float)(.15*Math.sin(.017*i)+.012*Math.sin(.7*i));x[2*i+1]=(float)(.08*Math.cos(.052*i)+.021*Math.sin(.86*i));swapped[2*i]=x[2*i+1];swapped[2*i+1]=x[2*i];}
        float[] snapshot=x.clone(),y=render(x),z=render(swapped);assertArrayEquals(snapshot,x,0);
        for(int i=0;i<x.length/2;i++){assertEquals(y[2*i],z[2*i+1],0);assertEquals(y[2*i+1],z[2*i],0);}
    }
    @Test public void admissionAndCancellation()throws Exception{
        var sink=(Dsr01Reconstruction.Sink)(a,n,p)->fail("Unexpected output");
        try{Dsr01Dehiss.render(source(new float[2*48000]),sink,48000);fail("Short source must reject");}catch(IOException expected){}
        try{Dsr01Dehiss.render(source(new float[2*144000]),sink,192000);fail("Rate must reject");}catch(IOException expected){}
        Thread.currentThread().interrupt();
        try{Dsr01Dehiss.render(source(new float[2*144000]),sink,48000);fail("Expected cancellation");}catch(InterruptedIOException expected){}finally{Thread.interrupted();}
    }
}
