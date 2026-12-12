package com.sonicworks.studio;
import java.io.IOException;
import static com.sonicworks.studio.AudioEngine.*;
/** Independent 4x 32-tap Blackman-windowed sinc peak estimate. Not a certified meter. */
final class ExportGuard {
    private static final int TAPS=32,LEFT=15;
    private static final double[][] K=new double[3][TAPS];
    private static final PeakSearch.Kernel KERNEL;
    static {
        double bound=0;
        for(int p=0;p<3;p++){double sum=0,abs=0,frac=(p+1)*.25;
            for(int t=0;t<TAPS;t++){double x=t-LEFT-frac,w=.42+.5*Math.cos(Math.PI*x/16)+.08*Math.cos(2*Math.PI*x/16);K[p][t]=Math.sin(Math.PI*x)/(Math.PI*x)*w;sum+=K[p][t];}
            for(int t=0;t<TAPS;t++){K[p][t]/=sum;abs+=Math.abs(K[p][t]);}bound=Math.max(bound,abs);}
        KERNEL=new PeakSearch.Kernel(K,LEFT);
    }
    static double peak(Audio a)throws IOException{
        double sample=PeakSearch.samplePeak(a);
        return db(PeakSearch.search(a,KERNEL,sample,Double.POSITIVE_INFINITY));
    }
    // Ceiling-only proof: all finite samples and all interpolated values must be within the limit.
    static boolean within(Audio a,double ceiling)throws IOException{
        double limit=amp(ceiling);
        if(PeakSearch.samplePeak(a)>limit)return false;
        return PeakSearch.search(a,KERNEL,limit,limit)<=limit;
    }
    static double verify(Audio a,double ceiling)throws IOException{
        double p=peak(a);
        // Keep 0.01 dB allowance for meter rounding, never silently change the master.
        if(p>ceiling+.01)throw new IOException(String.format(java.util.Locale.US,"Independent peak %.3f dBTP exceeds %.2f ceiling; lower the render ceiling and retry.",p,ceiling));
        return p;
    }
}
