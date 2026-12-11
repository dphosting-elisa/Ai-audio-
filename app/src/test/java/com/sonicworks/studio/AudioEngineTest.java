package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
public class AudioEngineTest {
    private AudioEngine.Audio tone(double amp){float[] x=new float[48000*2];for(int i=0;i<48000;i++)x[2*i]=x[2*i+1]=(float)(amp*Math.sin(2*Math.PI*1000*i/48000));return new AudioEngine.Audio(x,48000,2);}
    @Test public void wavRoundTrip24() throws Exception {var a=tone(.3);File f=File.createTempFile("studio","wav");try{try(var o=new FileOutputStream(f)){AudioEngine.writeWav(o,a,24,1,false);}var b=AudioEngine.readWav(f);assertEquals(a.rate(),b.rate());assertEquals(a.channels(),b.channels());assertArrayEquals(a.pcm(),b.pcm(),1.3e-7f);}finally{f.delete();}}
    @Test public void loudnessStereoTone() throws Exception {var m=AudioEngine.analyse(tone(.1));assertEquals(-20.0,m.lufs(),.25);assertEquals(-20,m.samplePeak(),.001);assertEquals(1,m.correlation(),.001);}
    @Test public void ceilingAndOriginalIntegrity() throws Exception {var a=tone(.95);float[] copy=a.pcm().clone();var e=new AudioEngine.Edit(0,a.frames(),0,0,0,0,12,1,-14,-1,"Auto Master");var r=AudioEngine.render(a,e);assertTrue(r.after().estimatedPeak()<=-1);assertArrayEquals(copy,a.pcm(),0);assertEquals(0,r.after().clips());}
    @Test public void trimAndFade() throws Exception {var a=tone(.2);var e=new AudioEngine.Edit(100,10000,.01,.01,0,0,0,0,-14,-1,"Manual");var r=AudioEngine.render(a,e);assertEquals(9900,r.audio().frames());assertEquals(0,r.audio().pcm()[0],0);assertEquals(0,r.audio().pcm()[r.audio().pcm().length-1],0);}
    @Test public void silenceStable() throws Exception {var a=new AudioEngine.Audio(new float[48000],48000,1);var r=AudioEngine.render(a,AudioEngine.Edit.initial(a));assertEquals(-300,r.after().lufs(),0);assertEquals(0,r.after().clips());}
    @Test public void oddMonoDataPadding() throws Exception {var a=new AudioEngine.Audio(new float[]{.2f},44100,1);File f=File.createTempFile("odd","wav");try{try(var o=new FileOutputStream(f)){AudioEngine.writeWav(o,a,24,1,false);}assertEquals(48,f.length());assertEquals(.2f,AudioEngine.readWav(f).pcm()[0],1.3e-7f);}finally{f.delete();}}
}
