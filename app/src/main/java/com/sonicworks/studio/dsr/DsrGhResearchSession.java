package com.sonicworks.studio.dsr;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;

/**
 * Private research candidate session for G on a prepared reconstruction input,
 * and H on that same input plus an explicitly bound, gain-aligned G candidate.
 * Input identity and length are verified; same recording and gain alignment
 * must be established by the caller, never inferred from length or filename.
 * No delivery normalization, production routes or automatic generation of H.
 */
public final class DsrGhResearchSession implements AutoCloseable {
    public record Input(Path file,int rate,int frames,String sha256){}
    public record Candidate(String mode,Input raw,Object report){}
    private final Input base;
    private final Path dir;
    private boolean closed;
    private Candidate g,h;
    private String hBoundGHash;
    public DsrGhResearchSession(Input preparedBase,Path privateScratch)throws IOException{
        base=verify(preparedBase);dir=Files.createTempDirectory(privateScratch,"dsr-gh-private-");
    }
    public static Input inspect(Path file,int rate)throws IOException{
        Path p=file.toRealPath();long size=Files.size(p);
        if(!Files.isRegularFile(p)||size<=0||size%8!=0||size/8>18_000_000||rate<8000||rate>96000)throw new IOException("Invalid G/H Float32 stereo input");
        return new Input(p,rate,(int)(size/8),digest(p,size));
    }
    private static Input verify(Input expected)throws IOException{
        Input actual=inspect(expected.file(),expected.rate());
        if(!actual.equals(expected))throw new IOException("G/H snapshot identity mismatch");
        return actual;
    }
    public synchronized Candidate fingerprint()throws IOException{return render(null);}
    public synchronized Candidate protect(Input explicitlyAlignedG)throws IOException{
        if(explicitlyAlignedG==null)throw new IOException("H requires explicitly aligned G");
        return render(explicitlyAlignedG);
    }
    private Candidate render(Input aligned)throws IOException{
        if(closed)throw new IOException("G/H session closed");
        verify(base);Dsr01Reconstruction.check();
        if(aligned!=null){verify(aligned);if(aligned.rate()!=base.rate()||aligned.frames()!=base.frames())throw new IOException("H input length/rate mismatch");}
        Candidate previous=aligned==null?g:h;
        if(previous!=null){
            if(aligned!=null&&!aligned.sha256().equals(hBoundGHash))throw new IOException("H candidate bound to a different G; open a separate session");
            verify(previous.raw());return previous;
        }
        long size=base.frames()*8L;
        // Android app-private storage: avoid Files.getFileStore() mount-table access. Zero is fail-closed.
        if(dir.toFile().getUsableSpace()<size+32L*1024*1024)throw new IOException("G/H scratch space");
        String mode=aligned==null?"G":"H";Path output=dir.resolve(mode+".f32");
        boolean published=false,created=false;
        try{
            Object report;
            try(RawSource x=new RawSource(base);RawSource y=aligned==null?null:new RawSource(aligned);
                OutputStream os=new BufferedOutputStream(Files.newOutputStream(output,StandardOpenOption.CREATE_NEW))){
                created=true;byte[] bytes=new byte[8192];ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);int[] next={0};
                Dsr01Reconstruction.Sink sink=(a,n,pcm)->{
                    if(a!=next[0]||n<0||n>1024||(long)a+n>base.frames())throw new IOException("G/H sink bounds");
                    b.clear();for(int i=0;i<n*2;i++)b.putFloat(pcm[i]);os.write(bytes,0,8*n);next[0]+=n;
                };
                report=aligned==null?Dsr02Fingerprint.render(x,sink,base.rate()):Dsr03MusicalProtection.render(x,y,sink,base.rate());
                os.flush();if(next[0]!=base.frames()||Files.size(output)!=size)throw new IOException("G/H output length");
            }
            verify(base);if(aligned!=null)verify(aligned);
            Candidate result=new Candidate(mode,inspect(output,base.rate()),report);Dsr01Reconstruction.check();
            if(aligned==null)g=result;else{h=result;hBoundGHash=aligned.sha256();}
            published=true;return result;
        }finally{if(created&&!published)Files.deleteIfExists(output);}
    }
    private static final class RawSource implements Dsr01Reconstruction.Source,Closeable{
        final RandomAccessFile file;final int frames;final byte[] raw=new byte[4096*8];final ByteBuffer b=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        RawSource(Input x)throws IOException{file=new RandomAccessFile(x.file().toFile(),"r");frames=x.frames();}
        public int frames(){return frames;}
        public void read(int a,int n,float[] dst,int off)throws IOException{
            if(a<0||n<0||n>4096||(long)a+n>frames||off<0||off+2*n>dst.length)throw new IOException("G/H source bounds");
            file.seek(a*8L);file.readFully(raw,0,n*8);b.clear();for(int i=0;i<n*2;i++)dst[off+i]=b.getFloat();
        }
        public void close()throws IOException{file.close();}
    }
    private static String digest(Path p,long expected)throws IOException{
        if(Files.size(p)!=expected)throw new IOException("G/H length mismatch");
        MessageDigest md;try{md=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IOException(e);}
        byte[] bytes=new byte[32768];ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);long count=0;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(p)))){
            while(count<expected){Dsr01Reconstruction.check();int n=(int)Math.min(bytes.length,expected-count);in.readFully(bytes,0,n);md.update(bytes,0,n);b.clear();for(int j=0;j<n/4;j++)if(!Float.isFinite(b.getFloat()))throw new IOException("Nonfinite G/H input or result");count+=n;}
            if(in.read()!=-1)throw new IOException("G/H trailing data");
        }
        char[] hex="0123456789abcdef".toCharArray();StringBuilder s=new StringBuilder(64);for(byte v:md.digest())s.append(hex[(v>>>4)&15]).append(hex[v&15]);return s.toString();
    }
    public synchronized void close()throws IOException{
        if(closed)return;try(var files=Files.newDirectoryStream(dir)){for(Path child:files)Files.deleteIfExists(child);}
        Files.deleteIfExists(dir);g=h=null;closed=true;
    }
}
