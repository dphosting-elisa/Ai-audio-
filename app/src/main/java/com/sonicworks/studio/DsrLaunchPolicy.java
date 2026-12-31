package com.sonicworks.studio;
/** App admission only, independently of the recovered DSR. */
final class DsrLaunchPolicy {
    private static final long MIB=1024L*1024;
    private DsrLaunchPolicy(){}
    static String rejection(int sdk,boolean active,boolean low,long available,long threshold){
        if(sdk<30)return "DSR research requires Android 11 or later.";
        if(active)return "Save or export important Studio results, then Save & close recording before opening DSR. No active Studio audio or edits are transferred.";
        if(low||available<0||threshold<0||threshold>Long.MAX_VALUE-256*MIB||available<Math.max(768*MIB,threshold+256*MIB))
            return "Insufficient available memory for the isolated DSR research session. Close other apps and try again.";
        return null;
    }
}
