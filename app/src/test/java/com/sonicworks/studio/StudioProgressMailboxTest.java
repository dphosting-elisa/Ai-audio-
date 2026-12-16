package com.sonicworks.studio;

import org.junit.Test;
import static org.junit.Assert.*;

public class StudioProgressMailboxTest {
    @Test public void retainsOnlyLatestUpdateAndDrainsOnce(){
        var m=new StudioProgressMailbox();
        assertNull(m.take());
        for(int i=0;i<10000;i++)m.publish(i,"step "+i);
        var u=m.take();assertEquals(100,u.percent());assertEquals("step 9999",u.message());assertNull(m.take());
        m.publish(-1,null);u=m.take();assertEquals(0,u.percent());assertEquals("",u.message());
    }
    @Test public void workerPublicationAndOperationIsolation()throws Exception{
        var previous=new StudioProgressMailbox();var current=new StudioProgressMailbox();
        Thread worker=new Thread(()->{previous.publish(90,"old");current.publish(20,"new");});
        worker.start();worker.join();
        assertEquals("new",current.take().message());assertEquals("old",previous.take().message());
        assertNull(current.take());
    }
}
