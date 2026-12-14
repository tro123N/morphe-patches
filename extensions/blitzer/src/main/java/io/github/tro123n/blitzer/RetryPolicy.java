package io.github.tro123n.blitzer;

import android.os.SystemClock;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;

/** One Retry-After gate for both sources, including the fixed DB worker.
 * Wall time is only needed to interpret an HTTP date. Timers use elapsed time. */
final class RetryPolicy {
    private RetryPolicy() {}
    private static volatile long until;
    private static int status;

    static long delay(String value, int code, long wallNow) {
        long seconds = code == 429 ? 120 : 60;
        if (value != null) {
            try {
                long n = Long.parseLong(value.trim());
                if (n >= 0) seconds = n;
            } catch (NumberFormatException ignored) {
                try {
                    SimpleDateFormat fmt = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US);
                    fmt.setTimeZone(TimeZone.getTimeZone("GMT"));
                    fmt.setLenient(false);
                    seconds = (fmt.parse(value.trim()).getTime() - wallNow + 999) / 1000;
                } catch (java.text.ParseException invalid) {
                    // Use the status-specific default.
                }
            }
        }
        return Math.max(60, Math.min(86_400L, seconds)) * 1000L;
    }

    static synchronized BlitzerDe.Wait pause(String value, int code) {
        long now = SystemClock.elapsedRealtime();
        long next = now + delay(value, code, System.currentTimeMillis());
        if (next > until) {
            status = code;
            until = next;
        }
        return new BlitzerDe.Wait(until - now, status);
    }

    static synchronized void checkServer() throws BlitzerDe.Wait {
        long left = until - SystemClock.elapsedRealtime();
        if (left > 0) throw new BlitzerDe.Wait(left, status);
    }
}
