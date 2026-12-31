package com.sonicworks.studio;

import java.util.List;
import static com.sonicworks.studio.RefinementDsp.*;

/** Exact, source-file SHA-256-bound 48 kHz stereo recipes from FastTrack 0.1. */
final class RefinementRecipes {
    record Anchor(String sha256,Recipe recipe) {}
    private static Filter p(double f,double q,double db){return new Filter(Kind.PEAK,f,q,db);}
    private static Filter l(double f,double q,double db){return new Filter(Kind.LOW,f,q,db);}
    static final List<Anchor> ANCHORS=List.of(
        new Anchor("731ac9578db87e8f9fda648ef36188a6d10a96e4c459e78b7db877674dec23e5",
            new Recipe("Whiskey's My Friend",List.of(p(500,.85,-1.4),p(280,1.05,-.7),p(2500,.8,.7)),List.of(p(1600,1,.8)),0,.5)),
        new Anchor("a8c47304a6f775d754aa8b74e7e151a07b8650b164f7ee03f6e0fd566b6f316a",
            new Recipe("Still Here",List.of(l(85,.707,-.8),p(800,1.1,-.7),p(2100,.8,1.1)),List.of(p(2500,.9,-.8)),0,.09999999999999964)),
        new Anchor("b8dfadc80cc71ddc8279e2828cb50f837764fe0ea9654947d54a12efc17bd74f",
            new Recipe("Raised on a Hard Road",List.of(l(100,.707,-.7),p(680,1.1,-1.6),p(3000,.9,.8)),List.of(l(150,.707,-1),p(900,.9,1)),0,.20000000000000107)),
        new Anchor("476a3b3b0a99048079aef228efe6ceb944d81bc7cace99879725750bc75127f7",
            new Recipe("One Step Closer",List.of(l(100,.9998489885977783,-1.5),p(285,1.1,-.8),p(750,.95,-1.8),p(2700,.8,.6)),List.of(p(1800,.65,1.8),p(4800,.9,.8)),.5,-.2))
    );
    static Recipe find(String rawFileSha,int rate,int channels){
        if(rawFileSha==null||rate!=48000||channels!=2)return null;
        for(Anchor a:ANCHORS)if(a.sha256().equals(rawFileSha))return a.recipe();return null;
    }

    /** Separately verified phone source: near-identical audio to the approved One Step Closer source.
     * Both the file and decoded PCM must match; a title or one hash alone never selects this transfer.
     */
    static Recipe findVerifiedTransfer(String rawFileSha,String pcmSha,int rate,int channels){
        if(rate!=48000||channels!=2||
            !"52eb3161d6255d3a1b21c0e5836fb86b2667c9aa475fb78e211bd18abde53c1a".equals(rawFileSha)||
            !"531d9d51a0d32975151c34760ca61749e7fb9182a5e00dd0306bbdfe8588959d".equals(pcmSha))return null;
        return ANCHORS.get(3).recipe();
    }
}
