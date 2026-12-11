package com.sonicworks.studio;

import java.io.*;
import java.util.Arrays;

/** Offline stereo DSP. No network, no generative processing. */
public final class AudioEngine {
    public static final int MAX_SAMPLES = 26_500_000;
    public record Audio(float[] pcm, int rate, int channels) {
        public int frames() { return pcm.length / channels; }
        public double seconds() { return frames() / (double) rate; }
    }
    public record Metrics(double lufs, double samplePeak, double estimatedPeak, double rms, double dc, double correlation, int clips) {}
    public record Edit(int start, int end, double fadeIn, double fadeOut, double bass, double treble, double gain, double strength, double target, double ceiling, String mode) {
        public static Edit initial(Audio a) { return new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Manual"); }
    }
    public record Result(Audio audio, Metrics before, Metrics after, String report) {}
    static double db(double a) { return a > 1e-15 ? 20*Math.log10(a) : -300; }
    static double amp(double db) { return Math.pow(10,db/20); }
    static double clamp(double v,double lo,double hi) { return Math.max(lo,Math.min(hi,v)); }
    static void interrupt() throws IOException { if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException(); }

    private static int u16(RandomAccessFile f) throws IOException { return f.readUnsignedByte() | f.readUnsignedByte()<<8; }
    private static long u32(RandomAccessFile f) throws IOException { return Integer.toUnsignedLong(Integer.reverseBytes(f.readInt())); }
    private static String tag(RandomAccessFile f) throws IOException { byte[] b=new byte[4]; f.readFully(b); return new String(b,java.nio.charset.StandardCharsets.US_ASCII); }
    public static Audio readWav(File file) throws IOException {
        try(RandomAccessFile f=new RandomAccessFile(file,"r")) {
            if(f.length()<12 || !tag(f).equals("RIFF")) throw new IOException("Only little-endian RIFF WAV is supported in this build.");
            u32(f); if(!tag(f).equals("WAVE")) throw new IOException("Not a WAVE file");
            int format=0, ch=0, rate=0, bits=0, align=0; long pos=-1, bytes=0;
            while(f.getFilePointer()+8<=f.length()){
                String id=tag(f); long n=u32(f), start=f.getFilePointer();
                if(n>f.length()-start) throw new IOException("Truncated WAV chunk");
                if(id.equals("fmt ")){
                    if(n<16) throw new IOException("Invalid WAV format");
                    format=u16(f); ch=u16(f); rate=(int)u32(f); u32(f); align=u16(f); bits=u16(f);
                    if(format==65534 && n>=40){
                        int extra=u16(f), valid=u16(f); u32(f); int sub=u16(f);
                        byte[] rest=new byte[14]; f.readFully(rest);
                        byte[] canonical={0,0,0,0,16,0,(byte)128,0,0,(byte)170,0,56,(byte)155,113};
                        if(extra<22 || !Arrays.equals(rest,canonical) || (valid!=0 && valid!=bits)) throw new IOException("Unsupported extensible WAV subtype or valid-bit layout");
                        format=sub;
                    }
                } else if(id.equals("data") && pos<0){pos=start;bytes=n;}
                f.seek(Math.min(f.length(),start+n+(n&1)));
                if(pos>=0 && format!=0) break;
            }
            if(ch<1||ch>2||rate<8000||rate>192000||pos<0||align!=ch*(bits/8)||!((format==1&&(bits==16||bits==24||bits==32))||(format==3&&bits==32))) throw new IOException("Use mono/stereo PCM 16/24/32-bit or 32-bit float WAV.");
            long count=bytes/align*ch;
            if(count<ch || bytes%align!=0 || count>MAX_SAMPLES) throw new IOException("Empty, invalid or too long: limit 26.5 million samples (~5 min stereo 44.1 kHz).");
            float[] data=new float[(int)count]; f.seek(pos);
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(f.getFD()),65536))){
                for(int i=0;i<data.length;i++){
                    if((i&65535)==0) interrupt();
                    float v;
                    if(bits==16) v=Short.reverseBytes(in.readShort())/32768f;
                    else if(bits==24){int x=in.readUnsignedByte()|in.readUnsignedByte()<<8|in.readByte()<<16;v=x/8388608f;}
                    else {int x=Integer.reverseBytes(in.readInt());v=format==3?Float.intBitsToFloat(x):x/2147483648f;}
                    if(!Float.isFinite(v)||Math.abs(v)>16) throw new IOException("Invalid or extreme floating-point PCM");
                    data[i]=v;
                }
            }
            return new Audio(data,rate,ch);
        }
    }

    static void le16(DataOutputStream o,int v) throws IOException {o.writeByte(v);o.writeByte(v>>>8);}
    static void le32(DataOutputStream o,int v) throws IOException {o.writeInt(Integer.reverseBytes(v));}
    public static void writeWav(OutputStream out,Audio a,int bits,double gain,boolean dither) throws IOException {
        if(bits!=16&&bits!=24) throw new IOException("Unsupported export depth");
        int step=bits/8, n=a.pcm.length*step, scale=1<<(bits-1);
        DataOutputStream o=new DataOutputStream(new BufferedOutputStream(out,65536));
        o.writeBytes("RIFF");le32(o,36+n+(n&1));o.writeBytes("WAVEfmt ");le32(o,16);
        le16(o,1);le16(o,a.channels);le32(o,a.rate);le32(o,a.rate*a.channels*step);le16(o,a.channels*step);le16(o,bits);
        o.writeBytes("data");le32(o,n);
        java.util.Random rng=new java.util.Random(0x534f4e49);
        for(int i=0;i<a.pcm.length;i++){
            if((i&65535)==0) interrupt();
            double x=a.pcm[i]*gain*scale+(dither?rng.nextDouble()-rng.nextDouble():0);
            int q=(int)clamp(Math.rint(x),-scale,scale-1);
            o.writeByte(q);o.writeByte(q>>8);if(bits==24)o.writeByte(q>>16);
        }
        if((n&1)!=0)o.writeByte(0);
        o.flush();
    }

    static final class Biquad {
        final double b0,b1,b2,a1,a2; double z1,z2;
        Biquad(double b0,double b1,double b2,double a0,double a1,double a2){this.b0=b0/a0;this.b1=b1/a0;this.b2=b2/a0;this.a1=a1/a0;this.a2=a2/a0;}
        double tick(double x){double y=b0*x+z1;z1=b1*x-a1*y+z2;z2=b2*x-a2*y;return y;}
    }
    static Biquad kShelf(int rate){
        double k=Math.tan(Math.PI*1681.974450955533/rate),q=.7071752369554196;
        double vh=Math.pow(10,3.999843853973347/20),vb=Math.pow(vh,.4996667741545416);
        double a0=1+k/q+k*k;
        return new Biquad(vh+vb*k/q+k*k,2*(k*k-vh),vh-vb*k/q+k*k,a0,2*(k*k-1),1-k/q+k*k);
    }
    static Biquad kHighPass(int rate){
        double k=Math.tan(Math.PI*38.13547087602444/rate),q=.5003270373238773;
        double a0=1+k/q+k*k;
        // BS.1770 RLB numerator convention: [1,-2,1].
        return new Biquad(1,-2,1,1,2*(k*k-1)/a0,(1-k/q+k*k)/a0);
    }
    static Biquad shelf(int rate,double hz,double gain,boolean high){
        double A=Math.pow(10,gain/40),w=2*Math.PI*Math.min(hz,rate*.4)/rate,c=Math.cos(w),s=Math.sin(w);
        double t=Math.sqrt(2*A)*s;
        if(high)return new Biquad(A*((A+1)+(A-1)*c+t),-2*A*((A-1)+(A+1)*c),A*((A+1)+(A-1)*c-t),(A+1)-(A-1)*c+t,2*((A-1)-(A+1)*c),(A+1)-(A-1)*c-t);
        return new Biquad(A*((A+1)-(A-1)*c+t),2*A*((A-1)-(A+1)*c),A*((A+1)-(A-1)*c-t),(A+1)+(A-1)*c+t,-2*((A-1)+(A+1)*c),(A+1)+(A-1)*c-t);
    }
    static double loud(double p){return p>1e-20 ? -.691+10*Math.log10(p) : -300;}
    public static Metrics analyse(Audio a) throws IOException {
        int ch=a.channels,frames=a.frames(),hop=Math.max(1,Math.round(a.rate/10f));
        Biquad[] s=new Biquad[ch],h=new Biquad[ch];
        for(int c=0;c<ch;c++){s[c]=kShelf(a.rate);h[c]=kHighPass(a.rate);}
        int bins=frames/hop;double[] p=new double[bins];double weighted=0,allWeighted=0,sum=0,peak=0,dc=0,l2=0,r2=0,lr=0;int clips=0;
        double[] means=new double[ch];
        for(int i=0;i<frames;i++){
            if((i&16383)==0) interrupt();
            for(int c=0;c<ch;c++){
                double x=a.pcm[i*ch+c];sum+=x*x;means[c]+=x;peak=Math.max(peak,Math.abs(x));if(Math.abs(x)>=.999969)clips++;
                double y=h[c].tick(s[c].tick(x));weighted+=y*y;allWeighted+=y*y;
            }
            if(ch==2){double l=a.pcm[i*2],r=a.pcm[i*2+1];l2+=l*l;r2+=r*r;lr+=l*r;}
            if((i+1)%hop==0){p[i/hop]=weighted/hop;weighted=0;}
        }
        for(double m:means)dc=Math.max(dc,Math.abs(m/Math.max(1,frames)));
        double absSum=0;int n=0;
        for(int i=3;i<bins;i++){double v=(p[i]+p[i-1]+p[i-2]+p[i-3])/4;if(loud(v)>=-70){absSum+=v;n++;}}
        double lufs=-300;
        if(n>0){double rel=Math.max(-70,loud(absSum/n)-10),total=0;int count=0;for(int i=3;i<bins;i++){double v=(p[i]+p[i-1]+p[i-2]+p[i-3])/4;if(loud(v)>=rel){total+=v;count++;}}if(count>0)lufs=loud(total/count);}
        else if(bins<4)lufs=loud(allWeighted/Math.max(1,frames));
        double ip=estimatedPeak(a,peak);
        return new Metrics(lufs,db(peak),db(ip),db(Math.sqrt(sum/Math.max(1,a.pcm.length))),dc,ch==2?(l2*r2>0?lr/Math.sqrt(l2*r2):0):1,clips);
    }
    // 4x windowed-sinc estimate, 16 taps. Not a certified BS.1770 true-peak meter.
    static double estimatedPeak(Audio a,double peak) throws IOException {
        if(peak==0)return 0;
        double[][] k=new double[3][16];double maxWeight=0;
        for(int p=0;p<3;p++){double norm=0,abs=0;double frac=(p+1)*.25;
            for(int t=0;t<16;t++){double x=t-7-frac;double w=.5+.5*Math.cos(Math.PI*x/8);double v=Math.sin(Math.PI*x)/(Math.PI*x)*w;k[p][t]=v;norm+=v;}
            for(int t=0;t<16;t++){k[p][t]/=norm;abs+=Math.abs(k[p][t]);}maxWeight=Math.max(maxWeight,abs);}
        int ch=a.channels,frames=a.frames();
        // Block bound: skip blocks whose maximum possible interpolated amplitude cannot exceed the current peak.
        for(int base=0;base<frames;base+=256){
            if((base&16383)==0)interrupt();
            int end=Math.min(frames,base+256);double local=0;
            for(int j=Math.max(0,base-7)*ch;j<Math.min(frames,end+8)*ch;j++)local=Math.max(local,Math.abs(a.pcm[j]));
            if(local*maxWeight<=peak)continue;
            for(int i=base;i<end;i++)for(int c=0;c<ch;c++)for(int p=0;p<3;p++){
                double v=0;for(int t=0;t<16;t++){int j=i+t-7;if(j>=0&&j<frames)v+=a.pcm[j*ch+c]*k[p][t];}
                peak=Math.max(peak,Math.abs(v));
            }
        }return peak;
    }
    public static Result render(Audio original, Edit e) throws IOException {
        int ch=original.channels,rate=original.rate;
        if(e.start<0||e.end>original.frames()||e.start>=e.end)throw new IOException("Invalid trim region");
        float[] out=Arrays.copyOfRange(original.pcm,e.start*ch,e.end*ch);Audio a=new Audio(out,rate,ch);
        boolean auto=!e.mode.equals("Manual"),repair=e.mode.equals("Auto Repair");
        Metrics before=analyse(a);
        double bass=e.bass,treble=e.treble,amount=clamp(e.strength,0,1);
        // Auto Studio only: conservative broad-band correction when strong imbalance is detected.
        if(e.mode.equals("Auto Studio")){
            double low=0,high=0,total=0;double[] slow=new double[ch],fast=new double[ch];
            double al=1-Math.exp(-2*Math.PI*150/rate),ah=1-Math.exp(-2*Math.PI*4500/rate);
            for(int i=0;i<out.length;i++){if((i&65535)==0)interrupt();int c=i%ch;double x=out[i];slow[c]+=al*(x-slow[c]);fast[c]+=ah*(x-fast[c]);low+=slow[c]*slow[c];high+=(x-fast[c])*(x-fast[c]);total+=x*x;}
            if(total>1e-12){if(low/total>.68)bass-=Math.min(1.5,(low/total-.68)*5)*amount;if(high/total>.20)treble-=Math.min(1.3,(high/total-.20)*5)*amount;}
        }
        double[] mean=new double[ch];if(auto&&before.dc>.001){for(int i=0;i<out.length;i++)mean[i%ch]+=out[i];for(int c=0;c<ch;c++)mean[c]=mean[c]/a.frames()*amount;}
        Biquad[] lo=new Biquad[ch],hi=new Biquad[ch];for(int c=0;c<ch;c++){lo[c]=shelf(rate,160,bass,false);hi[c]=shelf(rate,4500,treble,true);}
        double fi=Math.min(a.frames(),e.fadeIn*rate),fo=Math.min(a.frames(),e.fadeOut*rate);
        for(int i=0;i<a.frames();i++){
            if((i&16383)==0)interrupt();
            double f=(fi>0?Math.min(1,i/fi):1)*(fo>0?Math.min(1,(a.frames()-1-i)/fo):1);
            for(int c=0;c<ch;c++){int j=i*ch+c;double v=out[j]-mean[c];if(bass!=0)v=lo[c].tick(v);if(treble!=0)v=hi[c].tick(v);out[j]=(float)(v*f);}
        }
        Metrics mid=analyse(a);
        double wanted=e.gain;
        if(auto&&!repair&&mid.lufs>-70)wanted+=clamp((e.target-mid.lufs)*amount,-24,12);
        // No hard limiter or loudness forcing. Conservative extra 0.2 dB estimate margin.
        double applied=mid.estimatedPeak<=-299?wanted:Math.min(wanted,e.ceiling-.2-mid.estimatedPeak);
        double g=amp(applied);for(int i=0;i<out.length;i++)out[i]*=(float)g;
        Metrics after=analyse(a);
        boolean pass=after.estimatedPeak<=e.ceiling+.01 && after.clips==0;
        if(!pass)throw new IOException("Output peak verification failed; original retained");
        String report=String.format(java.util.Locale.US,"%s • %s\nGain %+.2f dB (requested %+.2f) · Low shelf %+.1f dB · High shelf %+.1f dB\nEstimated peak guard passed. %s%s\nNo clipping repair or compression is implied; dynamics are preserved by global gain.",e.mode,repair?"restoration pass":"render complete",applied,wanted,bass,treble,Math.abs(applied-wanted)>.1?"Gain restricted by peak ceiling. ":"",before.clips>0?"Input near-full-scale samples detected; clipped detail cannot be recovered here.":"");
        return new Result(a,before,after,report);
    }
    public static float[][] waveform(Audio a,int buckets){
        float[][] w=new float[a.channels][buckets];int frames=a.frames();
        for(int i=0;i<frames;i++){int b=(int)((long)i*buckets/frames);for(int c=0;c<a.channels;c++)w[c][b]=Math.max(w[c][b],Math.abs(a.pcm[i*a.channels+c]));}return w;
    }
}
