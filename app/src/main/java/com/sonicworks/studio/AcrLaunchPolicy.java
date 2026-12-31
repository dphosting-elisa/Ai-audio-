package com.sonicworks.studio;
/** Conservative research application admission, distinct from the unchanged ACR DSP. */
final class AcrLaunchPolicy {
    private static final long MIB=1024L*1024;
    private AcrLaunchPolicy(){}
    static String rejection(int sdk,boolean activeStudioAudio,boolean lowMemory,long available,long threshold){
        if(sdk<30)return "The previously validated ACR Workbench requires Android 11 or later. Studio remains available.";
        if(activeStudioAudio)return "Save or export important Studio results, then use Save & close recording before opening ACR. It does not transfer active Studio audio or edits.";
        if(lowMemory||available<0||threshold<0||threshold>Long.MAX_VALUE-256*MIB||available<Math.max(768*MIB,threshold+256*MIB))
            return "Device memory is currently insufficient for the isolated full-song ACR research session. Close other apps and try again. No recording was changed.";
        return null;
    }
}
