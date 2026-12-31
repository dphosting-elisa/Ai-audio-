package com.sonicworks.studio;

import java.io.*;
import java.util.Arrays;

/** Offline stereo DSP. No network, no generative processing. */
public final class AudioEngine {
    public static final int MAX_SAMPLES = 57_600_000;
    static final long MAX_IMPORT_BYTES=240_000_000L;
    static final long MIB=1024L*1024;
    // Account for source + mandatory render in the heap budget, and actual live allocations.
    static int sampleBudget(long heap,long available,boolean decoder){
        long future=Math.max(0,heap-80*MIB)/8;
        long immediate=Math.max(0,available-48*MIB)/(decoder?8:4);
        return (int)Math.min(MAX_SAMPLES,Math.min(future,immediate));
    }
    static long availableHeap(){Runtime r=Runtime.getRuntime();return r.maxMemory()-(r.totalMemory()-r.freeMemory());}
    static int importBudget(boolean decoder){return sampleBudget(Runtime.getRuntime().maxMemory(),availableHeap(),decoder);}
    static String durationLimit(long count,int rate,int channels){
        long seconds=count/Math.max(1L,(long)rate*channels);
        return String.format(java.util.Locale.US,"%d:%02d at %d Hz %s",seconds/60,seconds%60,rate,channels==2?"stereo":"mono");
    }
    /** Typed, recoverable admission refusal, not an actual allocation failure. */
    static final class MemoryAdmissionException extends IOException { MemoryAdmissionException(String message){super(message);} }
    static void checkImport(long count,int rate,int channels,int budget)throws IOException{
        if(count>MAX_SAMPLES)throw new IOException("Recording exceeds the absolute PCM limit ("+durationLimit(MAX_SAMPLES,rate,channels)+"). Split it into shorter tracks.");
        if(count>budget)throw new MemoryAdmissionException("Not enough available processing memory for this recording. Current safe limit: "+durationLimit(budget,rate,channels)+". Reopen the app to release earlier recordings, or use a shorter track.");
    }
    static void checkRender(long samples)throws IOException{
        if(samples<1||samples>MAX_SAMPLES)throw new IOException("Invalid render sample count");
        if(availableHeap()<samples*4L+48*MIB)throw new MemoryAdmissionException("Not enough free processing memory for another full-length render. Reopen the app, or use a shorter selected range.");
    }
    public record Audio(float[] pcm, int rate, int channels) {
        public int frames() { return pcm.length / channels; }
        public double seconds() { return frames() / (double) rate; }
    }
    public record Metrics(double lufs, double samplePeak, double estimatedPeak, double rms, double dc, double correlation, int clips) {}
    public record Edit(int start, int end, double fadeIn, double fadeOut, double bass, double treble, double gain, double strength, double target, double ceiling, String mode,double bellHz,double bellDb,double bellQ,double bell2Hz,double bell2Db,double bell2Q,double bell3Hz,double bell3Db,double bell3Q) {
        public Edit(int start,int end,double fadeIn,double fadeOut,double bass,double treble,double gain,double strength,double target,double ceiling,String mode,double bellHz,double bellDb,double bellQ){this(start,end,fadeIn,fadeOut,bass,treble,gain,strength,target,ceiling,mode,bellHz,bellDb,bellQ,300,0,1,3500,0,1);}
        public Edit(int start,int end,double fadeIn,double fadeOut,double bass,double treble,double gain,double strength,double target,double ceiling,String mode){this(start,end,fadeIn,fadeOut,bass,treble,gain,strength,target,ceiling,mode,1000,0,1);}
        public static Edit initial(Audio a) { return new Edit(0,a.frames(),0,0,0,0,0,.8,-14,-1,"Manual"); }
    }
    public record Result(Audio audio, Metrics before, Metrics after, String report, Audio alternate, Metrics alternateMetrics, String alternateName, java.util.List<CorrectionTimeline.Region> timeline) {
        public Result{timeline=java.util.List.copyOf(timeline);}
        public Result(Audio audio,Metrics before,Metrics after,String report){this(audio,before,after,report,null,null,null,java.util.List.of());}
        public Result(Audio audio,Metrics before,Metrics after,String report,Audio alternate,Metrics alternateMetrics,String alternateName){this(audio,before,after,report,alternate,alternateMetrics,alternateName,java.util.List.of());}
    }
    static double db(double a) { return a > 1e-15 ? 20*Math.log10(a) : -300; }
    static double amp(double db) { return Math.pow(10,db/20); }
    static double clamp(double v,double lo,double hi) { return Math.max(lo,Math.min(hi,v)); }
    static void interrupt() throws IOException { if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException(); }

