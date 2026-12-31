package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Random;

public class OptimisationTest {
    @Test public void cachedFftMatchesOriginalBits() {
        Random rng=new Random(340);
        for(int n:new int[]{1024,2048,4096,8192,16384,32768,65536}){
            for(int pass=0;pass<2;pass++){
                double[] re=new double[n],im=new double[n];
                for(int i=0;i<n;i++){re[i]=rng.nextDouble()*2-1;im[i]=pass==0?0:rng.nextDouble()*2-1;}
                double[] expectedRe=re.clone(),expectedIm=im.clone();
                StudioDiagnostics.fftUncached(expectedRe,expectedIm);
                StudioDiagnostics.fft(re,im);
                for(int i=0;i<n;i++){
                    assertEquals(Double.doubleToRawLongBits(expectedRe[i]),Double.doubleToRawLongBits(re[i]));
                    assertEquals(Double.doubleToRawLongBits(expectedIm[i]),Double.doubleToRawLongBits(im[i]));
                }
            }
        }
    }
    @Test public void spectralOnlyMatchesFullScan() throws Exception {
        Random rng=new Random(341);
        for(int rate:new int[]{16000,44100,48000,96000})for(int ch:new int[]{1,2}){
            float[] pcm=new float[(rate+317)*ch];
            for(int i=0;i<pcm.length;i++)pcm[i]=(float)(rng.nextDouble()*.4-.2);
            var a=new AudioEngine.Audio(pcm,rate,ch);
            double[] full=StudioDiagnostics.scan(a).bands(),only=StudioDiagnostics.spectralBands(a);
            for(int i=0;i<full.length;i++)assertEquals(Double.doubleToRawLongBits(full[i]),Double.doubleToRawLongBits(only[i]));
        }
    }
    @Test public void selectedRestorationInspectionDoesNotWritePcm() throws Exception {
        int rate=48000;float[] pcm=new float[rate*2];
        for(int i=0;i<rate;i++)pcm[2*i]=pcm[2*i+1]=(float)(.06*Math.sin(2*Math.PI*200*i/rate));
        pcm[2*20000]=.8f;float[] before=pcm.clone();
        var a=new AudioEngine.Audio(pcm,rate,2);
        String report=RestorationLab.inspect(a,1000,47000);
        assertTrue(report.contains("no PCM changed"));assertTrue(report.contains("1000–47000"));assertArrayEquals(before,pcm,0);
    }
    @Test public void selectedVisualAnalysisMatchesCopiedRange() throws Exception {
        int rate=16000;float[] pcm=new float[rate*2];
        for(int i=0;i<rate;i++){pcm[2*i]=(float)(.2*Math.sin(2*Math.PI*440*i/rate));pcm[2*i+1]=(float)(.1*Math.cos(2*Math.PI*700*i/rate));}
        float[] before=pcm.clone();var a=new AudioEngine.Audio(pcm,rate,2);
        var v=VisualAnalysis.measure(a,1100,15100);
        var b=new AudioEngine.Audio(java.util.Arrays.copyOfRange(pcm,2200,30200),rate,2);
        var expected=VisualAnalysis.measure(b,0,b.frames());
        assertEquals(14000,v.frames());assertArrayEquals(expected.spectrum(),v.spectrum(),0);
        assertArrayEquals(expected.density(),v.density());assertArrayEquals(before,pcm,0);
    }
}
