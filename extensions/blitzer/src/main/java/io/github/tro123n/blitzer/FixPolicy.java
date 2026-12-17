package io.github.tro123n.blitzer;

import android.location.Location;
import android.location.LocationManager;

/** Elapsed time is monotonic across screen-off and unaffected by changes to the wall clock.
 * A rough fix may warm the local data cache. It never advances the route, speed or warnings. */
final class FixPolicy {
    private FixPolicy() {}
    static final long NEW_NS = 6_000_000_000L;
    static final long LIVE_NS = 15_000_000_000L;
    static final long CACHE_NS = 120_000_000_000L;

    static boolean usable(Location fix, long now) {
        if (fix == null || !fix.hasAccuracy() || !Float.isFinite(fix.getAccuracy())
                || fix.getAccuracy() <= 0 || fix.getAccuracy() > 5_000) return false;
        long at = fix.getElapsedRealtimeNanos();
        double lat = fix.getLatitude(), lon = fix.getLongitude();
        return at > 0 && at <= now && now - at <= CACHE_NS
                && Double.isFinite(lat) && Double.isFinite(lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
    }

    static boolean live(Location fix, long now) {
        return usable(fix, now) && LocationManager.GPS_PROVIDER.equals(fix.getProvider())
                && now - fix.getElapsedRealtimeNanos() <= LIVE_NS
                && !BackgroundMode.stale(now, fix.getElapsedRealtimeNanos(), fix.getAccuracy())
                && (!fix.hasSpeed() || (Float.isFinite(fix.getSpeed()) && fix.getSpeed() >= 0 && fix.getSpeed() < 150f))
                && (!fix.hasBearing() || Float.isFinite(fix.getBearing()));
    }

    static boolean accept(Location fix, long now, long lastGpsNs) {
        return live(fix, now) && now - fix.getElapsedRealtimeNanos() <= NEW_NS
                && fix.getElapsedRealtimeNanos() > lastGpsNs;
    }

    static boolean rough(Location fix, Location previous, long now) {
        return usable(fix, now) && !live(previous, now)
                && (!usable(previous, now) || fix.getElapsedRealtimeNanos() > previous.getElapsedRealtimeNanos());
    }

    /** Optional voice notices. One pair per outage, no "restored" after just one
     * stray fix. A restoration is only paired with an accepted loss utterance. */
    static final class Outage {
        private long next,stable=-1;
        private boolean spoken;

        boolean lost(long now) {
            stable=-1;
            return !spoken && now>=next;
        }
        void spoken(long now) {
            spoken=true;
            next=now+120_000L;
        }
        boolean restored(long now) {
            if(!spoken) return false;
            if(stable<0 || now<stable) stable=now;
            if(now-stable<4000) return false;
            spoken=false;
            stable=-1;
            return true;
        }
        void clear() { spoken=false;stable=-1;next=0; }
    }

    /** Do not repeatedly reset an acquiring GPS receiver in a tunnel. */
    static long retryMs(int failures) {
        return 45_000L << Math.min(3, Math.max(0, failures));
    }
}
