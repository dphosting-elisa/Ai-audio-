package com.sonicworks.studio;
/** Never skip merely because a file exists or a track was started. */
final class BatchRecoveryPolicy {
    static boolean valid(String state){return "pending".equals(state)||"running".equals(state)||"failed".equals(state)||"verified".equals(state);}
    static boolean skip(String state,String expected,long expectedBytes,String actual,long actualBytes){
        return "verified".equals(state)&&expected!=null&&expected.matches("[0-9a-f]{64}")&&expected.equals(actual)&&expectedBytes>0&&expectedBytes==actualBytes;
    }
}
