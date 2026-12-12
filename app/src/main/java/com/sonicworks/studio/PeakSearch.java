package com.sonicworks.studio;
import java.io.IOException;
import static com.sonicworks.studio.AudioEngine.*;

/** Exact interpolation search with conservative bounds. Kernels remain separately defined by each meter. */
final class PeakSearch {
    static final class Kernel {
        final double[][] k;
        final int taps,left;
        final double bound,tail;
        final double center,next;
        Kernel(double[][] k,int left){
            this.k=k;this.taps=k[0].length;this.left=left;
            double b=0,t=0,c=0,n=0;
            for(double[] phase:k){double sum=0,rest=0;for(int j=0;j<taps;j++){double v=Math.abs(phase[j]);sum+=v;if(j!=left&&j!=left+1)rest+=v;}
                b=Math.max(b,sum);t=Math.max(t,rest);c=Math.max(c,Math.abs(phase[left]));n=Math.max(n,Math.abs(phase[left+1]));}
            bound=b;tail=t;center=c;next=n;
        }
    }
    // Seed must be a known sample maximum for exact maximum, or a tested limit for ceiling-only search.
    static double search(Audio a,Kernel k,double seed,double stopAbove)throws IOException{
        int ch=a.channels(),frames=a.frames(),left=k.left,taps=k.taps;float[] x=a.pcm();double peak=seed;
        final int block=32;
        for(int base=0;base<frames;base+=block){
            if((base&16383)==0)interrupt();int end=Math.min(frames,base+block);
            for(int c=0;c<ch;c++){
                double local=0;
                for(int i=Math.max(0,base-left);i<Math.min(frames,end+taps-left-1);i++)local=Math.max(local,Math.abs(x[i*ch+c]));
                // Slack dominates round-off in coefficient and sample multiplication/summation.
                double slack=local*1e-12+1e-30;
                if(local*k.bound+slack<=peak)continue;
                double tail=local*k.tail+slack;
                for(int i=base;i<end;i++){
                    double first=Math.abs(x[i*ch+c]),next=i+1<frames?Math.abs(x[(i+1)*ch+c]):0;
                    if(first*k.center+next*k.next+tail<=peak)continue;
                    double v0=0,v1=0,v2=0;int from=Math.max(0,left-i),to=Math.min(taps,frames-i+left),j=(i+from-left)*ch+c;
                    for(int t=from;t<to;t++,j+=ch){double v=x[j];v0+=v*k.k[0][t];v1+=v*k.k[1][t];v2+=v*k.k[2][t];}
                    peak=Math.max(peak,Math.max(Math.abs(v0),Math.max(Math.abs(v1),Math.abs(v2))));
                    if(peak>stopAbove)return peak;
                }
            }
        }return peak;
    }
    static double samplePeak(Audio a)throws IOException{
        double p=0;float[] x=a.pcm();for(int i=0;i<x.length;i++){if((i&65535)==0)interrupt();if(!Float.isFinite(x[i]))throw new IOException("Non-finite PCM");p=Math.max(p,Math.abs(x[i]));}return p;
    }
}
