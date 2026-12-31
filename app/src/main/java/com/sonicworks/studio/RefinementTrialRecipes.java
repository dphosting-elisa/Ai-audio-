package com.sonicworks.studio;

import java.util.List;
import static com.sonicworks.studio.RefinementDsp.*;

/** Source-bound listening trials. These are provisional, not approved reference masters. */
final class RefinementTrialRecipes {
    private record Trial(String sourceSha,Recipe recipe) {}
    private static Filter p(double hz,double q,double db){return new Filter(Kind.PEAK,hz,q,db);}
    private static Filter l(double hz,double q,double db){return new Filter(Kind.LOW,hz,q,db);}
    private static final List<Trial> TRIALS=List.of(
        new Trial("cb9b899a0ea8fea805e5777bf708fc7729757ac3fead542e2fce16199973e15d",
            new Recipe("Song-specific EQ trial 01",List.of(l(80,.707,-.7),p(530,.9,-.4),p(2300,.85,.5)),List.of(p(310,.9,-.8)),0,0)),
        new Trial("e23f3aaf011718ff38e9917d15d18008cfc6b47e7e18df5a346fe01fbd2ae69a",
            new Recipe("Song-specific EQ trial 02",List.of(l(100,.707,-.7),p(280,1,-.9),p(2400,.85,.7)),List.of(p(2400,1,.55)),0,0)),
        new Trial("bd90f91d1376b8131d11540d45f1991733a030bc05018175c0006dd1e3fa86cb",
            new Recipe("Song-specific EQ trial 03",List.of(p(185,1,-.9),p(630,.9,-.5),p(2200,.8,.45)),List.of(p(360,.9,-.55),p(4000,.9,-.4)),0,0)),
        new Trial("2ff5e62a0b026dea7b7b8102d3c2cd402e24c240810d6b24397d1b4efef403f4",
            new Recipe("Song-specific EQ trial 04",List.of(l(95,.707,-.6),p(210,1,-.6),p(2000,.8,.6)),List.of(p(3000,.9,-.7)),0,0)),
        new Trial("196ba956604dc3b32619fbb356656dd25bdcbb16553b8a9b67f527aac11dff3a",
            new Recipe("Song-specific EQ trial 05",List.of(p(490,.9,-1.2),p(260,1.1,-.5),p(2500,.85,.65)),List.of(p(350,.9,-.65),p(1100,1,.35)),0,0))
    );
    static Recipe find(String sourceSha,int rate,int channels){
        if(sourceSha==null||rate!=48000||channels!=2)return null;
        for(Trial t:TRIALS)if(t.sourceSha().equals(sourceSha))return t.recipe();
        return null;
    }
}
