package io.github.tro123n.blitzer;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.WeakHashMap;

/** Optional, individually selected route information sheets in Maps. */
final class Notices {
    private Notices() {}

    static final String KEY_NO_LEZ = "blitzer_no_lez_notice";
    static final String KEY = "blitzer_route_notices";
    static final int ALL = 127;
    static final String CUSTOM = "blitzer_notice_texts";
    private static volatile java.util.Set<String> phrases = java.util.Collections.emptySet();

    static void setPhrases(String lines) {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (String line : lines.split("\n")) {
            String name = line.trim().toLowerCase(Locale.ROOT);
            if (name.length() >= 8 && name.length() <= 350) names.add(name);
        }
        phrases = names;
    }
    static volatile int hidden = 1;

    static String[] labels() {
        return new String[]{BlitzerDe.t("Umweltzonen", "Low emission zones"),
                BlitzerDe.t("Maut und Vignetten", "Tolls and vignettes"),
                BlitzerDe.t("Fähren", "Ferries"), BlitzerDe.t("Grenzübertritte", "Border crossings"),
                BlitzerDe.t("Unbefestigte Straßen", "Unpaved roads"),
                BlitzerDe.t("Privatstraßen", "Private roads"), BlitzerDe.t("Autobahnen", "Motorways")};
    }

    private static boolean matches(String s, String... words) {
        for (String word : words) if (s.contains(word)) return true;
        return false;
    }

    private static boolean selected(CharSequence text) {
        if (text == null || text.length() < 8 || text.length() > 350) return false;
        String s = text.toString().toLowerCase(Locale.ROOT);
        if (phrases.contains(s.trim())) return true;
        if (!matches(s, "route", "itinéraire")) return false;
        int kinds = lezNotice(s) ? 1 : 0;
        if (matches(s, "maut", "vignette", "toll", "péage")) kinds |= 2;
        if (matches(s, "fähre", "ferry", "ferries", "traversier")) kinds |= 4;
        if (matches(s, "grenze", "border", "frontière")) kinds |= 8;
        if (matches(s, "unbefestigt", "unpaved", "non goudronn", "non revêtu")) kinds |= 16;
        if (matches(s, "privatstraße", "privatstrasse", "private road", "voie privée", "route privée")) kinds |= 32;
        if (matches(s, "autobahn", "motorway", "highway", "autoroute")) kinds |= 64;
        return kinds != 0 && (kinds & ~hidden) == 0;
    }

    /** The words that end or go on, as the notice's buttons say them (German, English, French). */
    private static final String[] GO_ON = {"weiter", "continue", "continuer", "fortfahren", "resume"};

    private static WeakReference<View> installed = new WeakReference<>(null);
    /** Notices done, and when (uptime): the same view shown again later -- Maps keeps its views -- is done again. */
    private static final WeakHashMap<View, Long> DONE = new WeakHashMap<>();

    /** Whether [text] is the low emission zone notice ("Route geht durch: Umweltzone …", "Route goes through: … Low Emission Zone"). */
    static boolean lezNotice(CharSequence text) {
        if (text == null || text.length() < 8 || text.length() > 200) return false;
        String s = text.toString().toLowerCase(Locale.ROOT);
        // About the route (not a place named so in a list), and about such a zone.
        boolean route = s.contains("route") || s.contains("itinéraire");
        boolean zone = s.contains("umweltzone") || s.contains("low emission") || s.contains("low-emission") || s.contains("faibles émissions")
                || s.contains("emissions zone") || s.contains("clean air zone");
        return route && zone;
    }

    private static final ViewTreeObserver.OnGlobalLayoutListener LAID_OUT = () -> {
        if ((hidden == 0 && phrases.isEmpty()) || !BlitzerDe.ON) return;
        View root = installed.get();
        if (root == null) return;
        try {
            look(root, 0, new int[]{0});
        } catch (Throwable t) {
            BlitzerDe.log("notice: " + t);
        }
    };

    /** On Maps' screen [a]: looked for at each layout of its window. */
    static void install(Activity a) {
        try {
            View decor = a.getWindow().getDecorView();
            View old = installed.get();
            if (old == decor) return;
            if (old != null) old.getViewTreeObserver().removeOnGlobalLayoutListener(LAID_OUT);
            decor.getViewTreeObserver().addOnGlobalLayoutListener(LAID_OUT);
            installed = new WeakReference<>(decor);
        } catch (Throwable t) {
            BlitzerDe.log("notice install: " + t);
        }
    }

    /** Walks Maps' window (at most 2500 views) for the notice's text. */
    private static void look(View v, int depth, int[] seen) {
        if (v == null || v.getVisibility() != View.VISIBLE || depth > 60 || ++seen[0] > 2500) return;
        if (v instanceof TextView) {
            if (selected(((TextView) v).getText())) hide((TextView) v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) look(g.getChildAt(i), depth + 1, seen);
        }
    }

    /** The notice's sheet away before it is drawn, and its "Weiter" pressed: the navigation goes on as after the countdown. */
    private static void hide(TextView text) {
        long now = android.os.SystemClock.uptimeMillis();
        Long at = DONE.get(text);
        if (at != null && now - at < 3000) return;   // this one just now: its "Weiter" is on its way
        View root = installed.get();
        if (root == null || root.getWidth() == 0) return;
        for (View p = text; p.getParent() instanceof View;) {
            p = (View) p.getParent();
            if (p == root || p.getHeight() >= root.getHeight() * .85f) break;
            if (p.getBackground() == null || p.getWidth() < root.getWidth() * .55f) continue;
            View go = findGoOn(p);
            if (go == null) continue;
            DONE.put(text, now);
            if (go.performClick()) Trace.event("notice: selected route information dismissed");
            return;
        }
    }

    /** The clickable view in [v] whose words say go on ("Weiter"). */
    private static View findGoOn(View v) {
        if (v == null || !v.isShown() || !v.isEnabled()) return null;
        if (v.isClickable() && says(v, GO_ON)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = findGoOn(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** Whether [v] or a text in it is one of [words] (or its content description is). */
    private static boolean says(View v, String[] words) {
        CharSequence d = v.getContentDescription();
        if (d != null && one(d, words)) return true;
        if (v instanceof TextView) return one(((TextView) v).getText(), words);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (says(g.getChildAt(i), words)) return true;
        }
        return false;
    }

    private static boolean one(CharSequence text, String[] words) {
        if (text == null) return false;
        String s = text.toString().trim().toLowerCase(Locale.ROOT);
        for (String w : words) if (s.equals(w)) return true;
        return false;
    }
}
