package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;
/** Explicit audition-only persistent narrow-band whistle attenuation. */
final class WhistleRepair {
    record Outcome(double frequency,double persistence,double maximum,boolean applied){
        String describe(){return applied?String.format(Locale.US,"Whistle repair: %.1f Hz stationary line; %.0f%% window support; %.2f dB maximum notch attenuation. May affect sustained musical tones; audition against source.",frequency,persistence*100,maximum):"Whistle repair: no sufficiently persistent narrow line found; unchanged apart from requested edits/peak guard.";}
    }
    static Outcome apply(Audio a,double strength)throws IOException{
        int rate=a.rate(),ch=a.channels(),frames=a.frames(),n=8192;
        if(rate<16000||frames<rate*4L||strength<=0)return new Outcome(0,0,0,false);
        while(n<rate/6&&n<32768)n<<=1;
        int count=Math.min(48,Math.max(1,frames/n)),lo=(int)Math.ceil(1000.0*n/rate),hi=Math.min(n/2-12,(int)(Math.min(10000,rate*.42)*n/rate));
        int[] votes=new int[n/2+1];double[] peakSum=new double[votes.length],re=new double[n],im=new double[n],power=new double[votes.length],win=new double[n];int used=0;
        for(int i=0;i<n;i++)win[i]=.5-.5*Math.cos(2*Math.PI*i/(n-1));
        for(int w=0;w<count;w++){
            interrupt();int start=(int)((long)w*(frames-n)/Math.max(1,count-1));java.util.Arrays.fill(power,0);
            for(int c=0;c<ch;c++){java.util.Arrays.fill(im,0);for(int i=0;i<n;i++)re[i]=a.pcm()[(start+i)*ch+c]*win[i];StudioDiagnostics.fft(re,im);for(int k=0;k<power.length;k++)power[k]+=re[k]*re[k]+im[k]*im[k];}
            double total=0;for(int k=1;k<power.length;k++)total+=power[k];if(total<1e-8)continue;used++;
            for(int k=Math.max(12,lo);k<=hi;k++){
                if(power[k]<power[k-1]||power[k]<power[k+1])continue;
                double line=power[k-1]+power[k]+power[k+1],left=0,right=0;for(int j=4;j<=10;j++){left+=power[k-j];right+=power[k+j];}
                // Compare mean energy per bin: three line bins versus seven bins in each flank.
                // Require at least 12 dB (16:1) contrast against the stronger flank.
                double contrast=(line/3)/Math.max(1e-20,Math.max(left,right)/7);
                if(line<total*.0002||line>total*.06||Math.min(left,right)<total*.0000003||contrast<16)continue;
                double a0=Math.log(Math.max(1e-20,power[k-1])),a1=Math.log(Math.max(1e-20,power[k])),a2=Math.log(Math.max(1e-20,power[k+1])),den=a0-2*a1+a2;
                double delta=Math.abs(den)>1e-12?clamp(.5*(a0-a2)/den,-.5,.5):0;votes[k]++;peakSum[k]+=k+delta;
            }
        }
        int best=0;for(int k=lo;k<=hi;k++)if(votes[k]>votes[best])best=k;
        if(used<8||votes[best]<.85*used)return new Outcome(0,used==0?0:votes[best]/(double)used,0,false);
        double freq=peakSum[best]/votes[best]*rate/n,w=2*Math.PI*freq/rate,al=Math.sin(w)/(2*100),co=Math.cos(w),mix=.32*clamp(strength,0,1);
        Biquad[] f=new Biquad[ch];for(int c=0;c<ch;c++)f[c]=new Biquad(1,-2*co,1,1+al,-2*co,1-al);
        for(int i=0;i<frames;i++){if((i&16383)==0)interrupt();for(int c=0;c<ch;c++){int j=i*ch+c;double x=a.pcm()[j];a.pcm()[j]=(float)(x+(f[c].tick(x)-x)*mix);}}
        return new Outcome(freq,votes[best]/(double)used,-db(1-mix),true);
    }
}
