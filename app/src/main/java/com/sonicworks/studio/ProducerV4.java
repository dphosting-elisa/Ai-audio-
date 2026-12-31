package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Bounded one-processor search. Strength is relative to the allowed DSP amount, not loudness. */
final class ProducerV4 {
    record Choice(String mode,double fraction,double merit,String evidence){
        boolean active(){return !mode.isEmpty();}
        String describe(){return active()?String.format(Locale.US,"%s at %.0f%% of allowed processing; normalized benefit %.3f. %s",mode,fraction*100,merit,evidence):"Preservation: no verified processor.";
        }
    }
    record Stats(double[] bass,double[] low,double[] high,double[] presence,double[] rms,double[] side,double[] lowSide,double[] mid){}
    record Context(int[] starts,int length,Stats baseline,boolean[] valid,boolean[] lowEvents,boolean[] highEvents,boolean[] bassWeak){}
    record Screen(Choice selected,Context context,String report){}
    record Check(double benefit,double background,boolean eligible,String description){}
    static final double[] STRENGTHS={.4,.7,1};
    static final int MAX_CANDIDATES=4;
    static Stats measure(Audio a,int[] starts,int length)throws IOException{
        int rate=a.rate(),ch=a.channels(),block=Math.max(1,rate/10),per=Math.max(0,(length-rate*3/5)/block),n=starts.length*per;
        double[] b=new double[n],l=new double[n],h=new double[n],p=new double[n],r=new double[n],s=new double[n],ls=new double[n],m=new double[n];int j=0;
        for(int start:starts){
            Biquad[][] f=new Biquad[ch][4];
            for(int c=0;c<ch;c++){f[c][0]=ProcessorTrials.band(rate,95,.8);f[c][1]=ProcessorTrials.band(rate,330,.75);f[c][2]=ProcessorTrials.band(rate,Math.min(6800,rate*.39),1.5);f[c][3]=ProcessorTrials.band(rate,2400,.85);}
            Biquad sideHi=QualityIntelligence.highpass(rate,700),sideLo=QualityIntelligence.lowpass(rate,130),midHi=QualityIntelligence.highpass(rate,700);
            double[] sums=new double[8];int used=0;
            for(int i=0;i<length;i++){
                if((i&16383)==0)interrupt();int k=(start+i)*ch;
                double x=a.pcm()[k],y=ch==2?a.pcm()[k+1]:x,mid=(x+y)*.5,side=(x-y)*.5;
                double sh=sideHi.tick(side),sl=sideLo.tick(side),mh=midHi.tick(mid);
                boolean take=i>=rate*3/5&&used<per;
                for(int c=0;c<ch;c++){double v=a.pcm()[k+c];for(int z=0;z<4;z++){double u=f[c][z].tick(v);if(take)sums[z]+=u*u/ch;}if(take)sums[4]+=v*v/ch;}
                if(!take)continue;
                sums[5]+=sh*sh;sums[6]+=sl*sl;sums[7]+=mh*mh;
                if((i-rate*3/5+1)%block==0){double den=Math.max(1e-20,sums[4]);b[j]=sums[0]/den;l[j]=sums[1]/den;h[j]=sums[2]/den;p[j]=sums[3]/den;r[j]=sums[4]/block;s[j]=sums[5]/den;ls[j]=sums[6]/den;m[j]=sums[7]/den;j++;used++;Arrays.fill(sums,0);}
            }
        }
        return new Stats(b,l,h,p,r,s,ls,m);
    }
    // Same sample positions, warm-up, arithmetic and filter coefficients as measure(), only the two required bands.
    static Stats measureTonal(Audio a,int[] starts,int length)throws IOException{
        int rate=a.rate(),ch=a.channels(),block=Math.max(1,rate/10),warm=rate*3/5,per=Math.max(0,(length-warm)/block),n=starts.length*per;
        double[] low=new double[n],presence=new double[n],zero=new double[n];int j=0;
        for(int start:starts){Biquad[][] f=new Biquad[ch][2];for(int c=0;c<ch;c++){f[c][0]=ProcessorTrials.band(rate,330,.75);f[c][1]=ProcessorTrials.band(rate,2400,.85);}
            double l=0,p=0,r=0;int used=0;
            for(int i=0;i<length;i++){if((i&16383)==0)interrupt();boolean take=i>=warm&&used<per;for(int c=0;c<ch;c++){double x=a.pcm()[(start+i)*ch+c],y=f[c][0].tick(x),z=f[c][1].tick(x);if(take){l+=y*y/ch;p+=z*z/ch;r+=x*x/ch;}}
                if(take&&(i-warm+1)%block==0){low[j]=l/Math.max(1e-20,r);presence[j]=p/Math.max(1e-20,r);j++;used++;l=p=r=0;}
            }
        }return new Stats(zero,low,zero,presence,zero,zero,zero,zero);
    }
    static Context context(Audio a)throws IOException{
        int rate=a.rate(),length=Math.min(a.frames(),rate*4),count=Math.min(6,Math.max(1,a.frames()/length));int[] starts=new int[count];
        for(int i=0;i<count;i++)starts[i]=count==1?0:(int)((long)i*(a.frames()-length)/(count-1));
        Stats s=measure(a,starts,length);int n=s.rms().length;boolean[] valid=new boolean[n],low=new boolean[n],high=new boolean[n],weak=new boolean[n];
        double max=0;for(double x:s.rms())max=Math.max(max,x);
        double[] l=new double[n],h=new double[n];int used=0;
        for(int i=0;i<n;i++)if(s.rms()[i]>Math.max(1e-8,max*.003)){valid[i]=true;l[used]=s.bass()[i];h[used++]=s.high()[i];}
        double lowThreshold=Math.max(.05,QualityIntelligence.percentile(l,used,.5)*2),highThreshold=Math.max(.045,QualityIntelligence.percentile(h,used,.5)*2);
        for(int i=0;i<n;i++)if(valid[i]){low[i]=s.bass()[i]>=lowThreshold;high[i]=s.high()[i]>=highThreshold;weak[i]=s.bass()[i]>=.015&&s.bass()[i]<.085;}
        return new Context(starts,length,s,valid,low,high,weak);
    }
    static void apply(Audio a,String mode,double amount,double corr)throws IOException{
        if(MixPolish.enabled(mode))MixPolish.apply(a,mode,amount,corr);
        else if(DetailDynamics.enabled(mode))DetailDynamics.apply(a,mode,amount);
    }
    static Stats trial(Audio source,Context c,String mode,double amount,double corr)throws IOException{
        int ch=source.channels(),per=c.baseline().rms().length/c.starts().length,n=per*c.starts().length;
        double[][] all=new double[8][n];float[] pcm=new float[c.length()*ch];Audio clip=new Audio(pcm,source.rate(),ch);
        int pos=0;for(int start:c.starts()){interrupt();System.arraycopy(source.pcm(),start*ch,pcm,0,pcm.length);apply(clip,mode,amount,corr);Stats t=measure(clip,new int[]{0},c.length());double[][] ar={t.bass(),t.low(),t.high(),t.presence(),t.rms(),t.side(),t.lowSide(),t.mid()};for(int k=0;k<8;k++)System.arraycopy(ar[k],0,all[k],pos,per);pos+=per;}
        return new Stats(all[0],all[1],all[2],all[3],all[4],all[5],all[6],all[7]);
    }
    static double d(double a,double b){return 10*Math.log10(Math.max(1e-9,a)/Math.max(1e-9,b));}
    static Check evaluate(Context c,Stats out,String mode){
        return evaluateAnchored(c,out,mode,c.baseline());
    }
    static Check evaluateAnchored(Context c,Stats out,String mode,Stats anchor){
        Stats s=c.baseline();double benefit=0,bg=0,lowSide=0;int n=0,other=0,stereoN=0;
        for(int i=0;i<c.valid().length;i++)if(c.valid()[i]){
            double v=0;boolean target=true;
            switch(mode){
                case "Dynamic Presence" -> {v=d(out.presence()[i]/Math.max(1e-9,out.low()[i]),s.presence()[i]/Math.max(1e-9,s.low()[i]));target=anchor.low()[i]>.02&&anchor.presence()[i]>.005;}
                case "Harshness Control","Intelligent De-Esser" -> {v=d(s.high()[i],out.high()[i]);target=c.highEvents()[i];}
                case "Dynamic Bass" -> {v=d(out.bass()[i],s.bass()[i]);target=c.bassWeak()[i];}
                case "Multiband Control" -> {boolean lo=c.lowEvents()[i],hi=c.highEvents()[i];v=lo&&hi?(d(s.bass()[i],out.bass()[i])+d(s.high()[i],out.high()[i]))*.5:lo?d(s.low()[i],out.low()[i]):hi?d(s.high()[i],out.high()[i]):(Math.abs(d(s.low()[i],out.low()[i]))+Math.abs(d(s.high()[i],out.high()[i])))*.5;target=lo||hi;}
                case "Stereo Precision" -> {v=d(out.side()[i]/Math.max(1e-9,out.mid()[i]),s.side()[i]/Math.max(1e-9,s.mid()[i]));target=anchor.side()[i]>.0005&&anchor.mid()[i]>.005;if(anchor.lowSide()[i]>.0001){lowSide+=d(out.lowSide()[i],s.lowSide()[i]);stereoN++;}}
                default -> {return new Check(0,0,false,"Unknown trial.");}
            }
            if(target){benefit+=v;n++;}else{bg+=Math.abs(v);other++;}
        }
        benefit/=Math.max(1,n);bg/=Math.max(1,other);lowSide/=Math.max(1,stereoN);
        double threshold=mode.equals("Dynamic Presence")?.10:mode.equals("Stereo Precision")?.12:.15;
        boolean eventMode=mode.equals("Intelligent De-Esser")||mode.equals("Harshness Control")||mode.equals("Multiband Control")||mode.equals("Dynamic Bass");
        boolean eligible=n>=5&&benefit>=threshold&&(!eventMode||(other>=5&&bg<=.20&&benefit-bg>=.12))&&(!mode.equals("Stereo Precision")||lowSide<=.10);
        return new Check(benefit,bg,eligible,String.format(Locale.US,"target %+.3f dB (%d blocks), other-block absolute change %.3f dB (%d blocks)%s",benefit,n,bg,other,mode.equals("Stereo Precision")?String.format(Locale.US,", low-side change %+.3f dB",lowSide):""));
    }
    record Qualified(Choice choice,Stats stats){}
    static Screen screen(Audio source,ProducerPro.Plan proposed,QualityIntelligence.Signature signature,double strength,double corr)throws IOException{
        return screen(source,proposed,signature,strength,corr,null);
    }
    static Screen screen(Audio source,ProducerPro.Plan proposed,QualityIntelligence.Signature signature,double strength,double corr,List<Qualified> qualified)throws IOException{
        Choice none=new Choice("",0,0,"");
        if(source.rate()<16000||source.frames()<source.rate()*4L||strength<=0||!signature.broadband())return new Screen(none,null,"v4 screening skipped: insufficient broadband evidence or duration.");
        Context c=context(source);LinkedHashSet<String> modes=new LinkedHashSet<>();
        if(proposed!=null){if(!proposed.mix().isEmpty())modes.add(proposed.mix());if(!proposed.detail().isEmpty())modes.add(proposed.detail());}
        int active=0,weak=0,events=0;for(int i=0;i<c.valid().length;i++)if(c.valid()[i]){active++;if(c.bassWeak()[i])weak++;if(c.lowEvents()[i]||c.highEvents()[i])events++;}
        if(active>=20&&weak>=active*.20&&weak<=active*.85)modes.add("Dynamic Bass");
        if(source.channels()==2&&corr>.86)modes.add("Stereo Precision");
        if(events>=5&&events<=active*.4&&(signature.lowEvent()>5||signature.highEvent()>5.5))modes.add("Multiband Control");
        StringBuilder report=new StringBuilder("v4 strength search: "+c.starts().length+" distributed excerpts; 100 ms paired source masks; smallest passing strength (40 / 70 / 100% of allowed amount). Single processor selected.\n");Choice best=none;int tried=0;
        for(String mode:modes){if(tried++>=MAX_CANDIDATES)break;for(double fraction:STRENGTHS){
            double amount=strength*.65*fraction;Stats out=trial(source,c,mode,amount,corr);Check check=evaluate(c,out,mode);
            report.append(String.format(Locale.US,"%s %.0f%%: %s • %s\n",mode,fraction*100,check.description(),check.eligible()?"eligible":"rejected"));
            if(check.eligible()){double threshold=mode.equals("Dynamic Presence")?.10:mode.equals("Stereo Precision")?.12:.15;double merit=Math.min(3,check.benefit()/threshold)-.25*fraction;
                Choice choice=new Choice(mode,fraction,merit,check.description());if(qualified!=null)qualified.add(new Qualified(choice,out));if(merit>best.merit())best=choice;break;}
        }}
        report.append("v4 shortlisted: ").append(best.describe());return new Screen(best,c,report.toString());
    }
}
