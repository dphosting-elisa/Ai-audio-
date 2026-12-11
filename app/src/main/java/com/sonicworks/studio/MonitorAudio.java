package com.sonicworks.studio;
import java.io.IOException;
import static com.sonicworks.studio.AudioEngine.*;
/** Preview only; never passed into export. */
final class MonitorAudio {
    static Audio apply(Audio a,String mode)throws IOException{
        int ch=a.channels(),rate=a.rate();
        boolean mono=mode.equals("Mono")||mode.equals("Phone");
        boolean phone=mode.equals("Phone"),small=mode.equals("Small speaker");
        Biquad[] hp=new Biquad[ch],lp=new Biquad[ch];
        for(int c=0;c<ch;c++)if(phone||small){hp[c]=QualityIntelligence.highpass(rate,phone?300:150);lp[c]=QualityIntelligence.lowpass(rate,phone?3500:8000);}
        for(int i=0;i<a.frames();i++){
            if((i&16383)==0)interrupt();int j=i*ch;
            if(mono&&ch==2){float x=(a.pcm()[j]+a.pcm()[j+1])*.5f;a.pcm()[j]=x;a.pcm()[j+1]=x;}
            if(phone||small)for(int c=0;c<ch;c++)a.pcm()[j+c]=(float)lp[c].tick(hp[c].tick(a.pcm()[j+c]));
        }
        return a;
    }
}
