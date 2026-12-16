package com.sonicworks.studio;

/** One in-process job, with unique token and atomic claim/release. No PCM persistence. */
final class RestorationJobSlot<T> {
    record Ticket<T>(long id,T value){}
    // Random process seed prevents old notification intents matching a new process's first job.
    private long sequence=new java.security.SecureRandom().nextLong() & 0x3fffffffffffffffL;
    private Ticket<T> current;
    private boolean claimed;
    synchronized Ticket<T> reserve(T value){
        if(value==null||current!=null)throw new IllegalStateException("A restoration operation is already active");
        current=new Ticket<>(++sequence,value);claimed=false;return current;
    }
    synchronized Ticket<T> claim(long id){
        if(current==null||current.id()!=id||claimed)return null;
        claimed=true;return current;
    }
    synchronized Ticket<T> find(long id){return current!=null&&current.id()==id?current:null;}
    synchronized boolean release(long id){
        if(current==null||current.id()!=id)return false;
        current=null;claimed=false;return true;
    }
}
