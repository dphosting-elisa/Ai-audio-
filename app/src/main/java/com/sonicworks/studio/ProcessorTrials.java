package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Paired, source-anchored trials on distributed contiguous excerpts. No listening-quality claim. */
final class ProcessorTrials {
    static final int MAX_EXCERPTS=8,SECONDS=4;
    record Stats(double low,double presence,double high,double mid,double side,double[] highRatio,double[] power){}
    record Comparison(double mixBenefit,double eventReduction,double backgroundReduction,int events,int background){
        boolean mixUseful(){return mixBenefit>=.10;}
        boolean deEssUseful(){return events>=3&&background>=5&&eventReduction>=.15&&Math.abs(backgroundReduction)<=.20&&eventReduction-backgroundReduction>=.12;}
        String describe(){return String.format(Locale.US,"mix direction %+.3f dB; event attenuation %+.3f dB (%d blocks); other-block attenuation %+.3f dB (%d blocks)",mixBenefit,eventReduction,events,backgroundReduction,background);}
    }
    record Screening(ProducerPro.Plan selected,int[] starts,int length,Stats baseline,boolean[] events,boolean[] usable,String report){}
    static Biquad band(int rate,double hz,double q){double w=2*Math.PI*hz/rate,al=Math.sin(w)/(2*q),c=Math.cos(w);return new Biquad(al,0,-al,1+al,-2*c,1-al);}
    private static double ratioDb(double x,double y){return 10*Math.log10(Math.max(1e-10,x)/Math.max(1e-10,y));}
    static Stats measure(Audio a,int[] starts,int length)throws IOException{
        int rate=a.rate(),ch=a.channels(),block=Math.max(1,rate/50),per=Math.max(0,(length-rate*3/5)/block);
        double[] ratios=new double[starts.length*per],powers=new double[ratios.length];double l=0,p=0,h=0,m=0,s=0;int pos=0;
        for(int start:starts){
            Biquad low=band(rate,330,.75),presence=band(rate,2400,.85),high=band(rate,Math.min(6800,rate*.39),1.5);
            Biquad side=QualityIntelligence.highpass(rate,700),mid=QualityIntelligence.highpass(rate,700);
            Biquad[] eh=new Biquad[ch];for(int c=0;c<ch;c++)eh[c]=band(rate,Math.min(6800,rate*.39),1.5);
            double bp=0,bh=0;int used=0;
            for(int i=0;i<length;i++){
                if((i&16383)==0)interrupt();int j=(start+i)*ch;double x=a.pcm()[j],y=ch==2?a.pcm()[j+1]:x,mc=(x+y)*.5,sc=(x-y)*.5;
                double lo=low.tick(mc),pr=presence.tick(mc),hi=high.tick(mc),mi=mid.tick(mc),si=side.tick(sc),hp=0,pp=0;
                for(int c=0;c<ch;c++){double v=a.pcm()[j+c],f=eh[c].tick(v);hp+=f*f/ch;pp+=v*v/ch;}
                if(i<rate*3/5||used>=per)continue;
                l+=lo*lo;p+=pr*pr;h+=hi*hi;m+=mi*mi;s+=si*si;bp+=pp;bh+=hp;
                if((i-rate*3/5+1)%block==0){powers[pos]=bp/block;ratios[pos++]=bh/Math.max(1e-20,bp);bp=bh=0;used++;}
            }
        }
        return new Stats(l,p,h,m,s,ratios,powers);
    }
    static Stats measureTrial(Audio source,int[] starts,int length,ProducerPro.Plan plan,double strength,double correlation)throws IOException{
        int ch=source.channels();double low=0,pres=0,high=0,mid=0,side=0;
        int per=Math.max(0,(length-source.rate()*3/5)/Math.max(1,source.rate()/50));double[] ratio=new double[starts.length*per],power=new double[ratio.length];int pos=0;
        float[] samples=new float[length*ch];Audio clip=new Audio(samples,source.rate(),ch);
        for(int start:starts){interrupt();System.arraycopy(source.pcm(),start*ch,samples,0,samples.length);
            if(!plan.mix().isEmpty())MixPolish.apply(clip,plan.mix(),strength*.65,correlation);
            if(!plan.detail().isEmpty())DetailDynamics.apply(clip,plan.detail(),strength*.65);
            Stats t=measure(clip,new int[]{0},length);low+=t.low();pres+=t.presence();high+=t.high();mid+=t.mid();side+=t.side();
            System.arraycopy(t.highRatio(),0,ratio,pos,per);System.arraycopy(t.power(),0,power,pos,per);pos+=per;
        }
        return new Stats(low,pres,high,mid,side,ratio,power);
    }
    static Comparison compare(Stats from,Stats to,String mix,boolean[] events,boolean[] usable){
        double b=switch(mix){
            case "Dynamic Presence"->ratioDb(to.presence()/Math.max(1e-20,to.low()),from.presence()/Math.max(1e-20,from.low()));
            case "Harshness Control"->ratioDb(from.high()/Math.max(1e-20,from.presence()),to.high()/Math.max(1e-20,to.presence()));
            case "Stereo Precision"->from.side()>from.mid()*.001?ratioDb(to.side()/Math.max(1e-20,to.mid()),from.side()/Math.max(1e-20,from.mid())):0;
            default->0;
        };
        double e=0,bg=0;int ne=0,nb=0;
        for(int i=0;i<events.length;i++)if(usable[i]){
            double d=ratioDb(from.highRatio()[i],to.highRatio()[i]);
            if(events[i]){e+=d;ne++;}else{bg+=d;nb++;}
        }
        return new Comparison(b,e/Math.max(1,ne),bg/Math.max(1,nb),ne,nb);
    }
    static Screening screen(Audio source,ProducerPro.Plan proposal,double strength,double corr)throws IOException{
        int rate=source.rate(),frames=source.frames();
        ProducerPro.Plan none=new ProducerPro.Plan("","","No independently useful sampled processor.");
        if(!proposal.active()||rate<16000||frames<rate*2L||strength<=0)return new Screening(none,new int[0],0,null,new boolean[0],new boolean[0],"No eligible proposal or source too short for sampled trials.");
        int length=Math.min(frames,rate*SECONDS),count=Math.min(MAX_EXCERPTS,Math.max(1,frames/length));int[] starts=new int[count];
        for(int i=0;i<count;i++)starts[i]=count==1?0:(int)((long)i*(frames-length)/(count-1));
        Stats base=measure(source,starts,length);int n=base.power().length;boolean[] events=new boolean[n],usable=new boolean[n];
        double max=0;for(double v:base.power())max=Math.max(max,v);
        double[] good=new double[n];int used=0;
        for(int i=0;i<n;i++)if(base.power()[i]>Math.max(1e-8,max*.003)){usable[i]=true;good[used++]=base.highRatio()[i];}
        double threshold=Math.max(.045,QualityIntelligence.percentile(good,used,.5)*2);
        for(int i=0;i<n;i++)events[i]=usable[i]&&base.highRatio()[i]>=threshold;
        StringBuilder report=new StringBuilder(String.format(Locale.US,"Processor screening: %d distributed %.1f-second excerpts (first 0.6 s excluded per excerpt), fixed source-defined high-band event mask.\n",count,length/(double)rate));
        Stats mix=null,de=null;Comparison cm=null,cd=null;
        if(!proposal.mix().isEmpty()){mix=measureTrial(source,starts,length,new ProducerPro.Plan(proposal.mix(),"",""),strength,corr);cm=compare(base,mix,proposal.mix(),events,usable);report.append("Mix alone: ").append(cm.describe()).append(cm.mixUseful()?" • eligible\n":" • rejected\n");}
        if(!proposal.detail().isEmpty()){de=measureTrial(source,starts,length,new ProducerPro.Plan("",proposal.detail(),""),strength,corr);cd=compare(base,de,proposal.mix(),events,usable);report.append("De-esser alone: ").append(cd.describe()).append(cd.deEssUseful()?" • eligible\n":" • rejected\n");}
        boolean useMix=cm!=null&&cm.mixUseful(),useDe=cd!=null&&cd.deEssUseful();
        ProducerPro.Plan chosen=none;
        if(useMix&&useDe){
            Stats both=measureTrial(source,starts,length,proposal,strength,corr);
            Comparison addDe=compare(mix,both,proposal.mix(),events,usable),addMix=compare(de,both,proposal.mix(),events,usable);
            report.append("Combined: incremental de-esser ").append(addDe.describe()).append("\nIncremental mix ").append(addMix.describe()).append("\n");
            if(addDe.deEssUseful()&&addMix.mixUseful())chosen=proposal;
            else if(cm.mixBenefit()/.10>=cd.eventReduction()/.15)chosen=new ProducerPro.Plan(proposal.mix(),"","Combination did not verify both marginal benefits.");
            else chosen=new ProducerPro.Plan("",proposal.detail(),"Combination did not verify both marginal benefits.");
        }else if(useMix)chosen=new ProducerPro.Plan(proposal.mix(),"","Mix passed independent sampled direction check.");
        else if(useDe)chosen=new ProducerPro.Plan("",proposal.detail(),"De-esser passed independent sampled event check.");
        report.append("Screened plan: ").append(chosen.describe());
        return new Screening(chosen,starts,length,base,events,usable,report.toString());
    }
    static Comparison verify(Screening s,Audio rendered)throws IOException{
        if(s.baseline()==null)throw new IOException("No sampled baseline");
        return compare(s.baseline(),measure(rendered,s.starts(),s.length()),s.selected().mix(),s.events(),s.usable());
    }
}
