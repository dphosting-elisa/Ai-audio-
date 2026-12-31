package com.sonicworks.studio;

import java.io.*;
import java.security.*;
import java.util.Arrays;
import java.util.Random;

/**
 * Phase 1A: independent streaming parser for our own native 24-bit deliveries.
 * No render changes, no full-length decoded float allocation. Strictly accepts
 * the WAV and FLAC subset emitted by the existing writers, not arbitrary imports.
 */
final class DeliveryReadback {
    record Result(long bytes, String pcmSha256, double samplePeakDb, int rate, int channels, int frames, DeliveryMeter.Result meter) {}
    private static IOException bad(String s) { return new IOException("Delivery read-back: " + s); }
    private static void require(boolean yes, String message) throws IOException { if (!yes) throw bad(message); }
    private static MessageDigest digest(String type) throws IOException {
        try { return MessageDigest.getInstance(type); }
        catch (NoSuchAlgorithmException e) { throw new IOException(e); }
    }
    private static String hex(byte[] b) {
        StringBuilder s=new StringBuilder(b.length*2);
        for(byte v:b) {s.append("0123456789abcdef".charAt((v>>>4)&15));s.append("0123456789abcdef".charAt(v&15));}
        return s.toString();
    }
    private static final class Pcm {
        final AudioEngine.Audio expected;
        final boolean flac;
        final Random rng=new Random(0x534f4e49);
        final MessageDigest sha=digest("SHA-256"), md5=digest("MD5");
        final byte[] buffer=new byte[65535];
        final DeliveryMeter meter;
        int pos,index,peak;
        Pcm(AudioEngine.Audio a,boolean f)throws IOException { expected=a;flac=f;meter=new DeliveryMeter(a.rate(),a.channels()); }
        void put(int value)throws IOException {
            if((index&65535)==0)AudioEngine.interrupt();
            require(index<expected.pcm().length,"extra decoded samples");
            float x=expected.pcm()[index];
            require(Float.isFinite(x),"nonfinite render sample");
            double u=rng.nextDouble(),v=rng.nextDouble();
            // Independently reconstruct the existing deterministic dither/rounding
            // contracts, including each writer's arithmetic grouping.
            double q=flac?(x*8388608.0+u)-v:x*8388608.0+(u-v);
            int want=(int)Math.max(-8388608,Math.min(8388607,Math.rint(q)));
            if(value!=want)throw bad("quantized PCM mismatch at sample "+index);
            require(value>=-8388608&&value<=8388607,"decoded sample outside 24-bit range");
            meter.put(value);peak=Math.max(peak,Math.abs(value));index++;
            buffer[pos++]=(byte)value;buffer[pos++]=(byte)(value>>8);buffer[pos++]=(byte)(value>>16);
            if(pos==buffer.length)flush();
        }
        void flush(){sha.update(buffer,0,pos);md5.update(buffer,0,pos);pos=0;}
        Result finish(long bytes,byte[] streamMd5)throws IOException {
            require(index==expected.pcm().length,"decoded sample count differs");
            flush();
            if(streamMd5!=null)require(MessageDigest.isEqual(streamMd5,md5.digest()),"FLAC STREAMINFO MD5 mismatch");
            return new Result(bytes,hex(sha.digest()),peak==0?-300:20*Math.log10(peak/8388608.0),expected.rate(),expected.channels(),expected.frames(),meter.finish());
        }
    }
    static Result verify(InputStream source,AudioEngine.Audio expected,boolean flac)throws IOException {
        require(expected.channels()>=1&&expected.channels()<=2&&expected.frames()>0
            &&expected.pcm().length%expected.channels()==0,"invalid expected PCM layout");
        BufferedInputStream in=new BufferedInputStream(source,65536);
        Pcm pcm=new Pcm(expected,flac);
        return flac?readFlac(in,pcm):readWav(in,pcm);
    }
    private static long le32(DataInputStream i)throws IOException{return Integer.toUnsignedLong(Integer.reverseBytes(i.readInt()));}
    private static int le16(DataInputStream i)throws IOException{return Short.toUnsignedInt(Short.reverseBytes(i.readShort()));}
    private static void tag(DataInputStream i,String name)throws IOException{
        byte[] x=new byte[4];i.readFully(x);
        require(Arrays.equals(x,name.getBytes(java.nio.charset.StandardCharsets.US_ASCII)),"expected "+name+" chunk");
    }
    private static Result readWav(InputStream input,Pcm p)throws IOException {
        DataInputStream i=new DataInputStream(input);
        long n=(long)p.expected.pcm().length*3;
        tag(i,"RIFF");require(le32(i)==36+n+(n&1),"RIFF length mismatch");
        tag(i,"WAVE");tag(i,"fmt ");require(le32(i)==16,"unexpected PCM format chunk size");
        require(le16(i)==1,"WAV is not integer PCM");
        int ch=le16(i);long rate=le32(i),byteRate=le32(i);int align=le16(i),bits=le16(i);
        require(ch==p.expected.channels()&&rate==p.expected.rate()&&bits==24
            &&align==ch*3&&byteRate==rate*align,"WAV format differs from render");
        tag(i,"data");require(le32(i)==n,"WAV data length differs from render");
        byte[] b=new byte[49152];long remaining=n;
        while(remaining>0){
            int k=(int)Math.min(b.length,remaining);i.readFully(b,0,k);
            for(int j=0;j<k;j+=3)p.put((b[j]&255)|((b[j+1]&255)<<8)|(b[j+2]<<16));
            remaining-=k;
        }
        if((n&1)!=0)require(i.readUnsignedByte()==0,"invalid WAV padding");
        require(i.read()==-1,"unexpected bytes after WAV payload");
        return p.finish(44+n+(n&1),null);
    }
    // Independent FLAC CRC implementation (polynomial lookup tables).
    private static final int[] C8=new int[256],C16=new int[256];
    static {
        for(int i=0;i<256;i++){
            int a=i,b=i<<8;
            for(int j=0;j<8;j++){a=((a<<1)^((a&128)!=0?7:0))&255;b=((b<<1)^((b&32768)!=0?0x8005:0))&65535;}
            C8[i]=a;C16[i]=b;
        }
    }
    private static final class Reader {
        final InputStream in;long count;int crc8,crc16,hold,left;boolean frame;
        Reader(InputStream in){this.in=in;}
        int u8()throws IOException{
            int b=in.read();if(b<0)throw bad("truncated FLAC");count++;
            if(frame){crc8=C8[crc8^b];crc16=((crc16<<8)&65535)^C16[(crc16>>>8)^b];}
            return b;
        }
        int u16()throws IOException{return (u8()<<8)|u8();}
        int u24()throws IOException{return (u8()<<16)|(u8()<<8)|u8();}
        void begin(){crc8=crc16=left=0;frame=true;}
        long bits(int n)throws IOException{
            long v=0;
            while(n>0){if(left==0){hold=u8();left=8;}int k=Math.min(left,n);v=(v<<k)|((hold>>>(left-k))&((1<<k)-1));left-=k;n-=k;}
            return v;
        }
        int s24()throws IOException{return (int)(bits(24)<<40>>40);}
        void pad()throws IOException{if(left>0)require(bits(left)==0,"nonzero FLAC frame padding");}
        long utf8()throws IOException{
            int first=u8();if(first<128)return first;
            int k=0;for(int m=128;(first&m)!=0;m>>=1)k++;
            require(k>=2&&k<=6,"invalid FLAC frame number");
            long v=first&((1<<(7-k))-1);
            for(int j=1;j<k;j++){int x=u8();require((x&192)==128,"invalid FLAC frame number continuation");v=(v<<6)|(x&63);}
            return v;
        }
    }
    private static int blockSize(Reader r,int code)throws IOException {
        if(code==1)return 192;
        if(code>=2&&code<=5)return 576<<(code-2);
        if(code==6)return r.u8()+1;
        if(code==7)return r.u16()+1;
        if(code>=8)return 256<<(code-8);
        throw bad("invalid FLAC block size code");
    }
    private static int rate(Reader r,int code,int streamRate)throws IOException {
        int[] rates={streamRate,88200,176400,192000,8000,16000,22050,24000,32000,44100,48000,96000};
        if(code<12)return rates[code];
        if(code==12)return r.u8()*1000;
        if(code==13)return r.u16();
        if(code==14)return r.u16()*10;
        throw bad("invalid FLAC sample rate code");
    }
    private static void subframe(Reader r,int[] out,int n)throws IOException {
        int header=(int)r.bits(8);
        if(header==2){for(int i=0;i<n;i++)out[i]=r.s24();return;}
        int order=(header>>>1)-8;
        require((header&129)==0&&order>=1&&order<=2&&n>order,"unsupported native FLAC subframe");
        for(int i=0;i<order;i++)out[i]=r.s24();
        require(r.bits(2)==0&&r.bits(4)==0,"unsupported native FLAC residual coding");
        int k=(int)r.bits(4);require(k<15,"invalid native FLAC Rice parameter");
        for(int i=order;i<n;i++){
            long q=0;
            while(r.bits(1)==0){if(++q>67108864L)throw bad("invalid FLAC unary residual");}
            long folded=(q<<k)|r.bits(k);
            require(folded<=67108864L,"FLAC residual exceeds native predictor range");
            long residual=(folded>>>1)^-(folded&1);
            long prediction=order==1?out[i-1]:2L*out[i-1]-out[i-2];
            long value=prediction+residual;
            require(value>=-8388608&&value<=8388607,"FLAC predictor overflow");
            out[i]=(int)value;
        }
    }
    private static Result readFlac(InputStream input,Pcm p)throws IOException {
        Reader r=new Reader(input);
        require(r.u8()=='f'&&r.u8()=='L'&&r.u8()=='a'&&r.u8()=='C',"missing FLAC signature");
        require(r.u8()==128&&r.u24()==34,"unexpected native STREAMINFO layout");
        int minBlock=r.u16(),maxBlock=r.u16(),minSize=r.u24(),maxSize=r.u24();
        require(minBlock==maxBlock&&minBlock>=16&&maxBlock<=4096,"invalid native FLAC block limits");
        long packed=0;for(int i=0;i<8;i++)packed=(packed<<8)|r.u8();
        int rate=(int)(packed>>>44),ch=(int)((packed>>>41)&7)+1,bits=(int)((packed>>>36)&31)+1;
        long frames=packed&0xfffffffffL;
        require(rate==p.expected.rate()&&ch==p.expected.channels()&&bits==24&&frames==p.expected.frames(),"FLAC STREAMINFO differs from render");
        byte[] md5=new byte[16];for(int i=0;i<16;i++)md5[i]=(byte)r.u8();
        int[][] block=new int[ch][maxBlock];int actualMin=Integer.MAX_VALUE,actualMax=0;
        for(int start=0,number=0;start<frames;number++){
            AudioEngine.interrupt();long offset=r.count;r.begin();
            require(r.u8()==255&&r.u8()==248,"invalid native FLAC frame sync");
            int codes=r.u8(),layout=r.u8();
            require(layout==((ch-1)<<4|12),"FLAC channel assignment or sample depth differs");
            require(r.utf8()==number,"FLAC frame sequence differs");
            int n=blockSize(r,codes>>>4),fr=rate(r,codes&15,rate);
            require(n==Math.min(maxBlock,frames-start)&&fr==rate,"FLAC frame size or rate differs");
            int headerCrc=r.crc8;require(r.u8()==headerCrc,"FLAC header CRC mismatch");
            for(int c=0;c<ch;c++)subframe(r,block[c],n);
            r.pad();int frameCrc=r.crc16;r.frame=false;
            require(r.u16()==frameCrc,"FLAC frame CRC mismatch");
            int size=(int)(r.count-offset);actualMin=Math.min(actualMin,size);actualMax=Math.max(actualMax,size);
            for(int i=0;i<n;i++)for(int c=0;c<ch;c++)p.put(block[c][i]);
            start+=n;
        }
        require((minSize==0&&maxSize==0)||(minSize==actualMin&&maxSize==actualMax),"FLAC frame-size metadata mismatch");
        require(input.read()==-1,"unexpected bytes after FLAC frames");
        return p.finish(r.count,md5);
    }
}
