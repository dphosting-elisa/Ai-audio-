package com.sonicworks.studio.acr;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Test-only ART/desktop entry point. Never called by the application. */
public final class AcrArtHarness {
    private static final int CHUNK=48000;
    private static final long RESERVE=64L*1024*1024;
    private AcrArtHarness(){}
    private static void check()throws InterruptedIOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Harness cancelled");
    }
    private static String hex(byte[] bytes){
        StringBuilder s=new StringBuilder(bytes.length*2);
        for(byte b:bytes)s.append(String.format(Locale.ROOT,"%02x",b&255));
        return s.toString();
    }
    static void requireSpace(long available,long bytes)throws IOException{
        if(available<Math.addExact(Math.multiplyExact(2L,bytes),RESERVE))throw new IOException("Insufficient scratch space");
    }
    static String scan(Path file,int frames,String expected)throws IOException,NoSuchAlgorithmException{
        long bytes=16L*frames;
        if(!Files.isRegularFile(file)||Files.size(file)!=bytes)throw new IOException("Incorrect Float64 file length/type");
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        byte[] b=new byte[CHUNK*16];ByteBuffer v=ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))){
            for(int a=0;a<frames;){
                check();int n=Math.min(CHUNK,frames-a);in.readFully(b,0,n*16);digest.update(b,0,n*16);v.position(0);
                for(int j=0;j<n*2;j++)if(!Double.isFinite(v.getDouble()))throw new IOException("Nonfinite PCM at frame "+(a+j/2));
                a+=n;
            }
            if(in.read()!=-1)throw new IOException("Trailing PCM bytes");
        }
        String h=hex(digest.digest());if(expected!=null&&!h.equalsIgnoreCase(expected))throw new IOException("PCM SHA-256 mismatch");
        return h;
    }
    static final class Disk implements AcrReference.Store,AutoCloseable {
        final RandomAccessFile f;final int frames;final boolean writable,cancelAfterWrite;
        Disk(Path p,int n,boolean w,boolean cancel)throws IOException{
            frames=n;writable=w;cancelAfterWrite=cancel;
            if(w)Files.createFile(p);
            f=new RandomAccessFile(p.toFile(),w?"rw":"r");
            try{if(w)f.setLength(16L*n);else if(f.length()!=16L*n)throw new IOException("Length mismatch");}
            catch(IOException|RuntimeException e){f.close();throw e;}
        }
        public int frames(){return frames;}
        private void bounds(int a,double[] data,int n)throws IOException{
            check();if(a<0||n<0||(long)a+n>frames||data.length<2L*n)throw new IOException("Store bounds");
        }
        public void read(int a,double[] out,int n)throws IOException{
            bounds(a,out,n);byte[] b=new byte[n*16];f.seek(a*16L);f.readFully(b);
            ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer().get(out,0,n*2);
        }
        public void write(int a,double[] in,int n)throws IOException{
            bounds(a,in,n);if(!writable)throw new IOException("Read only");byte[] b=new byte[n*16];
            ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer().put(in,0,n*2);f.seek(a*16L);f.write(b);
            if(cancelAfterWrite)Thread.currentThread().interrupt();
        }
        void sync()throws IOException{f.getFD().sync();}
        public void close()throws IOException{f.close();}
    }
    static final class HeapSampler implements AutoCloseable {
        private volatile boolean stop;private volatile long maximum;
        private final Thread thread;
        HeapSampler(){thread=new Thread(()->{while(!stop){sample();try{Thread.sleep(25);}catch(InterruptedException e){break;}}},"acr-test-heap");thread.setDaemon(true);thread.start();}
        void sample(){Runtime r=Runtime.getRuntime();maximum=Math.max(maximum,r.totalMemory()-r.freeMemory());}
        long maximum(){return maximum;}
        public void close(){stop=true;thread.interrupt();boolean interrupted=false;
            for(;;){try{thread.join();break;}catch(InterruptedException e){interrupted=true;}}
            sample();if(interrupted)Thread.currentThread().interrupt();}
    }
    static void render(Path input,Path run,int rate,int channels,int frames,String sha,boolean cancel)throws Exception{
        // Explicit raw file metadata, not inference; scope limited to <=30 minutes for this test harness.
        if(rate!=48000||channels!=2||frames<19200||frames>48000*1800||!sha.matches("[0-9a-fA-F]{64}"))throw new IllegalArgumentException("Expected stereo 48 kHz Float64, 0.4 to 1800 seconds, SHA-256");
        input=input.toRealPath();Path parent=run.toAbsolutePath().getParent().toRealPath();
        run=parent.resolve(run.getFileName());
        if(Files.exists(run,LinkOption.NOFOLLOW_LINKS))throw new IOException("Run directory must not exist");
        String sourceHash=scan(input,frames,sha);requireSpace(parent.toFile().getUsableSpace(),16L*frames);
        Files.createDirectory(run);Path i=run.resolve("valve.f64"),k=run.resolve("tape.f64"),receipt=run.resolve("COMPLETE.properties"),pending=run.resolve("receipt.pending");
        boolean complete=false;long start=System.nanoTime();
        try{
            AcrReference.Result r;long heap;
            HeapSampler h=new HeapSampler();
            try(h){
                try(Disk x=new Disk(input,frames,false,false);Disk v=new Disk(i,frames,true,cancel);Disk t=new Disk(k,frames,true,false)){
                    r=AcrReference.renderPair(x,v,t);v.sync();t.sync();
                }
            }
            heap=h.maximum();
            check();if(cancel)throw new IOException("Cancellation probe unexpectedly completed");
            double[] m={r.referenceLufs(),r.valveGainDb(),r.tapeGainDb(),r.commonGainDb(),r.referencePeakDb(),r.valveMatchedPeakDb(),r.tapeMatchedPeakDb()};
            for(double d:m)if(!Double.isFinite(d))throw new IOException("Nonfinite result metric");
            scan(input,frames,sourceHash);String ih=scan(i,frames,null),kh=scan(k,frames,null);
            Properties p=new Properties();p.setProperty("frames",Integer.toString(frames));p.setProperty("rate","48000");p.setProperty("channels","2");
            p.setProperty("sourceSha256",sourceHash);p.setProperty("valveSha256",ih);p.setProperty("tapeSha256",kh);
            String[] keys={"referenceLufs","valveGainDb","tapeGainDb","commonGainDb","referencePeakDb","valveMatchedPeakDb","tapeMatchedPeakDb"};
            for(int j=0;j<keys.length;j++)p.setProperty(keys[j],Double.toString(m[j]));
            p.setProperty("vm",System.getProperty("java.vm.name","unknown"));p.setProperty("vmVersion",System.getProperty("java.vm.version","unknown"));p.setProperty("arch",System.getProperty("os.arch","unknown"));
            p.setProperty("heapLimitBytes",Long.toString(Runtime.getRuntime().maxMemory()));p.setProperty("sampledUsedHeapBytes",Long.toString(heap));
            p.setProperty("elapsedMs",Long.toString((System.nanoTime()-start)/1000000));
            check();try(FileOutputStream out=new FileOutputStream(pending.toFile())){p.store(out,"ACR render completed; NOT a parity pass");out.getFD().sync();}
            Files.move(pending,receipt,StandardCopyOption.ATOMIC_MOVE);complete=true;
        } finally {
            if(!complete){Files.deleteIfExists(receipt);Files.deleteIfExists(pending);Files.deleteIfExists(i);Files.deleteIfExists(k);Files.deleteIfExists(run);}
        }
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=6&&args.length!=7)throw new IllegalArgumentException("input.f64 new_run_directory rate channels frames sha256 [--cancel-after-first-write]");
        boolean cancel=args.length==7;if(cancel&&!args[6].equals("--cancel-after-first-write"))throw new IllegalArgumentException("Unknown option");
        try{render(Paths.get(args[0]),Paths.get(args[1]),Integer.parseInt(args[2]),Integer.parseInt(args[3]),Integer.parseInt(args[4]),args[5],cancel);}
        catch(InterruptedIOException e){if(!cancel)throw e;Thread.interrupted();if(Files.exists(Paths.get(args[1]),LinkOption.NOFOLLOW_LINKS))throw new IOException("Cancellation left scratch data",e);System.out.println("CANCELLATION_PROBE_PASS");return;}
        if(cancel)throw new IOException("Cancellation probe failed");
        System.out.println("RENDER_COMPLETE (host comparison still required)");
    }
}
