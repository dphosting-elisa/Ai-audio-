package com.sonicworks.studio;

import java.io.IOException;
import java.util.ArrayList;

/** Delivery-only meter. Consumes signed decoded PCM24, never modifies render.
 * K-weighted 400 ms blocks, 75% overlap, absolute/relative gates.
 * Peak uses an independently accumulated 4x, 32-tap windowed-sinc estimate
 * with zero-padded edges. No claim of certified BS.1770 conformance.
 */
final class DeliveryMeter {
    record Result(double lufs,double truePeakDb,boolean shortTrack) {}
    private static final int BLOCK=1024, LEFT=15, RIGHT=16, TAPS=32;
    private static final double[][] K=new double[3][TAPS];
    private static final PeakSearch.Kernel BOUNDS;
    static {
        for(int p=0;p<3;p++){
            double sum=0,frac=(p+1)*.25;
            for(int t=0;t<TAPS;t++){
                double x=t-LEFT-frac,w=.42+.5*Math.cos(Math.PI*x/16)+.08*Math.cos(2*Math.PI*x/16);
                K[p][t]=Math.sin(Math.PI*x)/(Math.PI*x)*w;sum+=K[p][t];
            }
            for(int t=0;t<TAPS;t++)K[p][t]/=sum;
        }
        BOUNDS=new PeakSearch.Kernel(K,LEFT);
    }
    private final int channels,hop;
    private final AudioEngine.Biquad[] shelf,high;
    private final double[][] buffer;
    private final ArrayList<Double> bins=new ArrayList<>();
    private int pos=LEFT,channel,remaining,frames;
    private double weighted,peak;
    private boolean finished;
    private final boolean trackEvents;
    private long scanned,interpolatedOvers;private double peakFrame=-1,firstInterpolatedOver=-1;
    DeliveryMeter(int rate,int channels){this(rate,channels,false);}
    DeliveryMeter(int rate,int channels,boolean trackEvents){
        this.trackEvents=trackEvents;
        if(rate<=0||channels<1||channels>2)throw new IllegalArgumentException("Unsupported delivery layout");
        this.channels=channels;hop=Math.max(1,Math.round(rate/10f));remaining=hop;
        shelf=new AudioEngine.Biquad[channels];high=new AudioEngine.Biquad[channels];
        buffer=new double[channels][BLOCK+LEFT+2*RIGHT];
        for(int c=0;c<channels;c++){shelf[c]=AudioEngine.kShelf(rate);high[c]=AudioEngine.kHighPass(rate);}
    }
    void put(int pcm)throws IOException{
        putSample(pcm/8388608.0);
    }
    // Float codec decode may legitimately exceed full scale. Never clamp for measurement.
    void putSample(double x)throws IOException{
        if(finished)throw new IOException("Delivery meter already finalized");
        if(!Double.isFinite(x)||Math.abs(x)>16)throw new IOException("Invalid codec PCM");
        double abs=Math.abs(x);if(trackEvents&&abs>peak)peakFrame=frames;
        peak=Math.max(peak,abs);buffer[channel][pos]=x;
        double y=high[channel].tick(shelf[channel].tick(x));weighted+=y*y;
        if(++channel==channels){
            channel=0;frames++;
            if(--remaining==0){bins.add(weighted/hop);weighted=0;remaining=hop;}
            if(++pos==BLOCK+LEFT+RIGHT){
                scan(BLOCK);
                for(double[] b:buffer)System.arraycopy(b,BLOCK,b,0,LEFT+RIGHT);
                pos=LEFT+RIGHT;
            }
        }
    }
    private void scan(int count)throws IOException{
        for(int base=0;base<count;base+=32){
            if((base&255)==0)AudioEngine.interrupt();
            int end=Math.min(count,base+32);
            for(double[] b:buffer){
                double local=0;
                for(int i=base;i<end+LEFT+RIGHT;i++)local=Math.max(local,Math.abs(b[i]));
                if(PeakSearch.boundedBy(local,BOUNDS,trackEvents?Math.min(peak,1):peak))continue;
                double tail=local*BOUNDS.tail+local*1e-12+1e-30;
                for(int i=base;i<end;i++){
                    if(Math.abs(b[i+LEFT])*BOUNDS.center+Math.abs(b[i+LEFT+1])*BOUNDS.next+tail<=(trackEvents?Math.min(peak,1):peak))continue;
                    double a=0,c=0,d=0;
                    for(int t=0;t<TAPS;t++){double v=b[i+t];a+=v*K[0][t];c+=v*K[1][t];d+=v*K[2][t];}
                    if(trackEvents){recordPhase(a,scanned+i+.25);recordPhase(c,scanned+i+.5);recordPhase(d,scanned+i+.75);}
                    else peak=Math.max(peak,Math.max(Math.abs(a),Math.max(Math.abs(c),Math.abs(d))));
                }
            }
        }
        scanned+=count;
    }
    private void recordPhase(double value,double frame){
        double abs=Math.abs(value);if(abs>peak){peak=abs;peakFrame=frame;}
        if(abs>1){interpolatedOvers++;if(firstInterpolatedOver<0||frame<firstInterpolatedOver)firstInterpolatedOver=frame;}
    }
    double peakFrame(){return peakFrame;}
    long interpolatedOvers(){return interpolatedOvers;}
    double firstInterpolatedOver(){return firstInterpolatedOver;}
    private double window(int i){return (bins.get(i)+bins.get(i-1)+bins.get(i-2)+bins.get(i-3))/4;}
    Result finish()throws IOException{
        if(finished||channel!=0||frames==0)throw new IOException("Incomplete delivery meter");
        finished=true;
        for(double[] b:buffer)java.util.Arrays.fill(b,pos,b.length,0);
        scan(pos-LEFT);
        double sum=0;int n=0;
        for(int i=3;i<bins.size();i++){double v=window(i);if(AudioEngine.loud(v)>=-70){sum+=v;n++;}}
        double lufs=-300;
        if(n>0){
            double rel=Math.max(-70,AudioEngine.loud(sum/n)-10),total=0;int used=0;
            for(int i=3;i<bins.size();i++){double v=window(i);if(AudioEngine.loud(v)>=rel){total+=v;used++;}}
            if(used>0)lufs=AudioEngine.loud(total/used);
        }else if(bins.size()<4){
            // Explicitly non-standard short-clip fallback, matches render meter convention.
            double total=weighted;for(double b:bins)total+=b*hop;
            lufs=AudioEngine.loud(total/frames);
        }
        return new Result(lufs,peak==0?-300:20*Math.log10(peak),bins.size()<4);
    }
}
