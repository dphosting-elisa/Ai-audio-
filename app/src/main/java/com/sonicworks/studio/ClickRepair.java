package com.sonicworks.studio;
import java.io.IOException;
import static com.sonicworks.studio.AudioEngine.*;
/** Explicit isolated single-sample spike repair. Not broadband crackle or clipping reconstruction. */
final class ClickRepair {
    static int apply(Audio a,double strength)throws IOException{
        if(strength<=0)return 0;int ch=a.channels(),frames=a.frames(),count=0;
        // Detect on original neighbors; avoid using previously modified samples.
        for(int c=0;c<ch;c++){
            double prev2=0,prev=0;int last=-10;
            for(int i=2;i<frames-2;i++){
                if((i&16383)==0)interrupt();
                int j=i*ch+c;double v=a.pcm()[j],l=i==2?a.pcm()[j-ch]:prev,l2=i==2?a.pcm()[j-2*ch]:prev2,r=a.pcm()[j+ch],r2=a.pcm()[j+2*ch];
                double prediction=(l+r)*.5,local=Math.max(Math.abs(l-l2),Math.max(Math.abs(r-r2),Math.abs(l-r)));
                double residual=Math.abs(v-prediction);
                // Strong deviation, quiet smooth surrounding samples and isolated event.
                if(i-last>4&&residual>Math.max(.065,12*local+.015)&&Math.abs(l)<.35&&Math.abs(r)<.35){
                    a.pcm()[j]=(float)(v+(prediction-v)*clamp(strength,0,1));count++;last=i;
                }
                prev2=l;prev=v;
            }
        }return count;
    }
}