    private static int u16(RandomAccessFile f) throws IOException { return f.readUnsignedByte() | f.readUnsignedByte()<<8; }
    private static long u32(RandomAccessFile f) throws IOException { return Integer.toUnsignedLong(Integer.reverseBytes(f.readInt())); }
    private static String tag(RandomAccessFile f) throws IOException { byte[] b=new byte[4]; f.readFully(b); return new String(b,java.nio.charset.StandardCharsets.US_ASCII); }
    record WavInfo(int format,int channels,int rate,int bits,int align,long position,long bytes){
        long frames(){return bytes/align;}
    }
    static WavInfo wavInfo(RandomAccessFile f)throws IOException{
            f.seek(0);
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
            if(count<ch || bytes%align!=0) throw new IOException("Empty WAV or incomplete PCM frame data.");
            return new WavInfo(format,ch,rate,bits,align,pos,bytes);
    }
    static float readPcm(DataInput in,WavInfo info)throws IOException{
        int bits=info.bits(),format=info.format();float v;
        if(bits==16)v=Short.reverseBytes(in.readShort())/32768f;
        else if(bits==24){int x=in.readUnsignedByte()|in.readUnsignedByte()<<8|in.readByte()<<16;v=x/8388608f;}
        else {int x=Integer.reverseBytes(in.readInt());v=format==3?Float.intBitsToFloat(x):x/2147483648f;}
        if(!Float.isFinite(v)||Math.abs(v)>16)throw new IOException("Invalid or extreme floating-point PCM");
        return v;
    }
    public static Audio readWav(File file)throws IOException{
        try(RandomAccessFile f=new RandomAccessFile(file,"r")){
            WavInfo info=wavInfo(f);int rate=info.rate(),ch=info.channels();long count=info.frames()*ch;
            checkImport(count,rate,ch,importBudget(false));
            float[] data;try{data=new float[(int)count];}catch(OutOfMemoryError oom){throw new IOException("Not enough memory to decode WAV; try a shorter recording.",oom);} f.seek(info.position());
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(f.getFD()),65536))){
                for(int i=0;i<data.length;i++){
                    if((i&65535)==0) interrupt();
                    data[i]=readPcm(in,info);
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
        byte[] buffer=new byte[16384*step];
        for(int base=0;base<a.pcm.length;base+=16384){
            interrupt();int count=Math.min(16384,a.pcm.length-base),pos=0;
            for(int i=0;i<count;i++){
                double x=a.pcm[base+i]*gain*scale+(dither?rng.nextDouble()-rng.nextDouble():0);
                int q=(int)clamp(Math.rint(x),-scale,scale-1);
                buffer[pos++]=(byte)q;buffer[pos++]=(byte)(q>>8);if(bits==24)buffer[pos++]=(byte)(q>>16);
            }
            o.write(buffer,0,pos);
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
    public static Metrics analyse(Audio a) throws IOException { return analyse(a,true); }
    static Metrics analyse(Audio a,boolean intersample) throws IOException {
        int ch=a.channels,frames=a.frames(),hop=Math.max(1,Math.round(a.rate/10f));
        Biquad[] s=new Biquad[ch],h=new Biquad[ch];
        for(int c=0;c<ch;c++){s[c]=kShelf(a.rate);h[c]=kHighPass(a.rate);}
        int bins=frames/hop;double[] p=new double[bins];double weighted=0,allWeighted=0,sum=0,peak=0,dc=0,l2=0,r2=0,lr=0;int clips=0;
        double[] means=new double[ch];
        int remaining=hop,bin=0;
        final boolean shortTrack=bins<4;
        final float[] pcm=a.pcm;
        // Preserve every accumulator's original operation order, but avoid per-frame
        // division, channel-array lookups and unused whole-track weighted accumulation.
        if(ch==2){
            Biquad sl=s[0],sr=s[1],hl=h[0],hr=h[1];
            for(int i=0,j=0;i<frames;i++,j+=2){
                if((i&16383)==0)interrupt();
                double l=pcm[j],r=pcm[j+1],al=Math.abs(l),ar=Math.abs(r);
                double lp=l*l,rp=r*r;
                sum+=lp;sum+=rp;means[0]+=l;means[1]+=r;
                peak=Math.max(peak,al);peak=Math.max(peak,ar);
                if(al>=.999969)clips++;if(ar>=.999969)clips++;
                double yl=hl.tick(sl.tick(l)),yr=hr.tick(sr.tick(r));
                double pl=yl*yl,pr=yr*yr;
                weighted+=pl;weighted+=pr;
                if(shortTrack){allWeighted+=pl;allWeighted+=pr;}
                l2+=lp;r2+=rp;lr+=l*r;
                if(--remaining==0){p[bin++]=weighted/hop;weighted=0;remaining=hop;}
            }
        }else{
            for(int i=0;i<frames;i++){
                if((i&16383)==0)interrupt();
                for(int c=0;c<ch;c++){
                    double x=pcm[i*ch+c],ax=Math.abs(x);
                    sum+=x*x;means[c]+=x;peak=Math.max(peak,ax);if(ax>=.999969)clips++;
                    double y=h[c].tick(s[c].tick(x)),power=y*y;weighted+=power;if(shortTrack)allWeighted+=power;
                }
                if(--remaining==0){p[bin++]=weighted/hop;weighted=0;remaining=hop;}
            }
        }
        for(double m:means)dc=Math.max(dc,Math.abs(m/Math.max(1,frames)));
        double absSum=0;int n=0;
        for(int i=3;i<bins;i++){double v=(p[i]+p[i-1]+p[i-2]+p[i-3])/4;if(loud(v)>=-70){absSum+=v;n++;}}
        double lufs=-300;
        if(n>0){double rel=Math.max(-70,loud(absSum/n)-10),total=0;int count=0;for(int i=3;i<bins;i++){double v=(p[i]+p[i-1]+p[i-2]+p[i-3])/4;if(loud(v)>=rel){total+=v;count++;}}if(count>0)lufs=loud(total/count);}
        else if(bins<4)lufs=loud(allWeighted/Math.max(1,frames));
        double ip=intersample?estimatedPeak(a,peak):peak;
        return new Metrics(lufs,db(peak),db(ip),db(Math.sqrt(sum/Math.max(1,a.pcm.length))),dc,ch==2?(l2*r2>0?lr/Math.sqrt(l2*r2):0):1,clips);
    }
    // 4x windowed-sinc estimate, 16 taps. Not a certified BS.1770 true-peak meter.
    private static final PeakSearch.Kernel PEAK_KERNEL=peakKernel();
    private static PeakSearch.Kernel peakKernel(){
        double[][] k=new double[3][16];
        for(int p=0;p<3;p++){double norm=0,frac=(p+1)*.25;
            for(int t=0;t<16;t++){double x=t-7-frac;double w=.5+.5*Math.cos(Math.PI*x/8);double v=Math.sin(Math.PI*x)/(Math.PI*x)*w;k[p][t]=v;norm+=v;}
            for(int t=0;t<16;t++)k[p][t]/=norm;
        }
        return new PeakSearch.Kernel(k,7);
    }
    static double estimatedPeak(Audio a,double peak) throws IOException {
        if(peak==0)return 0;
        return PeakSearch.search(a,PEAK_KERNEL,peak,Double.POSITIVE_INFINITY);
    }
    public static Result render(Audio original, Edit e) throws IOException {return render(original,e,(p,s)->{});}
    public static Result render(Audio original, Edit e,java.util.function.BiConsumer<Integer,String> progress) throws IOException {
        return MasterExpansion.enabled(e.mode())?MasterExpansion.render(original,e,progress,null,false,null):AdaptiveMaster.render(original,e,progress,null,false);
    }
    public static Result renderForStudio(Audio original,Edit e,java.util.function.BiConsumer<Integer,String> progress,Metrics knownSource)throws IOException{
        return renderForStudio(original,e,progress,knownSource,null);
    }
    static Result renderForStudio(Audio original,Edit e,java.util.function.BiConsumer<Integer,String> progress,Metrics knownSource,MasterExpansion.Reference reference)throws IOException{
        return MasterExpansion.enabled(e.mode())?MasterExpansion.render(original,e,progress,knownSource,true,reference):AdaptiveMaster.render(original,e,progress,knownSource,true);
    }
    public static float[][] waveform(Audio a,int buckets){
        float[][] w=new float[a.channels][buckets];int frames=a.frames();
        for(int i=0;i<frames;i++){int b=(int)((long)i*buckets/frames);for(int c=0;c<a.channels;c++)w[c][b]=Math.max(w[c][b],Math.abs(a.pcm[i*a.channels+c]));}return w;
    }
}
