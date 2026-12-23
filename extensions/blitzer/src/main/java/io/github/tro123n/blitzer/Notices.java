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
    static final int LEZ = 1, TOLLS = 2, CLOSED = 128, HOURS = 256, DELAYS = 512, PARKING = 1024, RESTRICTIONS = 2048,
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

    static final int CUSTOM_KIND = ALL + 1;

    static boolean selected(CharSequence text) {
        return enabled(kinds(text));
    }

    static boolean enabled(int kinds) {
        return kinds == CUSTOM_KIND || (kinds != 0 && (kinds & ~hidden) == 0);
    }

    // Classify independently of the switches. If a single line describes several categories,
    // a category the user wants to see takes precedence over all hidden categories.
    static int kinds(CharSequence text) {
        if (text == null || text.length() < 4 || text.length() > 350) return 0;
        String s = normalize(text);
        if (matches(s, "vermeiden", "vermeide ", "avoid ", "avoiding ", "éviter", "mauteinstellungen",
                "mautpass", "toll settings", "mautstraßen zulassen", "allow tolls", "keine maut",
                "ohne maut", "no tolls", "sans péage", "alternative route", "alternate route", "selected route",
                "ausgewählte route", "itinéraire sélectionné", "berechtigung", "zulassen?", "permission",
                "abbrechen", "cancel", "annuler", "bezahlen", "payment", "paiement")) return 0;
        boolean route = matches(s, "route", "itinéraire", "strecke", "weg führt");
        int kinds = 0;
        if (closed(s)) kinds |= CLOSED;
        if (matches(s, "schließt bald", "schließt um ", "schließt in ", "öffnungszeiten können",
                "öffnet erst", "closes soon", "closes at ", "will close", "hours may differ", "ferme bientôt",
                "ferme à ", "horaires peuvent")) kinds |= HOURS;
        if (matches(s, "parkplatzsuche", "parkplätze sind", "parken ist", "parking may be", "parking is limited",
                "difficile de se garer")) kinds |= PARKING;
        if (matches(s, "fahrplanänderung", "geänderter fahrplan", "schedule change", "horaires modifiés")) kinds |= TRANSIT;
        if (matches(s, "mautstraße", "mautstrasse", "mautgebühr", "mautpflicht", "vignette", "toll road",
                "tolls", "péage") || s.equals("maut") || (route && matches(s, "maut", "toll"))) kinds |= TOLLS;
        if (matches(s, "zufahrtsbeschränk", "zufahrtsbegrenz", "eingeschränkte zufahrt", "eingeschränkter zufahrt", "zufahrt eingeschränkt",
                "zufahrt beschränkt", "verkehrsbeschränkung", "verkehrsbeschränkt", "beschränkt befahrbar",
                "eingeschränkt befahrbar", "eingeschränkte nutzung", "nur eingeschränkt zugänglich", "restricted access",
                "access restrictions", "restricted usage", "restricted road", "restricted zone", "limited traffic zone",
                "zugangsbeschränkung", "beschränkter zufahrt", "zugang beschränkt",
                "accès limité", "accès restreint", "circulation restreinte", "trafic limité")) kinds |= RESTRICTIONS;
        if (route) {
            if (lezNotice(s)) kinds |= LEZ;
            if (matches(s, "fähre", "ferry", "ferries", "traversier")) kinds |= 4;
            if (matches(s, "grenze", "border", "frontière")) kinds |= 8;
            if (matches(s, "unbefestigt", "unpaved", "non goudronn", "non revêtu")) kinds |= 16;
            if (matches(s, "privatstraße", "privatstrasse", "private road", "voie privée", "route privée")) kinds |= 32;
            if (matches(s, "autobahn", "motorway", "highway", "autoroute")) kinds |= 64;
            if (matches(s, "verzögerung", "stau", "verkehrslage", "traffic delay", "heavy traffic", "delay", "ralentissement")
                    || (s.contains("traffic") && !s.contains("limited traffic zone"))) kinds |= DELAYS;
            if (kinds == 0 && matches(s, "route enthält", "route geht durch", "route führt über", "route includes",
                    "route goes through", "itinéraire passe par", "itinéraire comprend")) kinds = OTHER;
        }
        // An explicitly visible toll or restriction must not be hidden by a custom or "other" rule.
        if (kinds == 0 && phrases.contains(s)) return CUSTOM_KIND;
        return kinds;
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

    // These are resource entry names, never build-dependent numeric IDs. A dedicated TripCard
    // notice is an independent view. Hiding an ancestor would also remove the ETA or the route.
    private static final int GENERIC = -1, PROMPT = -2, TITLE = -3;
    static int role(String name) {
        switch (name) {
            case "trip_card_toll_notice":
            case "status_panel_navigation_icon_tolls": return TOLLS;
            case "trip_card_low_traffic_zone_notice":
            case "trip_card_generic_restricted_zone_notice":
            case "trip_card_unknown_restricted_zone_notice": return RESTRICTIONS;
            case "trip_card_low_emission_zone_notice": return LEZ;
            case "trip_card_unpaved_notice": return 16;
            case "trip_card_parking_notice": return PARKING;
            case "trip_card_primary_notice":
            case "trip_card_narrow_notice":
            case "trip_card_full_width_notice":
            case "precedence_aware_notice_list_item_text": return GENERIC;
            case "navigation_prompt": return PROMPT;
            case "navigation_prompt_icon_and_text":
            case "alert_prompt_titles": return TITLE;
            default: return 0;
        }
    }

    private static final java.util.Map<Integer, Integer> ROLES = new java.util.HashMap<>();
    private static int role(View v) {
        int id = v.getId();
        if (id <= 0 || (id >>> 24) == 0) return 0;
        Integer cached = ROLES.get(id);
        if (cached != null) return cached;
        int kind = 0;
        try {
            kind = role(v.getResources().getResourceEntryName(id));
        } catch (android.content.res.Resources.NotFoundException ignored) {}
        ROLES.put(id, kind);
        return kind;
    }

    // Only undo our own changes. A row hidden by Maps is never added here. Recycled rows
    // are restored when detached, and text-bound rows when their text is replaced.
    private static final WeakHashMap<View, Suppression> SUPPRESSED = new WeakHashMap<>();
    private static final class Suppression implements View.OnAttachStateChangeListener, android.text.TextWatcher {
        final int kinds;
        final WeakReference<View> target;
        Suppression(View v, int kinds) {
            this.kinds = kinds;
            target = new WeakReference<>(v);
        }
        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) { restore(v); }
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
        @Override public void afterTextChanged(android.text.Editable s) {
            View v = target.get();
            if (v != null) restore(v);
        }
    }

    private static void restore(View v) {
        Suppression entry = SUPPRESSED.remove(v);
        if (entry == null) return;
        v.removeOnAttachStateChangeListener(entry);
        if (v instanceof TextView) ((TextView) v).removeTextChangedListener(entry);
        if (v.getVisibility() == View.GONE) v.setVisibility(View.VISIBLE);
    }

    private static void suppress(View v, int kinds) {
        if (!enabled(kinds) || v.getVisibility() != View.VISIBLE) return;
        if (!SUPPRESSED.containsKey(v)) {
            Suppression entry = new Suppression(v, kinds);
            SUPPRESSED.put(v, entry);
            v.addOnAttachStateChangeListener(entry);
            if (v instanceof TextView) ((TextView) v).addTextChangedListener(entry);
        }
        v.setVisibility(View.GONE);
    }

    private static boolean active() {
        return BlitzerDe.ON && (hidden != 0 || !phrases.isEmpty());
    }

    private static long next;
    private static boolean scheduled;
    private static final Runnable SCAN = () -> {
        scheduled = false;
        View root = installed.get();
        if (root == null || !root.isAttachedToWindow() || !active()) return;
        next = android.os.SystemClock.uptimeMillis() + 180;
        try {
            look(root, 0, new int[1], 0);
        } catch (RuntimeException e) {
            BlitzerDe.log("notice: " + e);
        }
    };
    private static final ViewTreeObserver.OnGlobalLayoutListener LAID_OUT = () -> {
        View root = installed.get();
        if (root == null || scheduled || !active()) return;
        long delay = next - android.os.SystemClock.uptimeMillis();
        if (delay <= 0) SCAN.run();
        else scheduled = root.postDelayed(SCAN, delay);
    };

    /** A settings change can turn the very last filter off without triggering another layout. */
    static void refresh() {
        View root = installed.get();
        if (root != null) root.post(() -> {
            if (root != installed.get()) return;
            for (View v : new java.util.ArrayList<>(SUPPRESSED.keySet())) {
                Suppression entry = SUPPRESSED.get(v);
                if (entry != null && (!active() || !enabled(entry.kinds))) restore(v);
            }
            LAID_OUT.onGlobalLayout();
        });
    }

    // Dialog windows can have a separate window token. Match their owning activity too.
    private static boolean owned(View root, View main) {
        if (root.getApplicationWindowToken() == main.getWindowToken()) return true;
        android.content.Context context = root.getContext();
        for (int i = 0; i < 10 && context instanceof android.content.ContextWrapper; i++) {
            if (context instanceof Activity) return ((Activity) context).getWindow().getDecorView() == main;
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return false;
    }

    private static final Runnable DIALOGS = () -> {
        View main = installed.get();
        if (android.os.Build.VERSION.SDK_INT < 29 || main == null || !main.isAttachedToWindow() || !active()) return;
        try {
            for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                if (root != main && root.hasWindowFocus() && owned(root, main)) dismiss(root);
            }
        } catch (RuntimeException e) {
            BlitzerDe.log("notice dialog: " + e);
        }
    };

    private static final ViewTreeObserver.OnWindowFocusChangeListener FOCUS = hasFocus -> {
        View root = installed.get();
        if (root == null) return;
        root.removeCallbacks(DIALOGS);
        if (!hasFocus && active()) {
            root.postDelayed(DIALOGS, 80);
            root.postDelayed(DIALOGS, 380);
        }
    };

    static void uninstall() {
        View root = installed.get();
        installed.clear();
        if (root != null) {
            root.removeCallbacks(SCAN);
            root.removeCallbacks(DIALOGS);
            ViewTreeObserver tree = root.getViewTreeObserver();
            if (tree.isAlive()) {
                tree.removeOnGlobalLayoutListener(LAID_OUT);
                tree.removeOnWindowFocusChangeListener(FOCUS);
            }
        }
        next = 0;
        scheduled = false;
        for (View v : new java.util.ArrayList<>(SUPPRESSED.keySet())) restore(v);
        ROLES.clear();
    }

    static void install(Activity a) {
        try {
            View decor = a.getWindow().getDecorView();
            if (installed.get() == decor) { refresh(); return; }
            uninstall();
            decor.getViewTreeObserver().addOnWindowFocusChangeListener(FOCUS);
            decor.getViewTreeObserver().addOnGlobalLayoutListener(LAID_OUT);
            installed = new WeakReference<>(decor);
            refresh();
        } catch (RuntimeException e) {
            BlitzerDe.log("notice install: " + e);
        }
    }

    private static boolean skip(View v) {
        return v.getVisibility() != View.VISIBLE || v instanceof BlitzerBanner.CardView || v instanceof android.widget.EditText;
    }

    /** Plain TextViews and content descriptions are both used by Maps. Restrict short labels to
     * known notice rows so that a route option, search result or place called "Maut" stays intact. */
    private static void look(View v, int depth, int[] seen, int parent) {
        if (depth > 60 || ++seen[0] > 2500 || skip(v)) return;
        int kind = role(v);
        if (kind > 0) {
            suppress(v, kind);
            return;
        }
        if (kind == PROMPT) { dismiss(v); return; }
        if (kind == TITLE) {
            if (v.getParent() instanceof View) dismiss((View) v.getParent());
            return;
        }
        boolean row = kind == GENERIC || parent == GENERIC;
        if (v instanceof TextView && !v.isClickable() && !v.isLongClickable()) {
            CharSequence text = ((TextView) v).getText();
            if (row) {
                int bits = kinds(text) | kinds(v.getContentDescription());
                suppress(v, bits);
            } else if ((hidden & CLOSED) != 0 && text != null && text.length() <= 350
                    && v.getHeight() < v.getRootView().getHeight() * .22f && arrivalWarning(normalize(text))) {
                suppress(v, CLOSED);
            }
        } else if (row && !(v instanceof ViewGroup) && !v.isClickable()) {
            suppress(v, kinds(v.getContentDescription()));
        }
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount() && seen[0] < 2500; i++)
                look(group.getChildAt(i), depth + 1, seen, row ? GENERIC : 0);
        }
    }

    static boolean arrivalWarning(String s) {
        return closed(s) && matches(s, "ankunft", "ankomm", "erreichst", "arrive", "arrival", "arrivée", "arriverez");
    }

    /** Inspect the entire prompt before any action. Never walk upwards looking for a generic OK. */
    private static final class Prompt {
        int seen, kinds;
        boolean ambiguous;
        View button;
        void inspect(View v, int depth, View action) {
            if (ambiguous || v.getVisibility() != View.VISIBLE) return;
            if (++seen > 100 || depth > 16 || v instanceof android.widget.EditText
                    || v instanceof android.widget.Checkable || v instanceof android.widget.SeekBar
                    || v.isLongClickable() || v instanceof BlitzerBanner.CardView) { ambiguous = true; return; }
            if (v.isClickable()) {
                if (button != null || !v.isEnabled()) { ambiguous = true; return; }
                button = action = v;
            }
            read(v.getContentDescription(), action);
            if (v instanceof TextView) read(((TextView) v).getText(), action);
            if (v instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) v;
                for (int i = 0; i < group.getChildCount() && !ambiguous; i++) inspect(group.getChildAt(i), depth + 1, action);
            }
        }
        boolean dismissLabel;
        void read(CharSequence text, View action) {
            if (text == null || text.length() == 0) return;
            if (action != null) {
                if (!one(text, GO_ON)) ambiguous = true;
                else dismissLabel = true;
                return;
            }
            String s = normalize(text);
            if (matches(s, "?", "berechtigung", "zulassen", "permission", "erlauben", "payment", "bezahlen", "paiement",
                    "zustimmen", "consent", "autoriser", "abonnieren", "buchen", "kaufen", "purchase")) ambiguous = true;
            kinds |= kinds(s);
        }
    }

    private static void dismiss(View container) {
        if (!container.isShown()) return;
        long now = android.os.SystemClock.uptimeMillis();
        Long last = DONE.get(container);
        if (last != null && now - last < 3000) return;
        Prompt prompt = new Prompt();
        prompt.inspect(container, 0, null);
        if (prompt.ambiguous || !prompt.dismissLabel || !enabled(prompt.kinds) || prompt.button == null) return;
        DONE.put(container, now);
        if (prompt.button.performClick()) Trace.event("notice: selected route information dismissed");
    }

    private static boolean one(CharSequence text, String[] words) {
        String s = normalize(text);
        for (String w : words) if (s.equals(w)) return true;
        return false;
    }
}
