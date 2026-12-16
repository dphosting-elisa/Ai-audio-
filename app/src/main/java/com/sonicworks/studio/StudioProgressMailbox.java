package com.sonicworks.studio;

import java.util.concurrent.atomic.AtomicReference;

/** One-slot progress mailbox. A separate instance belongs to each operation.
 * Never queues UI callbacks or retains PCM. Terminal state is delivered separately.
 */
final class StudioProgressMailbox {
    record Update(int percent,String message){}
    private final AtomicReference<Update> pending=new AtomicReference<>();
    void publish(int percent,String message){
        pending.set(new Update(Math.max(0,Math.min(100,percent)),message==null?"":message));
    }
    Update take(){return pending.getAndSet(null);}
}
