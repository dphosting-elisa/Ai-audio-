package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
public class RestorationTraceTest {
    @Test public void aggregatesCallsAndClearsThreadState(){
        long[] clock={0};
        try(var t=RestorationTrace.begin(()->clock[0])){
            for(int i=0;i<2;i++)try(var s=RestorationTrace.span("test")){clock[0]+=1000000000;}
            assertTrue(t.report().contains("worker CPU 2.000 s; calls 2"));
        }
        try(var t=RestorationTrace.begin(()->-1)){
            try(var s=RestorationTrace.span("unavailable")){}
            assertTrue(t.report().contains("worker CPU unavailable; calls 1"));
            assertFalse(t.report().contains("test:"));
        }
    }
    @Test public void inactiveSpanDoesNotLeakAndExceptionClosesTrace(){
        try(var s=RestorationTrace.span("inactive")){}
        try(var t=RestorationTrace.begin(()->0)){
            try(var s=RestorationTrace.span("failed")){throw new IllegalArgumentException("test");}
        }catch(IllegalArgumentException expected){}
        try(var t=RestorationTrace.begin(()->0)){assertFalse(t.report().contains("failed:"));}
    }
}
