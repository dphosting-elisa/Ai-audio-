package com.sonicworks.studio;

/** Exactly one terminal callback for a service job. Worker writes, main delivers
 * after Handler publication and service resource cleanup. No audio copies. */
final class RestorationJobCompletion {
    private Runnable action;
    private boolean delivered;
    void set(Runnable value){
        if(value==null||action!=null||delivered)throw new IllegalStateException("Duplicate or invalid terminal callback");
        action=value;
    }
    boolean deliver(){
        if(delivered)return false;
        delivered=true;
        Runnable value=action;action=null;
        if(value==null)return false;
        value.run();return true;
    }
}
