package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Bounded stereo-mix production processors. No separated instruments or learned listening model. */
final class MixPolish {
    record Outcome(double bassCut,double presenceLift,double harshCut,double sideChange,double attackLift,int activeBlocks,int controlBlocks){
        String describe(){return String.format(Locale.US,"Mix Polish: max bass-side cut %.2f dB; center presence lift %.2f dB; high-band cut %.2f dB; upper-side lift %.2f dB; attack lift %.2f dB; %.1f%% active control coverage. Band-component gains, not whole-mix gain.",bassCut,presenceLift,harshCut,sideChange,attackLift,100.0*activeBlocks/Math.max(1,controlBlocks));}
    }
    static boolean enabled(String mode){return switch(mode){case "Stereo Precision","Transient Detail","Dynamic Presence","Harshness Control","Bass Focus","Studio Polish"->true;default->false;};}
    private static Biquad band(int rate,double hz,double q){
        double w=2*Math.PI*hz/rate,al=Math.sin(w)/(2*q),c=Math.cos(w);return new Biquad(al,0,-al,1+al,-2*c,1-al);
    }
    private static double alpha(int rate,double time){return 1-Math.exp(-1.0/(rate*time));}
    static Outcome apply(Audio a,String mode,double strength,double corr)throws IOException{
        strength=clamp(strength,0,1);
        if(strength==0||a.rate()<16000||a.frames()<a.rate()/4)return new Outcome(0,0,0,0,0,0,0);
        int rate=a.rate(),ch=a.channels();
        boolean all=mode.equals("Studio Polish"),stereo=mode.equals("Stereo Precision")||all,bass=mode.equals("Bass Focus")||stereo;
        boolean presence=mode.equals("Dynamic Presence")||all,harsh=mode.equals("Harshness Control")||all,attack=mode.equals("Transient Detail")||all;
        double amount=strength*(all?.65:1);
        // Use linked gains for stereo and limit processing to specific band components.
        Biquad lowM=QualityIntelligence.lowpass(rate,130),lowS=QualityIntelligence.lowpass(rate,130),upperS=QualityIntelligence.highpass(rate,700);
        Biquad body=band(rate,330,.75),pres=band(rate,2400,.85);
        Biquad[] h=new Biquad[ch],at=new Biquad[ch];
        for(int c=0;c<ch;c++){h[c]=band(rate,5600,.85);at[c]=QualityIntelligence.highpass(rate,180);}
        double env=0,em=0,es=0,eb=0,ep=0,eh=0,fast=0,slow=0;
        double det=alpha(rate,.075),fa=alpha(rate,.0025),sl=alpha(rate,.045),smooth=alpha(rate,.035);
        double[] goal=new double[5],g=new double[5],max=new double[5];int active=0;
        double[] hi=new double[ch],att=new double[ch];
        for(int i=0;i<a.frames();i++){
            if((i&16383)==0)interrupt();int j=i*ch;
            double l=a.pcm()[j],r=ch==2?a.pcm()[j+1]:l,m=(l+r)*.5,s=(l-r)*.5,p=m*m+s*s;
            env+=det*(p-env);
            double lm=bass?lowM.tick(m):0,ls=bass?lowS.tick(s):0,us=stereo?upperS.tick(s):0,bo=presence?body.tick(m):0,pr=presence?pres.tick(m):0;
            em+=det*(lm*lm-em);es+=det*(ls*ls-es);eb+=det*(bo*bo-eb);ep+=det*(pr*pr-ep);
            double hp=0,ap=0;
            for(int c=0;c<ch;c++){double x=a.pcm()[j+c];hi[c]=harsh?h[c].tick(x):0;att[c]=attack?at[c].tick(x):0;hp+=hi[c]*hi[c]/ch;ap+=att[c]*att[c]/ch;}
            eh+=det*(hp-eh);fast+=fa*(ap-fast);slow+=sl*(ap-slow);
            if((i&31)==0){
                double den=Math.max(1e-12,env);
                goal[0]=bass&&ch==2&&env>1e-7&&es>den*.012&&es>em*.18?amp(-clamp(10*Math.log10(es/Math.max(1e-12,em*.18))*.35,0,2*amount))-1:0;
                goal[1]=presence&&env>1e-7&&ep>den*.012&&eb>ep*1.6?amp(clamp(10*Math.log10(eb/Math.max(1e-12,ep*1.6))*.3,0,1.25*amount))-1:0;
                goal[2]=harsh&&env>1e-7&&eh>den*.13?amp(-clamp(10*Math.log10(eh/(den*.13))*.55,0,2*amount))-1:0;
                goal[3]=stereo&&ch==2&&corr>.55&&env>1e-7?amp(.8*amount*clamp((corr-.55)/.35,0,1))-1:0;
                goal[4]=attack&&i>rate/10&&slow>1e-7&&fast>slow*2?amp(clamp(10*Math.log10(fast/(slow*2))*.25,0,1.1*amount))-1:0;
                if(Math.abs(goal[0])+Math.abs(goal[1])+Math.abs(goal[2])+Math.abs(goal[3])+Math.abs(goal[4])>.002)active++;
            }
            for(int k=0;k<5;k++){double smoothing=k==4?fa:smooth;g[k]+=smoothing*(goal[k]-g[k]);max[k]=Math.max(max[k],Math.abs(g[k]));}
            m+=pr*g[1];s+=ls*g[0]+us*g[3];
            a.pcm()[j]=(float)(m+s+hi[0]*g[2]+att[0]*g[4]);if(ch==2)a.pcm()[j+1]=(float)(m-s+hi[1]*g[2]+att[1]*g[4]);
        }
        return new Outcome(-db(1-max[0]),db(1+max[1]),-db(1-max[2]),db(1+max[3]),db(1+max[4]),active,(a.frames()+31)/32);
    }
}
