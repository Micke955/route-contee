package com.routecontee.app;

/** Android's pressure threshold plus working headroom, not a model-size prerequisite. */
public final class QwenMemory {
    public static final long HEADROOM=128L*1024*1024;
    private QwenMemory(){ }
    public static boolean pressured(long available,long systemThreshold,boolean lowMemory) {
        if(lowMemory || available<0 || systemThreshold<0)return true;
        return available<=systemThreshold || available-systemThreshold<HEADROOM;
    }
}
