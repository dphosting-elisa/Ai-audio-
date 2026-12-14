package com.sonicworks.studio;
import java.io.IOException;
import java.util.*;
import static com.sonicworks.studio.AudioEngine.*;

/** Frozen accepted repair objectives, never an estimate of ground-truth original waveform. */
final class RestorationProof {
    record Local(LocalRestoration.Event event,double boundary,double flank,double peak){}
    record Global(String kind,int hz,double original,double minimumDb){}
    final ArrayList<Local> local=new ArrayList<>();
    final ArrayList<Global> global=new ArrayList<>();
    static double flank(Audio a,LocalRestoration.Event e){
        double sum=0;for(int i:new int[]{e.start()-2,e.start()-1,e.end(),e.end()+1}){
            double x=LocalRestoration.sample(a,e.channel(),i);sum+=x*x;
        }return Math.sqrt(sum/4);
    }
    static double peak(Audio a,LocalRestoration.Event e){
        double p=0;for(int i=e.start();i<e.end();i++)p=Math.max(p,Math.abs(LocalRestoration.sample(a,e.channel(),i)));return p;
    }
    static Local capture(Audio a,LocalRestoration.Event e){
        return new Local(e,LocalRestoration.boundary(a,e),flank(a,e),peak(a,e));
    }
    boolean empty(){return local.isEmpty()&&global.isEmpty();}
    record Audit(boolean pass,String detail){}
    Audit verify(Audio finalPcm,Metrics source,Metrics finalMetrics)throws IOException{
        int passed=0;double min=1;StringBuilder detail=new StringBuilder();
        for(Local l:local){
            interrupt();var e=l.event();
            // Remove local amplitude scaling using the same four unaffected boundary samples.
            // If original flanks are silent use broadband RMS ratio; no claim for silence-erased evidence.
            double f=flank(finalPcm,e),gain=l.flank()>1e-6?f/l.flank():amp(finalMetrics.rms()-source.rms());
            double improvement=1-LocalRestoration.boundary(finalPcm,e)/Math.max(1e-20,l.boundary()*gain);
            boolean ok=Double.isFinite(gain)&&gain>1e-6&&Double.isFinite(improvement)&&improvement>=.20;
            if(e.clip())ok&=peak(finalPcm,e)>l.peak()*gain*1.001;
            if(ok)passed++;min=Math.min(min,improvement);
            if(!ok&&detail.length()<2000)detail.append(String.format(Locale.US,"Failed local proof: channel %d, frames %d–%d, boundary improvement %.2f%%.\n",e.channel()+1,e.start(),e.end(),100*improvement));
        }
        boolean all=passed==local.size();
        if(!local.isEmpty())detail.insert(0,String.format(Locale.US,"Frozen local repair objectives: %d/%d passed; worst gain-normalized boundary improvement %.2f%%. Plateau peak reconstruction condition also checked.\n",passed,local.size(),100*min));
        for(Global g:global){
            double measured=g.kind().equals("hum")?RestorationLab.humEnergy(finalPcm,g.hz()):Restoration.assess(finalPcm).rumbleShare();
            double reduction=ExpansionEvidence.ratio(g.original(),measured);boolean ok=Double.isFinite(reduction)&&reduction>=g.minimumDb();
            all&=ok;detail.append(String.format(Locale.US,"Frozen %s objective: relative energy reduction %.3f dB (minimum %.3f); %s.\n",g.kind(),reduction,g.minimumDb(),ok?"passed":"failed"));
        }
        return new Audit(all,empty()?"No accepted repair objectives to recheck (safety attenuation alone is not repair).":detail.toString().trim());
    }
}
