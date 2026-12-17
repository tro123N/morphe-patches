package io.github.tro123n.blitzer;

/** A fallback only for builds which accept places and never invoke the pin zoom hook.
 * A late first label retires it. Do not infer a failure just because one area is empty. */
final class PinRecovery {
    static final long GRACE_MS=4000;
    private volatile long checkAt;

    /** Returns true once when a new grace period begins. */
    synchronized boolean offered(int count,boolean instrumented,int labels,long now) {
        if(count<=0 || !instrumented || labels!=0) {
            checkAt=0;
            return false;
        }
        if(checkAt!=0) return false;
        checkAt=now+GRACE_MS;
        return true;
    }

    boolean needed(long now,int labels,double zoom,int selectedZoom) {
        long due=checkAt;
        return due>0 && now>=due && labels==0 && zoom>=Math.max(10,selectedZoom) && zoom<=32;
    }
}
