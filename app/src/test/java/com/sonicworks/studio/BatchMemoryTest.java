package com.sonicworks.studio;
import org.junit.Test;
import java.io.IOException;
import static org.junit.Assert.*;

public class BatchMemoryTest {
    private static final long M=1024L*1024;
    @Test public void pressurePolicy(){
        assertFalse(BatchMemory.shouldCollect(512*M,440*M,420*M));
        assertTrue(BatchMemory.shouldCollect(512*M,440*M,400*M));
        assertTrue(BatchMemory.shouldCollect(512*M,250*M,250*M));
        assertFalse(BatchMemory.shouldCollect(512*M,400*M,440*M));
    }
    @Test public void typedAdmissionAndOneRetry()throws Exception{
        try{AudioEngine.checkImport(100000,48000,2,99999);fail();}
        catch(AudioEngine.MemoryAdmissionException expected){
            assertTrue(BatchMemory.retryAllowed(expected,0,false));
            assertFalse(BatchMemory.retryAllowed(expected,1,false));
            assertFalse(BatchMemory.retryAllowed(expected,0,true));
        }
        assertFalse(BatchMemory.retryAllowed(new IOException("damaged source"),0,false));
        assertFalse(BatchMemory.retryAllowed(new OutOfMemoryError(),0,false));
    }
    @Test public void absoluteLimitNeverRetried()throws Exception{
        try{AudioEngine.checkImport(AudioEngine.MAX_SAMPLES+1L,48000,2,AudioEngine.MAX_SAMPLES);fail();}
        catch(IOException expected){assertFalse(BatchMemory.retryAllowed(expected,0,false));}
    }
    @Test public void safeBudgetNotExpanded(){
        assertEquals((int)((512-80)*M/8),AudioEngine.sampleBudget(512*M,480*M,false));
        assertEquals((int)((240-48)*M/4),AudioEngine.sampleBudget(512*M,240*M,false));
        assertEquals((int)((240-48)*M/8),AudioEngine.sampleBudget(512*M,240*M,true));
    }
}
