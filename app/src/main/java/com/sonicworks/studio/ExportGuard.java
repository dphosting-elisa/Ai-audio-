package com.sonicworks.studio;
import java.io.IOException;
import static com.sonicworks.studio.AudioEngine.*;
/** Independent 4x 32-tap Blackman-windowed sinc peak estimate. Not a certified meter. */
final class ExportGuard {
    private static final int TAPS=32,LEFT=15;
    private static final double[][] K=new double[3][TAPS];
    private static final double BOUND;
    static {
        double bound=0;
        for(int p=0;p<3;p++){double sum=0,abs=0,frac=(p+1)*.25;
            for(int t=0;t<TAPS;t++){double x=t-LEFT-frac,w=.42+.5*Math.cos(Math.PI*x/16)+.08*Math.cos(2*Math.PI*x/16);K[p][t]=Math.sin(Math.PI*x)/(Math.PI*x)*w;sum+=K[p][t];}
            for(int t=0;t<TAPS;t++){K[p][t]/=sum;abs+=Math.abs(K[p][t]);}bound=Math.max(bound,abs);}
        BOUND=bound;
    }
    static double peak(Audio a)throws IOException{
        int ch=a.channels(),frames=a.frames();float[] x=a.pcm();double peak=0;
        for(int i=0;i<x.length;i++){if((i&65535)==0)interrupt();if(!Float.isFinite(x[i]))throw new IOException("Non-finite PCM");peak=Math.max(peak,Math.abs(x[i]));}
        for(int base=0;base<frames;base+=256){
            if((base&16383)==0)interrupt();int end=Math.min(frames,base+256);double local=0;
            for(int j=Math.max(0,base-LEFT)*ch;j<Math.min(frames,end+TAPS-LEFT)*ch;j++)local=Math.max(local,Math.abs(x[j]));
            if(local*BOUND<=peak)continue;
            for(int i=base;i<end;i++)for(int c=0;c<ch;c++){
                double v0=0,v1=0,v2=0;int from=Math.max(0,LEFT-i),to=Math.min(TAPS,frames-i+LEFT),j=(i+from-LEFT)*ch+c;
                for(int t=from;t<to;t++,j+=ch){double v=x[j];v0+=v*K[0][t];v1+=v*K[1][t];v2+=v*K[2][t];}
                peak=Math.max(peak,Math.max(Math.abs(v0),Math.max(Math.abs(v1),Math.abs(v2))));
            }
        }return db(peak);
    }
    static double verify(Audio a,double ceiling)throws IOException{
        double p=peak(a);
        // Keep 0.01 dB allowance for meter rounding, never silently change the master.
        if(p>ceiling+.01)throw new IOException(String.format(java.util.Locale.US,"Independent peak %.3f dBTP exceeds %.2f ceiling; lower the render ceiling and retry.",p,ceiling));
        return p;
    }
}
