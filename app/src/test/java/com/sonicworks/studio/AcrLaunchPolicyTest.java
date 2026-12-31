package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
public class AcrLaunchPolicyTest {
    private static final long M=1024L*1024;
    @Test public void noActiveAudioOrMemoryPressure(){
        assertTrue(AcrLaunchPolicy.rejection(37,false,false,1024*M,128*M)==null);
        assertTrue(AcrLaunchPolicy.rejection(29,false,false,1024*M,128*M)!=null);
        assertTrue(AcrLaunchPolicy.rejection(37,true,false,1024*M,128*M)!=null);
        assertTrue(AcrLaunchPolicy.rejection(37,false,true,1024*M,128*M)!=null);
        assertTrue(AcrLaunchPolicy.rejection(37,false,false,767*M,128*M)!=null);
        assertTrue(AcrLaunchPolicy.rejection(37,false,false,768*M,128*M)==null);
        assertTrue(AcrLaunchPolicy.rejection(37,false,false,900*M,700*M)!=null);
        assertTrue(AcrLaunchPolicy.rejection(37,false,false,-1,128*M)!=null);
        assertTrue(AcrLaunchPolicy.rejection(37,false,false,1024*M,-1)!=null);
        assertTrue(AcrLaunchPolicy.rejection(37,false,false,Long.MAX_VALUE,Long.MAX_VALUE)!=null);
    }
}
