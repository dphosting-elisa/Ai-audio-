package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Fixed-source measurements for full-track restoration and region trials. */
final class ExpansionEvidence {
    record Check(boolean pass,String description){}
    record Regions(double[] low,double[] high,double[] level,boolean[] valid,boolean[] lowTarget,boolean[] highTarget){}
    static Regions regions(Audio a)throws IOException{
        int rate=a.rate(),ch=a.channels(),block=rate*2,n=(a.frames()+block-1)/block;
        double[] lo=new double[n],hi=new double[n],level=new double[n];double max=-300;
        Biquad[][] f=new Biquad[ch][2];for(int c=0;c<ch;c++){f[c][0]=SectionIntelligence.band(rate,300,.85);f[c][1]=SectionIntelligence.band(rate,Math.min(5600,rate*.38),.85);}
        for(int b=0;b<n;b++){
            interrupt();int start=b*block,end=Math.min(a.frames(),start+block);double total=0,l=0,h=0;
            for(int i=start;i<end;i++)for(int c=0;c<ch;c++){double x=a.pcm()[i*ch+c],y=f[c][0].tick(x),z=f[c][1].tick(x);total+=x*x;l+=y*y;h+=z*z;}
            level[b]=db(Math.sqrt(total/Math.max(1,(end-start)*ch)));max=Math.max(max,level[b]);lo[b]=l/Math.max(1e-20,total);hi[b]=h/Math.max(1e-20,total);
        }
        boolean[] valid=new boolean[n],lt=new boolean[n],ht=new boolean[n];double[] l=new double[n],h=new double[n];int used=0;
        for(int i=0;i<n;i++)if(level[i]>max-25&&level[i]>-60){valid[i]=true;l[used]=lo[i];h[used++]=hi[i];}
        double ml=Math.max(.08,QualityIntelligence.percentile(l,used,.5)),mh=Math.max(.025,QualityIntelligence.percentile(h,used,.5));
        if(used>=4)for(int i=0;i<n;i++)if(valid[i]){
            lt[i]=lo[i]>ml*Math.pow(10,.3)&&((i>0&&valid[i-1]&&lo[i-1]>ml*1.6)||(i+1<n&&valid[i+1]&&lo[i+1]>ml*1.6));
            ht[i]=hi[i]>mh*Math.pow(10,.4)&&((i>0&&valid[i-1]&&hi[i-1]>mh*2)||(i+1<n&&valid[i+1]&&hi[i+1]>mh*2));
        }
        return new Regions(lo,hi,level,valid,lt,ht);
    }
    static double ratio(double a,double b){return 10*Math.log10(Math.max(1e-10,a)/Math.max(1e-10,b));}
    static int targets(Regions r){int n=0;for(int i=0;i<r.valid().length;i++)if(r.lowTarget()[i]||r.highTarget()[i])n++;return n;}
    static Check sections(Regions src,Regions out){return sections(src,out,false);}
    static Check sections(Regions src,Regions out,boolean strict){
        int n=0,other=0;double target=0,bg=0,levelShift=0;double[] changes=new double[src.valid().length];int used=0;
        for(int i=0;i<src.valid().length;i++)if(src.valid()[i]){
            double l=ratio(src.low()[i],out.low()[i]),h=ratio(src.high()[i],out.high()[i]);
            if(src.lowTarget()[i]){target+=l;n++;}else{bg+=Math.abs(l);other++;}
            if(src.highTarget()[i]){target+=h;n++;}else{bg+=Math.abs(h);other++;}
            changes[used++]=out.level()[i]-src.level()[i];
        }
        double med=QualityIntelligence.percentile(changes,used,.5);for(int i=0;i<used;i++)levelShift=Math.max(levelShift,Math.abs(changes[i]-med));
        target/=Math.max(1,n);bg/=Math.max(1,other);
        boolean pass=n>=2&&other>=4&&target>=(strict?.20:.15)&&bg<=(strict?.15:.30)&&target-bg>=(strict?.15:.10)&&levelShift<=(strict?.4:.8);
        return new Check(pass,String.format(Locale.US,"target-region attenuation %.3f dB (%d band-regions); other-band change %.3f dB; max relative region-level change %.3f dB",target,n,bg,levelShift));
    }
    static Check resonance(QualityIntelligence.Plan plan,QualityIntelligence.Signature out){return resonance(plan,out,false);}
    static Check resonance(QualityIntelligence.Plan plan,QualityIntelligence.Signature out,boolean strict){
        double min=100,worst=0;boolean[] picked=new boolean[plan.source().average().length];
        for(int k:plan.bands()){picked[k]=true;min=Math.min(min,plan.source().excess()[k]-out.excess()[k]);}
        for(int k=0;k<picked.length;k++)if(!picked[k]&&plan.source().average()[k]>.008)worst=Math.max(worst,Math.abs(ratio(plan.source().average()[k],out.average()[k])));
        boolean pass=plan.bands().length>0&&min>=(strict?.18:.12)&&worst<=(strict?.45:.85)&&out.broadband();
        return new Check(pass,String.format(Locale.US,"minimum targeted excess reduction %.3f dB; maximum untargeted normalized-band change %.3f dB",plan.bands().length==0?0:min,worst));
    }
    record ReferenceTarget(double[] target,double[] weights,int count){}
    static ReferenceTarget referenceTarget(StudioDiagnostics.Scan src,StudioDiagnostics.Scan ref,int rate,int refRate){
        double[] target=ref.bands().clone(),w=new double[target.length];int n=0;
        for(int i=0;i<w.length;i++)if(StudioDiagnostics.EDGES[i+1]<=Math.min(rate,refRate)*.48&&src.bands()[i]>=.003&&target[i]>=.003){w[i]=Math.sqrt(Math.min(src.bands()[i],target[i]));n++;}
        return new ReferenceTarget(target,w,n);
    }
    static double distance(ReferenceTarget t,double[] bands){
        double mean=0,ws=0;for(int i=0;i<t.weights().length;i++)if(t.weights()[i]>0){double d=ratio(bands[i],t.target()[i]);mean+=d*t.weights()[i];ws+=t.weights()[i];}
        if(ws<=0)return 0;mean/=ws;double sum=0;for(int i=0;i<t.weights().length;i++)if(t.weights()[i]>0){double d=ratio(bands[i],t.target()[i])-mean;sum+=d*d*t.weights()[i];}return Math.sqrt(sum/ws);
    }
    static Check reference(ReferenceTarget t,StudioDiagnostics.Scan src,StudioDiagnostics.Scan out){
        double before=distance(t,src.bands()),after=distance(t,out.bands());
        return new Check(t.count()>=5&&before>=.4&&before-after>=.12&&after<=before*.95,String.format(Locale.US,"weighted relative spectral distance %.3f → %.3f dB (%d fixed comparable bands)",before,after,t.count()));
    }
    static void referenceEq(Audio a,ReferenceMatch.Plan plan)throws IOException{
        int ch=a.channels(),rate=a.rate();Biquad[][] f=new Biquad[ch][5];
        for(int c=0;c<ch;c++){f[c][0]=shelf(rate,160,plan.low(),false);f[c][1]=QualityIntelligence.bell(rate,250,plan.bell1(),.8);f[c][2]=QualityIntelligence.bell(rate,1000,plan.bell2(),.8);f[c][3]=QualityIntelligence.bell(rate,3200,plan.bell3(),.8);f[c][4]=shelf(rate,4500,plan.high(),true);}
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();for(int c=0;c<ch;c++){int j=i*ch+c;double x=a.pcm()[j];for(Biquad b:f[c])x=b.tick(x);a.pcm()[j]=(float)x;}}
    }
    record Stereo(double[] sideShare,double[] corr,double[] totalShare){}
    static Stereo stereo(Audio a)throws IOException{
        double[] side=new double[3],mid=new double[3],l2=new double[3],r2=new double[3],cross=new double[3];double total=0;
        Biquad[][] f=new Biquad[2][3];Biquad[][] midBand=new Biquad[2][2];for(int c=0;c<2;c++){f[c][0]=QualityIntelligence.lowpass(a.rate(),130);f[c][1]=QualityIntelligence.highpass(a.rate(),250);midBand[c][0]=QualityIntelligence.highpass(a.rate(),250);midBand[c][1]=QualityIntelligence.lowpass(a.rate(),1500);f[c][2]=QualityIntelligence.highpass(a.rate(),2000);}
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();double x=a.pcm()[i*a.channels()],y=a.channels()==2?a.pcm()[i*2+1]:x;total+=(x*x+y*y)*.5;
            for(int k=0;k<3;k++){double l=f[0][k].tick(x),r=f[1][k].tick(y);if(k==1){l=midBand[0][1].tick(midBand[0][0].tick(l));r=midBand[1][1].tick(midBand[1][0].tick(r));}double m=(l+r)*.5,s=(l-r)*.5;side[k]+=s*s;mid[k]+=m*m;l2[k]+=l*l;r2[k]+=r*r;cross[k]+=l*r;}}
        double[] corr=new double[3],share=new double[3];for(int k=0;k<3;k++){corr[k]=l2[k]*r2[k]>1e-20?cross[k]/Math.sqrt(l2[k]*r2[k]):1;share[k]=(side[k]+mid[k])/Math.max(1e-20,total);side[k]/=Math.max(1e-20,side[k]+mid[k]);}
        return new Stereo(side,corr,share);
    }
    static boolean stereoEligible(Stereo s){return s.totalShare()[0]>.025&&s.sideShare()[0]>.06&&s.corr()[0]<.88;}
    static Check stereoCheck(Stereo s,Stereo out){return stereoCheck(s,out,false);}
    static Check stereoCheck(Stereo s,Stereo out,boolean strict){
        double reduction=ratio(s.sideShare()[0],out.sideShare()[0]),mid=Math.abs(ratio(s.sideShare()[1],out.sideShare()[1])),hi=Math.abs(ratio(s.sideShare()[2],out.sideShare()[2]));
        return new Check(stereoEligible(s)&&reduction>=(strict?.25:.15)&&mid<=(strict?.25:.35)&&hi<=(strict?.15:.20)&&out.corr()[0]-s.corr()[0]>=(strict?.01:0),String.format(Locale.US,"low-band side fraction reduction %.3f dB; mid/high side change %.3f / %.3f dB; LF correlation %.3f → %.3f",reduction,mid,hi,s.corr()[0],out.corr()[0]));
    }
    static boolean stereoApply(Audio a,double strength)throws IOException{
        if(a.channels()!=2||strength<=0)return false;
        // Forward/backward low-pass: avoid phase rotation of the side component.
        // Use only a mono temporary buffer; refuse the stage if the heap reserve is insufficient.
        Runtime rt=Runtime.getRuntime();long free=rt.maxMemory()-(rt.totalMemory()-rt.freeMemory());
        if(free<a.frames()*4L+16L*1024*1024)return false;
        float[] filtered;try{filtered=new float[a.frames()];}catch(OutOfMemoryError ignored){return false;}
        Biquad low=QualityIntelligence.lowpass(a.rate(),130);double mix=amp(-Math.min(1.5,1.5*strength))-1;
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();int j=i*2;filtered[i]=(float)low.tick((a.pcm()[j]-a.pcm()[j+1])*.5);}
        Biquad reverse=QualityIntelligence.lowpass(a.rate(),130);
        for(int i=a.frames()-1;i>=0;i--){if((i&16383)==0)interrupt();int j=i*2;double d=reverse.tick(filtered[i])*mix;a.pcm()[j]=(float)(a.pcm()[j]+d);a.pcm()[j+1]=(float)(a.pcm()[j+1]-d);}
        return true;
    }
    // Paired stationary line power relative to total window energy, identical time/frequency positions.
    static double lineShare(Audio a,double hz)throws IOException{
        int n=Math.min(a.rate(),a.frames()),count=Math.min(12,Math.max(1,a.frames()/n));double co=2*Math.cos(2*Math.PI*hz/a.rate()),sum=0,energy=0;
        double[] win=new double[n];for(int i=0;i<n;i++)win[i]=.5-.5*Math.cos(2*Math.PI*i/Math.max(1,n-1));
        for(int k=0;k<count;k++){interrupt();int start=(int)((long)k*(a.frames()-n)/Math.max(1,count-1));
            for(int c=0;c<a.channels();c++){double q1=0,q2=0;for(int i=0;i<n;i++){double x=a.pcm()[(start+i)*a.channels()+c]*win[i],q=x+co*q1-q2;q2=q1;q1=q;energy+=x*x;}sum+=Math.max(0,q1*q1+q2*q2-co*q1*q2);}}
        return sum/Math.max(1e-20,energy*n);
    }
}
