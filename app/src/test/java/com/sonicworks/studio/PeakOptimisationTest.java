package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;
import java.io.IOException;
import java.util.Random;

public class PeakOptimisationTest {
    static Metrics previousAnalyse(Audio a,boolean intersample) throws IOException {
        int ch=a.channels(),frames=a.frames(),hop=Math.max(1,Math.round(a.rate()/10f));
        Biquad[] s=new Biquad[ch],h=new Biquad[ch];
        for(int c=0;c<ch;c++){s[c]=kShelf(a.rate());h[c]=kHighPass(a.rate());}
        int bins=frames/hop;double[] p=new double[bins];double weighted=0,allWeighted=0,sum=0,peak=0,dc=0,l2=0,r2=0,lr=0;int clips=0;
        double[] means=new double[ch];
        for(int i=0;i<frames;i++){
            if((i&16383)==0) interrupt();
            for(int c=0;c<ch;c++){
                double x=a.pcm()[i*ch+c];sum+=x*x;means[c]+=x;peak=Math.max(peak,Math.abs(x));if(Math.abs(x)>=.999969)clips++;
                double y=h[c].tick(s[c].tick(x));weighted+=y*y;allWeighted+=y*y;
            }
            if(ch==2){double l=a.pcm()[i*2],r=a.pcm()[i*2+1];l2+=l*l;r2+=r*r;lr+=l*r;}
            if((i+1)%hop==0){p[i/hop]=weighted/hop;weighted=0;}
        }
        for(double m:means)dc=Math.max(dc,Math.abs(m/Math.max(1,frames)));
        double absSum=0;int n=0;
        for(int i=3;i<bins;i++){double v=(p[i]+p[i-1]+p[i-2]+p[i-3])/4;if(loud(v)>=-70){absSum+=v;n++;}}
        double lufs=-300;
        if(n>0){double rel=Math.max(-70,loud(absSum/n)-10),total=0;int count=0;for(int i=3;i<bins;i++){double v=(p[i]+p[i-1]+p[i-2]+p[i-3])/4;if(loud(v)>=rel){total+=v;count++;}}if(count>0)lufs=loud(total/count);}
        else if(bins<4)lufs=loud(allWeighted/Math.max(1,frames));
        double ip=intersample?estimatedPeak(a,peak):peak;
        return new Metrics(lufs,db(peak),db(ip),db(Math.sqrt(sum/Math.max(1,a.pcm().length))),dc,ch==2?(l2*r2>0?lr/Math.sqrt(l2*r2):0):1,clips);
    }

    @Test public void levelAnalysisMatchesPreviousBitForBit() throws Exception{
        Random rng=new Random(341);
        for(int rate:new int[]{16000,44100,48000,96000})for(int ch:new int[]{1,2})
            for(int frames:new int[]{1,rate/10-1,rate/10,rate*4/10-1,rate*4/10,rate+317}){
                float[] pcm=new float[frames*ch];
                for(int i=0;i<pcm.length;i++)pcm[i]=(float)(rng.nextDouble()*1.99999-.999995);
                var a=new Audio(pcm,rate,ch);
                var old=previousAnalyse(a,false);var actual=analyse(a,false);
                assertEquals(old,actual);
            }
    }
    static PeakSearch.Kernel kernel(int taps){
        int left=taps/2-1;double[][] k=new double[3][taps];
        for(int p=0;p<3;p++){double norm=0;for(int t=0;t<taps;t++){
            double x=t-left-(p+1)*.25,w=taps==16?.5+.5*Math.cos(Math.PI*x/8):.42+.5*Math.cos(Math.PI*x/16)+.08*Math.cos(2*Math.PI*x/16);
            k[p][t]=Math.sin(Math.PI*x)/(Math.PI*x)*w;norm+=k[p][t];}
            for(int t=0;t<taps;t++)k[p][t]/=norm;
        }return new PeakSearch.Kernel(k,left);
    }
    static double exhaustive(Audio a,PeakSearch.Kernel k)throws Exception{
        double peak=PeakSearch.samplePeak(a);
        for(int i=0;i<a.frames();i++)for(int c=0;c<a.channels();c++)for(int p=0;p<3;p++){
            double v=0;for(int t=0;t<k.taps;t++){int j=i+t-k.left;if(j>=0&&j<a.frames())v+=a.pcm()[j*a.channels()+c]*k.k[p][t];}
            peak=Math.max(peak,Math.abs(v));
        }return peak;
    }
    @Test public void hierarchicalPeakSearchMatchesExhaustiveBits()throws Exception{
        Random rng=new Random(342);
        for(int ch:new int[]{1,2})for(int n:new int[]{1,31,32,33,255,256,257,511,512,513,4097})for(int type=0;type<5;type++){
            float[] pcm=new float[n*ch];for(int i=0;i<n;i++)for(int c=0;c<ch;c++){
                double v=switch(type){case 0->rng.nextDouble()*1.8-.9;case 1->.8*Math.sin(Math.PI*i/2+.785+c*.4);case 2->i%256==255?.95:i%256==0?-.82:0;case 3->i<30||i>n-30?.9*Math.sin(i+c):.015*Math.sin(i);default->0;};
                pcm[i*ch+c]=(float)(v*(c==1?.23:1));
            }
            var a=new Audio(pcm,48000,ch);double sample=PeakSearch.samplePeak(a);
            for(int taps:new int[]{16,32}){var k=kernel(taps);double expected=exhaustive(a,k);
                double actual=PeakSearch.search(a,k,sample,Double.POSITIVE_INFINITY);
                assertEquals(Double.doubleToRawLongBits(expected),Double.doubleToRawLongBits(actual));
                if(expected>0){double lo=Math.nextDown(expected),hi=Math.nextUp(expected);
                    assertTrue(PeakSearch.search(a,k,lo,lo)>lo||sample>lo);
                    assertTrue(PeakSearch.search(a,k,hi,hi)<=hi);}
            }
        }
    }
    @Test public void globalCeilingProofAndExactFallback()throws Exception{
        float[] pcm=new float[4097*2];for(int i=0;i<pcm.length;i++)pcm[i]=(float)(.07*Math.sin(i));
        var a=new Audio(pcm,48000,2);
        assertTrue(PeakSearch.boundedBy(PeakSearch.samplePeak(a),kernel(32),amp(-1)));
        assertTrue(ExportGuard.within(a,-1));
        for(int i=0;i<a.frames();i++)pcm[2*i]=(float)(.8*Math.sin(Math.PI*i/2+Math.PI/4));
        assertFalse(PeakSearch.boundedBy(PeakSearch.samplePeak(a),kernel(32),amp(-3)));
        double exact=db(exhaustive(a,kernel(32)));
        assertTrue(ExportGuard.within(a,exact+.001));assertFalse(ExportGuard.within(a,exact-.001));
        pcm[pcm.length-1]=Float.POSITIVE_INFINITY;
        try{ExportGuard.within(a,-1);fail("nonfinite PCM must be rejected");}catch(IOException expected){}
    }
    @Test public void peakAndLevelCancellationStillWorks()throws Exception{
        var a=new Audio(new float[2048],48000,1);
        Thread.currentThread().interrupt();
        try{try{analyse(a,false);fail("expected cancelled analysis");}catch(java.io.InterruptedIOException expected){}
            try{ExportGuard.within(a,-1);fail("expected cancelled peak proof");}catch(java.io.InterruptedIOException expected){}
        }finally{Thread.interrupted();}
    }
}
