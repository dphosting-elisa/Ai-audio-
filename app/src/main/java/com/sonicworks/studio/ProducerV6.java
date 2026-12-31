package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Bounded interaction search, reuses qualified singles and measures actual marginal contributions. */
final class ProducerV6 {
    static final int MAX_PAIR_TRIALS=5,MAX_NEW_SINGLES=4;
    record Variant(double first,double second,boolean reverse){}
    static List<Variant> variants(double a,double b){
        LinkedHashSet<Variant> list=new LinkedHashSet<>();
        list.add(new Variant(a,b,false));
        // Stereo is normally last, but the inverse ordering may preserve a different balance.
        list.add(new Variant(a,b,true));
        if(b<1)list.add(new Variant(a,1,false));
        if(a>.4&&b<1)list.add(new Variant(a==1?.7:.4,1,false));
        if(a>.4)list.add(new Variant(a==1?.7:.4,b,false));
        if(b<1)list.add(new Variant(a,1,true));
        if(a<1)list.add(new Variant(1,b,false));
        return new ArrayList<>(list);
    }
    private static String key(String mode,double amount){return mode+":"+amount;}
    private static double threshold(String mode){return mode.equals("Dynamic Presence")?.10:mode.equals("Stereo Precision")?.12:.15;}
    static double pairMerit(ProducerV5.PairCheck check,double a,double b,String first,String second){
        if(!check.eligible())return Double.NEGATIVE_INFINITY;
        double x=Math.min(check.totalFirst().benefit(),check.incrementalFirst().benefit())/threshold(first);
        double y=Math.min(check.totalSecond().benefit(),check.incrementalSecond().benefit())/threshold(second);
        // Prefer balanced margins, then lower combined intervention. Not a listening score.
        return Math.min(2,Math.min(x,y))-.30*(a+b);
    }
    static ProducerV5.Screen screen(Audio source,ProducerPro.Plan proposal,QualityIntelligence.Signature signature,double strength,double corr)throws IOException{
        List<ProducerV4.Qualified> qualified=new ArrayList<>();
        var singles=ProducerV4.screen(source,proposal,signature,strength,corr,qualified);
        var chosen=new ProducerV5.Plan(singles.selected(),null);
        StringBuilder report=new StringBuilder("v6 interaction search: fixed source masks, maximum five pair trials and four new single-strength trials.\n").append(singles.report()).append("\n");
        if(!chosen.active()||qualified.size()<2)return new ProducerV5.Screen(chosen,singles.context(),report.append("v6: fewer than two independently qualified processors.").toString());
        qualified.sort((a,b)->Double.compare(b.choice().merit(),a.choice().merit()));
        Map<String,ProducerV4.Qualified> cache=new HashMap<>();Set<String> rejected=new HashSet<>();
        for(var q:qualified)cache.put(key(q.choice().mode(),q.choice().fraction()),q);
        var primary=qualified.get(0);int trials=0,newSingles=0;double best=Double.NEGATIVE_INFINITY;
        outer:for(int j=1;j<qualified.size();j++){
            var secondary=qualified.get(j);if(!ProducerV5.compatible(primary.choice().mode(),secondary.choice().mode()))continue;
            var first=primary;var second=secondary;
            if(first.choice().mode().equals("Stereo Precision")){first=secondary;second=primary;}
            String am=first.choice().mode(),bm=second.choice().mode();
            for(Variant v:variants(first.choice().fraction(),second.choice().fraction())){
                if(trials>=MAX_PAIR_TRIALS)break outer;
                String ak=key(am,v.first()),bk=key(bm,v.second());
                if(rejected.contains(ak)||rejected.contains(bk))continue;
                String[] modes={am,bm};double[] fractions={v.first(),v.second()};String[] keys={ak,bk};
                boolean eligible=true;
                for(int i=0;i<2;i++)if(!cache.containsKey(keys[i])){
                    if(newSingles>=MAX_NEW_SINGLES){eligible=false;break;}
                    newSingles++;var stats=ProducerV4.trial(source,singles.context(),modes[i],strength*.65*fractions[i],corr);
                    var check=ProducerV4.evaluate(singles.context(),stats,modes[i]);
                    report.append(String.format(Locale.US,"v6 requalified single %s %.0f%%: %s • %s\n",modes[i],fractions[i]*100,check.description(),check.eligible()?"eligible":"rejected"));
                    if(!check.eligible()){rejected.add(keys[i]);eligible=false;break;}
                    cache.put(keys[i],new ProducerV4.Qualified(new ProducerV4.Choice(modes[i],fractions[i],Math.min(3,check.benefit()/threshold(modes[i]))-.25*fractions[i],check.description()),stats));
                }
                if(!eligible)continue;
                var qa=cache.get(ak);var qb=cache.get(bk);
                if(v.reverse()){var temp=qa;qa=qb;qb=temp;}
                var plan=new ProducerV5.Plan(qa.choice(),qb.choice());trials++;
                var combined=ProducerV5.trial(source,singles.context(),plan,strength,corr);
                var check=ProducerV5.pairCheckFixed(singles.context(),qa,qb,combined);
                double merit=pairMerit(check,qa.choice().fraction(),qb.choice().fraction(),qa.choice().mode(),qb.choice().mode());
                report.append("v6 pair ").append(trials).append(" order: ").append(plan.describe()).append("\n").append(check.describe()).append("\n");
                if(check.eligible()&&merit>best){best=merit;chosen=plan;}
                // Once the original-strength pair passes, avoid extra intervention.
                if(check.eligible()&&v.first()==first.choice().fraction()&&v.second()==second.choice().fraction())break outer;
            }
        }
        report.append(String.format(Locale.US,"v6 search completed: %d pair trials, %d additional single trials. %s\nv6 shortlisted: ",trials,newSingles,chosen.paired()?"Verified combination.":"No verified combination; best original single retained.")).append(chosen.describe());
        return new ProducerV5.Screen(chosen,singles.context(),report.toString());
    }
}
