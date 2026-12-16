package com.sonicworks.studio;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Random;
import static org.junit.Assert.*;

public class AstraGapDiscoveryTest {
    @Test public void relativeUpperBandGapsCanCoexistWithLowFrequencyMusic()throws Exception{
        int n=140,frames=(n-1)*AstraGapDiscovery.STEP+AstraGapDiscovery.WINDOW_FRAMES;
        var w=new ArrayList<AstraGapDiscovery.Window>();
        for(int i=0;i<n;i++){
            boolean gap=i%20==6||i%20==7;
            double high=gap?-71:-35;
            if(i==6)high=-96; // quiet tail-like outlier must not become a reference
            w.add(new AstraGapDiscovery.Window(i*AstraGapDiscovery.STEP,-28,high,gap?.85:.25,2,.02,43));
        }
        var p=AstraGapDiscovery.rank(w,frames);
        assertTrue(p.detail(),p.distributed());assertEquals(7,p.selected().size());
        for(var gap:p.selected()){assertEquals(-71,gap.highDb(),0);assertTrue(gap.lowHighDb()>10);}
        assertEquals(14,p.eligible());
        try{p.selected().clear();fail();}catch(UnsupportedOperationException expected){}
    }
    @Test public void flatUniformNoiseCannotSupplyRelativeGapEvidence()throws Exception{
        int n=40,frames=(n-1)*AstraGapDiscovery.STEP+AstraGapDiscovery.WINDOW_FRAMES;
        var w=new ArrayList<AstraGapDiscovery.Window>();
        for(int i=0;i<n;i++)w.add(new AstraGapDiscovery.Window(i*AstraGapDiscovery.STEP,-62,-67,.9,2,.02,2));
        var p=AstraGapDiscovery.rank(w,frames);
        assertFalse(p.distributed());assertEquals(0,p.eligible());
    }
    @Test public void cleanToneAndSilenceDoNotQualify()throws Exception{
        float[] x=new float[48000*4];
        var silence=AstraGapDiscovery.scan(new AudioEngine.Audio(x,48000,2));
        assertFalse(silence.distributed());assertEquals(0,silence.eligible());
        for(int i=0;i<x.length/2;i++){float v=(float)(.05*Math.sin(2*Math.PI*6000*i/48000.0));x[2*i]=x[2*i+1]=v;}
        var tone=AstraGapDiscovery.scan(new AudioEngine.Audio(x,48000,2));
        assertFalse(tone.distributed());assertEquals(0,tone.eligible());
    }
    @Test public void knownNoiseUnderLowToneProducesDistributedProposals()throws Exception{
        int frames=28*48000;float[] x=new float[2*frames];Random r=new Random(216);
        for(int i=0;i<frames;i++){
            double t=i/48000.0;boolean gap=t%4>=1&&t%4<1.8;
            double low=.05*Math.sin(2*Math.PI*375*t),high=gap?0:.025*Math.sin(2*Math.PI*6000*t);
            for(int c=0;c<2;c++)x[2*i+c]=(float)(low+high+.001*r.nextGaussian());
        }
        var p=AstraGapDiscovery.scan(new AudioEngine.Audio(x,48000,2));
        assertTrue(p.detail(),p.distributed());assertTrue(p.selected().size()>=4);
        for(var w:p.selected())assertTrue(w.lowHighDb()>10);
    }
}
