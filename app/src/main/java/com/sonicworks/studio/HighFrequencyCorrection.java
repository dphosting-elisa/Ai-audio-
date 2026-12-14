package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Linked high-band event correction. Short-time spectral proxies, not vocal recognition. */
final class HighFrequencyCorrection {
    static final double[] F={3000,4800,7200,10000};
    record Measure(double[][] share,double[] energy,double[] crest,double[] rise,double[] edge){}
    record Plan(Measure source,int band,boolean[] eligible,boolean[] target,int hits,int controls,double median,double threshold,double cut,boolean strict){
        boolean active(){return band>=0&&hits>=6&&controls>=20&&cut>0;}
        String describe(){return active()?String.format(Locale.US,"%s %.0f Hz, Q 1.0; %d target / %d comparison 40 ms blocks; ratio median %.2f dB, threshold %.2f dB; max cut %.2f dB. Transient-onset veto; not a vocal detector.",band<2?"Harshness-like":"Sibilance-like",F[band],hits,controls,median,threshold,cut):"No qualifying sustained high-band events with sufficient comparison material.";
        }
    }
    static Measure measure(Audio a)throws IOException{
        int rate=a.rate(),ch=a.channels(),block=Math.max(1,rate/25),n=a.frames()/block;
        double[][] shares=new double[F.length][n];double[] e=new double[n],crest=new double[n],rise=new double[n],edge=new double[n];
        Biquad[][] f=new Biquad[ch][F.length];for(int c=0;c<ch;c++)for(int b=0;b<F.length;b++)if(F[b]<rate*.43)f[c][b]=SectionIntelligence.band(rate,F[b],1.0);
        double prev=0;final float[] pcm=a.pcm();
        // Common stereo/mono path: explicit filter states, scalar accumulators, one PCM read.
        // Accumulate each band's power in exactly the original frame/channel order.
        if(ch==1||ch==2){
            Biquad l0=f[0][0],l1=f[0][1],l2=f[0][2],l3=f[0][3];
            Biquad r0=ch==2?f[1][0]:null,r1=ch==2?f[1][1]:null,r2=ch==2?f[1][2]:null,r3=ch==2?f[1][3]:null;
            boolean stereo=ch==2;
            for(int r=0,pos=0;r<n;r++){
                interrupt();double sum=0,peak=0,first=0,last=0,s0=0,s1=0,s2=0,s3=0;
                for(int x=0;x<block;x++){
                    double v=pcm[pos++],power=v*v,y;sum+=power;peak=Math.max(peak,Math.abs(v));if(x<block/4)first+=power;if(x>=block*3/4)last+=power;
                    if(l0!=null){y=l0.tick(v);s0+=y*y;}if(l1!=null){y=l1.tick(v);s1+=y*y;}if(l2!=null){y=l2.tick(v);s2+=y*y;}if(l3!=null){y=l3.tick(v);s3+=y*y;}
                    if(stereo){
                        v=pcm[pos++];power=v*v;sum+=power;peak=Math.max(peak,Math.abs(v));if(x<block/4)first+=power;if(x>=block*3/4)last+=power;
                        if(r0!=null){y=r0.tick(v);s0+=y*y;}if(r1!=null){y=r1.tick(v);s1+=y*y;}if(r2!=null){y=r2.tick(v);s2+=y*y;}if(r3!=null){y=r3.tick(v);s3+=y*y;}
                    }
                }
                e[r]=sum/(block*(double)ch);crest[r]=db(peak/Math.max(1e-15,Math.sqrt(e[r])));
                rise[r]=ExpansionEvidence.ratio(e[r],Math.max(1e-12,prev));prev=e[r];edge[r]=ExpansionEvidence.ratio(first,Math.max(1e-12,last));
                double denom=Math.max(1e-20,sum);shares[0][r]=s0/denom;shares[1][r]=s1/denom;shares[2][r]=s2/denom;shares[3][r]=s3/denom;
            }
        }else{
            double[] ss=new double[F.length];
            for(int r=0;r<n;r++){interrupt();Arrays.fill(ss,0);double sum=0,peak=0,first=0,last=0;
                for(int x=0;x<block;x++)for(int c=0;c<ch;c++){double v=pcm[(r*block+x)*ch+c],power=v*v;sum+=power;peak=Math.max(peak,Math.abs(v));if(x<block/4)first+=power;if(x>=block*3/4)last+=power;
                    for(int b=0;b<F.length;b++)if(f[c][b]!=null){double y=f[c][b].tick(v);ss[b]+=y*y;}}
                e[r]=sum/(block*(double)ch);crest[r]=db(peak/Math.max(1e-15,Math.sqrt(e[r])));rise[r]=ExpansionEvidence.ratio(e[r],Math.max(1e-12,prev));prev=e[r];edge[r]=ExpansionEvidence.ratio(first,Math.max(1e-12,last));for(int b=0;b<F.length;b++)shares[b][r]=ss[b]/Math.max(1e-20,sum);
            }
        }
        return new Measure(shares,e,crest,rise,edge);
    }
    static double reference(Measure m,int b,int r){double sum=0;for(int k=0;k<F.length;k++)if(k!=b)sum+=m.share()[k][r];return Math.max(.025,sum);}
    static double ratio(Measure m,int b,int r){return ExpansionEvidence.ratio(m.share()[b][r],reference(m,b,r));}
    static boolean transientBlock(Measure m,int r){return m.crest()[r]>16||m.rise()[r]>5||m.edge()[r]>6;}
    static Plan plan(Measure m,int rate,double strength,boolean strict){return plan(m,rate,strength,strict,null);}
    static Plan plan(Measure m,int rate,double strength,boolean strict,StringBuilder audit){
        int n=m.energy().length;double max=0;for(double x:m.energy())max=Math.max(max,x);
        Plan best=new Plan(m,-1,new boolean[n],new boolean[n],0,0,0,0,0,strict);double bestScore=0;
        if(strength<=0||rate<24000)return best;
        for(int b=0;b<F.length;b++){
            if(F[b]>=rate*.43){if(audit!=null)audit.append(String.format(Locale.US,"%.0f Hz: outside supported rate; ",F[b]));continue;}
            boolean[] eligible=new boolean[n],raw=new boolean[n],target=new boolean[n];double[] rs=new double[n],ss=new double[n];int used=0;
            for(int r=0;r<n;r++)if(m.energy()[r]>Math.max(1e-8,max*.003)&&reference(m,b,r)>.025&&m.share()[b][r]>.004){eligible[r]=true;rs[used]=ratio(m,b,r);ss[used++]=m.share()[b][r];}
            if(used<80){if(audit!=null)audit.append(String.format(Locale.US,"%.0f Hz: %d eligible, insufficient; ",F[b],used));continue;}
            double med=QualityIntelligence.percentile(rs,used,.5),ms=QualityIntelligence.percentile(ss,used,.5),threshold=med+(strict?5:4);
            for(int r=1;r<n;r++)raw[r]=eligible[r]&&!transientBlock(m,r)&&!transientBlock(m,r-1)&&ratio(m,b,r)>=threshold&&m.share()[b][r]>=Math.max(b<2?.075:.045,ms*2.2);
            int hits=0;double excess=0;
            for(int r=0;r<n;r++)if(raw[r]&&((r>0&&raw[r-1])||(r+1<n&&raw[r+1]))){target[r]=true;hits++;excess+=ratio(m,b,r)-med;}
            int controls=used-hits;boolean qualified=hits>=6&&controls>=20&&hits<=used*.12;
            double score=hits==0?0:excess/hits*Math.sqrt(hits/(double)used);
            if(audit!=null)audit.append(String.format(Locale.US,"%.0f Hz: %d/%d targets, median %.3f dB, share floor %.4f, score %.6f, %s; ",F[b],hits,used,med,Math.max(b<2?.075:.045,ms*2.2),score,qualified?"qualified":"ineligible"));
            if(!qualified)continue;
            if(score>bestScore){bestScore=score;best=new Plan(m,b,eligible,target,hits,controls,med,threshold,Math.min(strict?.65:.85,1.4*strength),strict);}
        }
        return best;
    }
    static String apply(Audio a,Plan p)throws IOException{
        if(!p.active())return p.describe();
        int rate=a.rate(),ch=a.channels(),block=Math.max(1,rate/25);Biquad[] f=new Biquad[ch];for(int c=0;c<ch;c++)f[c]=SectionIntelligence.band(rate,F[p.band()],1.0);
        double gain=0,goal=0,cut=amp(-p.cut())-1,attack=1-Math.exp(-1.0/(rate*.012)),release=1-Math.exp(-1.0/(rate*.035));
        for(int i=0;i<a.frames();i++){if((i&16383)==0)interrupt();if(i%block==0){int r=i/block;goal=r<p.target().length&&p.target()[r]?cut:0;if(r<p.source().energy().length&&transientBlock(p.source(),r))goal=0;}gain+=(goal<gain?attack:release)*(goal-gain);
            for(int c=0;c<ch;c++){int j=i*ch+c;double x=a.pcm()[j];a.pcm()[j]=(float)(x+gain*f[c].tick(x));}}
        return p.describe();
    }
    record Verification(ExpansionEvidence.Check check,double margin){}
    static ExpansionEvidence.Check verify(Plan p,Measure out){return verification(p,out).check();}
    static Verification verification(Plan p,Measure out){
        if(!p.active())return new Verification(new ExpansionEvidence.Check(false,"No active high-frequency plan"),Double.NEGATIVE_INFINITY);
        double benefit=0,other=0,protectedChange=0,share=0;int nt=0,no=0,np=0;int b=p.band();Measure src=p.source();
        for(int r=0;r<p.target().length;r++){
            if(!p.eligible()[r])continue;
            double d=ratio(src,b,r)-ratio(out,b,r),s=ExpansionEvidence.ratio(src.share()[b][r],out.share()[b][r]);
            if(p.target()[r]){benefit+=d;share+=s;nt++;}else{other+=Math.abs(d);no++;if(transientBlock(src,r)){protectedChange+=Math.abs(s);np++;}}
        }
        benefit/=Math.max(1,nt);other/=Math.max(1,no);share/=Math.max(1,nt);protectedChange/=Math.max(1,np);
        boolean pass=nt>=6&&no>=20&&benefit>=(p.strict()?.18:.14)&&share>=.15&&other<=(p.strict()?.10:.15)&&benefit-other>=.10&&protectedChange<=.08;
        double margin=Math.min(Math.min(benefit-(p.strict()?.18:.14),share-.15),Math.min(Math.min((p.strict()?.10:.15)-other,benefit-other-.10),.08-protectedChange));
        if(nt<6||no<20)margin=Double.NEGATIVE_INFINITY;
        return new Verification(new ExpansionEvidence.Check(pass,String.format(Locale.US,"Frozen high-band contrast reduction %.3f dB (%d); other-region change %.3f dB (%d); target share reduction %.3f dB; protected transient share change %.3f dB (%d). No source classification.",benefit,nt,other,no,share,protectedChange,np)),margin);
    }
}
