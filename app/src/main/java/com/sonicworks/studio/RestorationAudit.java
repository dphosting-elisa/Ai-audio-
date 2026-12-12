package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Bounded, advisory original-source inspection. No modification or automatic repair. */
final class RestorationAudit {
    record Reading(int windows,int usable,int humHz,double support,double subShare,double quietest,int plateauRuns){
        String describe(Metrics m){return String.format(Locale.US,"Source restoration advisory (%d distributed 1 s windows, %d active): harmonic line candidate %s (%.0f%% support); sub-12 Hz filtered share %.3f%%; quietest sampled RMS %.2f dBFS; near-peak flat-run candidates %d; source near-full-scale samples %d. Not proof of hum, noise or clipping. No automatic repair; use explicit restoration and audition.",windows,usable,humHz==0?"none":humHz+" Hz",support*100,subShare*100,quietest,plateauRuns,m.clips());}
    }
    static String tonalProfile(CorrectionAssessment.Tonal t,QualityIntelligence.Signature s){
        double share=t.count()==0?0:t.hits()/(double)t.count();
        String label=t.count()<20?"insufficient samples":share>=.85&&t.median()>8?"persistent low-mid-dominant profile":share>=.35?"frequent low-mid dominance":"limited measured low-mid dominance";
        return String.format(Locale.US,"Global tonal advisory: %s (%.1f%% sampled eligible blocks; median %.2f dB, p90 %.2f dB); broadband spectral support %s. No global EQ target inferred from the mix.",label,share*100,t.median(),t.p90(),s.broadband()?"present":"limited");
    }
    static String inspect(Audio a,int start,int end,Metrics m)throws IOException{return measure(a,start,end,m).describe(m);}
    static Reading measure(Audio a,int start,int end,Metrics m)throws IOException{
        int rate=a.rate(),ch=a.channels(),frames=end-start,n=rate,count=Math.min(12,frames/n);
        if(count<2)return new Reading(0,0,0,0,0,-300,0);
        double[] win=new double[n];for(int i=0;i<n;i++)win[i]=.5-.5*Math.cos(2*Math.PI*i/(n-1));
        int[] votes=new int[2];int usable=0,plateaus=0;double sub=0,total=0,quiet=Double.POSITIVE_INFINITY,peak=amp(m.samplePeak());
        for(int w=0;w<count;w++){
            interrupt();int pos=start+(int)((long)w*(frames-n)/(count-1));double energy=0,raw=0;
            Biquad[] lp=new Biquad[ch],hp=new Biquad[ch];for(int c=0;c<ch;c++){lp[c]=QualityIntelligence.lowpass(rate,12);hp[c]=QualityIntelligence.highpass(rate,2);}
            for(int c=0;c<ch;c++){int run=0;float last=0;for(int i=0;i<n;i++){float x=a.pcm()[(pos+i)*ch+c];double y=x*win[i];energy+=y*y;raw+=(double)x*x;double z=hp[c].tick(x),l=lp[c].tick(z);if(i>=n/2){sub+=l*l;total+=z*z;}
                    if(peak>.1&&Math.abs(x)>=peak*.985&&i>0&&Math.abs(x-last)<1e-6){run++;if(run==3)plateaus++;}else run=0;last=x;
            }}
            quiet=Math.min(quiet,db(Math.sqrt(raw/(n*(double)ch))));
            if(energy/n/ch<1e-9)continue;usable++;
            for(int z=0;z<2;z++){int hz=z==0?50:60;boolean fundamental=false;int harmonics=0;
                for(int h=1;h<=3;h++){int f=hz*h;double line=line(a,pos,win,f),left=line(a,pos,win,f-5),right=line(a,pos,win,f+5);boolean narrow=line>Math.max(1e-20,Math.max(left,right))*25&&line/(energy*n)>(h==1?.0005:.00008);if(h==1)fundamental=narrow;else if(narrow)harmonics++;}
                if(fundamental&&harmonics>=1)votes[z]++;
            }
        }
        int best=votes[0]>=votes[1]?0:1;double support=votes[best]/(double)Math.max(1,usable);
        int hum=usable>=6&&support>=.83&&votes[1-best]<votes[best]*.5?(best==0?50:60):0;
        return new Reading(count,usable,hum,support,sub/Math.max(1e-20,total),quiet,plateaus);
    }
    private static double line(Audio a,int start,double[] win,int hz){
        double co=2*Math.cos(2*Math.PI*hz/a.rate()),power=0;int ch=a.channels();
        for(int c=0;c<ch;c++){double s1=0,s2=0;for(int i=0;i<win.length;i++){double s=a.pcm()[(start+i)*ch+c]*win[i]+co*s1-s2;s2=s1;s1=s;}power+=Math.max(0,s1*s1+s2*s2-co*s1*s2);}
        return power;
    }
}
