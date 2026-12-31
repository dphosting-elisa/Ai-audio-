package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Isolated one/two-sample impulses only. Rejects dense or ambiguous transient clusters. */
final class MicroRepair {
    record Outcome(int candidates,int repaired,boolean refused){
        String describe(){return String.format(Locale.US,"Micro-impulse repair: %d candidate channel events, %d repaired%s. Isolated short spikes only; audition attacks.",candidates,repaired,refused?" (density guard refused)":"");}
    }
    static int length(float[] x,int i,int ch,double threshold){
        double p=x[i-ch],q=x[i-2*ch],r=x[i+ch],s=x[i+2*ch];
        double base=Math.abs(p-q)+Math.abs(r-s)+Math.abs(r-p);
        if(Math.abs(x[i]-(p+r)*.5)>Math.max(threshold,8*base+.008))return 1;
        double t=x[i+3*ch],base2=Math.abs(p-q)+Math.abs(s-t)+Math.abs(s-p);
        if(Math.abs(x[i]-p)>Math.max(threshold,8*base2+.008)&&Math.abs(r-s)>Math.max(threshold,8*base2+.008)&&Math.signum(x[i]-p)==Math.signum(r-s))return 2;
        return 0;
    }
    static int count(Audio a)throws IOException{
        int ch=a.channels(),n=0;float[] x=a.pcm();for(int c=0;c<ch;c++)for(int i=2*ch+c;i<x.length-3*ch;i+=ch){if((i/ch&16383)==0)interrupt();int len=length(x,i,ch,.045);if(len>0){n++;i+=(len+2)*ch;}}return n;
    }
    static Outcome apply(Audio a,double strength)throws IOException{
        int candidates=count(a),ch=a.channels(),repaired=0;float[] x=a.pcm();
        if(strength<=0||candidates>Math.max(5,a.seconds()*ch*6))return new Outcome(candidates,0,candidates>0);
        for(int c=0;c<ch;c++)for(int i=2*ch+c;i<x.length-3*ch;i+=ch){if((i/ch&16383)==0)interrupt();int len=length(x,i,ch,.045);if(len==0)continue;double p=x[i-ch],q=x[i+len*ch];for(int k=0;k<len;k++)x[i+k*ch]=(float)(x[i+k*ch]+strength*(p+(q-p)*(k+1)/(len+1)-x[i+k*ch]));repaired++;i+=(len+2)*ch;}
        return new Outcome(candidates,repaired,false);
    }
}
