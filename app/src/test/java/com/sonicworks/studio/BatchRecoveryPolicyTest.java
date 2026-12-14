package com.sonicworks.studio;
import org.junit.Test;
import static org.junit.Assert.*;
public class BatchRecoveryPolicyTest {
    @Test public void onlyVerifiedMatchingBytesCanBeSkipped(){
        String h="a".repeat(64);
        assertTrue(BatchRecoveryPolicy.skip("verified",h,123,h,123));
        for(String state:new String[]{"pending","running","failed","unknown"})assertFalse(BatchRecoveryPolicy.skip(state,h,123,h,123));
        assertFalse(BatchRecoveryPolicy.skip("verified",h,123,"b".repeat(64),123));
        assertFalse(BatchRecoveryPolicy.skip("verified",h,123,h,124));
        assertFalse(BatchRecoveryPolicy.skip("verified","",123,"",123));
        assertFalse(BatchRecoveryPolicy.skip("verified",h,0,h,0));
        assertTrue(BatchRecoveryPolicy.valid("running"));assertFalse(BatchRecoveryPolicy.valid("unknown"));
    }
}
