package com.sonicworks.studio;

/** Labels only; does not change render, gain, audio or export identity. */
record RefinementBlindTrial(boolean aRefined) {
    enum Preference { A, B, NO_PREFERENCE, REVEAL_ONLY }
    boolean isRefined(boolean b){return b?!aRefined:aRefined;}
    String label(boolean refined){return refined==aRefined?"A":"B";}
    String result(Preference choice){
        String preference=switch(choice){
            case A -> aRefined?"Refined":"Original";
            case B -> aRefined?"Original":"Refined";
            case NO_PREFERENCE -> "No preference";
            case REVEAL_ONLY -> "Not recorded";
        };
        return "Blind-label audition: A="+(aRefined?"Refined":"Original")+
            ", B="+(aRefined?"Original":"Refined")+". Preference: "+preference+
            ". Subjective comparison only.";
    }
}
