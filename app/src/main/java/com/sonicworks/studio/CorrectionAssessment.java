package com.sonicworks.studio;
import java.io.IOException;
import java.util.Locale;
import static com.sonicworks.studio.AudioEngine.*;

/** Fixed original excerpt masks; descriptive tonal evidence, not a masking or source-separation model. */
final class CorrectionAssessment {
    record Tonal(ProducerV4.Context context,boolean[] eligible,boolean[] dominant,int count,int hits,double median,double p90){
        String describe(){return String.format(Locale.US,"Fixed-source tonal assessment: %d/%d eligible blocks show >5 dB low-mid dominance; median %.2f dB, p90 %.2f dB. Relative band-energy proxy only; intentional warmth not a defect.",hits,count,median,p90);}
    }
    record Comparison(boolean pass,String description){}
    static Tonal tonal(Audio a)throws IOException{
        var c=ProducerV4.context(a);var s=c.baseline();int n=c.valid().length,used=0,hits=0;
        boolean[] eligible=new boolean[n],dominant=new boolean[n];double[] ratios=new double[n];
        for(int i=0;i<n;i++)if(c.valid()[i]&&s.presence()[i]>.005){
            eligible[i]=true;double ratio=ExpansionEvidence.ratio(s.low()[i],s.presence()[i]);ratios[used++]=ratio;
            if(ratio>5&&s.low()[i]>.08){dominant[i]=true;hits++;}
        }
        return new Tonal(c,eligible,dominant,used,hits,QualityIntelligence.percentile(ratios,used,.5),QualityIntelligence.percentile(ratios,used,.9));
    }
    static Comparison compare(Tonal anchor,Audio a)throws IOException{
        var c=anchor.context();return compare(anchor,ProducerV4.measureTonal(a,c.starts(),c.length()));
    }
    static Comparison compare(Tonal anchor,ProducerV4.Stats out){
        var before=anchor.context().baseline();double target=0,other=0;int n=0,m=0;
        for(int i=0;i<anchor.eligible().length;i++)if(anchor.eligible()[i]){
            double old=ExpansionEvidence.ratio(before.low()[i],before.presence()[i]),now=ExpansionEvidence.ratio(out.low()[i],out.presence()[i]);
            if(anchor.dominant()[i]){target+=now-old;n++;}else{other+=Math.abs(now-old);m++;}
        }
        target/=Math.max(1,n);other/=Math.max(1,m);
        boolean pass=(n<10||target<=.25)&&(m<10||other<=.65);
        return new Comparison(pass,String.format(Locale.US,"Fixed-source tonal guard: dominance change %+.3f dB (%d target blocks); other-block absolute change %.3f dB (%d blocks). %s; not a listening score.",target,n,other,m,pass?"passed":"rejected"));
    }
}
