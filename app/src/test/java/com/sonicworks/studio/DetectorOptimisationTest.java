package com.sonicworks.studio;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;
public class DetectorOptimisationTest {
    static void same(Audio a,double strength)throws Exception{
        var old=LocalDetectorReference.plan(a,strength);var next=LocalRestoration.plan(a,strength);
        assertEquals(old.clips(),next.clips());assertEquals(old.clicks(),next.clicks());assertEquals(old.refused(),next.refused());assertEquals(old.events().size(),next.events().size());
        for(int i=0;i<old.events().size();i++){
            var x=old.events().get(i);var y=next.events().get(i);
            assertEquals(x.channel(),y.channel());assertEquals(x.start(),y.start());assertEquals(x.end(),y.end());assertEquals(x.clip(),y.clip());
            assertEquals(x.replacement().length,y.replacement().length);
            for(int j=0;j<x.replacement().length;j++)assertEquals(Float.floatToRawIntBits(x.replacement()[j]),Float.floatToRawIntBits(y.replacement()[j]));
        }
    }
    @Test public void exactPlansOnRestorationControls()throws Exception{
        for(var f:new RestorationTestLab.Fixture[]{RestorationTestLab.impulses(),RestorationTestLab.plateaus()})for(double strength:new double[]{0,.25,.8,1}){same(f.clean(),strength);same(f.damaged(),strength);}
        for(String kind:new String[]{"hum","rumble","mixed","noise"})same(RestorationTestLab.globalFixture(kind).damaged(),.8);
        same(RestorationTestLab.musicalFixture(false).clean(),.8);same(RestorationTestLab.musicalFixture(true).damaged(),.8);
    }
    @Test public void exactPlansAcrossRandomAndThresholdAdjacentSignals()throws Exception{
        Random rng=new Random(82741);
        for(int rate:new int[]{16000,44100,48000,96000})for(int ch:new int[]{1,2})for(int variant=0;variant<5;variant++){
            float[] x=new float[(16384+17)*ch];
            for(int i=0;i<x.length;i++){double t=(i/ch)/(double)rate;x[i]=(float)(variant==0?.6*(rng.nextDouble()-.5):.025*Math.sin(2*Math.PI*317*t)+.0005*(rng.nextDouble()-.5));}
            x[0]=-0f;
            for(int frame:new int[]{31,400,4095,8192,16383}){int p=frame*ch;x[p]+=(variant==1?.045f:variant==2?Math.nextUp(.045f):variant==3?Math.nextDown(.045f):.25f);if(variant==4)x[p+ch]+=.25f;}
            same(new Audio(x,rate,ch),.8);
        }
    }
    @Test public void finalReceiptMatchesExactIndependentMeasurementAndIsOneUse()throws Exception{
        float[] pcm=new float[48000*2];for(int i=0;i<pcm.length;i++)pcm[i]=(float)(.12*Math.sin(2*Math.PI*317*i/48000));
        Audio a=new Audio(pcm,48000,1);var e=new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Adaptive Arbitration");
        var receipt=new MasterExpansion.FinalPeakReceipt();
        var r=MasterExpansion.correctionRender(a,e,(p,s)->{},null,false,null,receipt);
        double expected=ExportGuard.verify(r.audio(),e.ceiling());
        assertTrue(receipt.matches(r.audio()));assertEquals(expected,receipt.consume(r.audio(),e.ceiling()),0);assertFalse(receipt.matches(r.audio()));
        assertEquals(expected,receipt.consume(r.audio(),e.ceiling()),0);
    }
}
