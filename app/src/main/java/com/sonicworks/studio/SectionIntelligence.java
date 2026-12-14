package com.sonicworks.studio;
import java.util.Locale;
import java.io.IOException;
import static com.sonicworks.studio.AudioEngine.*;
/** Energy/tonality-dependent 2-second regions, not verse/chorus recognition. */
final class SectionIntelligence {
    record Outcome(int regions,int boundaries,int active,double maxLow,double maxHigh,double levelSpread){
        String describe(){return String.format(Locale.US,"Section intelligence: %d two-second regions, %d level/tonal transitions, %d eligible regions; max low-mid/high cut %.2f / %.2f dB; active level spread %.1f dB. Energy and tonal regions, not semantic song structure.",regions,boundaries,active,maxLow,maxHigh,levelSpread);}
    }
    static Biquad band(int rate,double hz,double q){double w=2*Math.PI*hz/rate,al=Math.sin(w)/(2*q),c=Math.cos(w);return new Biquad(al,0,-al,1+al,-2*c,1-al);}
    static Outcome apply(Audio a,double strength)throws IOException{
        int rate=a.rate(),ch=a.channels(),block=2*rate,n=(a.frames()+block-1)/block;
        if(strength<=0||rate<16000||n<4)return new Outcome(n,0,0,0,0,0);
        Biquad[][] f=new Biquad[ch][2];for(int c=0;c<ch;c++){f[c][0]=band(rate,300,.85);f[c][1]=band(rate,Math.min(5600,rate*.38),.85);}
        double[] level=new double[n],lo=new double[n],hi=new double[n];double max=-300;
        for(int b=0;b<n;b++){
            interrupt();double total=0,l=0,h=0;int end=Math.min(a.frames(),(b+1)*block);
            for(int i=b*block;i<end;i++)for(int c=0;c<ch;c++){double x=a.pcm()[i*ch+c],y=f[c][0].tick(x),z=f[c][1].tick(x);total+=x*x;l+=y*y;h+=z*z;}
            level[b]=db(Math.sqrt(total/Math.max(1,(end-b*block)*ch)));max=Math.max(max,level[b]);lo[b]=l/Math.max(1e-20,total);hi[b]=h/Math.max(1e-20,total);
        }
        double[] activeL=new double[n],activeH=new double[n];int count=0;double min=max;
        for(int b=0;b<n;b++)if(level[b]>max-25&&level[b]>-60){activeL[count]=lo[b];activeH[count++]=hi[b];min=Math.min(min,level[b]);}
        if(count<4)return new Outcome(n,0,0,0,0,0);
        double ml=Math.max(.08,QualityIntelligence.percentile(activeL,count,.5)),mh=Math.max(.025,QualityIntelligence.percentile(activeH,count,.5));
        double[] gl=new double[n],gh=new double[n];int transitions=0,active=0;double maxL=0,maxH=0;
        for(int b=0;b<n;b++){
            if(b>0&&level[b]>max-25&&level[b-1]>max-25&&(Math.abs(level[b]-level[b-1])>5||Math.abs(10*Math.log10(Math.max(.001,lo[b])/Math.max(.001,lo[b-1])))>5))transitions++;
            if(level[b]<=max-25||level[b]<-60)continue;
            double l=clamp((10*Math.log10(Math.max(.0001,lo[b])/ml)-3)*.32,0,1.4*strength),h=clamp((10*Math.log10(Math.max(.0001,hi[b])/mh)-4)*.30,0,1.2*strength);
            // Require a neighboring region with corresponding excess, avoiding one-off events.
            boolean lNext=(b>0&&lo[b-1]>ml*1.6&&level[b-1]>max-25)||(b+1<n&&lo[b+1]>ml*1.6&&level[b+1]>max-25);
            boolean hNext=(b>0&&hi[b-1]>mh*2&&level[b-1]>max-25)||(b+1<n&&hi[b+1]>mh*2&&level[b+1]>max-25);
            if(!lNext)l=0;if(!hNext)h=0;
            gl[b]=amp(-l)-1;gh[b]=amp(-h)-1;if(l>.02||h>.02)active++;maxL=Math.max(maxL,l);maxH=Math.max(maxH,h);
        }
        if(active==0)return new Outcome(n,transitions,0,0,0,max-min);
        for(int c=0;c<ch;c++){f[c][0]=band(rate,300,.85);f[c][1]=band(rate,Math.min(5600,rate*.38),.85);}
        double l=0,h=0,alpha=1-Math.exp(-1.0/(rate*.24));
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();int b=i/block;l+=alpha*(gl[b]-l);h+=alpha*(gh[b]-h);
            for(int c=0;c<ch;c++){int j=i*ch+c;double x=a.pcm()[j];a.pcm()[j]=(float)(x+l*f[c][0].tick(x)+h*f[c][1].tick(x));}}
        return new Outcome(n,transitions,active,maxL,maxH,max-min);
    }
}
