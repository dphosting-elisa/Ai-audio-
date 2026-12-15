package com.sonicworks.studio;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.SystemClock;
import java.io.*;
import java.nio.*;
import java.util.Locale;

/** Optional full-render codec round trip, local cache only. Platform codecs are not service encoders. */
final class StreamingCodecCheck {
    private static final long TIMEOUT=30000;
    private record Encoded(String name,int actualBitrate,long bytes) {}
    private record Decoded(String name,int encoding,CodecMetrics.Result metrics,CodecAlignment.Result aligned) {}
    static final class Control {
        volatile boolean cancelled;
        ReleaseSummary.Codec summary;
        final java.util.function.Consumer<String> progress;
        Control(java.util.function.Consumer<String> progress){this.progress=progress;}
        void check()throws IOException{AudioEngine.interrupt();if(cancelled)throw new InterruptedIOException("Codec check cancelled");}
        void update(String message)throws IOException{check();progress.accept(message);}
    }
    static String run(File cache,AudioEngine.Audio a,double ceiling,Control control)throws IOException{
        if(a.frames()<1||a.channels()<1||a.channels()>2)throw new IOException("Unsupported master layout");
        StringBuilder out=new StringBuilder("STREAMING CODEC INTELLIGENCE • advisory only\nFull selected render at native rate. Android encoder uses rounded 16-bit PCM; bundled LAME uses normalized float PCM. Full-decode safety includes delay/padding; aligned comparisons only when two prefix anchors agree. Spectral/attack statistics are not listening scores. No streaming-service simulation or certification.");
        control.update("Measuring lossless master…");CodecMetrics.Result base=CodecMetrics.measure(a,control);
        out.append(String.format(Locale.US,"\nLossless render: %.3f LUFS; %.3f dBTP (estimate); %,d frames; ceiling %.2f dBTP",base.meter().lufs(),base.meter().truePeakDb(),base.frames(),ceiling));
        int completed=0,floatCount=0,independent=0,alignedCount=0;double maxPeak=-300;long rails=0,overs=0,interpolated=0;
        for(String mime:new String[]{"audio/mp4a-latm","audio/mpeg"}){
            boolean aac=mime.equals("audio/mp4a-latm");
            for(int bitrate:aac?new int[]{128000,256000}:new int[]{128000,320000}){
                control.check();String label=(aac?"AAC-LC":"MP3")+" "+bitrate/1000+" kb/s";
                out.append("\n\n").append(label).append(" (requested)");control.update("Testing "+label+"…");
                File file=null;
                try{
                    MediaFormat fmt=MediaFormat.createAudioFormat(mime,a.rate(),a.channels());
                    fmt.setInteger(MediaFormat.KEY_BIT_RATE,bitrate);
                    fmt.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT);
                    if(aac)fmt.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
                    boolean nativeMp3=!aac&&NativeMp3.supports(a.rate(),a.channels());
                    String name=nativeMp3?"LAME 3.100 (bundled)":new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(fmt);
                    if(name==null){out.append(": unavailable — no compatible encoder for this ABI/rate/layout.");continue;}
                    file=File.createTempFile("codec-check-",aac?".m4a":".mp3",cache);
                    Encoded e;
                    if(nativeMp3){NativeMp3.write(file,a,bitrate,control);e=new Encoded(name,bitrate,file.length());}
                    else e=encode(a,fmt,name,file,aac,control);
                    control.update("Decoding "+label+"…");
                    Decoded z;
                    try{
                        NativeFloatDecoder.Result n=NativeFloatDecoder.decode(file,a,control);
                        z=new Decoded("FFmpeg 7.1.3 independent float",AudioFormat.ENCODING_PCM_FLOAT,n.metrics(),n.aligned());independent++;
                    }catch(InterruptedIOException stop){throw stop;}
                    catch(IOException|RuntimeException|LinkageError unavailable){
                        out.append("\nIndependent decoder unavailable/failed: ").append(unavailable.getMessage()).append("; using Android fallback.");
                        z=decode(file,a,control);
                    }
                    out.append(String.format(Locale.US,"\nEncoder: %s; measured container bitrate %.1f kb/s; output format bitrate %s\nDecoder: %s; PCM %s\n",e.name(),e.bytes()*8.0/a.seconds()/1000,e.actualBitrate()>0?String.valueOf(e.actualBitrate()/1000)+" kb/s":"not reported",z.name(),z.encoding()==AudioFormat.ENCODING_PCM_FLOAT?"float":"16-bit integer"));
                    out.append(CodecMetrics.describe(base,z.metrics(),ceiling,z.encoding()==AudioFormat.ENCODING_PCM_FLOAT,a.rate()));
                    if(z.aligned()!=null){
                        alignedCount++;
                        out.append(String.format(Locale.US,"\nAligned comparison: +%d leading frames (%.3f ms), full source-length overlap; tail excluded. Two prefix anchors; not proof of whole-track synchronization.\n",z.aligned().delay(),1000.0*z.aligned().delay()/a.rate()));
                        CodecMetrics.Result m=z.aligned().metrics();
                        out.append(String.format(Locale.US,"Aligned loudness %.3f LUFS; correlation %.4f; high-pass energy share %.3f%%; attack crest %.2f dB.",m.meter().lufs(),m.correlation(),m.highShare()*100,m.attack()));
                    }else out.append("\nAligned comparison unavailable: insufficient unique prefix agreement or complete overlap; raw safety metrics retained.");
                    maxPeak=Math.max(maxPeak,z.metrics().meter().truePeakDb());rails+=z.metrics().rails();overs+=z.metrics().overs();interpolated+=z.metrics().interpolatedOvers();
                    if(z.encoding()==AudioFormat.ENCODING_PCM_FLOAT)floatCount++;
                    completed++;
                }catch(InterruptedIOException stop){throw stop;}
                catch(IOException|RuntimeException e){out.append(": not validated — ").append(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage());}
                finally{if(file!=null&&!file.delete())out.append("\nTemporary codec file cleanup failed: ").append(file.getName());}
            }
        }
        out.append("\n\nCODEC SUMMARY\nCompleted profiles: ").append(completed).append("/4; float decoded: ").append(floatCount).append("; independent float: ").append(independent).append("/4. Unavailable/failed profiles are not passes.");
        if(completed>0){
            out.append(String.format(Locale.US,"\nWorst measured decoded peak %.3f dBTP; near-rail samples %,d; >1 samples %,d.",maxPeak,rails,overs));
            double extra=Math.max(0,maxPeak-ceiling);
            out.append(extra>0?String.format(Locale.US,"\nEstimated additional headroom %.2f dB (plus margin; re-test after adjustment).",extra):
                "\nNo additional attenuation indicated by measured peak versus selected ceiling.");
            if(rails>0||overs>0)out.append("\nInvestigate observed rail/over events before accepting headroom advice.");
            if(floatCount<completed||completed<4)out.append("\nIncomplete/limited decoder coverage; headroom advice is provisional.");
        }
        control.summary=new ReleaseSummary.Codec(completed,independent,alignedCount,maxPeak,rails,overs,interpolated);
        out.append("\n").append(control.summary.describe(ceiling));
        return out.append("\nNo changes made to the lossless render.").toString();
    }
    private static void check(long last,Control control)throws IOException{
        control.check();if(SystemClock.elapsedRealtime()-last>TIMEOUT)throw new IOException("Codec stalled");
    }
    private static void release(MediaCodec c){if(c!=null){try{c.stop();}catch(Exception ignored){}try{c.release();}catch(Exception ignored){}}}
    private static Encoded encode(AudioEngine.Audio a,MediaFormat fmt,String name,File file,boolean aac,Control control)throws IOException{
        MediaCodec c=null;MediaMuxer mux=null;OutputStream raw=null;boolean muxStarted=false;
        int track=-1,actual=0,frame=0,packets=0;boolean sent=false,done=false;
        long last=SystemClock.elapsedRealtime();
        try{
            c=MediaCodec.createByCodecName(name);c.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);c.start();
            if(aac)mux=new MediaMuxer(file.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            else raw=new BufferedOutputStream(new FileOutputStream(file));
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            byte[] bytes=new byte[65536];
            while(!done){
                check(last,control);
                if(!sent){
                    int i=c.dequeueInputBuffer(10000);
                    if(i>=0){
                        ByteBuffer b=c.getInputBuffer(i);if(b==null)throw new IOException("Encoder input missing");
                        b.clear();b.order(ByteOrder.LITTLE_ENDIAN);
                        int n=Math.min(a.frames()-frame,b.remaining()/(2*a.channels()));
                        if(frame<a.frames()&&n==0)throw new IOException("Encoder input buffer too small");
                        for(int j=0;j<n*a.channels();j++){
                            double x=a.pcm()[frame*a.channels()+j];
                            b.putShort((short)Math.max(-32768,Math.min(32767,Math.rint(x*32768))));
                        }
                        long pts=frame*1000000L/a.rate();sent=frame==a.frames();
                        c.queueInputBuffer(i,0,n*a.channels()*2,pts,sent?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);frame+=n;last=SystemClock.elapsedRealtime();
                    }
                }
                int i=c.dequeueOutputBuffer(info,10000);
                if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    MediaFormat o=c.getOutputFormat();
                    if(o.containsKey(MediaFormat.KEY_BIT_RATE))actual=o.getInteger(MediaFormat.KEY_BIT_RATE);
                    if(aac){if(muxStarted)throw new IOException("Encoder format changed again");track=mux.addTrack(o);mux.start();muxStarted=true;}
                    last=SystemClock.elapsedRealtime();
                }else if(i>=0){
                    try{
                        if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                            ByteBuffer b=c.getOutputBuffer(i);if(b==null)throw new IOException("Encoder output missing");
                            b.position(info.offset);b.limit(info.offset+info.size);
                            if(aac){if(!muxStarted)throw new IOException("AAC muxer format missing");mux.writeSampleData(track,b,info);}
                            else while(b.hasRemaining()){int n=Math.min(bytes.length,b.remaining());b.get(bytes,0,n);raw.write(bytes,0,n);}
                            packets++;
                        }
                        done=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    }finally{c.releaseOutputBuffer(i,false);}
                    last=SystemClock.elapsedRealtime();
                }
            }
            if(packets==0||frame!=a.frames())throw new IOException("Incomplete encoding");
            if(muxStarted){mux.stop();muxStarted=false;}if(raw!=null)raw.flush();
        }finally{
            release(c);if(mux!=null){if(muxStarted)try{mux.stop();}catch(Exception ignored){}try{mux.release();}catch(Exception ignored){}}
            if(raw!=null)raw.close();
        }
        if(file.length()==0)throw new IOException("Empty codec file");
        return new Encoded(name,actual,file.length());
    }
    private static MediaCodec decoder(MediaFormat fmt,String mime,boolean floating)throws IOException{
        MediaCodec c=MediaCodec.createDecoderByType(mime);
        try{
            if(floating)fmt.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_FLOAT);
            else fmt.removeKey(MediaFormat.KEY_PCM_ENCODING);
            c.configure(fmt,null,null,0);c.start();return c;
        }catch(RuntimeException e){release(c);throw e;}
    }
    private static int checkFormat(MediaFormat o,AudioEngine.Audio a)throws IOException{
        if(o.getInteger(MediaFormat.KEY_CHANNEL_COUNT)!=a.channels()||o.getInteger(MediaFormat.KEY_SAMPLE_RATE)!=a.rate())throw new IOException("Codec changed rate/channel layout");
        int enc=o.containsKey(MediaFormat.KEY_PCM_ENCODING)?o.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;
        if(enc!=AudioFormat.ENCODING_PCM_FLOAT&&enc!=AudioFormat.ENCODING_PCM_16BIT)throw new IOException("Unsupported decoder PCM encoding "+enc);
        return enc;
    }
    private static Decoded decode(File file,AudioEngine.Audio a,Control control)throws IOException{
        MediaExtractor ex=new MediaExtractor();MediaCodec c=null;
        try{
            ex.setDataSource(file.getAbsolutePath());
            MediaFormat fmt=null;String mime=null;
            for(int i=0;i<ex.getTrackCount();i++){MediaFormat o=ex.getTrackFormat(i);String m=o.getString(MediaFormat.KEY_MIME);if(m!=null&&m.startsWith("audio/")){ex.selectTrack(i);fmt=o;mime=m;break;}}
            if(fmt==null)throw new IOException("No encoded audio track");
            try{c=decoder(fmt,mime,true);}catch(RuntimeException|IOException unavailable){c=decoder(fmt,mime,false);}
            String name=c.getName();CodecMetrics meter=new CodecMetrics(a.rate(),a.channels());CodecAlignment alignment=new CodecAlignment(a);
            int enc=0;long samples=0,last=SystemClock.elapsedRealtime();boolean sent=false,done=false;
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            while(!done){
                check(last,control);
                if(!sent){
                    int i=c.dequeueInputBuffer(10000);
                    if(i>=0){
                        ByteBuffer b=c.getInputBuffer(i);if(b==null)throw new IOException("Decoder input missing");b.clear();
                        int n=ex.readSampleData(b,0);sent=n<0;
                        c.queueInputBuffer(i,0,sent?0:n,sent?0:Math.max(0,ex.getSampleTime()),sent?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);
                        if(!sent)ex.advance();last=SystemClock.elapsedRealtime();
                    }
                }
                int i=c.dequeueOutputBuffer(info,10000);
                if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    int next=checkFormat(c.getOutputFormat(),a);if(samples>0&&next!=enc)throw new IOException("Decoder PCM format changed");enc=next;last=SystemClock.elapsedRealtime();
                }else if(i>=0){
                    try{
                        if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                            if(enc==0)enc=checkFormat(c.getOutputFormat(),a);
                            int width=enc==AudioFormat.ENCODING_PCM_FLOAT?4:2;
                            if(info.size%(width*a.channels())!=0)throw new IOException("Incomplete decoder frame");
                            ByteBuffer b=c.getOutputBuffer(i);if(b==null)throw new IOException("Decoder output missing");
                            b.order(ByteOrder.LITTLE_ENDIAN);b.position(info.offset);b.limit(info.offset+info.size);
                            while(b.hasRemaining()){
                                if((samples&65535)==0)control.check();
                                double value=width==4?b.getFloat():b.getShort()/32768.0;meter.put(value);alignment.put(value);
                                if(++samples>(a.frames()+8192L)*a.channels())throw new IOException("Unexpected decoder duration");
                            }
                        }
                        done=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    }finally{c.releaseOutputBuffer(i,false);}
                    last=SystemClock.elapsedRealtime();
                }
            }
            CodecMetrics.Result m=meter.finish();
            if(Math.abs(m.frames()-a.frames())>8192||m.frames()<a.frames()*.90)throw new IOException("Decoded duration mismatch");
            control.check();return new Decoded(name,enc,m,alignment.finish());
        }finally{release(c);ex.release();}
    }
}
