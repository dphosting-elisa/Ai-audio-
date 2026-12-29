package com.sonicworks.studio.dsr;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;
/** Desktop-only raw interleaved Float32 parity harness, no audio assets. */
public final class Dsr01Cli {
    static String hash(Path p)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];try(InputStream in=Files.newInputStream(p)){for(int n;(n=in.read(b))!=-1;)d.update(b,0,n);}return HexFormat.of().formatHex(d.digest());}
    public static void main(String[] args)throws Exception{
        Path input=Path.of(args[0]).toRealPath(),out=Path.of(args[1]).toAbsolutePath();int rate=Integer.parseInt(args[2]);
        long bytes=Files.size(input);if(bytes%8!=0||bytes<=0||bytes/8>15_000_000)throw new IOException("Invalid stereo raw Float32");
        if(Files.exists(out))throw new IOException("Refusing preexisting output");
        if(out.getParent().toFile().getUsableSpace()<bytes+32*1024*1024)throw new IOException("Scratch storage");
        String before=hash(input);int frames=(int)(bytes/8);long start=System.nanoTime();boolean complete=false,created=false;
        try {
          try(RandomAccessFile in=new RandomAccessFile(input.toFile(),"r");OutputStream os=new BufferedOutputStream(Files.newOutputStream(out,StandardOpenOption.CREATE_NEW))){
            created=true;
            byte[] read=new byte[4096*8],write=new byte[1024*8];ByteBuffer rb=ByteBuffer.wrap(read).order(ByteOrder.LITTLE_ENDIAN),wb=ByteBuffer.wrap(write).order(ByteOrder.LITTLE_ENDIAN);
            var source=new Dsr01Reconstruction.Source(){public int frames(){return frames;}public void read(int a,int n,float[] dst,int offset)throws IOException{if(n<0||a<0||(long)a+n>frames||n>4096||offset<0||offset+2*n>dst.length)throw new IOException("Source bounds");in.seek(a*8L);in.readFully(read,0,n*8);rb.clear();for(int j=0;j<2*n;j++)dst[offset+j]=rb.getFloat();}};
            final int[] next={0};var report=Dsr01Reconstruction.render(source,(a,n,pcm)->{if(a!=next[0]||a+n>frames||n>1024)throw new IOException("Sink bounds");wb.clear();for(int j=0;j<2*n;j++)wb.putFloat(pcm[j]);os.write(write,0,8*n);next[0]+=n;},rate);
            os.flush();if(Files.size(out)!=bytes||!hash(input).equals(before))throw new IOException("Source or frame count changed");
            System.out.println(report);System.out.println("input_sha256="+before+"\noutput_sha256="+hash(out)+"\nsource_unchanged=PASS\nheap_limit_bytes="+Runtime.getRuntime().maxMemory()+"\nelapsed_seconds="+(System.nanoTime()-start)/1e9);
          }
          complete=true;
        }finally{if(created&&!complete)Files.deleteIfExists(out);}
    }
}
