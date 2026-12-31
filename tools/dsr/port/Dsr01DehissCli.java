package com.sonicworks.studio.dsr;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.Arrays;

/** Desktop-only research parity driver. C uses an intermediate Float32 scratch file. */
public final class Dsr01DehissCli {
    private static void process(Path input,Path out,int rate,boolean recon)throws Exception{
        long bytes=Files.size(input);if(bytes%8!=0||bytes<=0||bytes/8>15_000_000)throw new IOException("Invalid raw stereo Float32");
        int frames=(int)(bytes/8);boolean created=false,done=false;
        try{
            try(RandomAccessFile in=new RandomAccessFile(input.toFile(),"r");OutputStream os=new BufferedOutputStream(Files.newOutputStream(out,StandardOpenOption.CREATE_NEW))){
                created=true;byte[] ib=new byte[4096*8],ob=new byte[1024*8];ByteBuffer rb=ByteBuffer.wrap(ib).order(ByteOrder.LITTLE_ENDIAN),wb=ByteBuffer.wrap(ob).order(ByteOrder.LITTLE_ENDIAN);
                var source=new Dsr01Reconstruction.Source(){
                    public int frames(){return frames;}
                    public void read(int a,int n,float[] dst,int off)throws IOException{
                        if(a<0||n<0||a+n>frames||n>4096||off<0||off+2*n>dst.length)throw new IOException("Source bounds");
                        in.seek(a*8L);in.readFully(ib,0,n*8);rb.clear();for(int j=0;j<2*n;j++)dst[off+j]=rb.getFloat();
                    }
                };
                int[] next={0};Dsr01Reconstruction.Sink sink=(a,n,pcm)->{
                    if(a!=next[0]||n<0||n>1024||a+n>frames)throw new IOException("Sink bounds");
                    wb.clear();for(int j=0;j<2*n;j++)wb.putFloat(pcm[j]);os.write(ob,0,8*n);next[0]+=n;
                };
                if(recon)System.out.println(Dsr01Reconstruction.render(source,sink,rate));
                else{
                    var r=Dsr01Dehiss.render(source,sink,rate);
                    System.out.println("frames="+r.frames()+" stftFrames="+r.stftFrames()+" quietFrames="+r.quietFrames()+" maxBlockFrames="+r.maxBlockFrames()+" profileBytes="+r.profileBytes());
                    System.out.println("quiet_band_reductions_db="+Arrays.toString(r.quietBandReductionsDb()));
                }
                os.flush();if(next[0]!=frames||Files.size(out)!=bytes)throw new IOException("Output length");
            }
            done=true;
        }finally{if(created&&!done)Files.deleteIfExists(out);}
    }
    public static void main(String[] args)throws Exception{
        Path input=Path.of(args[0]).toRealPath(),out=Path.of(args[1]).toAbsolutePath();int rate=Integer.parseInt(args[2]);String mode=args[3];
        if(!mode.equals("C")&&!mode.equals("D"))throw new IOException("Unknown mode");
        if(Files.exists(out))throw new IOException("Refusing existing output");
        long bytes=Files.size(input);if(Files.getFileStore(out.getParent()).getUsableSpace()<bytes*(mode.equals("C")?2:1)+32*1024*1024)throw new IOException("Scratch space");
        String before=Dsr01Cli.hash(input);long start=System.nanoTime();Path scratch=null;
        try{
            Path src=input;
            if(mode.equals("C")){
                scratch=Files.createTempDirectory(out.getParent(),"dsr01-c-");
                src=scratch.resolve("recon.f32");process(input,src,rate,true);
            }
            process(src,out,rate,false);
            if(!before.equals(Dsr01Cli.hash(input)))throw new IOException("Source changed");
            System.out.println("mode="+mode+"\ninput_sha256="+before+"\noutput_sha256="+Dsr01Cli.hash(out)+"\nsource_unchanged=PASS\nheap_limit_bytes="+Runtime.getRuntime().maxMemory()+"\nelapsed_seconds="+(System.nanoTime()-start)/1e9);
        }finally{if(scratch!=null){Files.deleteIfExists(scratch.resolve("recon.f32"));Files.deleteIfExists(scratch);}}
        System.out.println("scratch_cleanup=PASS");
    }
}
