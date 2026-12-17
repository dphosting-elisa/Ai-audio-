package com.sonicworks.studio.acr;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.Locale;

/** Research-only comparison of interleaved stereo little-endian Float64 captures.
 * No DSP processing, quantisation, alignment correction or gain fitting. */
public final class AcrFloat64Check {
    private static final double MAX_ERROR=1e-10, RMS_ERROR=1e-11;
    private static final int CHUNK=48000, BOUNDARY_CONTEXT=64;
    private AcrFloat64Check(){}
    private static String hex(byte[] bytes){
        StringBuilder s=new StringBuilder(bytes.length*2);
        for(byte b:bytes)s.append(String.format(Locale.ROOT,"%02x",b&255));
        return s.toString();
    }
    public record Evidence(long frames,double maxAbs,double rms,double boundaryMax,
                           long maxFrame,int maxChannel,long nonzero,
                           String oracleSha256,String candidateSha256) {
        public boolean passes(){return maxAbs<=MAX_ERROR&&rms<=RMS_ERROR&&boundaryMax<=MAX_ERROR;}
    }
    public static Evidence compare(Path oracle,Path candidate,long frames,String expectedOracleSha)throws IOException,NoSuchAlgorithmException{
        if(frames<19200||frames>Integer.MAX_VALUE||!expectedOracleSha.matches("[a-fA-F0-9]{64}"))
            throw new IllegalArgumentException("Invalid frame count or oracle hash");
        if(Files.isSameFile(oracle,candidate))throw new IOException("Oracle and candidate must be distinct files");
        long bytes=Math.multiplyExact(16L,frames);
        if(Files.size(oracle)!=bytes||Files.size(candidate)!=bytes)throw new IOException("Float64 length mismatch");
        MessageDigest od=MessageDigest.getInstance("SHA-256"),cd=MessageDigest.getInstance("SHA-256");
        byte[] ob=new byte[CHUNK*16],cb=new byte[CHUNK*16];
        ByteBuffer ov=ByteBuffer.wrap(ob).order(ByteOrder.LITTLE_ENDIAN),cv=ByteBuffer.wrap(cb).order(ByteOrder.LITTLE_ENDIAN);
        double max=0,sum=0,edge=0;long maxFrame=-1,nonzero=0;int maxChannel=-1;
        try(DataInputStream o=new DataInputStream(new BufferedInputStream(Files.newInputStream(oracle)));
            DataInputStream c=new DataInputStream(new BufferedInputStream(Files.newInputStream(candidate)))){
            for(long a=0;a<frames;a+=CHUNK){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Comparison cancelled");
                int n=(int)Math.min(CHUNK,frames-a);o.readFully(ob,0,n*16);c.readFully(cb,0,n*16);
                od.update(ob,0,n*16);cd.update(cb,0,n*16);ov.position(0);cv.position(0);
                for(int j=0;j<n;j++){
                    long f=a+j,mod=f%AcrReference.BLOCK;
                    boolean boundary=(f>=AcrReference.BLOCK&&mod<BOUNDARY_CONTEXT)||
                        (mod>=AcrReference.BLOCK-BOUNDARY_CONTEXT&&f-mod+AcrReference.BLOCK<frames);
                    for(int ch=0;ch<2;ch++){
                        double x=ov.getDouble(),y=cv.getDouble();
                        if(!Double.isFinite(x)||!Double.isFinite(y))throw new IOException("Nonfinite PCM at frame "+f+" channel "+ch);
                        double d=Math.abs(y-x);if(!Double.isFinite(d))throw new IOException("Nonfinite difference");
                        sum+=d*d;if(!Double.isFinite(sum))throw new IOException("Difference energy overflow");
                        if(d!=0)nonzero++;
                        if(d>max){max=d;maxFrame=f;maxChannel=ch;}
                        if(boundary)edge=Math.max(edge,d);
                    }
                }
            }
            if(o.read()!=-1||c.read()!=-1)throw new IOException("Unexpected trailing bytes");
        }
        String oh=hex(od.digest()),ch=hex(cd.digest());
        if(!oh.equalsIgnoreCase(expectedOracleSha))throw new IOException("Oracle SHA-256 mismatch");
        return new Evidence(frames,max,Math.sqrt(sum/(2.0*frames)),edge,maxFrame,maxChannel,nonzero,oh,ch);
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=4)throw new IllegalArgumentException("Usage: oracle.f64 candidate.f64 frames oracle_sha256");
        Evidence e=compare(Path.of(args[0]),Path.of(args[1]),Long.parseLong(args[2]),args[3]);
        System.out.println(e);System.out.println("Float64 research gate: "+(e.passes()?"PASS":"FAIL"));
        if(!e.passes())System.exit(2);
    }
}
