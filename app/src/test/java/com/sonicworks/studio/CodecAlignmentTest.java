package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Random;
public class CodecAlignmentTest {
    @Test public void knownDelayAndPadding()throws Exception{
        float[] x=new float[48000*4];Random r=new Random(42);
        for(int i=0;i<x.length;i++)x[i]=(r.nextFloat()-.5f)*.7f;
        AudioEngine.Audio a=new AudioEngine.Audio(x,48000,1);
        CodecAlignment m=new CodecAlignment(a);
        for(int i=0;i<2048;i++)m.put(0);
        for(float v:x)m.put(v);
        for(int i=0;i<512;i++)m.put(0);
        CodecAlignment.Result aligned=m.finish();
        assertNotNull(aligned);assertEquals(2048,aligned.delay());
        assertEquals(x.length,aligned.metrics().frames());
        assertEquals(CodecMetrics.measure(a),aligned.metrics());
    }
    @Test public void silenceDoesNotInventAlignment()throws Exception{
        AudioEngine.Audio a=new AudioEngine.Audio(new float[48000*3],48000,1);
        CodecAlignment m=new CodecAlignment(a);
        for(float v:a.pcm())m.put(v);
        assertNull(m.finish());
    }
    @Test public void nearRailTimestampsAreDecodedFrameIndices()throws Exception{
        CodecMetrics m=new CodecMetrics(48000,2);
        for(int i=0;i<100;i++){m.put(i==5?1.1:0);m.put(i==3?1:0);}
        CodecMetrics.Result r=m.finish();
        assertEquals(3,r.firstRailFrame());assertEquals(5,r.firstOverFrame());assertEquals(5,r.peakFrame());
    }
}
