package com.sonicworks.studio.acr;
import java.io.*;
import java.nio.*;
import java.nio.file.*;

/** Desktop-only raw Float64 fixture driver; not production application code. */
public final class AcrDesktop {
    static final class Disk implements AcrReference.Store,AutoCloseable {
        final RandomAccessFile f; final int frames; final boolean writable;
        Disk(Path p,int n,boolean w)throws IOException{frames=n;writable=w;f=new RandomAccessFile(p.toFile(),w?"rw":"r");if(w)f.setLength(16L*n);else if(f.length()!=16L*n)throw new IOException("Length mismatch");}
        public int frames(){return frames;}
        public void read(int start,double[] out,int count)throws IOException{byte[] b=new byte[count*16];f.seek(start*16L);f.readFully(b);ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer().get(out,0,count*2);}
        public void write(int start,double[] in,int count)throws IOException{if(!writable)throw new IOException("Read only");byte[] b=new byte[count*16];ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer().put(in,0,count*2);f.seek(start*16L);f.write(b);}
        public void close()throws IOException{f.close();}
    }
    public static void main(String[] args)throws Exception{
        Path source=Path.of(args[0]),i=Path.of(args[1]),k=Path.of(args[2]);int n=Math.toIntExact(Files.size(source)/16);
        if(Files.exists(i)||Files.exists(k)||i.equals(k))throw new IOException("Output must be new and distinct");
        try(Disk in=new Disk(source,n,false);Disk a=new Disk(i,n,true);Disk b=new Disk(k,n,true)){
            System.out.println(AcrReference.renderPair(in,a,b));
        }
    }
}
