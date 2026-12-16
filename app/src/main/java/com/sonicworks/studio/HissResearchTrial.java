package com.sonicworks.studio;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** No UI or production caller. Adaptive selects the first verified depth, never sums trials. */
final class HissResearchTrial {
    record Attempt(int depth,HissCandidateProof.Result proof){}
    record Selection(float[] pcm,int depth,List<Attempt> attempts,String detail){
        Selection{attempts=List.copyOf(attempts);}
        boolean changed(){return depth>0;}
    }
    private HissResearchTrial(){}
    static Selection adaptive(float[] source,int rate,int ch,HissProfileCandidate.Frozen profile,
                              HissEvidence.Evidence evidence)throws IOException{
        if(source==null||rate!=48000||(ch!=1&&ch!=2)||source.length==0||source.length%ch!=0||
                profile==null||evidence==null)throw new IllegalArgumentException("Invalid research trial");
        AudioEngine.interrupt();
        if(!evidence.supported())return new Selection(source,0,List.of(),"No supported adaptive evidence; source borrowed read-only.");
        ArrayList<Attempt> attempts=new ArrayList<>();
        for(int depth:new int[]{4,8,13}){
            AudioEngine.interrupt();AudioEngine.checkRender(source.length);
            var result=HissSpectralCore.render(source,rate,ch,depth,profile);
            var proof=HissCandidateProof.verify(source,result.pcm(),rate,ch,evidence);
            attempts.add(new Attempt(depth,proof));
            if(proof.adaptiveEligible())return new Selection(result.pcm(),depth,attempts,"Least verified preset; audition and user approval required.");
        }
        return new Selection(source,0,attempts,"No candidate met all provisional gates; source borrowed read-only.");
    }
}
