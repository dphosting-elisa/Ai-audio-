package com.sonicworks.studio.acr;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.function.BooleanSupplier;

/** Private exact-source admission, outside DSP. Only the verified original file is accepted. */
final class CombinedInput {
    static final String WAV_SHA="476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7";
    static final long WAV_BYTES=52806138L;
    static void check(BooleanSupplier cancel)throws IOException{if(cancel.getAsBoolean())throw new InterruptedIOException("Cancelled");}
    static void copy(InputStream src,Path root,BooleanSupplier cancel)throws Exception{
        long required=8L*16*CombinedMatrix.HIST_FRAMES+WAV_BYTES+64L*1024*1024;
        CombinedMatrix.require(root.toFile().getUsableSpace()>=required,"Full validation requires about 1.8 GB of free private storage");
        Path wave=root.resolve("input.wav");
        MessageDigest md=MessageDigest.getInstance("SHA-256");long size=0;byte[] bytes=new byte[65536];
        try(InputStream in=src;FileOutputStream out=new FileOutputStream(wave.toFile())){
            int n;while((n=in.read(bytes))!=-1){check(cancel);size+=n;CombinedMatrix.require(size<=WAV_BYTES,"Not the pinned original WAV");md.update(bytes,0,n);out.write(bytes,0,n);}out.getFD().sync();
        }
        CombinedMatrix.require(size==WAV_BYTES&&hex(md.digest()).equals(WAV_SHA),"Choose the exact original One Step Closer.wav");
        try(RandomAccessFile f=new RandomAccessFile(wave.toFile(),"r")){
            CombinedMatrix.require(f.readInt()==0x52494646,"Missing RIFF");long riff=u32(f);CombinedMatrix.require(riff+8<=f.length()&&f.readInt()==0x57415645,"Invalid WAVE");
            boolean fmt=false;long data=-1,length=-1;
            while(f.getFilePointer()+8<=riff+8){
                check(cancel);int tag=f.readInt();long count=u32(f),pos=f.getFilePointer(),next=pos+count+(count&1);
                CombinedMatrix.require(next<=f.length()&&next<=riff+8,"Invalid WAV chunk");
                if(tag==0x666d7420){
                    CombinedMatrix.require(!fmt&&count>=16,"Invalid fmt");
                    CombinedMatrix.require(u16(f)==1&&u16(f)==2&&u32(f)==48000&&u32(f)==192000&&u16(f)==4&&u16(f)==16,"Expected PCM16 stereo 48 kHz");
                    fmt=true;
                }else if(tag==0x64617461){CombinedMatrix.require(data<0,"Multiple data chunks");data=pos;length=count;}
                f.seek(next);
            }
            CombinedMatrix.require(fmt&&data>=0&&length==4L*CombinedMatrix.HIST_FRAMES,"Unexpected WAV layout");
            f.seek(data);
            try(var pcm=new AcrArtHarness.Disk(root.resolve("source.f64"),CombinedMatrix.HIST_FRAMES,true,false)){
                byte[] raw=new byte[16384];double[] b=new double[8192];
                for(int at=0;at<CombinedMatrix.HIST_FRAMES;at+=4096){
                    check(cancel);int n=Math.min(4096,CombinedMatrix.HIST_FRAMES-at);f.readFully(raw,0,n*4);
                    for(int j=0;j<2*n;j++)b[j]=(short)((raw[2*j]&255)|(raw[2*j+1]<<8))/32768.0;
                    pcm.write(at,b,n);
                }
                pcm.sync();
            }
        }
        AcrArtHarness.scan(root.resolve("source.f64"),CombinedMatrix.HIST_FRAMES,CombinedMatrix.HIST_SOURCE);
        Files.delete(wave);
    }
    static String hex(byte[] data){StringBuilder s=new StringBuilder();for(byte b:data){s.append(Character.forDigit((b&255)>>>4,16));s.append(Character.forDigit(b&15,16));}return s.toString();}
    static int u16(RandomAccessFile f)throws IOException{return f.readUnsignedByte()|f.readUnsignedByte()<<8;}
    static long u32(RandomAccessFile f)throws IOException{return Integer.toUnsignedLong(Integer.reverseBytes(f.readInt()));}
}
