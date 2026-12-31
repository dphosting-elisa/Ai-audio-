package com.sonicworks.studio;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import static org.junit.Assert.*;
import static com.sonicworks.studio.AudioEngine.*;
public class HybridPcmTest{
 @Rule public TemporaryFolder dir=new TemporaryFolder();
 @Test public void diskPreviewMatchesHeapBytesAndWaveform()throws Exception{
    for(int ch:new int[]{1,2}){float[] pcm=new float[17003*ch];java.util.Random rng=new java.util.Random(123);for(int i=0;i<pcm.length;i++)pcm[i]=(float)(rng.nextDouble()-.5);pcm[0]=-0f;
    var a=new Audio(pcm,48000,ch);try(var s=AlternateStorage.retain(dir.getRoot(),a)){
        assertTrue(s.onDisk());assertEquals(PcmFingerprint.sha256(a),PcmFingerprint.sha256(s.load()));
        ByteArrayOutputStream heap=new ByteArrayOutputStream(),disk=new ByteArrayOutputStream();AudioEngine.writeWav(heap,a,16,.77,true);s.preview(disk,.77);assertArrayEquals(heap.toByteArray(),disk.toByteArray());
        float[][] w=AudioEngine.waveform(a,512),other=s.waveform();for(int c=0;c<ch;c++)assertArrayEquals(w[c],other[c],0);
    }}
    assertEquals(0,dir.getRoot().list().length);
 }
 @Test public void diskSpectrumMatchesSampledHeapSpectrum()throws Exception{
    float[] pcm=new float[48000*2+4];java.util.Random rng=new java.util.Random(19);for(int i=0;i<pcm.length;i++)pcm[i]=(float)(rng.nextDouble()-.5);
    var a=new Audio(pcm,48000,2);try(var s=DiskPcmStore.write(dir.getRoot(),a)){
        var x=s.spectrum();var y=StudioDiagnostics.spectrum(a.rate(),a.channels(),a.frames(),(start,len,out)->System.arraycopy(pcm,(int)start*2,out,0,len*2));
        assertArrayEquals(y.bands(),x.bands(),0);assertEquals(y.voice(),x.voice(),0);assertEquals(y.hum50(),x.hum50(),0);assertEquals(y.hum60(),x.hum60(),0);assertEquals(y.windows(),x.windows());
    }
 }
 @Test public void storageFailureFallsBackToHeap()throws Exception{
    var a=new Audio(new float[]{.1f,.2f},48000,2);
    try(var s=AlternateStorage.retain(new File(dir.getRoot(),"missing-directory"),a)){assertFalse(s.onDisk());assertSame(a,s.load());}
 }
}
