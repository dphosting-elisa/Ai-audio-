package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Explicit conservative multi-stage restoration. Evidence is not proof of unwanted sound. */
final class Restoration {
    record Plan(int humHz,double persistence,double rumbleShare,boolean rumble){
        boolean active(){return humHz!=0||rumble;}
        String describe(){return String.format(Locale.US,"Restoration evidence: hum candidate %s (%.0f%% sampled-window support); sub-12 Hz low-pass energy %.2f%%; rumble %s. Neither proxy proves unwanted sound.",humHz==0?"none":humHz+" Hz",persistence*100,rumbleShare*100,rumble?"eligible":"not eligible");}
    }
    static boolean enabled(String mode){return mode.equals("Smart Restore")||mode.equals("Restore & Master");}
    static Plan assess(Audio a)throws IOException{
        int rate=a.rate(),ch=a.channels(),frames=a.frames();
        if(frames<rate*4L)return new Plan(0,0,0,false);
        Subsonic subsonic=subsonic(a);
        double share=subsonic.share(),total=subsonic.total();
        int count=Math.min(12,frames/rate),n=rate;
        double[] window=new double[n];
        for(int i=0;i<n;i++)window[i]=.5-.5*Math.cos(2*Math.PI*i/(n-1));
        int[] votes=new int[2];int usable=0;
        for(int k=0;k<count;k++){
            interrupt();int start=(int)((long)k*(frames-n)/(count-1));double energy=0;
            for(int i=0;i<n;i++)for(int c=0;c<ch;c++){double x=a.pcm()[(start+i)*ch+c]*window[i];energy+=x*x;}
            if(energy/n/ch<1e-9)continue;usable++;
            for(int z=0;z<2;z++){
                int hz=z==0?50:60;boolean fundamental=false;int harmonics=0;
                for(int h=1;h<=3;h++){
                    int f=hz*h;double line=line(a,start,window,f),left=line(a,start,window,f-5),right=line(a,start,window,f+5);
                    boolean narrow=line>Math.max(1e-20,Math.max(left,right))*25&&line/(energy*n)> (h==1?.0005:.00008);
                    if(h==1)fundamental=narrow;else if(narrow)harmonics++;
                }
                if(fundamental&&harmonics>=1)votes[z]++;
            }
        }
        int best=votes[0]>=votes[1]?0:1;double persistence=votes[best]/(double)Math.max(1,usable);
        int hum=usable>=6&&persistence>=.83&&votes[1-best]<votes[best]*.5?(best==0?50:60):0;
        return new Plan(hum,persistence,share,share>.025&&total/Math.max(1,frames*ch)>1e-7);
    }
    private record Subsonic(double share,double total){}
    static double rumbleShare(Audio a)throws IOException{return a.frames()<a.rate()*4L?0:subsonic(a).share();}
    private static Subsonic subsonic(Audio a)throws IOException{
        int rate=a.rate(),ch=a.channels(),frames=a.frames();
        // Same filter and accumulator operation order as original assess().
        Biquad[] lp=new Biquad[ch],hp=new Biquad[ch];
        for(int c=0;c<ch;c++){lp[c]=QualityIntelligence.lowpass(rate,12);hp[c]=QualityIntelligence.highpass(rate,2);}
        double sub=0,total=0;
        for(int i=0;i<frames;i++){
            if((i&16383)==0)interrupt();
            for(int c=0;c<ch;c++){double x=hp[c].tick(a.pcm()[i*ch+c]),y=lp[c].tick(x);if(i>=rate){sub+=y*y;total+=x*x;}}
        }
        return new Subsonic(sub/Math.max(1e-20,total),total);
    }
    private static double line(Audio a,int start,double[] win,int hz){
        double w=2*Math.PI*hz/a.rate(),co=2*Math.cos(w),power=0;int ch=a.channels();
        for(int c=0;c<ch;c++){double s1=0,s2=0;for(int i=0;i<win.length;i++){double s=a.pcm()[(start+i)*ch+c]*win[i]+co*s1-s2;s2=s1;s1=s;}power+=Math.max(0,s1*s1+s2*s2-co*s1*s2);}
        return power;
    }
    static String apply(Audio a,Plan p,double strength)throws IOException{
        strength=clamp(strength,0,1);
        if(p.humHz()!=0)StudioDiagnostics.hum(a,p.humHz(),strength*.45);
        if(p.rumble())QualityIntelligence.rumble(a,strength*.55);
        return String.format(Locale.US,"Restoration trial: %s; %s. Noise and click repair remain explicit modes to protect quiet music and attacks.",p.humHz()==0?"hum skipped":p.humHz()+" Hz harmonic notch blend",p.rumble()?"25 Hz high-pass blend":"rumble skipped");
    }
}
