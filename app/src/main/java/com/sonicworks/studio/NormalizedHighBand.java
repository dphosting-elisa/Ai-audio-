package com.sonicworks.studio;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Experimental detector. Equal density floors and robust contrast normalization;
 * existing high-frequency frozen verification still required. */
final class NormalizedHighBand {
    // Integrate the squared response of the actual RBJ constant-peak bandpass.
    static double bandwidth(int rate,double hz){
        double w=2*Math.PI*hz/rate,alpha=Math.sin(w)/2,c=Math.cos(w),sum=0;int n=4096;
        for(int i=0;i<n;i++){
            double t=Math.PI*(i+.5)/n,cs=Math.cos(t),sn=Math.sin(t);
            double re=2*(cs-c),im=2*alpha*sn;
            sum+=im*im/Math.max(1e-30,re*re+im*im);
        }
        return sum*rate/(2.0*n);
    }
    static double contrast(HighFrequencyCorrection.Measure m,int b,int r,double[] bw){
        double target=m.share()[b][r]/bw[b],ref=0;int n=0;
        for(int k=0;k<bw.length;k++)if(k!=b&&bw[k]>0){ref+=m.share()[k][r]/bw[k];n++;}
        return ExpansionEvidence.ratio(target,Math.max(.025/4800,ref/Math.max(1,n)));
    }
    record Ranked(HighFrequencyCorrection.Plan plan,double score){}
    static HighFrequencyCorrection.Plan plan(HighFrequencyCorrection.Measure m,int rate,double strength,boolean strict,StringBuilder audit){
        var list=ranked(m,rate,strength,strict,audit);
        return list.isEmpty()?new HighFrequencyCorrection.Plan(m,-1,new boolean[m.energy().length],new boolean[m.energy().length],0,0,0,0,0,strict):list.get(0).plan();
    }
    static List<Ranked> ranked(HighFrequencyCorrection.Measure m,int rate,double strength,boolean strict,StringBuilder audit){
        int n=m.energy().length;double max=0;for(double e:m.energy())max=Math.max(max,e);
        ArrayList<Ranked> plans=new ArrayList<>();
        if(rate<24000||strength<=0)return plans;
        double[] bw=new double[4];for(int b=0;b<4;b++)if(HighFrequencyCorrection.F[b]<rate*.43)bw[b]=bandwidth(rate,HighFrequencyCorrection.F[b]);
        double refBw=bandwidth(rate,4800);
        for(int b=0;b<4;b++){
            if(bw[b]<=0)continue;
            boolean[] eligible=new boolean[n],raw=new boolean[n],target=new boolean[n];double[] v=new double[n],sh=new double[n],legacy=new double[n];int used=0;
            double absolute=.025*bw[b]/refBw;
            for(int r=0;r<n;r++)if(m.energy()[r]>Math.max(1e-8,max*.003)&&HighFrequencyCorrection.reference(m,b,r)>.025&&m.share()[b][r]>.004){
                eligible[r]=true;v[used]=contrast(m,b,r,bw);sh[used]=m.share()[b][r];legacy[used++]=HighFrequencyCorrection.ratio(m,b,r);
            }
            if(used<80){audit.append(String.format(Locale.US,"%.0f Hz: insufficient eligible (%d); ",HighFrequencyCorrection.F[b],used));continue;}
            double med=QualityIntelligence.percentile(v,used,.5),sm=QualityIntelligence.percentile(sh,used,.5),lm=QualityIntelligence.percentile(legacy,used,.5);
            double[] dev=new double[used];for(int j=0;j<used;j++)dev[j]=Math.abs(v[j]-med);
            double scale=Math.max(1.5,1.4826*QualityIntelligence.percentile(dev,used,.5));
            double threshold=med+Math.max(strict?5:4,2.5*scale),floor=Math.max(absolute,sm*1.8);
            for(int r=1;r<n;r++)raw[r]=eligible[r]&&!HighFrequencyCorrection.transientBlock(m,r)&&!HighFrequencyCorrection.transientBlock(m,r-1)&&contrast(m,b,r,bw)>=threshold&&m.share()[b][r]>=floor&&HighFrequencyCorrection.ratio(m,b,r)>=lm+(strict?5:4);
            int hits=0;double excess=0;for(int r=0;r<n;r++)if(raw[r]&&((r>0&&raw[r-1])||(r+1<n&&raw[r+1]))){target[r]=true;hits++;excess+=(contrast(m,b,r,bw)-med)/scale;}
            int controls=used-hits;boolean ok=hits>=6&&controls>=20&&hits<=used*.12;
            double score=hits==0?0:excess/hits*Math.sqrt(hits/(double)used);
            audit.append(String.format(Locale.US,"%.0f Hz: ENBW %.1f Hz, %d/%d targets, density contrast median %.3f, threshold %.3f, scale %.3f dB, share floor %.4f, score %.6f, %s; ",HighFrequencyCorrection.F[b],bw[b],hits,used,med,threshold,scale,floor,score,ok?"qualified":"ineligible"));
            if(ok&&score>0)plans.add(new Ranked(new HighFrequencyCorrection.Plan(m,b,eligible,target,hits,controls,lm,lm+(strict?5:4),Math.min(strict?.65:.85,1.4*strength),strict),score));
        }
        plans.sort(Comparator.comparingDouble(Ranked::score).reversed());return List.copyOf(plans);
    }
}
