package com.sonicworks.studio;
import java.io.*;
import java.security.*;
import static com.sonicworks.studio.AudioEngine.*;
/** Experimental private temporary raw float PCM store. Header matches PcmFingerprint exactly. */
final class DiskPcmStore implements Closeable {
    private final File file;private final RandomAccessFile reader;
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
        File f=File.createTempFile("pcm-prototype-",".bin",directory);boolean success=false;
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
        }finally{if(!success)f.delete();}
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
    void readFrames(int start,int count,float[] dest)throws IOException{
        if(start<0||count<0||(long)start+count>frames||(long)count*channels>dest.length)throw new IOException("Invalid PCM read range");
        reader.seek(12+4L*start*channels);byte[] b=new byte[65536];int total=count*channels,done=0;
        while(done<total){interrupt();int n=Math.min(total-done,b.length/4);reader.readFully(b,0,n*4);for(int i=0;i<n;i++)dest[done+i]=Float.intBitsToFloat(get(b,i*4));done+=n;}
    }
    long bytes(){return file.length();}
    File testFile(){return file;}
    @Override public void close()throws IOException{try{reader.close();}finally{if(!file.delete()&&file.exists())throw new IOException("Temporary PCM cache could not be deleted");}}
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
