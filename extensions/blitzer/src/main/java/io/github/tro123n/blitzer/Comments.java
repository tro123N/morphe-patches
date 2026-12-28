package io.github.tro123n.blitzer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The comments under a Blitzer.de report, as the website's detail sheet shows them. The app's own map is a WebView
 * around this API too; a report is identified by its website key (not the numeric id), plus the backend/content
 * fields. Writing is a POST to the same endpoint, public under Blitzer.de's rules -- so it is off unless the user
 * switches it on.
 */
final class Comments {
    private Comments() {}

    static final String BASE = "https://www.blitzer.de/karte/api";
    private static final String AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36";
    private static final String REFERER = "https://www.blitzer.de/karte/";
    private static final int LIMIT = 20;
    private static final int MAX_PAGES = 20;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "blitzer-comments");
        t.setDaemon(true);
        return t;
    });

    static final class Comment {
        final String uuid, text, created;
        final boolean editorial;

        Comment(String uuid, String text, String created, boolean editorial) {
            this.uuid = uuid == null ? "" : uuid;
            this.text = text == null ? "" : text;
            this.created = created == null ? "" : created;
            this.editorial = editorial;
        }
    }

    interface Callback {
        /**
         * On the main thread: [comments] (never null) and how many the report has in all ([total]: as Blitzer.de says,
         * else as many as came), or [error] (never null).
         */
        void done(List<Comment> comments, int total, String error);
    }

    interface Posted {
        /** On the main thread: the new comment, or [error]. */
        void done(Comment comment, String error);
    }

    static boolean enabled(android.content.Context c) {
        return c != null && BlitzerDe.pref(c, BlitzerDe.KEY_COMMENTS);
    }

    static void load(BlitzerDe.Cam cam, Callback cb) {
        WORK.execute(() -> {
            try {
                if (!resolve(cam)) {
                    main(cb, null, 0, BlitzerDe.t("Kommentare für diese Meldung nicht verfügbar",
                            "Comments are not available for this report"));
                    return;
                }
                List<Comment> out = new ArrayList<>();
                int total = 0;
                boolean more = true;
                for (int page = 0; page < MAX_PAGES && more; page++) {
                    JSONObject root = new JSONObject(get(url(cam, page * LIMIT)));
                    JSONArray array = root.optJSONArray("comments");
                    if (array != null) {
                        for (int i = 0; i < array.length(); i++) {
                            Comment c = comment(array.optJSONObject(i));
                            if (c != null && !c.editorial) out.add(c);
                        }
                    }
                    total = Math.max(total, total(root, out.size()));
                    more = root.optBoolean("more", array != null && array.length() >= LIMIT);
                    // A page containing only editorial entries is still a real page. Do not stop before the user's
                    // comments on the next offset.
                    if (array == null || array.length() == 0) more = false;
                }
                main(cb, out, Math.max(total, out.size()), null);
            } catch (Throwable t) {
                main(cb, null, 0, error(t));
            }
        });
    }

    static void post(BlitzerDe.Cam cam, String text, Posted cb) {
        WORK.execute(() -> {
            try {
                if (!resolve(cam)) {
                    main(cb, null, BlitzerDe.t("Kommentare für diese Meldung nicht verfügbar",
                            "Comments are not available for this report"));
                    return;
                }
                JSONObject body = new JSONObject();
                body.put("poi", cam.key);
                body.put("text", text);
                body.put("check", "");
                if (!cam.backend.isEmpty()) body.put("backend", cam.backend);
                String type = BlitzerDe.webCode(cam);
                if (!type.isEmpty()) body.put("type", type);
                if (!cam.content.isEmpty()) body.put("content", cam.content);
                JSONObject answer = new JSONObject(send(BASE + "/comments", body.toString()));
                Comment c = comment(answer);
                if (c == null) {
                    main(cb, null, BlitzerDe.t("Kommentar konnte nicht gesendet werden",
                            "The comment could not be sent"));
                    return;
                }
                main(cb, c, null);
            } catch (Throwable t) {
                main(cb, null, postError(t));
            }
        });
    }

    /**
     * The website's key for a report that came from the app's databases, where it is not stored: from the website's
     * point for it (BlitzerDe.twin -- the same number, else the same kind on the same spot; one request, shared with
     * the sheet's details).
     */
    private static boolean resolve(BlitzerDe.Cam cam) throws Exception {
        // A UUID alone is accepted but can return only a partial list. Complete it with the map's backend/content tuple.
        if (!cam.key.isEmpty() && !cam.backend.isEmpty() && !cam.content.isEmpty()) return true;
        BlitzerDe.Cam twin = BlitzerDe.twin(cam);
        if (twin != null) {
            if (cam.key.isEmpty()) cam.key = twin.key;
            if (cam.backend.isEmpty()) cam.backend = twin.backend;
            if (cam.content.isEmpty()) cam.content = twin.content;
        }
        return !cam.key.isEmpty();
    }

    private static String url(BlitzerDe.Cam cam, int offset) {
        StringBuilder b = new StringBuilder(BASE).append("/comments?poi=").append(enc(cam.key));
        if (!cam.backend.isEmpty()) b.append("&backend=").append(enc(cam.backend));
        String type = BlitzerDe.webCode(cam);
        if (!type.isEmpty()) b.append("&type=").append(enc(type));
        if (!cam.content.isEmpty()) b.append("&content=").append(enc(cam.content));
        b.append("&offset=").append(offset).append("&limit=").append(LIMIT);
        return b.toString();
    }

    private static Comment comment(JSONObject o) {
        if (o == null) return null;
        String text = first(o, "text", "comment", "body", "content").trim();
        if (text.isEmpty()) return null;
        String created = first(o, "created", "created_at", "date", "timestamp");
        return new Comment(first(o, "uuid", "id"), text, created,
                o.optBoolean("editorial", false) || o.optBoolean("is_editorial", false));
    }

    private static String first(JSONObject o, String... keys) {
        for (String key : keys) {
            String value = o.optString(key, "").trim();
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    private static String get(String url) throws Exception {
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        try {
            http.setConnectTimeout(8000);
            http.setReadTimeout(15000);
            http.setRequestMethod("GET");
            headers(http);
            return body(http);
        } finally {
            http.disconnect();
        }
    }

    private static String send(String url, String json) throws Exception {
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        try {
            http.setConnectTimeout(8000);
            http.setReadTimeout(15000);
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            headers(http);
            http.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            http.setRequestProperty("Origin", "https://www.blitzer.de");
            byte[] out = json.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = http.getOutputStream()) {
                os.write(out);
            }
            return body(http);
        } finally {
            http.disconnect();
        }
    }

    private static void headers(HttpURLConnection http) {
        http.setRequestProperty("User-Agent", AGENT);
        http.setRequestProperty("Accept", "application/json");
        http.setRequestProperty("Referer", REFERER);
    }

    private static String body(HttpURLConnection http) throws Exception {
        int code = http.getResponseCode();
        InputStream in = code >= 200 && code < 300 ? http.getInputStream() : http.getErrorStream();
        String text = in == null ? "" : text(in);
        if (code < 200 || code >= 300) {
            String message = "";
            try {
                message = new JSONObject(text).optString("error", "");
            } catch (Throwable ignored) {
            }
            if (message.isEmpty()) {
                message = text.trim();
                if (message.length() > 120) message = message.substring(0, 117) + "…";
            }
            throw new IllegalStateException(message.isEmpty() ? "HTTP " + code : message);
        }
        return text;
    }

    private static String text(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toString(StandardCharsets.UTF_8.name());
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String error(Throwable t) {
        return BlitzerDe.t("Kommentare konnten nicht geladen werden", "Comments could not be loaded")
                + detail(t);
    }

    private static String postError(Throwable t) {
        return BlitzerDe.t("Kommentar konnte nicht gesendet werden", "The comment could not be sent") + detail(t);
    }

    private static String detail(Throwable t) {
        String m = t == null ? "" : t.getMessage();
        if (m == null || m.trim().isEmpty()) m = t == null ? "" : t.getClass().getSimpleName();
        return m.isEmpty() ? "" : " (" + m + ")";
    }

    private static void main(Callback cb, List<Comment> comments, int total, String error) {
        BlitzerDe.MAIN.post(() -> cb.done(comments == null ? Collections.emptyList() : comments, total, error));
    }

    /** How many comments the report has in all: Blitzer.de's own count where its answer gives one, else [shown]. */
    static int total(JSONObject root, int shown) {
        for (String key : new String[]{"total", "count", "totalCount", "total_count"}) {
            int n = root.optInt(key, -1);
            if (n >= shown) return n;
        }
        JSONObject meta = root.optJSONObject("meta");
        int n = meta == null ? -1 : meta.optInt("total", -1);
        return n >= shown ? n : shown;
    }

    private static void main(Posted cb, Comment comment, String error) {
        BlitzerDe.MAIN.post(() -> cb.done(comment, error));
    }

    /** "09.12., 08:23" in Berlin time, or the raw value when it is not an ISO timestamp. */
    static String when(String created) {
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
            in.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = in.parse(created);
            if (d == null) return created;
            SimpleDateFormat out = new SimpleDateFormat("dd.MM.yyyy, HH:mm", Locale.GERMANY);
            out.setTimeZone(BlitzerText.BERLIN);
            return out.format(d);
        } catch (Throwable t) {
            return created;
        }
    }

    /** "November 2026": the month of a comment's time (Berlin), in the language chosen; "" when it is no time. */
    static String month(String created) {
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
            in.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = in.parse(created);
            if (d == null) return "";
            Locale lang = Fr.ON ? Locale.FRANCE : BlitzerDe.GERMAN ? Locale.GERMANY : Locale.ENGLISH;
            // The month's own name (stand-alone: "November", "novembre"), not the one inside a date.
            SimpleDateFormat out = new SimpleDateFormat("LLLL yyyy", lang);
            out.setTimeZone(BlitzerText.BERLIN);
            String m = out.format(d);
            return m.isEmpty() ? m : m.substring(0, 1).toUpperCase(lang) + m.substring(1);
        } catch (Throwable t) {
            return "";
        }
    }
}
