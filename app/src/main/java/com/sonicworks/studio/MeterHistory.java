package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** K-weighted 100 ms bins, 400 ms momentary and 3 s short-term; gated LRA estimate. */
final class MeterHistory {
    record Reading(double maxMomentary,double maxShort,double lra,int shortWindows,double[] shortTerm){
        String describe(){return String.format(Locale.US,"K-weighted max momentary (400 ms): %.1f LUFS; max short-term (3 s): %.1f LUFS; LRA estimate: %s (%d one-second-spaced gated short-term windows). Not certified.",maxMomentary,maxShort,shortWindows>=4?String.format(Locale.US,"%.1f LU",lra):"insufficient windows",shortWindows);}
    }
    static Reading measure(Audio a)throws IOException{
        int hop=Math.max(1,Math.round(a.rate()/10f)),n=a.frames()/hop,ch=a.channels();double[] power=new double[n];Biquad[] s=new Biquad[ch],h=new Biquad[ch];for(int c=0;c<ch;c++){s[c]=kShelf(a.rate());h[c]=kHighPass(a.rate());}
        double sum=0;for(int i=0;i<n*hop;i++){if((i&16383)==0)interrupt();for(int c=0;c<ch;c++){double y=h[c].tick(s[c].tick(a.pcm()[i*ch+c]));sum+=y*y;}if((i+1)%hop==0){power[i/hop]=sum/hop;sum=0;}}
        double mm=-300,ms=-300,rolling4=0,rolling30=0,gateSum=0;int count=0,used=0;double[] history=new double[Math.max(0,(n-30)/10+1)];
        for(int i=0;i<n;i++){rolling4+=power[i];rolling30+=power[i];if(i>=4)rolling4-=power[i-4];if(i>=30)rolling30-=power[i-30];if(i>=3)mm=Math.max(mm,loud(rolling4/4));if(i>=29){double l=loud(rolling30/30);ms=Math.max(ms,l);if((i-29)%10==0){history[used++]=l;if(l>=-70){gateSum+=rolling30/30;count++;}}}}
        double gate=Math.max(-70,loud(gateSum/Math.max(1,count))-20);double[] good=new double[used];int valid=0;for(int i=0;i<used;i++)if(history[i]>=gate)good[valid++]=history[i];
        double lra=valid>=4?QualityIntelligence.percentile(good,valid,.95)-QualityIntelligence.percentile(good,valid,.10):0;
        return new Reading(mm,ms,lra,valid,Arrays.copyOf(history,used));
    }
}
