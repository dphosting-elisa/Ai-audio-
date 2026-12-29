package com.sonicworks.studio.dsr;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.EnumMap;

/**
 * Unmatched, research-only candidates from a caller-owned immutable raw
 * stereo little-endian Float32 snapshot. Android caller must supply app-private
 * scratch, authenticated WAV decode, delivery matching and export separately.
 * No mastering, normalization, limiting, resampling, or protected ACR changes.
 */
public final class Dsr01ResearchSession implements AutoCloseable {
    public enum Mode { E_RECONSTRUCTION, D_DEHISS, C_EXPRESSIVE_CLEAN }
    public record Candidate(Mode mode,Path rawFloat32,int frames,int rate,String sha256,
                            Dsr01Reconstruction.Report reconstruction,Dsr01Dehiss.Report dehiss){}
    private final Path source,dir;
    private final int frames,rate;
    private final long bytes;
    private final String sourceHash;
    private final EnumMap<Mode,Candidate> candidates=new EnumMap<>(Mode.class);
    private boolean closed;

    public Dsr01ResearchSession(Path immutableRawSource,int sampleRate,Path privateScratch)throws IOException{
        source=immutableRawSource.toRealPath();
        bytes=Files.size(source);
        if(!Files.isRegularFile(source)||bytes<=0||bytes%8!=0||bytes/8>15_000_000||sampleRate<8000||sampleRate>96000)
            throw new IOException("Unsupported DSR research snapshot");
        frames=(int)(bytes/8);rate=sampleRate;sourceHash=readback(source,bytes);
        dir=Files.createTempDirectory(privateScratch,"dsr01-private-");
    }
    public synchronized String sourceSha256(){return sourceHash;}
    private void verifySource()throws IOException{
        if(!sourceHash.equals(readback(source,bytes)))throw new IOException("DSR source snapshot changed");
    }
    /** Cached E can be reused for C only after exact readback; no DSP is substituted. */
    public synchronized Candidate render(Mode mode)throws IOException{
        if(closed)throw new IOException("DSR session closed");
        if(mode==null)throw new IOException("Missing DSR mode");
        Dsr01Reconstruction.check();verifySource();
        Candidate old=candidates.get(mode);
        if(old!=null){
            if(!old.sha256().equals(readback(old.rawFloat32(),bytes)))throw new IOException("DSR candidate changed");
            return old;
        }
        Path output=dir.resolve(mode.name()+".f32"),intermediate=null;
        Candidate e=candidates.get(Mode.E_RECONSTRUCTION);
        long required=bytes*(mode==Mode.C_EXPRESSIVE_CLEAN&&e==null?2:1)+32L*1024*1024;
        // Android app-private storage: avoid Files.getFileStore() mount-table access. Zero is fail-closed.
        if(dir.toFile().getUsableSpace()<required)throw new IOException("Insufficient DSR scratch space");
        Dsr01Reconstruction.Report recon=null;Dsr01Dehiss.Report dehiss=null;
        boolean admitted=false;
        try{
            if(mode==Mode.E_RECONSTRUCTION)recon=(Dsr01Reconstruction.Report)process(source,output,true);
            else{
                Path in=source;String inputDigest=sourceHash;
                if(mode==Mode.C_EXPRESSIVE_CLEAN){
                    if(e!=null){
                        if(!e.sha256().equals(readback(e.rawFloat32(),bytes)))throw new IOException("DSR reconstruction candidate changed");
                        in=e.rawFloat32();inputDigest=e.sha256();recon=e.reconstruction();
                    }else{
                        intermediate=dir.resolve("intermediate.f32");
                        recon=(Dsr01Reconstruction.Report)process(source,intermediate,true);
                        inputDigest=readback(intermediate,bytes);in=intermediate;
                    }
                }
                dehiss=(Dsr01Dehiss.Report)process(in,output,false);
                if(!inputDigest.equals(readback(in,bytes)))throw new IOException("DSR dehiss input changed");
            }
            verifySource();String hash=readback(output,bytes);Dsr01Reconstruction.check();
            // Required cleanup before publishing C, not after cache insertion.
            if(intermediate!=null){Files.deleteIfExists(intermediate);intermediate=null;}
            Candidate result=new Candidate(mode,output,frames,rate,hash,recon,dehiss);candidates.put(mode,result);admitted=true;return result;
        }finally{
            try{if(intermediate!=null)Files.deleteIfExists(intermediate);}
            finally{if(!admitted)Files.deleteIfExists(output);}
        }
    }
    private Object process(Path inPath,Path outPath,boolean reconstruction)throws IOException{
        try(RandomAccessFile in=new RandomAccessFile(inPath.toFile(),"r");
            OutputStream out=new BufferedOutputStream(Files.newOutputStream(outPath,StandardOpenOption.CREATE_NEW))){
            byte[] ib=new byte[N_READ*8],ob=new byte[N_WRITE*8];ByteBuffer rb=ByteBuffer.wrap(ib).order(ByteOrder.LITTLE_ENDIAN),wb=ByteBuffer.wrap(ob).order(ByteOrder.LITTLE_ENDIAN);
            Dsr01Reconstruction.Source src=new Dsr01Reconstruction.Source(){
                public int frames(){return frames;}
                public void read(int a,int n,float[] dest,int off)throws IOException{
                    if(a<0||n<0||(long)a+n>frames||n>N_READ||off<0||off+2*n>dest.length)throw new IOException("Snapshot bounds");
                    in.seek(a*8L);in.readFully(ib,0,n*8);rb.clear();for(int j=0;j<2*n;j++)dest[off+j]=rb.getFloat();
                }
            };
            int[] at={0};Dsr01Reconstruction.Sink sink=(a,n,pcm)->{
                if(a!=at[0]||n<0||n>N_WRITE||(long)a+n>frames)throw new IOException("Candidate bounds");
                wb.clear();for(int j=0;j<2*n;j++)wb.putFloat(pcm[j]);out.write(ob,0,8*n);at[0]+=n;
            };
            Object report=reconstruction?Dsr01Reconstruction.render(src,sink,rate):Dsr01Dehiss.render(src,sink,rate);
            out.flush();if(at[0]!=frames||Files.size(outPath)!=bytes)throw new IOException("Candidate frame mismatch");return report;
        }
    }
    private static final int N_READ=4096,N_WRITE=1024;
    /** Actual independent file readback: exact length, finite values and SHA-256. */
    private static String readback(Path p,long expected)throws IOException{
        if(Files.size(p)!=expected)throw new IOException("Candidate or source length mismatch");
        MessageDigest digest;try{digest=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IOException(e);}
        byte[] buf=new byte[32768];ByteBuffer b=ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
        long count=0;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(p)))){
            while(count<expected){Dsr01Reconstruction.check();int n=(int)Math.min(buf.length,expected-count);
                in.readFully(buf,0,n);digest.update(buf,0,n);b.clear();
                for(int i=0;i<n/4;i++)if(!Float.isFinite(b.getFloat()))throw new IOException("Nonfinite scratch sample");count+=n;}
            if(in.read()!=-1)throw new IOException("Unexpected trailing samples");
        }
        char[] hex="0123456789abcdef".toCharArray();StringBuilder sb=new StringBuilder(64);
        for(byte v:digest.digest())sb.append(hex[(v>>>4)&15]).append(hex[v&15]);return sb.toString();
    }
    /** Synchronous by design: close after work stops, never close a running candidate from UI thread. */
    @Override public synchronized void close()throws IOException{
        if(closed)return;candidates.clear();
        // Only the session-owned directory contents; never traverse external paths.
        try(var children=Files.newDirectoryStream(dir)){for(Path child:children)Files.deleteIfExists(child);}
        Files.deleteIfExists(dir);closed=true;
    }
}
