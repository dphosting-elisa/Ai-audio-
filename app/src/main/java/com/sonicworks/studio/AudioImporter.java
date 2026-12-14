package com.sonicworks.studio;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.io.*;
import java.nio.*;
import java.util.*;

/** Uses the original PCM reader for WAV; platform decoders for other audio containers. */
public final class AudioImporter {
    public record Imported(AudioEngine.Audio audio, String detail) {}
    private static final int CHUNK=65536;
    private static final class Samples {
        final ArrayList<float[]> blocks=new ArrayList<>();
        int size=0;final int rate,channels,budget;
        Samples(int rate,int channels){this.rate=rate;this.channels=channels;this.budget=AudioEngine.importBudget(true);}
        void add(float v) throws IOException {
            if(!Float.isFinite(v)||Math.abs(v)>16) throw new IOException("Invalid decoded audio sample");
            if(size>=budget)AudioEngine.checkImport((long)size+1,rate,channels,budget);
            if(size%CHUNK==0) blocks.add(new float[CHUNK]);
            blocks.get(size/CHUNK)[size%CHUNK]=v;
            size++;
        }
        float[] finish(){float[] out=new float[size];int pos=0;for(float[] b:blocks){int n=Math.min(CHUNK,size-pos);System.arraycopy(b,0,out,pos,n);pos+=n;}blocks.clear();return out;}
    }
    public static Imported read(File f) throws IOException {
        int flacBits=0;
        try(RandomAccessFile in=new RandomAccessFile(f,"r")){
            if(in.length()<4)throw new IOException("Empty or invalid audio file");
            int magic=in.readInt();
            if(magic==0x52494646){
                return new Imported(AudioEngine.readWav(f),"Native PCM WAV decoder");
            }
            if(magic==0x664c6143 && in.length()>=42){
                int type=in.readUnsignedByte()&127;
                int length=(in.readUnsignedByte()<<16)|(in.readUnsignedByte()<<8)|in.readUnsignedByte();
                if(type==0&&length==34){in.seek(20);int a=in.readUnsignedByte(),b=in.readUnsignedByte();flacBits=(((a&1)<<4)|(b>>>4))+1;}
            }
        }
        return decode(f,flacBits);
    }
    private static int encoding(MediaFormat fmt){
        return fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)?fmt.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;
    }
    private static int bits(int e)throws IOException{
        if(e==AudioFormat.ENCODING_PCM_FLOAT)return 24;
        if(e==AudioFormat.ENCODING_PCM_16BIT)return 16;
        if(e==AudioFormat.ENCODING_PCM_24BIT_PACKED)return 24;
        if(e==AudioFormat.ENCODING_PCM_32BIT)return 32;
        throw new IOException("Unsupported decoder PCM encoding: "+e);
    }
    private static int width(int e)throws IOException{
        if(e==AudioFormat.ENCODING_PCM_FLOAT)return 4;
        return bits(e)/8;
    }
    private static String label(int e)throws IOException{return e==AudioFormat.ENCODING_PCM_FLOAT?"32-bit float":bits(e)+"-bit integer";}
    private static MediaCodec configure(MediaFormat fmt,String mime,boolean highPrecision)throws IOException{
        MediaCodec c=MediaCodec.createDecoderByType(mime);
        try{
            if(highPrecision)fmt.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_FLOAT);
            else if(fmt.containsKey(MediaFormat.KEY_PCM_ENCODING))fmt.removeKey(MediaFormat.KEY_PCM_ENCODING);
            c.configure(fmt,null,null,0);c.start();return c;
        }catch(RuntimeException x){try{c.release();}catch(Exception ignored){}throw x;}
    }
    private static Imported decode(File f,int flacBits)throws IOException{
        MediaExtractor ex=new MediaExtractor();MediaCodec codec=null;
        try{
            ex.setDataSource(f.getAbsolutePath());
            MediaFormat fmt=null;String mime=null;
            for(int i=0;i<ex.getTrackCount();i++){
                MediaFormat candidate=ex.getTrackFormat(i);String m=candidate.getString(MediaFormat.KEY_MIME);
                if(m!=null&&m.startsWith("audio/")){fmt=candidate;mime=m;ex.selectTrack(i);break;}
            }
            if(fmt==null)throw new IOException("No supported audio track found. Use WAV or FLAC.");
            int inputChannels=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int inputRate=fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            if(inputChannels<1||inputChannels>2||inputRate<8000||inputRate>192000)throw new IOException("Only mono/stereo audio at 8–192 kHz is supported");
            if(flacBits>24)throw new IOException("FLAC above 24 bits is not supported by this float processing path");
            try{codec=configure(fmt,mime,true);}catch(RuntimeException first){codec=configure(fmt,mime,false);}
            Samples samples=new Samples(inputRate,inputChannels);MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            boolean inputDone=false,outputDone=false;
            int rate=0,channels=0,enc=0;
            long last=android.os.SystemClock.elapsedRealtime();
            while(!outputDone){
                AudioEngine.interrupt();
                if(android.os.SystemClock.elapsedRealtime()-last>15000)throw new IOException("Audio decoder stopped responding");
                if(!inputDone){
                    int index=codec.dequeueInputBuffer(10000);
                    if(index>=0){
                        ByteBuffer b=codec.getInputBuffer(index);
                        if(b==null)throw new IOException("Decoder input unavailable");
                        b.clear();int count=ex.readSampleData(b,0);
                        if(count<0){codec.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true;}
                        else {codec.queueInputBuffer(index,0,count,Math.max(0,ex.getSampleTime()),0);ex.advance();}
                        last=android.os.SystemClock.elapsedRealtime();
                    }
                }
                int index=codec.dequeueOutputBuffer(info,10000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    MediaFormat out=codec.getOutputFormat();
                    int r=out.getInteger(MediaFormat.KEY_SAMPLE_RATE),c=out.getInteger(MediaFormat.KEY_CHANNEL_COUNT),e=encoding(out);
                    if(r!=inputRate||c!=inputChannels)throw new IOException("Decoder changed sample rate or channel layout; import stopped");
                    if(samples.size>0&&(r!=rate||c!=channels||e!=enc))throw new IOException("Audio format changed during decoding");
                    if(flacBits>0&&bits(e)<flacBits)throw new IOException("Device decoder would reduce "+flacBits+"-bit FLAC to "+label(e)+". Use a 24-bit PCM WAV instead.");
                    rate=r;channels=c;enc=e;last=android.os.SystemClock.elapsedRealtime();
                }else if(index>=0){
                    try{
                        if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                            if(rate==0){MediaFormat out=codec.getOutputFormat();rate=out.getInteger(MediaFormat.KEY_SAMPLE_RATE);channels=out.getInteger(MediaFormat.KEY_CHANNEL_COUNT);enc=encoding(out);}
                            if(rate!=inputRate||channels!=inputChannels)throw new IOException("Decoder changed source format");
                            if(flacBits>0&&bits(enc)<flacBits)throw new IOException("Device decoder cannot preserve FLAC bit depth. Use PCM WAV.");
                            ByteBuffer b=codec.getOutputBuffer(index);
                            if(b==null)throw new IOException("Decoder output unavailable");
                            b=b.duplicate().order(ByteOrder.LITTLE_ENDIAN);
                            b.position(info.offset);b.limit(info.offset+info.size);
                            if(info.size%(width(enc)*channels)!=0)throw new IOException("Incomplete decoded PCM frame");
                            while(b.hasRemaining()){
                                if((samples.size&65535)==0)AudioEngine.interrupt();
                                float v;
                                if(enc==AudioFormat.ENCODING_PCM_FLOAT)v=b.getFloat();
                                else if(enc==AudioFormat.ENCODING_PCM_16BIT)v=b.getShort()/32768f;
                                else if(enc==AudioFormat.ENCODING_PCM_24BIT_PACKED){int x=(b.get()&255)|((b.get()&255)<<8)|(b.get()<<16);v=x/8388608f;}
                                else v=b.getInt()/2147483648f;
                                samples.add(v);
                            }
                        }
                        outputDone=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    }finally{codec.releaseOutputBuffer(index,false);}
                    last=android.os.SystemClock.elapsedRealtime();
                }
            }
            if(samples.size==0||channels<1||samples.size%channels!=0)throw new IOException("Decoder returned no complete audio frames");
            String detail="Android "+mime+" decoder · "+label(enc)+" PCM"+(flacBits>0?" · FLAC source "+flacBits+" bit":"");
            return new Imported(new AudioEngine.Audio(samples.finish(),rate,channels),detail);
        }catch(RuntimeException e){throw new IOException("Unsupported or damaged audio, or decoder unavailable: "+e.getMessage(),e);}
        finally{if(codec!=null){try{codec.stop();}catch(Exception ignored){}try{codec.release();}catch(Exception ignored){}}ex.release();}
    }
}
