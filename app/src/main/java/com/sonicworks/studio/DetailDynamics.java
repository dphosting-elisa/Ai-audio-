package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Linked dynamic band processors; evidence is an audio proxy, not isolated vocal detection. */
final class DetailDynamics {
    record Outcome(double deEss,double bass,double lowComp,double highComp,double harmonic,double activePercent){
        String describe(){return String.format(Locale.US,"Detail dynamics: de-ess max %.2f dB; bass lift %.2f dB; low-band compression %.2f dB; upper-band compression %.2f dB; harmonic blend %.2f%%; active control coverage %.1f%%. Component gains, not global EQ.",deEss,bass,lowComp,highComp,harmonic*100,activePercent);}
    }
    static boolean enabled(String mode){return switch(mode){case "Intelligent De-Esser","Dynamic Bass","Multiband Control","Harmonic Detail"->true;default->false;};}
    private static Biquad band(int rate,double hz,double q){double w=2*Math.PI*hz/rate,al=Math.sin(w)/(2*q),c=Math.cos(w);return new Biquad(al,0,-al,1+al,-2*c,1-al);}
    private static double alpha(int rate,double time){return 1-Math.exp(-1.0/(rate*time));}
    static Outcome apply(Audio a,String mode,double strength)throws IOException{
        strength=clamp(strength,0,1);int rate=a.rate(),ch=a.channels();
        if(strength==0||rate<16000||a.frames()<rate/4)return new Outcome(0,0,0,0,0,0);
        boolean de=mode.equals("Intelligent De-Esser"),bass=mode.equals("Dynamic Bass"),multi=mode.equals("Multiband Control"),harm=mode.equals("Harmonic Detail");
        Biquad[] ess=new Biquad[ch],pres=new Biquad[ch],low=new Biquad[ch],high=new Biquad[ch],mid=new Biquad[ch],dc=new Biquad[ch];
        for(int c=0;c<ch;c++){ess[c]=band(rate,Math.min(6800,rate*.39),1.5);pres[c]=band(rate,2500,.8);low[c]=band(rate,95,.8);high[c]=band(rate,Math.min(4200,rate*.38),.7);mid[c]=band(rate,900,.55);dc[c]=QualityIntelligence.highpass(rate,40);}
        double fast=alpha(rate,.012),slow=alpha(rate,.35),attack=alpha(rate,.009),release=alpha(rate,.12);
        double[] env=new double[5],baseline=new double[5],goal=new double[4],g=new double[4],max=new double[4];
        double[][] part=new double[5][ch];double total=0;int active=0,controls=0;
        double blend=harm?.035*strength:0;
        for(int i=0;i<a.frames();i++){
            if((i&16383)==0)interrupt();int j=i*ch;double p=0;
            double pe=0,pp=0,pl=0,ph=0,pm=0;
            for(int c=0;c<ch;c++){
                double x=a.pcm()[j+c];p+=x*x/ch;
                part[0][c]=de?ess[c].tick(x):0;part[1][c]=de?pres[c].tick(x):0;
                part[2][c]=bass||multi?low[c].tick(x):0;part[3][c]=multi?high[c].tick(x):0;part[4][c]=harm?mid[c].tick(x):0;
                pe+=part[0][c]*part[0][c]/ch;pp+=part[1][c]*part[1][c]/ch;pl+=part[2][c]*part[2][c]/ch;ph+=part[3][c]*part[3][c]/ch;pm+=part[4][c]*part[4][c]/ch;
            }
            total+=fast*(p-total);
            env[0]+=fast*(pe-env[0]);env[1]+=fast*(pp-env[1]);env[2]+=fast*(pl-env[2]);env[3]+=fast*(ph-env[3]);env[4]+=fast*(pm-env[4]);
            for(int k=0;k<5;k++)baseline[k]+=slow*(env[k]-baseline[k]);
            if((i&31)==0){
                controls++;double den=Math.max(1e-12,total);boolean ready=i>rate/2&&den>1e-6;
                double threshold=Math.max(den*.045,Math.max(env[1]*.65,baseline[0]*2.0));
                goal[0]=de&&ready&&env[0]>threshold?amp(-clamp(10*Math.log10(env[0]/threshold)*.5,0,2.2*strength))-1:0;
                // Bass lift only if there is existing bass content and it is not already dominant.
                goal[1]=bass&&ready&&env[2]>den*.015&&env[2]<den*.13?amp(1.25*strength*clamp((.13-env[2]/den)/.10,0,1))-1:0;
                goal[2]=multi&&ready&&env[2]>Math.max(den*.05,baseline[2]*2.5)?amp(-clamp(10*Math.log10(env[2]/Math.max(den*.05,baseline[2]*2.5))*.4,0,1.3*strength))-1:0;
                goal[3]=multi&&ready&&env[3]>Math.max(den*.035,baseline[3]*2.5)?amp(-clamp(10*Math.log10(env[3]/Math.max(den*.035,baseline[3]*2.5))*.4,0,1.3*strength))-1:0;
                if(Math.abs(goal[0])+Math.abs(goal[1])+Math.abs(goal[2])+Math.abs(goal[3])>.002||(harm&&env[4]>1e-7))active++;
            }
            for(int k=0;k<4;k++){g[k]+=(Math.abs(goal[k])>Math.abs(g[k])?attack:release)*(goal[k]-g[k]);max[k]=Math.max(max[k],Math.abs(g[k]));}
            for(int c=0;c<ch;c++){
                double x=a.pcm()[j+c],v=part[4][c];
                // Bounded odd-harmonic residual on band-limited signal, not a full-scale clipper.
                double residual=harm?dc[c].tick(v/(1+4*v*v)-v):0;
                a.pcm()[j+c]=(float)(x+part[0][c]*g[0]+part[2][c]*(g[1]+g[2])+part[3][c]*g[3]+blend*residual);
            }
        }
        return new Outcome(-db(1-max[0]),db(1+max[1]),-db(1-max[2]),-db(1-max[3]),blend,100.0*active/Math.max(1,controls));
    }
}
