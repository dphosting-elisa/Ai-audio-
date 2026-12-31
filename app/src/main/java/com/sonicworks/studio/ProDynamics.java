package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Conservative linked stereo DSP. No claims of learned perceptual or instrument recognition. */
final class ProDynamics {
    record Bands(double[][] share,double[] rms,boolean[] valid,boolean[][] events,int count){}
    record Outcome(double[] maxCut,int active,String name){
        String describe(){return String.format(Locale.US,"%s: max component cuts %.2f / %.2f / %.2f dB; %d active control blocks.",name,maxCut[0],maxCut[1],maxCut[2],active);}
    }
    static final class Split {
        final Biquad low,upper;
        Split(int rate){low=QualityIntelligence.lowpass(rate,180);upper=QualityIntelligence.lowpass(rate,3200);}
        void tick(double x,double[] out){double l=low.tick(x),u=upper.tick(x);out[0]=l;out[1]=u-l;out[2]=x-u;}
    }
    static Bands measure(Audio a)throws IOException{
        int block=Math.max(1,a.rate()/20),n=a.frames()/block,ch=a.channels();
        double[][] share=new double[3][n];double[] rms=new double[n];boolean[] valid=new boolean[n];boolean[][] events=new boolean[3][n];
        Split[] f=new Split[ch];for(int c=0;c<ch;c++)f[c]=new Split(a.rate());double max=0;final float[] pcm=a.pcm();
        // Explicit block boundaries replace a per-frame remainder operation.
        for(int b=0,pos=0;b<n;b++){
            interrupt();double total=0,s0=0,s1=0,s2=0;
            for(int i=0;i<block;i++)for(int c=0;c<ch;c++){
                double x=pcm[pos++],l=f[c].low.tick(x),u=f[c].upper.tick(x),mid=u-l,hi=x-u;
                total+=x*x;s0+=l*l;s1+=mid*mid;s2+=hi*hi;
            }
            rms[b]=total/(block*ch);max=Math.max(max,rms[b]);double den=Math.max(1e-20,total);
            share[0][b]=s0/den;share[1][b]=s1/den;share[2][b]=s2/den;
        }
        int active=0;for(int i=0;i<n;i++)if(rms[i]>Math.max(1e-8,max*.003)){valid[i]=true;active++;}
        int count=0;
        for(int k=0;k<3;k++){double[] good=new double[active];int used=0;for(int i=0;i<n;i++)if(valid[i])good[used++]=share[k][i];double median=QualityIntelligence.percentile(good,used,.5);
            double floor=k==0?.08:k==1?.10:.04;double threshold=Math.max(floor,median*2.2);int hits=0;
            for(int i=0;i<n;i++)if(valid[i]&&share[k][i]>threshold){events[k][i]=true;hits++;}
            if(hits<5||hits>active*.35)Arrays.fill(events[k],false);else count+=hits;}
        return new Bands(share,rms,valid,events,count);
    }
    static Outcome apply(Audio a,Bands b,double strength)throws IOException{
        int ch=a.channels(),rate=a.rate(),block=Math.max(1,rate/20);double[] max=new double[3],minGain=new double[3];double attack=1-Math.exp(-1.0/(rate*.018)),release=1-Math.exp(-1.0/(rate*.085));
        Split[] f=new Split[ch];for(int c=0;c<ch;c++)f[c]=new Split(rate);int active=0;final float[] pcm=a.pcm();
        if(strength<=0||b.count()==0)return new Outcome(max,0,"Linked complementary dynamics");double cut=amp(-1.2*strength)-1;
        double g0=0,g1=0,g2=0,m0=0,m1=0,m2=0;
        for(int base=0,idx=0,pos=0;base<a.frames();base+=block,idx++){
            interrupt();boolean h0=idx<b.valid().length&&b.events()[0][idx],h1=idx<b.valid().length&&b.events()[1][idx],h2=idx<b.valid().length&&b.events()[2][idx];
            double t0=h0?cut:0,t1=h1?cut:0,t2=h2?cut:0;if(h0||h1||h2)active++;
            int count=Math.min(block,a.frames()-base);
            for(int i=0;i<count;i++){
                g0+=(Math.abs(t0)>Math.abs(g0)?attack:release)*(t0-g0);m0=Math.min(m0,g0);
                g1+=(Math.abs(t1)>Math.abs(g1)?attack:release)*(t1-g1);m1=Math.min(m1,g1);
                g2+=(Math.abs(t2)>Math.abs(g2)?attack:release)*(t2-g2);m2=Math.min(m2,g2);
                for(int c=0;c<ch;c++){double x=pcm[pos],low=f[c].low.tick(x),upper=f[c].upper.tick(x);pcm[pos++]=(float)(x+low*g0+(upper-low)*g1+(x-upper)*g2);}
            }
        }
        minGain[0]=m0;minGain[1]=m1;minGain[2]=m2;
        for(int k=0;k<3;k++)max[k]=-db(1+minGain[k]);
        return new Outcome(max,active,"Linked complementary dynamics");
    }
    static ExpansionEvidence.Check verify(Bands src,Bands out){return verify(src,out,false);}
    static ExpansionEvidence.Check verify(Bands src,Bands out,boolean strict){
        double target=0,other=0;int nt=0,no=0;
        for(int k=0;k<3;k++)for(int i=0;i<src.valid().length;i++)if(src.valid()[i]){
            double d=ExpansionEvidence.ratio(src.share()[k][i],out.share()[k][i]);
            if(src.events()[k][i]){target+=d;nt++;}else{other+=Math.abs(d);no++;}
        }
        target/=Math.max(1,nt);other/=Math.max(1,no);
        return new ExpansionEvidence.Check(nt>=5&&no>=10&&target>=(strict?.16:.12)&&other<=(strict?.12:.25)&&target-other>=(strict?.12:.07),String.format(Locale.US,"Fixed band-event attenuation %.3f dB (%d); other-band change %.3f dB (%d)",target,nt,other,no));
    }
    record Masking(double ratio,int active,int masked){
        String describe(){return String.format(Locale.US,"Adjacent-band dominance proxy: %.2f dB average low-mid/presence ratio; %d of %d active 100 ms blocks show strong low-mid dominance. Not a psychoacoustic masking or vocal detector.",ratio,masked,active);}
    }
    static Masking masking(Audio a)throws IOException{
        if(a.rate()<16000||a.frames()<a.rate()*2L)return new Masking(0,0,0);
        var c=ProducerV4.context(a);double sum=0;int n=0,masked=0;
        for(int i=0;i<c.valid().length;i++)if(c.valid()[i]&&c.baseline().presence()[i]>.005){double d=ExpansionEvidence.ratio(c.baseline().low()[i],c.baseline().presence()[i]);sum+=d;n++;if(d>5&&c.baseline().low()[i]>.08)masked++;}
        return new Masking(sum/Math.max(1,n),n,masked);
    }
}
