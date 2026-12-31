package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;
/** User-chosen tonal intent, not genre recognition or universal reference targets. */
final class ProductionProfiles {
    record Tone(double lowHz,double lowDb,double midHz,double midDb,double highHz,double highDb,double sideDb){
        String describe(){return String.format(Locale.US,"Production profile: %.0f Hz %+.2f dB; %.0f Hz %+.2f dB; %.0f Hz %+.2f dB; upper-side %+.2f dB. User-selected tonal intent.",lowHz,lowDb,midHz,midDb,highHz,highDb,sideDb);}
    }
    static boolean enabled(String mode){return mode.startsWith("Profile ");}
    static Tone settings(String mode,double strength,int channels,double corr){
        double[] x=switch(mode){
            case "Profile Acoustic" -> new double[]{160,.55,330,-.65,2800,.45,0};
            case "Profile Rock" -> new double[]{90,.45,310,-1.1,3200,.75,.25};
            case "Profile Pop" -> new double[]{100,.55,280,-.8,2800,.8,.40};
            case "Profile Vintage" -> new double[]{180,.8,450,-.35,5000,-.75,0};
            default -> new double[]{160,0,300,0,2800,0,0};
        };
        strength=clamp(strength,0,1);
        return new Tone(x[0],x[1]*strength,x[2],x[3]*strength,x[4],x[5]*strength,channels==2&&corr>.5?x[6]*strength:0);
    }
    static Tone apply(Audio a,String mode,double strength,double corr)throws IOException{
        Tone t=settings(mode,strength,a.channels(),corr);int rate=a.rate(),ch=a.channels();
        if(strength<=0||rate<16000)return new Tone(t.lowHz(),0,t.midHz(),0,t.highHz(),0,0);
        Biquad lo=QualityIntelligence.bell(rate,t.lowHz(),t.lowDb(),.8),mid=QualityIntelligence.bell(rate,t.midHz(),t.midDb(),.9),hi=QualityIntelligence.bell(rate,t.highHz(),t.highDb(),.85);
        Biquad sideHP=QualityIntelligence.highpass(rate,250);double sideGain=amp(t.sideDb())-1;
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();int j=i*ch;double l=a.pcm()[j],r=ch==2?a.pcm()[j+1]:l,m=(l+r)*.5,s=(l-r)*.5;
            m=hi.tick(mid.tick(lo.tick(m)));s+=sideHP.tick(s)*sideGain;
            a.pcm()[j]=(float)(m+s);if(ch==2)a.pcm()[j+1]=(float)(m-s);}
        return t;
    }
}
