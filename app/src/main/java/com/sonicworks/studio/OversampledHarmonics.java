package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** 4x oversampled band-limited nonlinear residual, not full-scale saturation. */
final class OversampledHarmonics {
    record Outcome(double residualDb,double maxChange,boolean applied){
        String describe(){return String.format(Locale.US,"4x residual synthesis, low-pass before decimation; residual RMS %.2f dB relative to dry signal; max sample change %.5f.",residualDb,maxChange);}
    }
    static double cubic(double a,double b,double c,double d,double t){return b+.5*t*(c-a+t*(2*a-5*b+4*c-d+t*(3*(b-c)+d-a)));}
    static Outcome apply(Audio a,double strength)throws IOException{
        if(strength<=0||a.rate()<16000||a.frames()<4)return new Outcome(-300,0,false);
        int rate=a.rate(),ch=a.channels();double dry=0,wet=0,max=0;
        Biquad[] input=new Biquad[ch],lp1=new Biquad[ch],lp2=new Biquad[ch];double[][] hist=new double[ch][4];
        for(int c=0;c<ch;c++){input[c]=ProcessorTrials.band(rate,900,.65);lp1[c]=QualityIntelligence.lowpass(rate*4,rate*.30);lp2[c]=QualityIntelligence.lowpass(rate*4,rate*.30);}
        // Delayed causal interpolation of the band component; only the tiny residual is added.
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();for(int c=0;c<ch;c++){
            int j=i*ch+c;double x=a.pcm()[j],v=input[c].tick(x);double[] h=hist[c];h[0]=h[1];h[1]=h[2];h[2]=h[3];h[3]=v;double res=0;
            for(int q=0;q<4;q++){double z=cubic(h[0],h[1],h[2],h[3],q*.25);double residual=z/(1+4*z*z)-z;res=lp2[c].tick(lp1[c].tick(residual));}
            double delta=.035*clamp(strength,0,1)*res;a.pcm()[j]=(float)(x+delta);dry+=x*x;wet+=delta*delta;max=Math.max(max,Math.abs(delta));
        }}
        return new Outcome(db(Math.sqrt(wet/Math.max(1e-20,dry))),max,wet>1e-20);
    }
}
