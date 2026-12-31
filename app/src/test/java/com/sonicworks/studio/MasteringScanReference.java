package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;
/** Frozen v0.41 implementations for exact equivalence tests only. */
final class MasteringScanReference {
    static HighFrequencyCorrection.Measure high(Audio a)throws IOException{
        int rate=a.rate(),ch=a.channels(),block=Math.max(1,rate/25),n=a.frames()/block;
        double[][] shares=new double[HighFrequencyCorrection.F.length][n];double[] e=new double[n],crest=new double[n],rise=new double[n],edge=new double[n];
        Biquad[][] f=new Biquad[ch][HighFrequencyCorrection.F.length];for(int c=0;c<ch;c++){for(int b=0;b<HighFrequencyCorrection.F.length;b++)if(HighFrequencyCorrection.F[b]<rate*.43)f[c][b]=SectionIntelligence.band(rate,HighFrequencyCorrection.F[b],1.0);}
        double prev=0;double[] s=new double[HighFrequencyCorrection.F.length];
        for(int r=0;r<n;r++){interrupt();Arrays.fill(s,0);double sum=0,peak=0,first=0,last=0;
            for(int i=0;i<block;i++)for(int c=0;c<ch;c++){double x=a.pcm()[(r*block+i)*ch+c];double power=x*x;sum+=power;peak=Math.max(peak,Math.abs(x));if(i<block/4)first+=power;if(i>=block*3/4)last+=power;
                for(int b=0;b<HighFrequencyCorrection.F.length;b++)if(f[c][b]!=null){double y=f[c][b].tick(x);s[b]+=y*y;}}
            e[r]=sum/(block*(double)ch);crest[r]=db(peak/Math.max(1e-15,Math.sqrt(e[r])));
            rise[r]=ExpansionEvidence.ratio(e[r],Math.max(1e-12,prev));prev=e[r];
            edge[r]=ExpansionEvidence.ratio(first,Math.max(1e-12,last));
            for(int b=0;b<HighFrequencyCorrection.F.length;b++)shares[b][r]=s[b]/Math.max(1e-20,sum);
        }
        return new HighFrequencyCorrection.Measure(shares,e,crest,rise,edge);
    }

    static ProDynamics.Bands multi(Audio a)throws IOException{
        int block=Math.max(1,a.rate()/20),n=a.frames()/block,ch=a.channels();
        double[][] share=new double[3][n];double[] rms=new double[n];boolean[] valid=new boolean[n];boolean[][] events=new boolean[3][n];
        ProDynamics.Split[] f=new ProDynamics.Split[ch];for(int c=0;c<ch;c++)f[c]=new ProDynamics.Split(a.rate());double[] part=new double[3],sum=new double[3];double total=0,max=0;
        for(int i=0;i<n*block;i++){if((i&16383)==0)interrupt();for(int c=0;c<ch;c++){double x=a.pcm()[i*ch+c];f[c].tick(x,part);total+=x*x;for(int k=0;k<3;k++)sum[k]+=part[k]*part[k];}
            if((i+1)%block==0){int b=i/block;rms[b]=total/(block*ch);max=Math.max(max,rms[b]);for(int k=0;k<3;k++){share[k][b]=sum[k]/Math.max(1e-20,total);sum[k]=0;}total=0;}}
        int active=0;for(int i=0;i<n;i++)if(rms[i]>Math.max(1e-8,max*.003)){valid[i]=true;active++;}
        int count=0;
        for(int k=0;k<3;k++){double[] good=new double[active];int used=0;for(int i=0;i<n;i++)if(valid[i])good[used++]=share[k][i];double median=QualityIntelligence.percentile(good,used,.5);
            double floor=k==0?.08:k==1?.10:.04;double threshold=Math.max(floor,median*2.2);int hits=0;
            for(int i=0;i<n;i++)if(valid[i]&&share[k][i]>threshold){events[k][i]=true;hits++;}
            if(hits<5||hits>active*.35)Arrays.fill(events[k],false);else count+=hits;}
        return new ProDynamics.Bands(share,rms,valid,events,count);
    }
    static ProDynamics.Outcome apply(Audio a,ProDynamics.Bands b,double strength)throws IOException{
        int ch=a.channels(),rate=a.rate(),block=Math.max(1,rate/20);double[] goal=new double[3],g=new double[3],max=new double[3],minGain=new double[3];double attack=1-Math.exp(-1.0/(rate*.018)),release=1-Math.exp(-1.0/(rate*.085));
        ProDynamics.Split[] f=new ProDynamics.Split[ch];for(int c=0;c<ch;c++)f[c]=new ProDynamics.Split(rate);double[] part=new double[3];int active=0;
        if(strength<=0||b.count()==0)return new ProDynamics.Outcome(max,0,"Linked complementary dynamics");double cut=amp(-1.2*strength)-1;
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();int idx=i/block;
            if(i%block==0){boolean any=false;for(int k=0;k<3;k++){boolean hit=idx<b.valid().length&&b.events()[k][idx];goal[k]=hit?cut:0;any|=hit;}if(any)active++;}
            for(int k=0;k<3;k++){g[k]+=(Math.abs(goal[k])>Math.abs(g[k])?attack:release)*(goal[k]-g[k]);minGain[k]=Math.min(minGain[k],g[k]);}
            for(int c=0;c<ch;c++){int j=i*ch+c;double x=a.pcm()[j];f[c].tick(x,part);a.pcm()[j]=(float)(x+part[0]*g[0]+part[1]*g[1]+part[2]*g[2]);}
        }
        for(int k=0;k<3;k++)max[k]=-db(1+minGain[k]);
        return new ProDynamics.Outcome(max,active,"Linked complementary dynamics");
    }

}
