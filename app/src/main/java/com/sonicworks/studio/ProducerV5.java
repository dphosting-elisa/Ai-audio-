package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Two-processor maximum, independently qualified strengths, fixed source masks. */
final class ProducerV5 {
    record Plan(ProducerV4.Choice first,ProducerV4.Choice second){
        boolean active(){return first!=null&&first.active();}
        boolean paired(){return active()&&second!=null&&second.active();}
        String describe(){return !active()?"Preservation: no verified processor.":first.describe()+(paired()?" + "+second.describe():"");}
    }
    record Screen(Plan selected,ProducerV4.Context context,String report){}
    record PairCheck(ProducerV4.Check totalFirst,ProducerV4.Check totalSecond,ProducerV4.Check incrementalFirst,ProducerV4.Check incrementalSecond,boolean eligible){
        String describe(){return "Combined first objective: "+totalFirst.description()+"; second objective: "+totalSecond.description()+"\nMarginal first vs second-only: "+incrementalFirst.description()+"\nMarginal second vs first-only: "+incrementalSecond.description()+" • "+(eligible?"pair eligible":"pair rejected");}
    }
    static boolean compatible(String a,String b){
        // Avoid overlap between low-frequency boost and compression, or competing high-frequency processors.
        // Stereo Precision includes bass-side attenuation; don't combine it with Dynamic Bass.
        return !a.equals(b)&&((a.equals("Dynamic Presence")&&b.equals("Stereo Precision"))||(b.equals("Dynamic Presence")&&a.equals("Stereo Precision"))||
            (a.equals("Dynamic Presence")&&b.equals("Dynamic Bass"))||(b.equals("Dynamic Presence")&&a.equals("Dynamic Bass"))||
            (a.equals("Stereo Precision")&&b.equals("Intelligent De-Esser"))||(b.equals("Stereo Precision")&&a.equals("Intelligent De-Esser")));
    }
    private static ProducerV4.Context anchored(ProducerV4.Context source,ProducerV4.Stats baseline){
        return new ProducerV4.Context(source.starts(),source.length(),baseline,source.valid(),source.lowEvents(),source.highEvents(),source.bassWeak());
    }
    static PairCheck pairCheck(ProducerV4.Context c,ProducerV4.Qualified a,ProducerV4.Qualified b,ProducerV4.Stats combined){
        var ta=ProducerV4.evaluate(c,combined,a.choice().mode());var tb=ProducerV4.evaluate(c,combined,b.choice().mode());
        var ma=ProducerV4.evaluate(anchored(c,b.stats()),combined,a.choice().mode());var mb=ProducerV4.evaluate(anchored(c,a.stats()),combined,b.choice().mode());
        // Require each processor to meet its own threshold both in total and marginally.
        return new PairCheck(ta,tb,ma,mb,ta.eligible()&&tb.eligible()&&ma.eligible()&&mb.eligible());
    }
    static PairCheck pairCheckFixed(ProducerV4.Context c,ProducerV4.Qualified a,ProducerV4.Qualified b,ProducerV4.Stats combined){
        var ta=ProducerV4.evaluate(c,combined,a.choice().mode());var tb=ProducerV4.evaluate(c,combined,b.choice().mode());
        var ma=ProducerV4.evaluateAnchored(anchored(c,b.stats()),combined,a.choice().mode(),c.baseline());var mb=ProducerV4.evaluateAnchored(anchored(c,a.stats()),combined,b.choice().mode(),c.baseline());
        return new PairCheck(ta,tb,ma,mb,ta.eligible()&&tb.eligible()&&ma.eligible()&&mb.eligible());
    }
    static void apply(Audio a,Plan plan,double strength,double corr)throws IOException{
        if(!plan.active())return;
        ProducerV4.apply(a,plan.first().mode(),strength*.65*plan.first().fraction(),corr);
        if(plan.paired())ProducerV4.apply(a,plan.second().mode(),strength*.65*plan.second().fraction(),corr);
    }
    static ProducerV4.Stats trial(Audio source,ProducerV4.Context c,Plan plan,double strength,double corr)throws IOException{
        int ch=source.channels(),per=c.baseline().rms().length/c.starts().length,n=per*c.starts().length;
        double[][] all=new double[8][n];float[] pcm=new float[c.length()*ch];Audio clip=new Audio(pcm,source.rate(),ch);
        int pos=0;for(int start:c.starts()){interrupt();System.arraycopy(source.pcm(),start*ch,pcm,0,pcm.length);
            apply(clip,plan,strength,corr);
            var t=ProducerV4.measure(clip,new int[]{0},c.length());double[][] ar={t.bass(),t.low(),t.high(),t.presence(),t.rms(),t.side(),t.lowSide(),t.mid()};
            for(int k=0;k<8;k++)System.arraycopy(ar[k],0,all[k],pos,per);pos+=per;
        }
        return new ProducerV4.Stats(all[0],all[1],all[2],all[3],all[4],all[5],all[6],all[7]);
    }
    static Screen screen(Audio source,ProducerPro.Plan proposal,QualityIntelligence.Signature signature,double strength,double corr)throws IOException{
        List<ProducerV4.Qualified> qualified=new ArrayList<>();
        ProducerV4.Screen singles=ProducerV4.screen(source,proposal,signature,strength,corr,qualified);
        Plan chosen=new Plan(singles.selected(),null);
        StringBuilder report=new StringBuilder("v5 independent strength search (v4 single-trial rules):\n").append(singles.report()).append("\n");
        if(!chosen.active()||qualified.size()<2)return new Screen(chosen,singles.context(),report.append("v5: fewer than two qualified processors; single or preservation path.").toString());
        qualified.sort((a,b)->Double.compare(b.choice().merit(),a.choice().merit()));
        var primary=qualified.get(0);int tested=0;
        for(int i=1;i<qualified.size()&&tested<2;i++){
            var secondary=qualified.get(i);if(!compatible(primary.choice().mode(),secondary.choice().mode())){report.append("Pair skipped (overlapping or unvalidated objectives): ").append(primary.choice().mode()).append(" + ").append(secondary.choice().mode()).append("\n");continue;}
            tested++;
            // Fixed ordering: center/bass before stereo, de-esser before stereo.
            var first=primary;var second=secondary;
            if(first.choice().mode().equals("Stereo Precision")){first=secondary;second=primary;}
            Plan pair=new Plan(first.choice(),second.choice());var combined=trial(source,singles.context(),pair,strength,corr);
            PairCheck check=pairCheck(singles.context(),first,second,combined);
            report.append("v5 pair: ").append(pair.describe()).append("\n").append(check.describe()).append("\n");
            if(check.eligible()){chosen=pair;break;}
        }
        report.append("v5 shortlisted: ").append(chosen.describe());return new Screen(chosen,singles.context(),report.toString());
    }
    static boolean verify(Screen screen,Audio output,StringBuilder report)throws IOException{
        var c=screen.context();var plan=screen.selected();var stats=ProducerV4.measure(output,c.starts(),c.length());
        var a=ProducerV4.evaluate(c,stats,plan.first().mode());report.append("v5 full-render first: ").append(a.description()).append(a.eligible()?" • eligible":" • rejected");
        if(!plan.paired())return a.eligible();
        var b=ProducerV4.evaluate(c,stats,plan.second().mode());report.append("\nv5 full-render second: ").append(b.description()).append(b.eligible()?" • eligible":" • rejected");
        // Full-render verifies total benefit per objective; marginal checks are performed on excerpts only.
        return a.eligible()&&b.eligible();
    }
}
