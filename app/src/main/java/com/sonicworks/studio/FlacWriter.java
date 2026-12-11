package com.sonicworks.studio;

import java.io.*;
import java.security.*;
import java.util.Random;
import static com.sonicworks.studio.AudioEngine.*;

/** Native 24-bit FLAC writer: verbatim subframes, lossless but not compressed. */
public final class FlacWriter {
    private static final int BLOCK=4096;
    private static int quant(float value,Random rng){return (int)clamp(Math.rint(value*8388608.0+rng.nextDouble()-rng.nextDouble()),-8388608,8388607);}
    static int crc8(byte[] b){int crc=0;for(byte x:b){crc^=x&255;for(int i=0;i<8;i++)crc=((crc&128)!=0?(crc<<1)^7:crc<<1)&255;}return crc;}
    static int crc16(byte[] b){int crc=0;for(byte x:b){crc^=(x&255)<<8;for(int i=0;i<8;i++)crc=((crc&32768)!=0?(crc<<1)^0x8005:crc<<1)&65535;}return crc;}
    private static void utf8(DataOutputStream o,long n)throws IOException{
        if(n<128){o.writeByte((int)n);return;}
        int bytes=n<2048?2:n<65536?3:n<2097152?4:n<67108864?5:6;
        o.writeByte((int)((0xff<<(8-bytes))|(n>>(6*(bytes-1)))));
        for(int i=bytes-2;i>=0;i--)o.writeByte(0x80|(int)((n>>(i*6))&63));
    }
    public static void write(OutputStream dest,Audio a)throws IOException{
        int ch=a.channels(),frames=a.frames(),rate=a.rate();
        if(ch<1||ch>2||rate<8000||rate>192000||frames<16)throw new IOException("FLAC requires mono/stereo and at least 16 samples per channel");
        int block=Math.min(BLOCK,frames);
        MessageDigest md;
        try{md=MessageDigest.getInstance("MD5");}catch(NoSuchAlgorithmException e){throw new IOException(e);}
        Random rng=new Random(0x534f4e49);
        for(int i=0;i<a.pcm().length;i++){
            if((i&65535)==0)interrupt();int v=quant(a.pcm()[i],rng);md.update((byte)v);md.update((byte)(v>>8));md.update((byte)(v>>16));
        }
        DataOutputStream o=new DataOutputStream(new BufferedOutputStream(dest,65536));o.writeBytes("fLaC");
        o.writeByte(0x80);o.writeByte(0);o.writeByte(0);o.writeByte(34);
        o.writeShort(block);o.writeShort(block);
        o.write(new byte[6]);
        long packed=((long)rate<<44)|((long)(ch-1)<<41)|(23L<<36)|frames;
        o.writeLong(packed);o.write(md.digest());
        rng=new Random(0x534f4e49);int[][] pcm=new int[ch][block];
        for(int start=0,frame=0;start<frames;start+=block,frame++){
            interrupt();int n=Math.min(block,frames-start);
            for(int i=0;i<n;i++)for(int c=0;c<ch;c++)pcm[c][i]=quant(a.pcm()[(start+i)*ch+c],rng);
            ByteArrayOutputStream header=new ByteArrayOutputStream(16);DataOutputStream h=new DataOutputStream(header);
            h.writeByte(0xff);h.writeByte(0xf8);h.writeByte(0x70);h.writeByte(((ch-1)<<4)|0x0c);utf8(h,frame);h.writeShort(n-1);
            byte[] hb=header.toByteArray();ByteArrayOutputStream body=new ByteArrayOutputStream(n*ch*3+32);DataOutputStream d=new DataOutputStream(body);
            d.write(hb);d.writeByte(crc8(hb));
            for(int c=0;c<ch;c++){d.writeByte(0x02);for(int i=0;i<n;i++){int v=pcm[c][i];d.writeByte(v>>16);d.writeByte(v>>8);d.writeByte(v);}}
            byte[] bytes=body.toByteArray();o.write(bytes);o.writeShort(crc16(bytes));
        }o.flush();
    }
}
