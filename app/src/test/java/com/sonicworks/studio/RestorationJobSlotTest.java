package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;

public class RestorationJobSlotTest {
    @Test public void uniqueClaimAndStaleReleaseCannotAffectNextJob(){
        var slot=new RestorationJobSlot<String>();
        var a=slot.reserve("first");
        assertSame(a,slot.find(a.id()));
        try{slot.reserve("duplicate");fail();}catch(IllegalStateException expected){}
        assertNull(slot.claim(a.id()+1));assertSame(a,slot.claim(a.id()));assertNull(slot.claim(a.id()));
        assertTrue(slot.release(a.id()));assertNull(slot.find(a.id()));
        var b=slot.reserve("second");assertNotEquals(a.id(),b.id());
        assertFalse(slot.release(a.id()));assertSame(b,slot.claim(b.id()));assertTrue(slot.release(b.id()));
    }
    @Test public void concurrentClaimsHaveSingleWinner()throws Exception{
        var slot=new RestorationJobSlot<String>();var t=slot.reserve("work");
        var winners=new java.util.concurrent.atomic.AtomicInteger();
        Thread[] threads=new Thread[8];
        for(int i=0;i<threads.length;i++){threads[i]=new Thread(()->{if(slot.claim(t.id())!=null)winners.incrementAndGet();});threads[i].start();}
        for(Thread thread:threads)thread.join();
        assertEquals(1,winners.get());assertTrue(slot.release(t.id()));
    }
}
