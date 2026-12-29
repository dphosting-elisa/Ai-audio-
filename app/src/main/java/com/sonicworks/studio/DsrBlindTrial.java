package com.sonicworks.studio;

/** A single randomized mapping of two already matched candidates. No DSP,
 * automatic preference, persistence or statistical sound-quality claim. */
record DsrBlindTrial(boolean aIsOriginal) {
    enum Choice { A, B, NO_PREFERENCE, REVEAL_ONLY }
    int physical(int visible){
        if(visible<0||visible>1)throw new IllegalArgumentException("Unknown audition slot");
        return aIsOriginal?visible:1-visible;
    }
    int visible(int physical){return physical(physical);}
    String name(int visible){return physical(visible)==0?"Original":"Processed";}
    String preferred(Choice choice){
        return switch(choice){case A->name(0);case B->name(1);case NO_PREFERENCE->"No preference";case REVEAL_ONLY->"Not recorded";};
    }
    String report(Choice choice){
        return "\n--- Blind listening trial ---\nblind.A="+name(0)+"\nblind.B="+name(1)+"\nblind.choice="+choice.name()+"\nblind.preferred="+preferred(choice)+"\nblind.scope=subjective single trial; not technical or production approval\n";
    }
}
