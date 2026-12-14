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
    static final int CLOSED = 128, HOURS = 256, DELAYS = 512, PARKING = 1024, RESTRICTIONS = 2048,
            TRANSIT = 4096, OTHER = 8192, ALL = 16383;
    static final String CUSTOM = "blitzer_notice_texts";
    private static volatile java.util.Set<String> phrases = java.util.Collections.emptySet();

    static void setPhrases(String lines) {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (String line : lines.split("\n")) {
            String name = normalize(line);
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
                BlitzerDe.t("Privatstraßen", "Private roads"), BlitzerDe.t("Autobahnen", "Motorways"),
                BlitzerDe.t("Ziel geschlossen oder bei Ankunft geschlossen", "Destination closed now or on arrival"),
                BlitzerDe.t("Öffnungszeiten und bald schließende Ziele", "Opening hours and destinations closing soon"),
                BlitzerDe.t("Verzögerungen und Verkehr", "Delays and traffic"),
                BlitzerDe.t("Parkplatzsuche", "Finding parking"),
                BlitzerDe.t("Zufahrtsbeschränkungen", "Access restrictions"),
                BlitzerDe.t("Fahrplanänderungen", "Schedule changes"),
                BlitzerDe.t("Sonstige Routeninformationen", "Other route information")};
    }

    private static boolean matches(String s, String... words) {
        for (String word : words) if (s.contains(word)) return true;
        return false;
    }

    private static final java.util.regex.Pattern SPACES = java.util.regex.Pattern.compile("\\s+");

    private static String normalize(CharSequence text) {
        String s = text.toString().replace('\u00a0',' ').replace('\u202f',' ').trim().toLowerCase(Locale.ROOT);
        return (s.contains("  ") || s.indexOf('\n') >= 0 || s.indexOf('\t') >= 0) ? SPACES.matcher(s).replaceAll(" ") : s;
    }

    private static boolean closed(String s) {
        if (matches(s, "straße", "strasse", "road closed", "road is closed", "lane closed",
                "route closed", "route fermée", "rue fermée", "sperrung", "gesperrt")) return false;
        return matches(s, "geschlossen", "closed", "fermé", "fermée")
                && matches(s, "ankunft", "ankomm", "erreichst", "ziel ", "dieser ort", "dieses geschäft",
                    "hat geschlossen", "ist geschlossen", "jetzt geschlossen", "derzeit geschlossen", "eventuell geschlossen",
                    "möglicherweise geschlossen", "dauerhaft geschlossen", "vorübergehend geschlossen", "heute geschlossen",
                    "arrival", "arrive", "destination", "is closed", "may be closed", "will be closed", "currently closed",
                    "arrivée", "arriverez", "est fermé", "sera fermé", "risque d’être fermé");
    }

    static boolean selected(CharSequence text) {
        if (text == null || text.length() < 8 || text.length() > 350) return false;
        String s = normalize(text);
        if (phrases.contains(s)) return true;
        if ((hidden & CLOSED) != 0 && closed(s)) return true;
        if ((hidden & 0x3f80) == 0 && !matches(s,"route","itinéraire","strecke","weg führt")) return false;
        if ((hidden & HOURS) != 0 && matches(s, "schließt bald", "schließt um ", "schließt in ", "öffnungszeiten können",
                "öffnet erst", "closes soon", "closes at ", "will close", "hours may differ", "ferme bientôt",
                "ferme à ", "horaires peuvent")) return (hidden & HOURS) != 0;
        if ((hidden & PARKING) != 0 && matches(s, "parkplatzsuche", "parkplätze sind", "parken ist", "parking may be", "parking is limited",
                "difficile de se garer")) return (hidden & PARKING) != 0;
        if ((hidden & TRANSIT) != 0 && matches(s, "fahrplanänderung", "geänderter fahrplan", "schedule change", "horaires modifiés"))
            return (hidden & TRANSIT) != 0;
        if (!matches(s, "route", "itinéraire", "strecke", "weg führt")) return false;
        int kinds = lezNotice(s) ? 1 : 0;
        if (matches(s, "maut", "vignette", "toll", "péage")) kinds |= 2;
        if (matches(s, "fähre", "ferry", "ferries", "traversier")) kinds |= 4;
        if (matches(s, "grenze", "border", "frontière")) kinds |= 8;
        if (matches(s, "unbefestigt", "unpaved", "non goudronn", "non revêtu")) kinds |= 16;
        if (matches(s, "privatstraße", "privatstrasse", "private road", "voie privée", "route privée")) kinds |= 32;
        if (matches(s, "autobahn", "motorway", "highway", "autoroute")) kinds |= 64;
        if (matches(s, "verzögerung", "stau", "verkehrslage", "traffic", "delay", "ralentissement")) kinds |= DELAYS;
        if (matches(s, "zufahrtsbeschränk", "eingeschränkte zufahrt", "restricted access", "accès limité")) kinds |= RESTRICTIONS;
        if (kinds == 0 && matches(s, "route enthält", "route geht durch", "route führt über", "route includes",
                "route goes through", "itinéraire passe par", "itinéraire comprend")) kinds = OTHER;
        return kinds != 0 && (kinds & ~hidden) == 0;
    }

    // Only an informational dismissal. Never accept permissions or change a destination, payment or booking.
    private static final String[] GO_ON = {"weiter", "continue", "continuer", "fortfahren", "resume",
            "verstanden", "got it", "compris", "schließen", "close", "fermer", "ok", "okay", "d’accord"};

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

    // A native dialog has its own decor. Only inspect windows belonging to this Maps activity.
    private static void dialogs() {
        View main = installed.get();
        if (android.os.Build.VERSION.SDK_INT < 29 || main == null || !main.isAttachedToWindow()
                || !BlitzerDe.ON || (hidden == 0 && phrases.isEmpty())) return;
        try {
            for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                if (root != main && root.hasWindowFocus() && root.getApplicationWindowToken() == main.getWindowToken())
                    look(root, 0, new int[]{0});
            }
        } catch (RuntimeException e) {
            BlitzerDe.log("notice dialog: " + e);
        }
    }

    private static final ViewTreeObserver.OnWindowFocusChangeListener FOCUS = hasFocus -> {
        View root = installed.get();
        if (!hasFocus && root != null && BlitzerDe.ON && (hidden != 0 || !phrases.isEmpty())) {
            root.postDelayed(Notices::dialogs, 80);
            root.postDelayed(Notices::dialogs, 380);
        }
    };

    /** On Maps' screen [a]: looked for at each layout of its window. */
    static void install(Activity a) {
        try {
            View decor = a.getWindow().getDecorView();
            View old = installed.get();
            if (old == decor) return;
            if (old != null && old.getViewTreeObserver().isAlive()) {
                old.getViewTreeObserver().removeOnGlobalLayoutListener(LAID_OUT);
                old.getViewTreeObserver().removeOnWindowFocusChangeListener(FOCUS);
            }
            decor.getViewTreeObserver().addOnWindowFocusChangeListener(FOCUS);
            decor.getViewTreeObserver().addOnGlobalLayoutListener(LAID_OUT);
            installed = new WeakReference<>(decor);
        } catch (Throwable t) {
            BlitzerDe.log("notice install: " + t);
        }
    }

    /** Walks Maps' window (at most 2500 views) for the notice's text. */
    private static void look(View v, int depth, int[] seen) {
        if (v == null || v.getVisibility() != View.VISIBLE || depth > 60 || ++seen[0] > 2500) return;
        if (v instanceof BlitzerBanner.CardView || v instanceof android.widget.EditText) return;
        if (v instanceof TextView) {
            if (selected(((TextView) v).getText())) hide(v);
            return;
        }
        if (selected(v.getContentDescription())) hide(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) look(g.getChildAt(i), depth + 1, seen);
        }
    }

    /** The notice's sheet away before it is drawn, and its "Weiter" pressed: the navigation goes on as after the countdown. */
    private static void hide(View text) {
        long now = android.os.SystemClock.uptimeMillis();
        Long at = DONE.get(text);
        if (at != null && now - at < 3000) return;   // this one just now: its "Weiter" is on its way
        View root = text.getRootView();
        if (root == null || root.getWidth() == 0 || !text.isShown()) return;
        boolean dialog = root != installed.get();
        int depth = 0;
        for (View p = text; p.getParent() instanceof View && ++depth <= 8;) {
            p = (View) p.getParent();
            if (!dialog && (p == root || p.getHeight() >= root.getHeight() * .80f)) break;
            if (p.getWidth() < root.getWidth() * .48f) continue;
            View go = findGoOn(p);
            if (go == null || go == text) continue;
            DONE.put(text, now);
            if (go.performClick()) Trace.event("notice: selected route information dismissed");
            return;
        }
        // Some place pages have only an inline arrival warning. Leave the actual business hours and status alone.
        if (!dialog && text instanceof TextView && !text.isClickable() && !text.isLongClickable()) {
            TextView line = (TextView) text;
            String value = normalize(line.getText());
            if ((hidden & CLOSED) != 0 && arrivalWarning(value) && line.getHeight() < root.getHeight() * .22f) {
                int old = line.getVisibility();
                line.addTextChangedListener(new android.text.TextWatcher() {
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                    public void onTextChanged(CharSequence s, int start, int before, int count) {}
                    public void afterTextChanged(android.text.Editable s) {
                        line.removeTextChangedListener(this);
                        line.setVisibility(old);
                    }
                });
                line.setVisibility(View.GONE);
            }
        }
    }

    static boolean arrivalWarning(String s) {
        return closed(s) && matches(s, "ankunft", "ankomm", "erreichst", "arrive", "arrival", "arrivée", "arriverez");
    }

    /** The clickable view in [v] whose words say go on ("Weiter"). */
    private static View findGoOn(View v) {
        if (v == null || !v.isShown() || !v.isEnabled()) return null;
        if (v.isClickable() && (one(v.getContentDescription(), GO_ON) ||
                v instanceof TextView && one(((TextView)v).getText(), GO_ON))) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = findGoOn(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean one(CharSequence text, String[] words) {
        if (text == null) return false;
        String s = text.toString().trim().toLowerCase(Locale.ROOT);
        for (String w : words) if (s.equals(w)) return true;
        return false;
    }
}
