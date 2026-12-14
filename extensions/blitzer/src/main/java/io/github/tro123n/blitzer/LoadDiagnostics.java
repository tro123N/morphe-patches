package io.github.tro123n.blitzer;

import java.util.regex.Pattern;

/** Only structured counters and known event shapes are exported. No response bodies,
 * request URLs, coordinates, database rows, raw exceptions or arbitrary UI messages. */
final class LoadDiagnostics {
    private LoadDiagnostics() {}

    private static final Pattern ALLOWED = Pattern.compile(
            "loaded: [0-9]+ items kept, [0-9]+ answers in this round|refresh now|network back: asking again now"
            + "|HTTP (429|503), waiting [0-9]+ s|pausing for the request limit, [0-9]+ s"
            + "|source: (Blitzer.de app|website)|app: fixed database updated"
            + "|app extras: (HTTP [0-9]{3}|[A-Za-z]+Exception)|speed limit: (available|unavailable)");

    static boolean exportable(String message) {
        return message != null && message.length() < 128 && ALLOWED.matcher(message).matches();
    }

    static String reason(Throwable failure) {
        String msg = failure.getMessage();
        if (msg != null && msg.matches("HTTP [0-9]{3}( .*|)")) return msg.substring(0, 8);
        if (failure instanceof java.net.SocketTimeoutException) return "Timeout";
        if (failure instanceof java.net.UnknownHostException) return "DNS";
        if (failure instanceof java.net.ConnectException) return "Connect";
        if (failure instanceof AppData.KeyExpired) return "HTTP 401/403";
        return failure.getClass().getSimpleName();
    }

    static String age(long at, long now) {
        return at > 0 && at <= now ? BlitzerDe.span(now - at) : "—";
    }

    static String event(String value) {
        if (value == null) return null;
        if (value.startsWith("ABSTURZ")) return "ABSTURZ";
        if (value.startsWith("card: passed")) return "card: passed";
        if (value.startsWith("card: waze")) return "card: waze";
        if (value.startsWith("drive:")) return "drive";
        if (value.startsWith("warning:")) return "warning";
        if (value.startsWith("ahead:")) return "ahead";
        if (value.startsWith("Gegenrichtung:")) return "Gegenrichtung";
        if (value.startsWith("guard:")) return "guard";
        if (value.startsWith("route ")) return "route";
        if (value.startsWith("steer:")) return "steer";
        if (value.startsWith("FAHRMODUS ")) return value.startsWith("FAHRMODUS AN") ? "FAHRMODUS AN" : "FAHRMODUS AUS";
        if (value.matches("card: (refresh tapped|mode [A-Za-z]+|status explained|symbol steps out|unmuted by the status line)")) return value;
        return null;
    }
}
