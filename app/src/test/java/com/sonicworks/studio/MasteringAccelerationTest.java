package com.sonicworks.studio;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;
public class MasteringAccelerationTest{
    static void exact(double[] x,double[] y){assertEquals(x.length,y.length);for(int i=0;i<x.length;i++)assertEquals(Double.doubleToRawLongBits(x[i]),Double.doubleToRawLongBits(y[i]));}
    static void exact(double[][] x,double[][] y){assertEquals(x.length,y.length);for(int i=0;i<x.length;i++)exact(x[i],y[i]);}
    static void high(Audio a)throws Exception{
        var x=MasteringScanReference.high(a);var y=HighFrequencyCorrection.measure(a);
        exact(x.share(),y.share());exact(x.energy(),y.energy());exact(x.crest(),y.crest());exact(x.rise(),y.rise());exact(x.edge(),y.edge());
        StringBuilder o=new StringBuilder(),n=new StringBuilder();
        var p=HighFrequencyCorrection.plan(x,a.rate(),.52,false,o);var q=HighFrequencyCorrection.plan(y,a.rate(),.52,false,n);
        assertEquals(o.toString(),n.toString());assertEquals(p.band(),q.band());assertArrayEquals(p.target(),q.target());
        o.setLength(0);n.setLength(0);var r=NormalizedHighBand.ranked(x,a.rate(),.52,false,o);var s=NormalizedHighBand.ranked(y,a.rate(),.52,false,n);
        assertEquals(o.toString(),n.toString());assertEquals(r.size(),s.size());for(int i=0;i<r.size();i++){assertEquals(r.get(i).score(),s.get(i).score(),0);assertArrayEquals(r.get(i).plan().target(),s.get(i).plan().target());}
    }
    static void multi(Audio a)throws Exception{
        var x=MasteringScanReference.multi(a);var y=ProDynamics.measure(a);exact(x.share(),y.share());exact(x.rms(),y.rms());assertArrayEquals(x.valid(),y.valid());assertEquals(x.count(),y.count());for(int b=0;b<3;b++)assertArrayEquals(x.events()[b],y.events()[b]);
        // Force each gain path and tail block independently of natural detector eligibility.
        int n=x.rms().length;boolean[][] events=new boolean[3][n];boolean[] valid=new boolean[n];Arrays.fill(valid,true);
        for(int k=0;k<3;k++)for(int i=0;i<n;i++)events[k][i]=(i+k)%5==0;
        var plan=new ProDynamics.Bands(x.share(),x.rms(),valid,events,1);
        for(double strength:new double[]{0,.52,.416,1}){
            var old=new Audio(a.pcm().clone(),a.rate(),a.channels());var next=new Audio(a.pcm().clone(),a.rate(),a.channels());
            var p=MasteringScanReference.apply(old,plan,strength);var q=ProDynamics.apply(next,plan,strength);
            exact(p.maxCut(),q.maxCut());assertEquals(p.active(),q.active());assertEquals(PcmFingerprint.sha256(old),PcmFingerprint.sha256(next));
        }
    }
    @Test public void exactScansAndProcessingAcrossRatesChannelsAndTail()throws Exception{
        Random r=new Random(9021);
        for(int rate:new int[]{16000,24000,44100,48000,96000})for(int ch:new int[]{1,2}){
            int frames=rate*4+17;float[] x=new float[frames*ch];
            for(int i=0;i<x.length;i++){double t=(i/ch)/(double)rate;double env=(i/ch/(rate/5))%5==0?.4:.1;x[i]=(float)(env*(.5*Math.sin(2*Math.PI*317*t)+.25*Math.sin(2*Math.PI*7200*t)+.15*(r.nextDouble()-.5)));}x[0]=-0f;
            var a=new Audio(x,rate,ch);high(a);multi(a);
        }
    }
    @Test public void exactSilenceShortAndPartialBlocks()throws Exception{
        for(int frames:new int[]{1,1919,1920,1921,2399,2400,2401}){var a=new Audio(new float[frames*2],48000,2);high(a);multi(a);}
    }
}
