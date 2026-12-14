package com.sonicworks.studio;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.util.Arrays;

public class DeliveryReadbackTest {
    private static AudioEngine.Audio fixture(int channels,int frames,int rate,boolean quiet) {
        float[] x=new float[channels*frames];
        for(int i=0;i<frames;i++)for(int c=0;c<channels;c++)
            x[i*channels+c]=quiet?0f:(float)(.42*Math.sin(i*.025+c*.2)+.03*Math.cos(i*.37));
        return new AudioEngine.Audio(x,rate,channels);
    }
    private static byte[] wav(AudioEngine.Audio a)throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream();AudioEngine.writeWav(out,a,24,1,true);return out.toByteArray();
    }
    private static byte[] flac(AudioEngine.Audio a,boolean compatible)throws Exception{
        File f=File.createTempFile("readback-",".flac");
        try{FlacWriter.writeFile(f,a,compatible);return java.nio.file.Files.readAllBytes(f.toPath());}finally{f.delete();}
    }
    private static DeliveryReadback.Result verify(byte[] b,AudioEngine.Audio a,boolean flac)throws Exception{
        return DeliveryReadback.verify(new ByteArrayInputStream(b),a,flac);
    }
    private static void reject(byte[] b,AudioEngine.Audio a,boolean flac)throws Exception{
        try{verify(b,a,flac);fail("corrupt delivery accepted");}catch(IOException expected){}
    }
    @Test public void nativeFormatsAndPartialBlocks()throws Exception{
        for(int ch:new int[]{1,2})for(int rate:new int[]{44100,48000,96000,88200,12345})for(boolean quiet:new boolean[]{false,true}){
            AudioEngine.Audio a=fixture(ch,4101,rate,quiet);
            byte[] w=wav(a);DeliveryReadback.Result v=verify(w,a,false);
            assertEquals(w.length,v.bytes());assertEquals(4101,v.frames());assertEquals(rate,v.rate());assertEquals(ch,v.channels());
            for(boolean compatible:new boolean[]{true,false}){
                byte[] f=flac(a,compatible);DeliveryReadback.Result z=verify(f,a,true);
                assertEquals(f.length,z.bytes());assertEquals(v.pcmSha256(),z.pcmSha256());assertEquals(v.samplePeakDb(),z.samplePeakDb(),0);
            }
        }
    }
    @Test public void rejectsChangedHeaderSamplesTruncationAndTrailingData()throws Exception{
        AudioEngine.Audio a=fixture(2,5001,48000,false);
        byte[] w=wav(a);byte[] changed=w.clone();changed[34]=16;reject(changed,a,false);
        changed=w.clone();changed[44]^=1;reject(changed,a,false);
        reject(Arrays.copyOf(w,w.length-1),a,false);reject(Arrays.copyOf(w,w.length+1),a,false);
        for(boolean compatible:new boolean[]{true,false}){
            byte[] f=flac(a,compatible);changed=f.clone();changed[26]^=1;reject(changed,a,true);
            changed=f.clone();changed[50]^=1;reject(changed,a,true);
            reject(Arrays.copyOf(f,f.length-1),a,true);reject(Arrays.copyOf(f,f.length+1),a,true);
        }
    }
    @Test public void rejectsValidFileForDifferentRender()throws Exception{
        AudioEngine.Audio a=fixture(1,257,48000,false),b=fixture(1,257,48000,true);
        reject(wav(a),b,false);reject(flac(a,false),b,true);
    }
}
