package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Intentional colour, plus slow local spectral adaptation. No source separation. */
final class CreativeTone {
    record Outcome(double lowMid,double presence,double side,double localCut,int activeBlocks){
        String describe(){return String.format(Locale.US,"Creative/section processing: center low-mid %+.2f dB; presence %+.2f dB; side %+.2f dB above 180 Hz; max local cut %.2f dB; %d active 1-second blocks.",lowMid,presence,side,localCut,activeBlocks);}
    }
    static boolean creative(String mode){return mode.startsWith("Creative ");}
    static Outcome apply(Audio a,String mode,double strength,double correlation)throws IOException{
        strength=clamp(strength,0,1);
        if(strength==0||a.rate()<12000)return new Outcome(0,0,0,0,0);
        int rate=a.rate(),ch=a.channels();
        boolean colour=creative(mode);
        double low=colour?(mode.equals("Creative Warmth")?.85:-1.15)*strength:0;
        double presence=colour?(mode.equals("Creative Warmth")?-.45:1.0)*strength:0;
        double side=colour&&mode.equals("Creative Depth")&&ch==2&&correlation>.35?.75*strength:0;
        Biquad midLow=QualityIntelligence.bell(rate,mode.equals("Creative Warmth")?160:300,low,.8);
        Biquad midHigh=QualityIntelligence.bell(rate,2600,presence,.9);
        Biquad sideHP=QualityIntelligence.highpass(rate,180);
        int block=rate,blocks=(a.frames()+block-1)/block;
        double[] ratio=new double[blocks],level=new double[blocks],target=new double[blocks];
        double whole=0,wholeBand=0;
        Biquad bp=band(rate,300,.9);
        for(int k=0;k<blocks;k++){
            interrupt();int start=k*block,end=Math.min(a.frames(),start+block);double p=0,b=0;
            for(int i=start;i<end;i++){int j=i*ch;double m=ch==2?(a.pcm()[j]+a.pcm()[j+1])*.5:a.pcm()[j],v=bp.tick(m);p+=m*m;b+=v*v;}
            level[k]=p/Math.max(1,end-start);ratio[k]=b/Math.max(1e-20,p);whole+=p;wholeBand+=b;
        }
        double average=wholeBand/Math.max(1e-20,whole),rms=whole/Math.max(1,a.frames());
        int active=0;double maximum=0;
        if(blocks>=3&&average>.015){
            for(int k=0;k<blocks;k++){
                if(level[k]<rms*.01||level[k]<1e-10)continue;
                double excess=10*Math.log10(Math.max(1e-12,ratio[k])/Math.max(.12,average*1.45));
                target[k]=clamp((excess-1)*.45,0,1.8*strength);if(target[k]>.02)active++;
            }
        }
        Biquad local=band(rate,300,.9);double current=0,smooth=1-Math.exp(-1.0/(rate*.35)),sideGain=amp(side)-1;
        double gain=1,step=0;
        for(int i=0;i<a.frames();i++){
            if((i&16383)==0)interrupt();int j=i*ch,k=i/block;double l=a.pcm()[j],r=ch==2?a.pcm()[j+1]:l,m=(l+r)*.5,s=(l-r)*.5;
            current+=smooth*(target[k]-current);maximum=Math.max(maximum,current);
            // Update control-rate gain every 16 samples, interpolate amplitude between updates.
            if((i&15)==0)step=(amp(-current)-gain)/16;gain+=step;
            double filtered=local.tick(m);m+=filtered*(gain-1);
            if(colour){m=midHigh.tick(midLow.tick(m));s+=sideHP.tick(s)*sideGain;}
            a.pcm()[j]=(float)(m+s);if(ch==2)a.pcm()[j+1]=(float)(m-s);
        }
        return new Outcome(low,presence,side,maximum,active);
    }
    private static Biquad band(int rate,double hz,double q){
        double w=2*Math.PI*hz/rate,al=Math.sin(w)/(2*q),c=Math.cos(w);
        return new Biquad(al,0,-al,1+al,-2*c,1-al);
    }
}
