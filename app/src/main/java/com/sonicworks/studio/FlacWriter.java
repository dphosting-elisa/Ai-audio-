package com.sonicworks.studio;

import java.io.*;
import java.security.*;
import java.util.Random;
import static com.sonicworks.studio.AudioEngine.*;

/** Native 24-bit FLAC writer: fixed-predictor Rice compression with verbatim fallback. */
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
    private static final class Bits {
        final ByteArrayOutputStream out;int acc=0,used=0;
        Bits(ByteArrayOutputStream out){this.out=out;}
        void put(long v,int n){while(n>0){int take=Math.min(8-used,n);int shift=n-take;acc=(acc<<take)|(int)((v>>>shift)&((1<<take)-1));used+=take;n-=take;if(used==8){out.write(acc);acc=0;used=0;}}}
        void unary(long q){while(q>=8){put(0,8);q-=8;}put(0,(int)q);put(1,1);}
        void finish(){if(used>0)put(0,8-used);}
    }
    private static long residual(int[] x,int i,int order){return order==1?(long)x[i]-x[i-1]:(long)x[i]-2L*x[i-1]+x[i-2];}
    private static long folded(long r){return r>=0?r*2:-r*2-1;}
    private static void subframe(Bits bits,int[] x,int n)throws IOException{
        int order=0,kBest=0;long best=8L+24L*n;
        for(int o=1;o<=2&&o<n;o++){
            long[] cost=new long[15];for(int k=0;k<15;k++)cost[k]=8L+24L*o+2+4+4+(long)(n-o)*(1+k);
            for(int i=o;i<n;i++){long v=folded(residual(x,i,o));for(int k=0;k<15;k++)cost[k]+=v>>>k;}
            for(int k=0;k<15;k++)if(cost[k]<best){best=cost[k];order=o;kBest=k;}
        }
        if(order==0){bits.put(2,8);for(int i=0;i<n;i++)bits.put(x[i],24);return;}
        bits.put((8+order)<<1,8);for(int i=0;i<order;i++)bits.put(x[i],24);
        bits.put(0,2);bits.put(0,4);bits.put(kBest,4);
        for(int i=order;i<n;i++){long v=folded(residual(x,i,order));bits.unary(v>>>kBest);bits.put(v,kBest);}
    }
    // Explicit sample rate in each frame whenever representable (FLAC streaming subset).
    static int rateCode(int rate){
        switch(rate){case 88200:return 1;case 176400:return 2;case 192000:return 3;case 8000:return 4;case 16000:return 5;case 22050:return 6;case 24000:return 7;case 32000:return 8;case 44100:return 9;case 48000:return 10;case 96000:return 11;default:break;}
        if(rate%1000==0&&rate/1000<=255)return 12;
        if(rate<=65535)return 13;
        if(rate%10==0&&rate/10<=65535)return 14;
        return 0;
    }
    static int blockCode(int n){
        if(n==192)return 1;
        for(int k=8;k<=15;k++)if(n==(256<<(k-8)))return k;
        for(int k=2;k<=5;k++)if(n==(576<<(k-2)))return k;
        return n<=256?6:7;
    }
    public static void write(OutputStream dest,Audio a)throws IOException{encode(dest,a,false);}
    public static void writeFile(File file,Audio a,boolean compatible)throws IOException{
        int[] sizes;try(OutputStream out=new FileOutputStream(file)){sizes=encode(out,a,compatible);}
        try(RandomAccessFile raf=new RandomAccessFile(file,"rw")){raf.seek(12);for(int n:sizes){raf.writeByte(n>>>16);raf.writeByte(n>>>8);raf.writeByte(n);}}
    }
    private static int[] encode(OutputStream dest,Audio a,boolean compatible)throws IOException{
        int ch=a.channels(),frames=a.frames(),rate=a.rate();
        if(ch<1||ch>2||rate<8000||rate>192000||frames<16)throw new IOException("FLAC requires mono/stereo and at least 16 samples per channel");
        int block=Math.min(compatible?1024:BLOCK,frames);int minFrame=Integer.MAX_VALUE,maxFrame=0;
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
            int bc=blockCode(n),rc=rateCode(rate);
            h.writeByte(0xff);h.writeByte(0xf8);h.writeByte((bc<<4)|rc);h.writeByte(((ch-1)<<4)|0x0c);utf8(h,frame);
            if(bc==6)h.writeByte(n-1);else if(bc==7)h.writeShort(n-1);
            if(rc==12)h.writeByte(rate/1000);else if(rc==13)h.writeShort(rate);else if(rc==14)h.writeShort(rate/10);
            byte[] hb=header.toByteArray();ByteArrayOutputStream body=new ByteArrayOutputStream(n*ch*3+32);DataOutputStream d=new DataOutputStream(body);
            d.write(hb);d.writeByte(crc8(hb));
            Bits bits=new Bits(body);for(int c=0;c<ch;c++){if(compatible){bits.put(2,8);for(int i=0;i<n;i++)bits.put(pcm[c][i],24);}else subframe(bits,pcm[c],n);}bits.finish();
            byte[] bytes=body.toByteArray();int size=bytes.length+2;minFrame=Math.min(minFrame,size);maxFrame=Math.max(maxFrame,size);o.write(bytes);o.writeShort(crc16(bytes));
        }o.flush();return new int[]{minFrame,maxFrame};
    }
}
