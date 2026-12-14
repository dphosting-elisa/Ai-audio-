package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Within-track, sustained low-mid excess trial; not a reference curve or psychoacoustic model. */
final class TonalCorrection {
    record Measure(double[] low,double[] presence,double[] lower,double[] upper,double[] energy){}
    record Plan(Measure source,boolean[] eligible,boolean[] target,int hits,int controls,double median,double threshold,double maxCut,String reason){
        boolean active(){return hits>=4&&controls>=8&&maxCut>0;}
        String describe(){return String.format(Locale.US,"Low-mid contrast: %d target / %d comparison half-second blocks; median %.2f dB; threshold %.2f dB; maximum cut %.2f dB. %s",hits,controls,median,threshold,maxCut,reason);}
    }
    static Measure measure(Audio a)throws IOException{return measure(a,true);}
    static Measure measureForVerification(Audio a)throws IOException{return measure(a,false);}
    private static Measure measure(Audio a,boolean shoulders)throws IOException{
        int rate=a.rate(),ch=a.channels(),block=Math.max(1,rate/2),n=a.frames()/block;
        double[] l=new double[n],p=new double[n],lo=new double[n],hi=new double[n],e=new double[n];
        Biquad[][] f=new Biquad[ch][4];for(int c=0;c<ch;c++){f[c][0]=SectionIntelligence.band(rate,330,.75);f[c][1]=SectionIntelligence.band(rate,2400,.85);if(shoulders){f[c][2]=SectionIntelligence.band(rate,210,1.3);f[c][3]=SectionIntelligence.band(rate,520,1.3);}}
        for(int b=0;b<n;b++){interrupt();double a0=0,a1=0,a2=0,a3=0,total=0;for(int i=b*block;i<(b+1)*block;i++)for(int c=0;c<ch;c++){double x=a.pcm()[i*ch+c];double v=f[c][0].tick(x),w=f[c][1].tick(x),y=shoulders?f[c][2].tick(x):0,z=shoulders?f[c][3].tick(x):0;a0+=v*v;a1+=w*w;a2+=y*y;a3+=z*z;total+=x*x;}double den=Math.max(1e-20,total);l[b]=a0/den;p[b]=a1/den;lo[b]=a2/den;hi[b]=a3/den;e[b]=total/(block*ch);}
        return new Measure(l,p,lo,hi,e);
    }
    static Plan plan(Measure m,double strength,boolean strict){
        int n=m.energy().length;boolean[] eligible=new boolean[n],raw=new boolean[n],target=new boolean[n];double[] ratios=new double[n],lows=new double[n];double max=0;for(double e:m.energy())max=Math.max(max,e);
        int used=0;for(int b=0;b<n;b++)if(m.energy()[b]>Math.max(1e-8,max*.003)&&m.presence()[b]>.005&&m.lower()[b]>.012&&m.upper()[b]>.012){eligible[b]=true;ratios[used]=ExpansionEvidence.ratio(m.low()[b],m.presence()[b]);lows[used++]=m.low()[b];}
        double median=QualityIntelligence.percentile(ratios,used,.5),lowMedian=QualityIntelligence.percentile(lows,used,.5),threshold=Math.max(8,median+(strict?3.5:3));
        int hits=0;for(int b=0;b<n;b++)raw[b]=eligible[b]&&m.low()[b]>Math.max(.08,lowMedian*1.35)&&ExpansionEvidence.ratio(m.low()[b],m.presence()[b])>=threshold;
        for(int b=0;b<n;b++)if(raw[b]&&((b>0&&raw[b-1])||(b+1<n&&raw[b+1]))){target[b]=true;hits++;}
        int controls=used-hits;boolean pass=used>=20&&hits>=4&&controls>=8&&hits<=used*.40&&strength>0;
        return new Plan(m,eligible,target,hits,controls,median,threshold,pass?Math.min(strict?.65:.85,1.3*strength):0,pass?"Sustained relative excess with comparison regions; audition required.":"Insufficient within-track contrast or comparison regions; broad warmth not corrected.");
    }
    static Plan lower(Plan p,double fraction){return new Plan(p.source(),p.eligible(),p.target(),p.hits(),p.controls(),p.median(),p.threshold(),p.maxCut()*clamp(fraction,0,1),"Reduced-strength retry on identical frozen targets.");}
    static String apply(Audio a,Plan p)throws IOException{
        if(!p.active())return p.describe();int ch=a.channels(),rate=a.rate(),block=Math.max(1,rate/2);Biquad[] f=new Biquad[ch];for(int c=0;c<ch;c++)f[c]=SectionIntelligence.band(rate,330,.75);
        double gain=0,goal=0,attack=1-Math.exp(-1.0/(rate*.12)),release=1-Math.exp(-1.0/(rate*.18));
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();if(i%block==0){int b=i/block;goal=b<p.target().length&&p.target()[b]?amp(-p.maxCut())-1:0;}gain+=(goal<gain?attack:release)*(goal-gain);for(int c=0;c<ch;c++){int j=i*ch+c;double x=a.pcm()[j];a.pcm()[j]=(float)(x+gain*f[c].tick(x));}}
        return p.describe();
    }
    static ExpansionEvidence.Check verify(Plan p,Measure out,boolean strict){
        double target=0,other=0,presenceLoss=0,lowReduction=0;int n=0,m=0;var src=p.source();
        for(int i=0;i<p.eligible().length;i++)if(p.eligible()[i]){
            double d=ExpansionEvidence.ratio(src.low()[i],src.presence()[i])-ExpansionEvidence.ratio(out.low()[i],out.presence()[i]);
            if(p.target()[i]){target+=d;n++;lowReduction+=ExpansionEvidence.ratio(src.low()[i],out.low()[i]);presenceLoss+=Math.max(0,ExpansionEvidence.ratio(src.presence()[i],out.presence()[i]));}
            else{other+=Math.abs(d);m++;}
        }
        target/=Math.max(1,n);other/=Math.max(1,m);lowReduction/=Math.max(1,n);presenceLoss/=Math.max(1,n);
        boolean pass=p.active()&&n>=4&&m>=8&&target>=(strict?.20:.15)&&lowReduction>=.12&&presenceLoss<=.12&&other<=(strict?.12:.18)&&target-other>=.12;
        return new ExpansionEvidence.Check(pass,String.format(Locale.US,"Fixed low-mid contrast reduction %.3f dB (%d); other-region change %.3f dB (%d); target low-mid share reduction %.3f dB; presence share loss %.3f dB. Relative energy, not perceptual masking.",target,n,other,m,lowReduction,presenceLoss));
    }
}
