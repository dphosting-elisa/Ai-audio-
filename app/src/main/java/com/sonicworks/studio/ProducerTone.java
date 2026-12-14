package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Transparent creative suggestions from broadband spectral evidence; not genre classification. */
final class ProducerTone {
    record Choice(String mode,String reason,double lowPresenceRatio,double highPresenceRatio) {
        String describe(){return String.format(Locale.US,"%s: %s (low-mid/presence %.2f; high/presence %.2f)",mode,reason,lowPresenceRatio,highPresenceRatio);}
    }
    static double sum(double[] a,int start,int end){double v=0;for(int i=start;i<=end;i++)v+=a[i];return v;}
    static Choice choose(QualityIntelligence.Signature s,double correlation,int channels){
        double[] a=s.average();double low=sum(a,2,6),presence=sum(a,11,15),high=sum(a,16,18);
        double l=low/Math.max(.01,presence),h=high/Math.max(.01,presence);
        if(!s.broadband()||presence<.018)return new Choice("None","Insufficient broadband evidence; use corrective comparison only.",l,h);
        if(l>2.0&&low>.18&&h<1.2)return new Choice("Creative Clarity","Low-mid energy substantially exceeds presence; audition a modest center correction.",l,h);
        if(h>1.45&&high>.10)return new Choice("Creative Warmth","Upper-band energy exceeds presence; audition softer presence.",l,h);
        if(channels==2&&correlation>.82&&l<1.8&&h<1.0)return new Choice("Creative Depth","Highly correlated broadband mix; audition modest upper-band side enhancement.",l,h);
        if(s.lowEvent()>5)return new Choice("Section Master","Intermittent low-mid excess; audition local correction.",l,h);
        return new Choice("None","No strong directional creative suggestion.",l,h);
    }
    // Benefit is a directional proxy, not a universal target or subjective listening score.
    static double benefit(Choice c,QualityIntelligence.Signature measured,Metrics before,Metrics after){
        double[] a=measured.average();double p=sum(a,11,15),l=sum(a,2,6)/Math.max(.01,p),h=sum(a,16,18)/Math.max(.01,p);
        return switch(c.mode()){
            case "Creative Clarity" -> 10*Math.log10(Math.max(1e-9,c.lowPresenceRatio())/Math.max(1e-9,l));
            case "Creative Warmth" -> 10*Math.log10(Math.max(1e-9,c.highPresenceRatio())/Math.max(1e-9,h));
            case "Creative Depth" -> (before.correlation()-after.correlation())*20;
            case "Section Master" -> 0; // use ordinary residual comparison for local correction
            default -> 0;
        };
    }
    record Focus(double maximum,int blocks) {
        String describe(){return String.format(Locale.US,"Presence Focus: side-band masking proxy, maximum %.2f dB reduction; %d active half-second blocks. No isolated vocal detection.",maximum,blocks);}
    }
    private static Biquad band(int rate,double hz,double q){
        double w=2*Math.PI*hz/rate,al=Math.sin(w)/(2*q),c=Math.cos(w);return new Biquad(al,0,-al,1+al,-2*c,1-al);
    }
    static Focus focus(Audio a,double strength,double correlation)throws IOException{
        if(strength<=0||a.channels()!=2||a.rate()<12000||correlation<.3)return new Focus(0,0);
        int rate=a.rate(),block=rate/2,blocks=(a.frames()+block-1)/block;
        Biquad mid=band(rate,2200,.65),side=band(rate,2200,.65);
        double[] goals=new double[blocks];int active=0;
        for(int b=0;b<blocks;b++){
            interrupt();int end=Math.min(a.frames(),(b+1)*block);double mp=0,sp=0,total=0;
            for(int i=b*block;i<end;i++){double l=a.pcm()[2*i],r=a.pcm()[2*i+1],m=(l+r)*.5,s=(l-r)*.5;double x=mid.tick(m),y=side.tick(s);mp+=x*x;sp+=y*y;total+=m*m+s*s;}
            // Only intervene where meaningful mid presence coexists with strong side presence.
            if(total>1e-8&&mp>total*.025&&sp>total*.035&&sp>mp*.65){
                goals[b]=clamp(10*Math.log10(sp/Math.max(1e-15,mp*.65))*.45,0,1.5*strength);
                if(goals[b]>.02)active++;
            }
        }
        if(active==0)return new Focus(0,0);
        Biquad f=band(rate,2200,.65);double g=1,max=0,alpha=1-Math.exp(-1.0/(rate*.18));double[] amps=new double[blocks];
        for(int b=0;b<blocks;b++)amps[b]=amp(-goals[b]);
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();int j=2*i;double l=a.pcm()[j],r=a.pcm()[j+1],s=(l-r)*.5;
            g+=alpha*(amps[i/block]-g);double change=f.tick(s)*(g-1);a.pcm()[j]=(float)(l+change);a.pcm()[j+1]=(float)(r-change);if(1-g>max)max=1-g;}
        return new Focus(-db(1-max),active);
    }
}
