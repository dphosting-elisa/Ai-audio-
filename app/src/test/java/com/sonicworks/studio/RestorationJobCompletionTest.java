package com.sonicworks.studio;

import org.junit.Test;
import static org.junit.Assert.*;

public class RestorationJobCompletionTest {
    @Test public void releaseBeforeTerminalAllowsImmediateNextJob(){
        var slot=new RestorationJobSlot<String>();var first=slot.reserve("first");
        assertSame(first,slot.claim(first.id()));
        var done=new RestorationJobCompletion();
        var delivered=new java.util.concurrent.atomic.AtomicInteger();
        done.set(()->{var next=slot.reserve("next");assertNotEquals(first.id(),next.id());delivered.incrementAndGet();});
        assertEquals(0,delivered.get());
        assertTrue(slot.release(first.id()));
        assertTrue(done.deliver());assertFalse(done.deliver());assertEquals(1,delivered.get());
    }
    @Test public void refusesDuplicateAndMissingTerminal(){
        var done=new RestorationJobCompletion();
        done.set(()->{});
        try{done.set(()->{});fail();}catch(IllegalStateException expected){}
        assertTrue(done.deliver());
        try{done.set(()->{});fail();}catch(IllegalStateException expected){}
        var empty=new RestorationJobCompletion();assertFalse(empty.deliver());
    }
}
