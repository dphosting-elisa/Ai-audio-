package com.sonicworks.studio;
import java.io.*;
import java.security.*;
import static com.sonicworks.studio.AudioEngine.*;
/** Experimental private temporary raw float PCM store. Header matches PcmFingerprint exactly. */
final class DiskPcmStore implements Closeable {
    private final File file;private final RandomAccessFile reader;
    private final byte[] readBuffer=new byte[65536];
    // Only files created by this class, inactive in this process and older than seven days.
    private static final java.util.Set<String> ACTIVE=new java.util.HashSet<>();
    static synchronized int cleanupOld(File directory,long now){
        File[] files=directory.listFiles();if(files==null)return 0;int removed=0;
        for(File f:files)if(f.isFile()&&f.getName().startsWith("pcm-prototype-")&&f.getName().endsWith(".bin")&&!ACTIVE.contains(f.getAbsolutePath())&&f.lastModified()>0&&now-f.lastModified()>7L*24*60*60*1000&&f.delete())removed++;
        return removed;
    }
    private static synchronized File createActive(File directory)throws IOException{File f=File.createTempFile("pcm-prototype-",".bin",directory);ACTIVE.add(f.getAbsolutePath());return f;}
    private static synchronized void deleteActive(File f)throws IOException{try{if(!f.delete()&&f.exists())throw new IOException("Temporary PCM cache could not be deleted");}finally{ACTIVE.remove(f.getAbsolutePath());}}
    private final int rate,channels,frames;private final String expected;
    private DiskPcmStore(File file,int rate,int channels,int frames,String expected)throws IOException{
        this.file=file;this.rate=rate;this.channels=channels;this.frames=frames;this.expected=expected;reader=new RandomAccessFile(file,"r");
    }
    static void put(byte[] b,int p,int x){b[p]=(byte)x;b[p+1]=(byte)(x>>>8);b[p+2]=(byte)(x>>>16);b[p+3]=(byte)(x>>>24);}
    static int get(byte[] b,int p){return (b[p]&255)|((b[p+1]&255)<<8)|((b[p+2]&255)<<16)|(b[p+3]<<24);}
    static DiskPcmStore write(File directory,Audio a)throws IOException{
        long samples=a.pcm().length,bytes=12+4*samples;
        if(a.channels()<1||a.channels()>2||a.rate()<8000||a.rate()>192000||samples<1||samples>MAX_SAMPLES||samples%a.channels()!=0)throw new IOException("Invalid PCM format");
        if(directory.getUsableSpace()<bytes+16*MIB)throw new IOException("Insufficient private storage for PCM cache");
        File f=createActive(directory);boolean success=false;
        try{
            String expected=PcmFingerprint.sha256(a);
            byte[] b=new byte[65536];
            try(FileOutputStream out=new FileOutputStream(f)){
                put(b,0,a.rate());put(b,4,a.channels());put(b,8,a.frames());out.write(b,0,12);
                int p=0;for(int i=0;i<samples;i++){if((i&65535)==0)interrupt();float v=a.pcm()[i];if(!Float.isFinite(v))throw new IOException("Nonfinite PCM");put(b,p,Float.floatToRawIntBits(v));p+=4;if(p==b.length){out.write(b);p=0;}}
                if(p>0)out.write(b,0,p);out.getFD().sync();
            }
            DiskPcmStore store=new DiskPcmStore(f,a.rate(),a.channels(),a.frames(),expected);
            try{store.verify();}catch(IOException e){store.close();throw e;}
            success=true;return store;
        }finally{if(!success)deleteActive(f);}
    }
    String verify()throws IOException{
        if(file.length()!=12+4L*frames*channels)throw new IOException("PCM store size mismatch");
        final MessageDigest digest;try{digest=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IOException(e);}
        try(InputStream in=new FileInputStream(file)){
            byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){interrupt();digest.update(b,0,n);}
        }
        StringBuilder s=new StringBuilder(64);for(byte x:digest.digest())s.append(Character.forDigit((x&255)>>>4,16)).append(Character.forDigit(x&15,16));
        if(!s.toString().equals(expected))throw new IOException("PCM store checksum mismatch");return expected;
    }
    // Bounded block read, caller owns output; raw bit pattern and interleaving retained.
    synchronized void readFrames(int start,int count,float[] dest)throws IOException{
        if(start<0||count<0||(long)start+count>frames||(long)count*channels>dest.length)throw new IOException("Invalid PCM read range");
        reader.seek(12+4L*start*channels);byte[] b=readBuffer;int total=count*channels,done=0;
        while(done<total){interrupt();int n=Math.min(total-done,b.length/4);reader.readFully(b,0,n*4);for(int i=0;i<n;i++)dest[done+i]=Float.intBitsToFloat(get(b,i*4));done+=n;}
    }
    int rate(){return rate;}int channels(){return channels;}int frames(){return frames;}
    Audio materialize()throws IOException{
        verify();checkRender((long)frames*channels);
        float[] pcm;try{pcm=new float[frames*channels];}catch(OutOfMemoryError e){throw new IOException("Not enough heap to reload alternate; selected master unchanged.",e);}
        readFrames(0,frames,pcm);Audio a=new Audio(pcm,rate,channels);
        if(!PcmFingerprint.sha256(a).equals(expected))throw new IOException("Reloaded alternate checksum mismatch");return a;
    }
    // Same sample order, quantizer, RNG seed, gain and header as AudioEngine.writeWav.
    void writeWav(OutputStream out,int bits,double gain,boolean dither)throws IOException{
        verify();if(bits!=16&&bits!=24)throw new IOException("Unsupported preview depth");
        int step=bits/8,n=frames*channels*step,scale=1<<(bits-1);
        DataOutputStream o=new DataOutputStream(new BufferedOutputStream(out,65536));
        o.writeBytes("RIFF");le32(o,36+n+(n&1));o.writeBytes("WAVEfmt ");le32(o,16);le16(o,1);le16(o,channels);le32(o,rate);le32(o,rate*channels*step);le16(o,channels*step);le16(o,bits);o.writeBytes("data");le32(o,n);
        java.util.Random rng=new java.util.Random(0x534f4e49);float[] block=new float[16384];byte[] buffer=new byte[16384*step];
        int blockFrames=block.length/channels;
        for(int start=0;start<frames;start+=blockFrames){
            int count=Math.min(blockFrames,frames-start);readFrames(start,count,block);int pos=0;
            for(int i=0;i<count*channels;i++){double x=block[i]*gain*scale+(dither?rng.nextDouble()-rng.nextDouble():0);int q=(int)clamp(Math.rint(x),-scale,scale-1);buffer[pos++]=(byte)q;buffer[pos++]=(byte)(q>>8);if(bits==24)buffer[pos++]=(byte)(q>>16);}
            o.write(buffer,0,pos);
        }
        if((n&1)!=0)o.writeByte(0);o.flush();
    }
    float[][] waveform(int buckets)throws IOException{
        float[][] w=new float[channels][buckets];float[] block=new float[8192*channels];
        for(int start=0;start<frames;start+=8192){int count=Math.min(8192,frames-start);readFrames(start,count,block);for(int i=0;i<count;i++){int b=(int)((long)(start+i)*buckets/frames);for(int c=0;c<channels;c++)w[c][b]=Math.max(w[c][b],Math.abs(block[i*channels+c]));}}
        return w;
    }
    StudioDiagnostics.Spectrum spectrum()throws IOException{
        verify();return StudioDiagnostics.spectrum(rate,channels,frames,(start,len,out)->readFrames((int)start,len,out));
    }
    static String benchmark(File dir)throws IOException{
        int rate=48000,frames=rate*180,channels=2;checkRender((long)frames*channels);
        float[] pcm=new float[frames*channels];java.util.Random rng=new java.util.Random(173);
        for(int i=0;i<pcm.length;i++){if((i&65535)==0)interrupt();pcm[i]=(float)(.2*(rng.nextDouble()-.5));}pcm[0]=-0f;
        Audio a=new Audio(pcm,rate,channels);long start=System.nanoTime();
        try(var store=write(dir,a)){
            double write=(System.nanoTime()-start)/1e9;long bytes=store.bytes();start=System.nanoTime();
            String hash=store.verify();double verification=(System.nanoTime()-start)/1e9;float[] block=new float[8192*channels];start=System.nanoTime();
            for(int pos=0;pos<frames;pos+=8192){int n=Math.min(8192,frames-pos);store.readFrames(pos,n,block);for(int i=0;i<n*channels;i++)if(Float.floatToRawIntBits(block[i])!=Float.floatToRawIntBits(pcm[pos*channels+i]))throw new IOException("Large PCM block mismatch");}
            double read=(System.nanoTime()-start)/1e9;start=System.nanoTime();
            var disk=store.spectrum();double spectral=(System.nanoTime()-start)/1e9;
            var heap=StudioDiagnostics.spectrum(rate,channels,frames,(pos,len,out)->System.arraycopy(pcm,(int)pos*channels,out,0,len*channels));
            if(!java.util.Arrays.equals(disk.bands(),heap.bands())||disk.windows()!=heap.windows()||Double.doubleToRawLongBits(disk.voice())!=Double.doubleToRawLongBits(heap.voice())||Double.doubleToRawLongBits(disk.hum50())!=Double.doubleToRawLongBits(heap.hum50())||Double.doubleToRawLongBits(disk.hum60())!=Double.doubleToRawLongBits(heap.hum60()))throw new IOException("Disk spectral profile mismatch");
            return String.format(java.util.Locale.US,"PASS — large disk PCM benchmark\n180 seconds; 48 kHz stereo; %,d frames; %,d bytes (%.2f MiB).\nWrite + initial verification %.3f s; repeat checksum %.3f s; full block comparison %.3f s; disk sampled spectrum %.3f s.\nSequential block comparison throughput %.2f MiB/s (includes comparison).\nRaw PCM SHA-256: %s\nAll samples and sampled spectral profile exactly match heap reference. Read blocks max 8192 frames. Private temporary file removed.\nGenerated heap reference used for benchmark only; timings are not full mastering runtime.",frames,bytes,bytes/1048576.0,write,verification,read,spectral,bytes/1048576.0/Math.max(.000001,read),hash);
        }
    }
    long bytes(){return file.length();}
    File testFile(){return file;}
    @Override public synchronized void close()throws IOException{try{reader.close();}finally{deleteActive(file);}}
    static String selfTest(File dir)throws IOException{
        int frames=48000*2+17;float[] pcm=new float[frames*2];java.util.Random r=new java.util.Random(172);
        for(int i=0;i<pcm.length;i++)pcm[i]=(float)(r.nextDouble()-.5);
        pcm[0]=-0.0f;Audio a=new Audio(pcm,48000,2);
        String hash;long bytes;int maxBlock=4096;
        try(DiskPcmStore store=write(dir,a)){
            hash=store.verify();bytes=store.bytes();float[] block=new float[maxBlock*2];
            for(int start=0;start<frames;start+=maxBlock){int n=Math.min(maxBlock,frames-start);store.readFrames(start,n,block);
                for(int i=0;i<n*2;i++)if(Float.floatToRawIntBits(block[i])!=Float.floatToRawIntBits(pcm[start*2+i]))throw new IOException("PCM block mismatch");
            }
            store.readFrames(frames-17,17,block);
            for(int i=0;i<34;i++)if(Float.floatToRawIntBits(block[i])!=Float.floatToRawIntBits(pcm[(frames-17)*2+i]))throw new IOException("PCM random access mismatch");
        }
        return "PASS — exact disk PCM round trip\n48 kHz stereo; "+frames+" frames; "+bytes+" stored bytes.\nStreaming SHA-256: "+hash+"\nAll blocks and final random-access range match raw float bits, including signed zero. Maximum read block "+maxBlock+" frames. Temporary file removed.\nGenerated control only; live mastering still uses heap PCM. This test does not increase recording limits.";
    }
}
