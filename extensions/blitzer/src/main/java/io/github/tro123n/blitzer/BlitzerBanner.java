package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * One Blitzer.de card over Maps, top right or where it was dragged. BitChord surfaces track the day and night
 * palettes. The navigation labels use Maps' own fonts and incident symbols.
 *
 * It has one width -- its right edge and its width stay put, so it never creeps across the screen as its texts
 * change -- and grows only downwards, part by part, smoothly:
 *
 *  - always (when chosen): what matters now, in a line, and beside it how fresh the data is as a dot -- green
 *    "aktuell" (only when it is), blue loading, amber with the seconds until the next try at Blitzer.de's limit, red
 *    offline (in words instead, as before, when chosen). It counts for a route only: choosing one, what lies on the
 *    route tapped (cameras by kind, the hazards shown in the card, the jams' delay) -- "✓ Route frei" once all of it is
 *    known; navigating, what comes next, how far and how long until it, and the strip of the way ahead -- as far as
 *    the preview reaches -- with everything on it in its place, gliding to you as you get closer. Beside it a round
 *    refresh button: it turns until the data is in, then shows a tick;
 *  - something ahead on the route, once: from the preview's reach its symbol, the metres counting down smoothly, its
 *    limit as a road sign -- it grows into the warning there (what it is, since when, your speed, red when too fast);
 *    over the last metres the card takes the warning's colour; passed, a tick for a moment. The strip shows the way
 *    there (else a ring closing round the symbol and a bar). Only when chosen, a new warning also spreads the card
 *    over the screen for 5 seconds;
 *  - a closure on the chosen route: "Sperrung umfahren" (Steer plans around it);
 *  - a tap: a few actions (the shown one's details, the route's list, mute, search here, the pins on the map,
 *    report, settings), closing by themselves; a tap on one of the small lines: that one's details; a long press:
 *    mute for an hour (or not any more); a drag: elsewhere, kept.
 *
 * With nothing to tell -- the map without a route, a route with nothing on it, nothing within the preview's reach -- it is a
 * button as big as Maps' own on the right (as round or square as they are), with the dot, a tick for a clear route,
 * the seconds of a wait; a tap opens it with its actions, and it grows by itself as something comes. It steps away
 * while a page of Maps' lies over the map (settings, the search, a sheet pulled up -- the navigation's too --, the
 * keyboard, picture-in-picture), out of the way of Maps' buttons (navigating, of its column on the right too), and
 * glides to its own place for navigation and back as guidance starts and ends. It fits itself to a turned screen and a small
 * window, keeps its texts readable at large font sizes without covering the map, and changes a text only when it
 * changed (each new text can lay Maps' window out again). Besides: the screen's edges blink as a warning starts and
 * glow over the last metres; the search button at the top middle once the map looks somewhere not loaded.
 */
final class BlitzerBanner {
    private BlitzerBanner() {}

    private static final String MAPS_ACTIVITY = "com.google.android.maps.MapsActivity";
    /** How long a new warning spreads the card over the screen; how long the actions stay open by themselves. */
    private static final long BURST_MS = 5000, PANEL_MS = 10_000;

    private static WeakReference<Activity> host = new WeakReference<>(null);
    private static WeakReference<CardView> box = new WeakReference<>(null);
    private static WeakReference<TextView> searchButton = new WeakReference<>(null);
    /** The drive mode's button (Drive): "🚗 Fahrmodus", blue while on. */
    private static WeakReference<TextView> driveButton = new WeakReference<>(null);
    private static WeakReference<Glow> edge = new WeakReference<>(null);
    /** The card's own width: the width it always has, and goes back to after spreading. */
    private static int cardWidth;

    /** The warning (BlitzerWarn's card) and what lies ahead (its badge): kept, and drawn by [render]. */
    private static boolean alertOn, aheadOn, aTooFast;
    /** What lies ahead: within its last metres (BlitzerWarn holds that until it is passed). */
    private static boolean hLast;
    /** The warning's camera, what lies ahead's camera (to tell one from another), and a count of new ones ahead. */
    private static long alertId, hId = Long.MIN_VALUE, aheadSeq;
    private static String aEmoji = "", aTitle = "", aSub = "", aSpeed, hEmoji = "";
    private static double aMetres, hMetres;
    private static int aColor, hLimit, hStretch, hColor, hStretchColor;
    /** The warning's and what lies ahead's symbols (Icons; -1: none, their emoji then). */
    private static int aGlyph = -1, hGlyph = -1;
    /** The metres on the card, counting down smoothly between fixes. */
    private static android.animation.ValueAnimator counter;
    private static double shownMetres = -1;
    private static long shownFor;

    // ---- the API: warnings and what lies ahead ------------------------------------------------

    /**
     * Main thread: the warning for camera [id] ([id] -1: section control), [metres] ahead: the card opens with its
     * symbol, the metres counting down, what it is, more about it and your speed; a new one spreads the card for a
     * moment (or makes it pulse).
     */
    static void show(long id, String emoji, String what, String details, String speedLine, boolean tooFast, double metres, int color) {
        show(id, emoji, what, details, speedLine, tooFast, metres, color, true);
    }

    /** As above; [loud] false: in the card only (not warned about) -- shown, but it does not spread over the screen. */
    static void show(long id, String emoji, String what, String details, String speedLine, boolean tooFast, double metres, int color, boolean loud) {
        show(id, emoji, CardBrain.glyphOf(emoji), what, details, speedLine, tooFast, metres, color, loud);
    }

    /** As above, with the symbol drawn for it ([glyph], Icons; -1: its [emoji]). */
    static void show(long id, String emoji, int glyph, String what, String details, String speedLine, boolean tooFast, double metres,
                     int color, boolean loud) {
        aLoud = loud;
        alertOn = true;
        alertId = id;
        aGlyph = glyph;
        aEmoji = emoji == null ? "" : emoji;
        aTitle = what == null ? "" : what;
        aSub = details == null ? "" : details;
        aSpeed = speedLine;
        aTooFast = tooFast;
        aMetres = metres;
        aColor = color;
        renderSoon();
    }

    /** Main thread: no warning (any more). */
    static void hide() {
        if (!alertOn) return;
        alertOn = false;
        renderSoon();
    }

    /**
     * Main thread: camera or hazard [id] lies ahead on the route, [metres] away, within the preview's reach ([glyph]:
     * its symbol, Icons -- -1: its [emoji]; [vmax] above 0: its limit). Within its last [stretch] metres ([last]) the
     * card turns [stretchColor]; before that its symbol says what it is, in its [color].
     */
    static void badge(long id, String emoji, int glyph, double metres, int vmax, int stretch, boolean last, int color, int stretchColor) {
        String e = emoji == null ? "" : emoji;
        // Another one than before: shown at once (not counted down to), and the actions make room for it.
        if (!aheadOn || id != hId || metres > hMetres + 150) aheadSeq++;
        aheadOn = true;
        hId = id;
        hGlyph = glyph;
        hEmoji = e;
        hMetres = metres;
        hLimit = vmax;
        hStretch = stretch;
        hLast = last;
        hColor = color;
        hStretchColor = stretchColor;
        renderSoon();
    }

    /** Main thread: nothing ahead (any more). */
    static void badgeHide() {
        if (!aheadOn) return;
        aheadOn = false;
        renderSoon();
    }

    private static boolean renderQueued;
    private static final Runnable RENDER = () -> {
        renderQueued = false;
        render();
    };

    /**
     * The card drawn once all of a fix's news is in: BlitzerWarn hands the badge and then the warning one after the
     * other, and drawn between them the card would show a mix of both (and lay the window out twice).
     */
    private static void renderSoon() {
        if (renderQueued) return;
        renderQueued = true;
        BlitzerDe.MAIN.post(RENDER);
    }

    /** A Waze alert ahead, on the card's line instead of what matters (blue, for 20 s). */
    private static String wazeLine;
    private static long wazeUntil;
    private static final Runnable WAZE_END = () -> {
        wazeUntil = 0;
        CardView b = box.get();
        if (b != null) line(b);
    };

    /**
     * Main thread, from WazeAlerts: Waze's alert [what] ([emoji]) is [metres] ahead -- on the card's line for 20
     * seconds, blue. False when no card shows it now (WazeAlerts then shows a note).
     */
    static boolean wazeAhead(String emoji, String what, double metres) {
        CardView b = box.get();
        if (b == null || covered || !BlitzerDe.CHIP || b.getParent() == null || b.getVisibility() != View.VISIBLE) return false;
        wazeLine = "🔵 " + emoji + " " + what + " · " + BlitzerDe.distance(metres);
        // 20 seconds -- or until a little after you get there, driving: its metres would stand there after it is passed.
        long ms = 20_000;
        float mps = BlitzerWarn.speed() / 3.6f;
        if (mps > 3) ms = Math.max(4000, Math.min(ms, Math.round(metres / mps * 1000) + 3000));
        wazeUntil = SystemClock.uptimeMillis() + ms;
        BlitzerDe.MAIN.removeCallbacks(WAZE_END);
        BlitzerDe.MAIN.postDelayed(WAZE_END, ms);
        Trace.event("card: waze " + what + " in " + Math.round(metres) + " m");
        line(b);
        if (!isOpen(b.alert)) pulse(b);
        return true;
    }

    /** "✓ Passiert: Fester Blitzer" on the card's line, green, until [passUntil] (uptime). */
    private static String passLine;
    private static long passUntil;
    private static final Runnable PASS_END = () -> {
        passUntil = 0;
        CardView b = box.get();
        if (b != null) line(b);
    };

    /** The camera BlitzerWarn reported passed last (Long.MIN_VALUE: none), and when (uptime): the symbol's tick. */
    private static volatile long passedId = Long.MIN_VALUE, passedAt;

    /** From BlitzerWarn (any thread): [cam] was just passed -- a tick on the card's line for 4 seconds. Cameras only. */
    static void passed(BlitzerDe.Cam cam) {
        if (cam == null || cam.hazard()) return;
        // At once (before the card is drawn without it): its symbol shows the tick as the warning goes.
        passedAt = SystemClock.uptimeMillis();
        passedId = cam.id;
        String name = BlitzerDe.nameOf(cam);
        BlitzerDe.MAIN.post(() -> {
            CardView b = box.get();
            if (b == null || covered || !BlitzerDe.CHIP || b.getParent() == null) return;
            passLine = "✓ " + BlitzerDe.t("Passiert: ", "Passed: ") + name;
            passUntil = SystemClock.uptimeMillis() + 4000;
            BlitzerDe.MAIN.removeCallbacks(PASS_END);
            BlitzerDe.MAIN.postDelayed(PASS_END, 4000);
            Trace.event("card: passed " + name);
            line(b);
        });
    }

    /** For the recording: what the card shows, where, how big. */
    static String state() {
        CardView b = box.get();
        if (b == null) return "keins";
        if (covered) return "verdeckt";
        String w = isOpen(b.alert) ? "offen " + b.distance.getText() : "zu";
        return w + (wide ? " breit" : "") + (panelOpen ? " aktionen" : "") + (isOpen(b.avoid) ? " umfahren" : "") + (isOpen(b.report) ? " melden" : "")
                + (quiet ? " ruhig" : "") + (mini ? " klein" : "") + (isOpen(b.band) ? " streifen" : "")
                + (b.dark ? " dunkel" : " hell") + " x=" + b.getLeft() + " y=" + b.getTop() + " w=" + b.getWidth()
                + " h=" + b.getHeight() + " soll=" + cardWidth;
    }

    /** Maps' own screen at the front now (NavPins draws over its map); null when none is. */
    static Activity mapsNow() {
        Activity a = host.get();
        return isMaps(a) && !a.isFinishing() ? a : null;
    }

    static boolean hasHost() {
        Activity a = host.get();
        return a != null && !a.isFinishing();
    }

    /** From the lifecycle (main thread): [a] came to the front, or went away. */
    static void activity(Activity a, boolean resumed) {
        if (resumed) {
            if (host.get() != a) removeAll();
            host = new WeakReference<>(a);
            attachMapViews(a);
            // A tap on a pin shows its details.
            if (isMaps(a) && BlitzerDe.ON) PinTaps.install(a);
            // Maps' notice "Route geht durch: Umweltzone …" never shown (its setting).
            if (isMapsScreen(a)) Notices.install(a);
        } else if (host.get() == a) {
            removeAll();
            host = new WeakReference<>(null);
        }
        NavPins.kick();
    }

    /** The settings the card was built from (its size, parts, place, language): another one builds it again. */
    private static String builtFor;

    private static String buildKey() {
        return SpeedLimit.mapsEnabled + "|" + SpeedLimit.SHOW + "|" + BlitzerDe.ON + "|" + BlitzerDe.GERMAN + "|" + Fr.ON + "|" + BlitzerDe.CARD_SIZE + "|" + BlitzerDe.CHIP_VERTICAL + "|"
                + BlitzerDe.SEARCH_BUTTON + "|" + BlitzerDe.CHIP + "|" + BlitzerDe.CARD + "|" + BlitzerDe.BADGE + "|"
                + BlitzerDe.AVOID_BUTTON + "|" + BlitzerDe.CHIP_X + "|" + BlitzerDe.CHIP_Y + "|" + BlitzerDe.SEARCH_X + "|"
                + BlitzerDe.SEARCH_Y + "|" + BlitzerDe.BADGE_POS + "|" + BlitzerDe.CHIP_NAV_X + "|" + BlitzerDe.CHIP_NAV_Y + "|" + compactNow();
    }

    /** Whether Maps' window is small now (split screen, a pop-up window): the card is built smaller for it. */
    private static boolean compactNow() {
        Activity a = host.get();
        if (a == null) return false;
        View d = a.getWindow().getDecorView();
        int w = d.getWidth(), h = d.getHeight();
        if (w == 0 || h == 0) return false;   // not laid out yet: as for the whole screen
        return CardBrain.compact(w, h, a.getResources().getDisplayMetrics().density);
    }

    /**
     * A setting changed: the card built again when it is built from it; else only drawn again, as it is (the pins'
     * switch in the actions, mute, the look and the opacity: the actions stay open, nothing flickers).
     */
    static void settingsChanged() {
        BlitzerDe.MAIN.post(() -> {
            Activity a = host.get();
            CardView b = box.get();
            if (a != null && b != null && b.getParent() != null && buildKey().equals(builtFor)) {
                b.setTag(null);
                lastChipUpdate = 0;
                render();
                updateChip();
                return;
            }
            removeAll();
            if (a != null) attachMapViews(a);
        });
    }

    private static long lastChipUpdate;
    private static boolean chipQueued;
    /** A dataChanged on its way to the main thread (any thread asks; one is posted, not one per ask). */
    private static volatile boolean chipPosted;

    /**
     * New data or a moved map: the line and what is going on, at most every 1.5 s -- every 3 s while navigating, where
     * the map moves all the time and the card's lines change with the drive, not with the map (the metres of the
     * warning count on by themselves).
     */
    static void dataChanged() {
        if (chipPosted) return;
        chipPosted = true;
        BlitzerDe.MAIN.post(CHIP_ASKED);
    }

    private static final Runnable CHIP_NOW = () -> {
        chipQueued = false;
        lastChipUpdate = SystemClock.uptimeMillis();
        updateChip();
    };

    private static final Runnable CHIP_ASKED = () -> {
        chipPosted = false;
        if (chipQueued || (box.get() == null && searchButton.get() == null)) return;
        long gap = Gps.navigatingNow() ? 950 : 750;
        long wait = Math.max(0, gap - (SystemClock.uptimeMillis() - lastChipUpdate));
        // Another mode (navigation started or ended, a route chosen or left): at once, not seconds later.
        if (mode() != BlitzerBanner.shownMode) wait = 0;
        chipQueued = true;
        BlitzerDe.MAIN.postDelayed(CHIP_NOW, wait);
    };

    static void viewChanged() {
        dataChanged();
    }

    /**
     * Any thread, from BlitzerDe: a new route matched (another one tapped, a navigation's answer) -- the card counts it
     * at once, and gives a short pulse when it was already showing one (the count followed the tap).
     */
    static void routeChanged() {
        BlitzerDe.MAIN.post(() -> {
            CardView b = box.get();
            if (b == null) return;
            routePulse = mode() == M_ROUTE && shownMode == M_ROUTE;
            lastChipUpdate = 0;
            chipQueued = false;
            BlitzerDe.MAIN.removeCallbacks(CHIP_NOW);
            CHIP_NOW.run();
        });
    }

    /** The next new line is for a route just tapped: the card pulses with it. */
    private static boolean routePulse;

    // ---- the card's view ----------------------------------------------------------------------------

    /**
     * The card: the warning part (with a line under it), the line of what matters with the refresh button, the strip
     * of what lies ahead, the small lines, the buttons and the actions -- each part folding open and shut, the card's
     * width fixed. Its colours come from Maps' palette (palette), set again when the look changes.
     */
    static final class CardView extends LinearLayout {
        final float scale;
        final LinearLayout alert, warningRow, idle, panel, texts, extra, statusRow;
        final int stepRoom;
        boolean worksBadge, refitAfterBadge;
        final TextView distance, title, sub, speed, main, status, avoid, report, drive, explain, hint;
        final CardParts.IconRing ring;
        final CardParts.LimitSign sign;
        final CardParts.GlyphButton refresh;
        final CardParts.LiveDot dot, pipDot, aDot;
        /** Beside the line: the freshness as a dot alone, the seconds until the next try small beside it (pipText). */
        final LinearLayout pip;
        /**
         * The same dot in the warning's row, for when the line's row has nothing to add during a warning ("Danach
         * frei"): then that row folds away and only this dot stays -- the card a row smaller.
         */
        final LinearLayout aPip;
        /** The line under the warning, with its room above and below (folding as one: no jump). */
        final FrameLayout ruleBox;
        final TextView pipText;
        final CardParts.RouteBand band;
        final CardParts.SectionBar section;
        final CardParts.MiniFace face;
        final FrameLayout bar;
        final View fill, rule;
        final GradientDrawable shape, speedPill;
        Look.Palette look = Look.LIGHT;
        boolean dark, pill;
        /**
         * Growing out of the button or shrinking back into it (Fließend, the morph): its shape (0 the button, 1 the
         * card; below 0 no morph), its symbol (1 bare as on the button, 0 on its disc), its contents' alpha and slide
         * to the right (px), the button's size and corners, the card's corners.
         */
        float mK = -1f, mBare, mAlpha = 1f, mDx;
        int mSize;
        float mFromR, mToR;
        /** The card's edge as wanted (edge()): its width and colour -- the morph draws it along its shape meanwhile. */
        int edgeW, edgeColor;
        private final android.graphics.Outline outlineOfShape = new android.graphics.Outline();
        /** While it morphs: its outline the shape as it is (the shadow follows it, everything is cut to it). */
        final android.view.ViewOutlineProvider morphOutline = new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                try {
                    int w = v.getWidth(), h = v.getHeight();
                    float k = Math.max(0f, Math.min(1f, mK));
                    int l = Math.round(CardBrain.lerp(w - mSize, 0, k)), b = Math.round(CardBrain.lerp(mSize, h, k));
                    o.setRoundRect(Math.max(0, l), 0, w, Math.max(1, Math.min(h, b)), CardBrain.lerp(mFromR, mToR, k));
                    // As see-through as the card's own outline would be (none for a see-through card: no shadow then).
                    outlineOfShape.setEmpty();
                    shape.getOutline(outlineOfShape);
                    o.setAlpha(outlineOfShape.getAlpha());
                } catch (Throwable t) {
                    android.view.ViewOutlineProvider.BACKGROUND.getOutline(v, o);
                }
            }
        };

        /** The card's edge [w] px wide in [color] (0: none) -- held back while it morphs (its morph draws it then). */
        void edge(int w, int color) {
            edgeW = w;
            edgeColor = color;
            shape.setStroke(mK >= 0f ? 0 : w, mK >= 0f ? 0 : color);
        }

        /** Its contents: while it morphs, faded and slid as the morph has them (its own background and picture not). */
        @Override
        protected void dispatchDraw(Canvas c) {
            if (mK < 0f) {
                super.dispatchDraw(c);
                return;
            }
            if (mAlpha <= 0.004f) return;
            int saved = -1;
            try {
                saved = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(255 * Math.min(1f, mAlpha)));
                c.translate(mDx, 0f);
            } catch (Throwable t) {
                saved = -1;
            }
            try {
                super.dispatchDraw(c);
            } finally {
                if (saved >= 0) c.restoreToCount(saved);
            }
        }

        CardView(Activity a, float scale) {
            super(a);
            this.scale = scale;
            setOrientation(VERTICAL);
            shape = new GradientDrawable();
            shape.setOrientation(GradientDrawable.Orientation.TL_BR);
            shape.setCornerRadius(dpf(a, Look.cornerDp(24)));
            setBackground(shape);
            setElevation(dp(a, 4));
            setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 10));
            setClickable(true);
            setContentDescription("Blitzer.de");
            Typeface big = Look.medium(a), plain = Look.text(a), strong = Look.textMedium(a);

            // The warning: its symbol in a ring, the metres, the limit as a sign; what it is, more, your speed; the
            // section control's gauge; the bar over the last metres.
            alert = new LinearLayout(a);
            alert.setOrientation(VERTICAL);
            LinearLayout row = warningRow = new LinearLayout(a);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            ring = new CardParts.IconRing(a, Math.round(dp(a, 46) * scale));
            row.addView(ring);
            // Room above and below the symbol for it to step out (stepOut, its spring's peak included), inside the card.
            stepRoom = Math.round(dp(a, 46) * scale * (STEP_PEAK - 1f) * 0.5f + dpf(a, STEP_RISE_DP + 0.5f)) + 1;
            row.setPadding(0, stepRoom, 0, stepRoom);
            // The metres fill the row (a fixed width): counting down never lays the window out again. Their digits all
            // one width (tnum): the number does not wobble as it counts.
            distance = text(a, 26 * scale, big);
            distance.setIncludeFontPadding(false);
            distance.setTypeface(big, Typeface.BOLD);
            distance.setLetterSpacing(-0.02f);
            distance.setFontFeatureSettings("tnum");
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            dl.leftMargin = dp(a, 10);
            row.addView(distance, dl);
            sign = new CardParts.LimitSign(a, Math.round(dp(a, 36) * scale), big);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ll.leftMargin = dp(a, 8);
            sign.setVisibility(GONE);
            row.addView(sign, ll);
            // The freshness dot, here only while the line's row below is folded away (nothing after the warning).
            aPip = new LinearLayout(a);
            aPip.setOrientation(HORIZONTAL);
            aPip.setGravity(Gravity.CENTER_VERTICAL);
            aPip.setPadding(dp(a, 8), dp(a, 8), 0, dp(a, 8));   // room for a finger
            aDot = new CardParts.LiveDot(a, dp(a, 14));
            aPip.addView(aDot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            aPip.setClickable(true);
            aPip.setVisibility(GONE);
            row.addView(aPip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            alert.addView(row);
            title = wrap(text(a, 16 * scale, strong));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tl.topMargin = dp(a, 8);
            title.setVisibility(GONE);
            alert.addView(title, tl);
            sub = wrap(text(a, 12.5f * scale, plain));
            sub.setLineSpacing(0, 1.1f);
            sub.setVisibility(GONE);
            LinearLayout.LayoutParams subl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subl.topMargin = dp(a, 2);
            alert.addView(sub, subl);
            // Your speed: a pill, tinted green within the limit, red above it.
            speed = text(a, 13 * scale, strong);
            speedPill = new GradientDrawable();
            speedPill.setCornerRadius(dp(a, 12));
            speed.setBackground(speedPill);
            speed.setPadding(dp(a, 10), dp(a, 3), dp(a, 10), dp(a, 3));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.topMargin = dp(a, 6);
            speed.setVisibility(GONE);
            alert.addView(speed, sl);
            section = new CardParts.SectionBar(a, dp(a, 12));
            LinearLayout.LayoutParams secl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            secl.topMargin = dp(a, 8);
            section.setVisibility(GONE);
            alert.addView(section, secl);
            bar = new FrameLayout(a);
            GradientDrawable track = new GradientDrawable();
            track.setCornerRadius(dp(a, 2));
            bar.setBackground(track);
            fill = new View(a);
            GradientDrawable ink = new GradientDrawable();
            ink.setCornerRadius(dp(a, 2));
            fill.setBackground(ink);
            bar.addView(fill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 4));
            bl.topMargin = dp(a, 10);
            bar.setVisibility(GONE);
            alert.addView(bar, bl);
            // The line under the warning folds away with it (no jump as it closes) -- its room above and below inside
            // its box, so that box folds as one when the line's row below goes (ruleBox).
            rule = new View(a);
            ruleBox = new FrameLayout(a);
            ruleBox.setPadding(0, dp(a, 10), 0, dp(a, 8));
            ruleBox.addView(rule, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1))));
            alert.addView(ruleBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            alert.setVisibility(GONE);
            addView(alert, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // What matters now: the refresh button, the line and the data's freshness with its live dot.
            idle = new LinearLayout(a);
            idle.setOrientation(HORIZONTAL);
            idle.setGravity(Gravity.CENTER_VERTICAL);
            refresh = new CardParts.GlyphButton(a, dp(a, 36), Icons.REFRESH);
            refresh.setContentDescription(BlitzerDe.t("Aktualisieren", "Refresh"));
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            fl.rightMargin = dp(a, 10);
            idle.addView(refresh, fl);
            texts = new LinearLayout(a);
            texts.setOrientation(VERTICAL);
            main = wrap(text(a, 14, strong));
            main.setLineSpacing(0, 1.12f);
            texts.addView(main, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            statusRow = new LinearLayout(a);
            statusRow.setOrientation(HORIZONTAL);
            statusRow.setGravity(Gravity.CENTER_VERTICAL);
            dot = new CardParts.LiveDot(a, dp(a, 12));
            LinearLayout.LayoutParams dotl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dotl.rightMargin = dp(a, 4);
            statusRow.addView(dot, dotl);
            status = wrap(text(a, 12, plain));
            statusRow.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            statusRow.setVisibility(GONE);
            LinearLayout.LayoutParams srl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            srl.topMargin = dp(a, 1);
            texts.addView(statusRow, srl);
            idle.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            // How fresh it is, beside the line: a dot, and while a download waits the seconds until it tries again.
            pip = new LinearLayout(a);
            pip.setOrientation(HORIZONTAL);
            pip.setGravity(Gravity.CENTER_VERTICAL);
            pip.setPadding(dp(a, 6), dp(a, 8), 0, dp(a, 8));   // room for a finger
            pipDot = new CardParts.LiveDot(a, dp(a, 14));
            pip.addView(pipDot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            pipText = text(a, 10, strong);
            pipText.setIncludeFontPadding(false);
            pipText.setFontFeatureSettings("tnum");
            pipText.setVisibility(GONE);
            pip.addView(pipText, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            pip.setClickable(true);
            pip.setVisibility(GONE);
            idle.addView(pip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            // Small, while there is nothing to tell: a button as Maps' own, with the symbol, a tick or a wait, the dot.
            face = new CardParts.MiniFace(a, dp(a, 48), big);
            face.setVisibility(GONE);
            idle.addView(face, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            addView(idle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Why the dot has its colour (its line tapped), folding open under it.
            explain = wrap(text(a, 12, plain));
            explain.setLineSpacing(0, 1.1f);
            explain.setVisibility(GONE);
            LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            el.topMargin = dp(a, 6);
            addView(explain, el);

            // Navigating: the strip of the way ahead, everything on it in its place.
            band = new CardParts.RouteBand(a, dp(a, 26), plain);
            band.setVisibility(GONE);
            LinearLayout.LayoutParams bandl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bandl.topMargin = dp(a, 8);
            addView(band, bandl);

            // A few small lines under it: what comes next, the other routes, the section control.
            extra = new LinearLayout(a);
            extra.setOrientation(VERTICAL);
            extra.setVisibility(GONE);
            LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            xl.topMargin = dp(a, 6);
            addView(extra, xl);

            // Something that does not work here, said once (tap: the settings).
            hint = wrap(text(a, 12, strong));
            hint.setLineSpacing(0, 1.1f);
            hint.setVisibility(GONE);
            LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hl.topMargin = dp(a, 6);
            addView(hint, hl);

            // A closure on the chosen route: one tap plans the route around it.
            avoid = button(a);
            addView(avoid, buttonPlace(a));
            // Held on the map: "Hier melden" for that spot, a few seconds (Report).
            report = button(a);
            addView(report, buttonPlace(a));
            // The drive mode's button in the card (its setting): start it, or -- filled -- it runs, tap to end it.
            drive = button(a);
            drive.setTag(Boolean.TRUE);
            addView(drive, buttonPlace(a));

            // The actions, a tap away (filled as they open).
            panel = new LinearLayout(a);
            panel.setOrientation(VERTICAL);
            panel.setVisibility(GONE);
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pl.topMargin = dp(a, 6);
            addView(panel, pl);
        }

        /** A pill-shaped button as Maps' own (its colours set where it shows). */
        private static TextView button(Activity a) {
            TextView t = wrap(text(a, 14, Look.textMedium(a)));
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(a, 40));
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dpf(a, Look.cornerDp(20)));
            t.setBackground(g);
            t.setPadding(dp(a, 16), dp(a, 8), dp(a, 16), dp(a, 8));
            t.setVisibility(GONE);
            return t;
        }

        private static LinearLayout.LayoutParams buttonPlace(Activity a) {
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            l.topMargin = dp(a, 10);
            return l;
        }

        private float swipeX, swipeY;
        private boolean canFold, folding;

        @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
            int action = e.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                cardTouched();
                swipeX = e.getRawX();
                swipeY = e.getRawY();
                folding = false;
                canFold = !mini && BlitzerDe.CHIP && BlitzerDe.ON;
            } else if (canFold && !folding) {
                float dx = e.getRawX() - swipeX, dy = Math.abs(e.getRawY() - swipeY);
                int slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
                if (e.getPointerCount() != 1 || action == android.view.MotionEvent.ACTION_CANCEL
                        || e.getEventTime() - e.getDownTime() >= android.view.ViewConfiguration.getLongPressTimeout()
                        || dx < -slop || (dy > slop && dy * 1.6f > dx)) canFold = false;
                else if (dx > slop && dx > 1.6f * dy) {
                    // Cancel the original child, including pending taps and long presses, before a drag can start.
                    android.view.MotionEvent cancel = android.view.MotionEvent.obtain(e);
                    cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    folding = true;
                }
            }
            if (!folding) return super.dispatchTouchEvent(e);
            if (e.getPointerCount() > 1) canFold = false;
            if (action == android.view.MotionEvent.ACTION_UP) {
                float dx = e.getRawX() - swipeX;
                if (canFold && dx >= dpf(getContext(), 26) && dx > 1.45f * Math.abs(e.getRawY() - swipeY)) {
                    foldByHand(this);
                }
            }
            return true;
        }

        /** The colours that do not depend on a warning, from Maps' light or dark palette. */
        void palette(boolean dark) {
            this.dark = dark;
            look = Look.of(dark);
            Look.Palette p = look;
            refresh.setColors(p.cardHigh, p.onSurfaceVariant);
            rule.setBackgroundColor(p.outlineVariant);
            ((GradientDrawable) bar.getBackground()).setColor(Look.alpha(p.onSurface, 0.12f));
            band.setColors(p.outlineVariant, p.primary, p.onSurface, p.onSurfaceVariant, p.card);
            section.setColors(p.tertiary, p.error, Look.alpha(p.onSurface, 0.12f), p.onSurface);
            face.setColors(p.onSurface, p.primary, p.onPrimary, p.card, Look.categoryColor(Look.CAT_GREEN, dark));
            pipText.setTextColor(p.onSurfaceVariant);
            hint.setTextColor(p.warning);
            ((GradientDrawable) avoid.getBackground()).setColor(p.error);
            avoid.setTextColor(p.onError);
            ((GradientDrawable) report.getBackground()).setColor(p.secondaryContainer);
            report.setTextColor(p.onSecondaryContainer);
            shadow(this, 0xFF000000);
            edge(Glass.stroke(getContext()), Glass.edge(dark));
            if (!mini) shape.setCornerRadius(dpf(getContext(), Look.cornerDp(24)));
        }

        private int glassTint;
        private Look.Palette glassPalette;
        private boolean urgentGlass;

        // Rebuild the gradient only when the incident or palette changes. The alpha
        // animation can otherwise allocate a new colour array and shader every frame.
        void glass(int opacity) {
            int tint = alertOn && BlitzerDe.CARD ? aColor : aheadOn && BlitzerDe.BADGE ? hColor : 0;
            if (urgentGlass || glassTint != tint || glassPalette != look) {
                urgentGlass = false;
                glassTint = tint;
                glassPalette = look;
                shape.setColors(Glass.tones(look, tint, 255));
            }
            shape.setAlpha(opacity);
        }

        // On the last stretch, shade the far end away from the text colour.
        void urgentGlass(int color, int ink) {
            if (urgentGlass && glassTint == color) return;
            urgentGlass = true;
            glassTint = color;
            int base = color | 0xFF000000;
            int stop = Look.mix(base, ink == 0xFFFFFFFF ? 0xFF000000 : 0xFFFFFFFF, 0.19f);
            shape.setColors(new int[]{base, stop});
            shape.setAlpha(250);
        }

        int ink() {
            return look.onSurface;
        }

        int soft() {
            return look.onSurfaceVariant;
        }

        /** Your speed's colour: within the limit, above it. */
        int ok() {
            return look.tertiary;
        }

        int bad() {
            return look.error;
        }

        /** [t] on as many lines as its text needs: the card grows downwards, nothing ends in "…". */
        static TextView wrap(TextView t) {
            t.setSingleLine(false);
            t.setMaxLines(Integer.MAX_VALUE);
            t.setEllipsize(null);
            return t;
        }

        static TextView text(Context a, float sp, boolean bold) {
            return text(a, sp, bold ? Look.textMedium(a) : Look.text(a));
        }

        static TextView text(Context a, float sp, Typeface face) {
            TextView t = new TextView(a);
            size(t, sp);
            t.setLetterSpacing(sp >= 20 ? -0.012f : sp >= 16 ? 0.003f : 0.016f);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            if (face != null) t.setTypeface(face);
            FrameRate.neutral(t);
            return t;
        }

        /** [t]'s text [sp] large; Android's font size counts up to 1.3 times (larger, the card would cover the map). */
        static void size(TextView t, float sp) {
            android.content.res.Resources r = t.getResources();
            float px = sp * r.getDisplayMetrics().density * CardBrain.fontScale(r.getConfiguration().fontScale);
            if (Math.abs(t.getTextSize() - px) > 0.5f) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        }
    }

    /** The card's shadow in [color] (Android 9 on): a warning's colour glows softly under it; black otherwise. */
    private static void shadow(View v, int color) {
        if (android.os.Build.VERSION.SDK_INT < 28) return;
        try {
            v.setOutlineSpotShadowColor(color);
            v.setOutlineAmbientShadowColor(color);
        } catch (Throwable ignored) {
        }
    }

    /** A part of a text fainter than the rest, in whatever colour the text has (the metres' unit). */
    static final class Faint extends android.text.style.CharacterStyle implements android.text.style.UpdateAppearance {
        private final float alpha;

        Faint(float alpha) {
            this.alpha = alpha;
        }

        @Override
        public void updateDrawState(android.text.TextPaint tp) {
            tp.setAlpha(Math.round(tp.getAlpha() * alpha));
        }
    }

    // ---- drawing the card ----------------------------------------------------------------------------

    /**
     * The look: as Maps is (dark in its dark mode; navigating, dark after sunset where you drive, as Maps' own
     * navigation turns dark), dark, or light.
     */
    private static boolean darkLook(Activity a) {
        int look = BlitzerDe.CARD_LOOK;
        if (look == 2) return false;
        if (look == 1) return true;
        if (look == 3) return Gps.navigatingNow();
        if ((a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) return true;
        return Gps.navigatingNow() && nightHere();
    }

    /**
     * Whether Maps looks dark now: its dark mode, or navigating after sunset where you drive (Maps' navigation turns
     * dark then) -- for the sheets over it (a pin's details, a report), not to glare white at night.
     */
    static boolean mapsDark(Activity a) {
        if (BlitzerDe.CARD_LOOK == 3 && Gps.navigatingNow()) return true;
        if ((a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) return true;
        return Gps.navigatingNow() && nightHere();
    }

    private static long nightAt;
    private static boolean nightNow;

    /** Whether the sun is down where you are (worked out once a minute); not known where you are: night, as before. */
    private static boolean nightHere() {
        long now = SystemClock.uptimeMillis();
        if (nightAt != 0 && now - nightAt < 60_000) return nightNow;
        nightAt = now;
        android.location.Location l = Gps.lastLocation();
        nightNow = l == null || CardBrain.night(l.getLatitude(), l.getLongitude(), System.currentTimeMillis());
        return nightNow;
    }

    /** The look again when it changed (light or dark): its fixed colours, and the texts drawn again. */
    private static boolean paletteIfChanged(Activity a, CardView b) {
        boolean dark = darkLook(a);
        // bearinmind's black theme or its shapes switched meanwhile: drawn again as well.
        String key = dark + "|" + (dark && Look.mapsBlack());
        NavPins.dark = dark;
        if (key.equals(b.getTag())) return false;
        // Day to night (or Maps' look switched) while it shows: the card as it was fades away over its new colours,
        // instead of everything changing colour at once.
        android.graphics.drawable.BitmapDrawable before = null;
        try {
            if (b.getTag() != null && b.isShown() && b.getWidth() > 0 && android.animation.ValueAnimator.areAnimatorsEnabled()) before = snapshot(b);
        } catch (Throwable ignored) {
        }
        b.setTag(key);
        b.palette(dark);
        TextView sb = searchButton.get();
        if (sb != null) styleSearch(sb, dark);
        // The lines' symbols drawn again in the new colours.
        extraShown = "";
        chipText = null;
        statusShown = null;
        if (before != null) crossFade(b, before);
        return true;
    }

    /** [before] (a picture of [b] as it was) over [b], fading away (0.35 s): its new look comes up under it. */
    private static void crossFade(View b, android.graphics.drawable.BitmapDrawable before) {
        try {
            before.setBounds(0, 0, b.getWidth(), b.getHeight());
            b.getOverlay().add(before);
            android.animation.ValueAnimator an = android.animation.ValueAnimator.ofInt(255, 0);
            an.setDuration(350);
            an.setInterpolator(Look.Motion.CHANGE);
            an.addUpdateListener(x -> before.setAlpha((Integer) x.getAnimatedValue()));
            an.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator x) {
                    b.getOverlay().remove(before);
                }
            });
            an.start();
        } catch (Throwable t) {
            try {
                b.getOverlay().remove(before);
            } catch (Throwable ignored) {
            }
        }
    }

    private static int alpha() {
        return Math.round(255 * BlitzerDe.CARD_ALPHA_PERCENT[Math.max(0, Math.min(BlitzerDe.CARD_ALPHA_PERCENT.length - 1, BlitzerDe.CARD_ALPHA))] / 100f);
    }

    /** The card's colour's alpha as shown and as wanted, and the fade between them. */
    private static int shapeShown = -1, shapeWant = -1;
    private static android.animation.ValueAnimator shaping;

    /** The card's background [to] alpha (0..255) in Maps' card colour: a change of it fades over 0.3 s. */
    private static void shapeAlpha(CardView b, int to) {
        try {
            if (to == shapeWant && (shaping == null || !shaping.isRunning())) {
                b.glass(to);   // the colour itself may be new (day, night)
                shapeShown = to;
                return;
            }
            if (to == shapeWant) return;   // on its way there
            int from = shapeShown < 0 ? to : shapeShown;
            shapeWant = to;
            if (shaping != null) shaping.cancel();
            if (from == to || !android.animation.ValueAnimator.areAnimatorsEnabled() || b.getVisibility() != View.VISIBLE) {
                b.glass(to);
                shapeShown = to;
                return;
            }
            android.animation.ValueAnimator an = android.animation.ValueAnimator.ofInt(from, to);
            an.setDuration(300);
            an.setInterpolator(Look.Motion.CHANGE);
            an.addUpdateListener(x -> {
                int v = (Integer) x.getAnimatedValue();
                shapeShown = v;
                b.glass(v);
            });
            shaping = an;
            an.start();
        } catch (Throwable t) {
            b.glass(to);
            shapeShown = shapeWant = to;
        }
    }

    /** Whether the avoid button is up (it alone keeps the card on the screen too). */
    private static boolean avoidOn;
    /** The spot held on the map ("Hier melden" in the card until reportUntil, uptime); null when none. */
    private static double[] reportAt;
    private static boolean reportOn;
    /** The warning the card last spread (or pulsed) for, and the item it shows (the actions close for a new one). */
    private static long burstFor = Long.MIN_VALUE, itemShown = Long.MIN_VALUE;
    /** The warning shown is warned about (chime, voice ...), not in the card only. */
    private static boolean aLoud = true;

    /** Draws the card from what is kept; never throws into Maps (whatever goes wrong is logged). */
    private static void render() {
        long t0 = System.nanoTime();
        try {
            renderNow();
        } catch (Throwable t) {
            BlitzerDe.log("card: " + t);
        }
        Trace.slow("card: drawing", t0);
    }

    /** The card at rest: Maps' card colour (as see-through as chosen), its shadow black, the refresh button as always. */
    private static void restingLook(Activity a, CardView b) {
        Look.Palette p = b.look;
        // A warning is read at a glance: the card then at least 90 % solid, fading there and back (see-through as chosen
        // otherwise).
        shapeAlpha(b, alertOn && BlitzerDe.CARD ? Math.max(alpha(), 230) : alpha());
        b.edge(Glass.stroke(a), Glass.edge(b.dark));
        b.refresh.setColors(p.cardHigh, p.onSurfaceVariant);
        b.rule.setBackgroundColor(p.outlineVariant);
        shadow(b, 0xFF000000);
    }

    private static int worksWidth(CardView b, int screen) {
        return CardBrain.worksWidth(screen, b.getResources().getDisplayMetrics().density, b.scale);
    }

    /**
     * Reuse the live warning row, including its ring, countdown, palette and gestures. Change the layout only on
     * entry/exit. In particular, finish any folding or spreading before narrowing: even one frame of the old text
     * wrapped to the badge width would put a tall column over the route.
     */
    private static void worksBadge(CardView b, boolean on) {
        if (b.worksBadge == on) return;
        b.worksBadge = on;
        b.refitAfterBadge = !on;
        Context c = b.getContext();
        if (widener != null) widener.cancel();
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        wide = false;
        fitAt = 0;
        if (on) {
            clearMorph(b);
            for (int i = 0; i < b.getChildCount(); i++) {
                View part = b.getChildAt(i);
                unfold(part, part == b.alert ? View.VISIBLE : View.GONE);
            }
            bandOn = bandTracks = false;
            extraShown = "";
            rowCams.clear();
            b.setPadding(dp(c, 6), dp(c, 6), dp(c, 10), dp(c, 6));
            b.warningRow.setPadding(0, 0, 0, 0);
            b.ring.setSize(dp(c, 36));
            // Single-line TextViews normally scroll horizontally, which disables Android's width-based sizing.
            b.distance.setHorizontallyScrolling(false);
            b.distance.setAutoSizeTextTypeUniformWithConfiguration(12, 21, 1, TypedValue.COMPLEX_UNIT_DIP);
        } else {
            b.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
            b.warningRow.setPadding(0, b.stepRoom, 0, b.stepRoom);
            b.distance.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
            b.distance.setHorizontallyScrolling(true);
            float k = b.scale * (highway ? 1.2f : 1f);
            CardView.size(b.distance, 26 * k);
            b.ring.setSize(Math.round(dp(c, 46) * k));
            if (tucked) {
                tucked = false;
                if (!covered) show(b, View.VISIBLE);
            }
        }
        LinearLayout.LayoutParams text = (LinearLayout.LayoutParams) b.distance.getLayoutParams();
        text.leftMargin = dp(c, on ? 6 : 10);
        b.distance.setLayoutParams(text);
        View parent = (View) b.getParent();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        if (!dragging && parent.getWidth() > 0) anchorRight(b, lp, parent);
        lp.width = on ? worksWidth(b, parent.getWidth()) : cardWidth;
        b.setLayoutParams(lp);
        if (!on && !folded) {
            if (hintOn) setOpen(b.hint, true);
            pills();
        }
    }

    /** Draws the card from what is kept: the warning part when one is on, the line below when chosen. */
    private static void renderNow() {
        Activity a = host.get();
        CardView b = box.get();
        if (a == null || b == null || b.getParent() == null) return;
        if (covered) {
            show(b, View.GONE);
            return;
        }
        if (paletteIfChanged(a, b)) chipText = null;
        boolean alert = alertOn && BlitzerDe.CARD, ahead = aheadOn && BlitzerDe.BADGE;
        boolean warn = alert || ahead, line = BlitzerDe.CHIP;
        if (!warn && !line && !avoidOn && !reportOn && !drivePillWanted()) {
            worksBadge(b, false);
            show(b, View.GONE);
            return;
        }
        boolean was = b.getVisibility() == View.VISIBLE;
        show(b, tucked && (!warn || b.worksBadge) ? View.INVISIBLE : View.VISIBLE);
        if (!was && b.getVisibility() == View.VISIBLE) {
            snug(b, true);   // in view at once as wide as it needs, not first at its full width
            enter(b);
        }
        // As wide as it now needs, shortly (a warning: at once in its full width, below).
        snugSoon();
        Look.Palette p = b.look;
        if (!warn) {
            // Passed it (BlitzerWarn says so -- not a warning that ended further off: another route, switched off):
            // the ring closes, a tick, a light, "vorbei", for a moment; then the card folds.
            long now = SystemClock.uptimeMillis();
            if (passingUntil == 0 && shownId != Long.MIN_VALUE && shownId == passedId && now - passedAt < 3000 && !shownSection
                    && isOpen(b.alert) && b.alert.getVisibility() == View.VISIBLE) {
                passingUntil = now + 750;
                if (counter != null) counter.cancel();
                if (coaster != null) coaster.cancel();
                BlitzerDe.MAIN.removeCallbacks(COAST);
                put(b.distance, BlitzerDe.t("vorbei", "passed"));
                metresStep = Long.MIN_VALUE;   // the next metres are written whatever they are
                b.ring.setUrgent(false, false);
                b.ring.passed();
                steppedOutFor = Long.MIN_VALUE;
                stepOut(b, false);
                Trace.event("card: passed");
                BlitzerDe.MAIN.removeCallbacks(PASSED_END);
                BlitzerDe.MAIN.postDelayed(PASSED_END, 770);
                return;
            }
            if (passingUntil > now) return;   // the tick shows a little longer
            passingUntil = 0;
            if (b.worksBadge) {
                unfold(b.alert, View.GONE);   // never expand the outgoing badge to the full card
                worksBadge(b, false);
                line(b);
                fillExtra(a, b);
            }
            idleRow(b, line);   // the line's row back (it folded away for a warning with nothing after it)
            b.ring.setUrgent(false, false);
            if (steppedOutFor != Long.MIN_VALUE) {
                steppedOutFor = Long.MIN_VALUE;
                stepOut(b, false);
            }
            boolean closed = setOpen(b.alert, false);
            if (wide) setWide(false, false);
            burstFor = Long.MIN_VALUE;
            itemShown = Long.MIN_VALUE;
            shownId = Long.MIN_VALUE;
            restingLook(a, b);
            inkAll(b, p.onSurface, p.onSurfaceVariant);
            shownMetres = -1;
            if (counter != null) counter.cancel();
            if (coaster != null) coaster.cancel();
            BlitzerDe.MAIN.removeCallbacks(COAST);
            countTarget = -1;
            if (closed) {
                line(b);
                fillBand(b);   // the strip lets go of it at once
                // The small lines as they are without it, at once (not at the next update).
                lastChipUpdate = 0;
                dataChanged();
            }
            b.setContentDescription("Blitzer.de: " + CardBrain.spoken(b.main.getText()));
            return;
        }
        // A distance update for the item deliberately folded must not reopen it.
        if (mini && holdFold()) {
            miniFace(b);
            return;
        }
        // A warning comes: the dot's explanation makes room for it at once (the warning matters more).
        if (alert && isOpen(b.explain)) {
            BlitzerDe.MAIN.removeCallbacks(EXPLAIN_END);
            EXPLAIN_END.run();
        }
        // A new one while the tick of the last showed: that is over at once.
        if (passingUntil != 0) {
            passingUntil = 0;
            BlitzerDe.MAIN.removeCallbacks(PASSED_END);
        }
        // Something to warn about: big again (a short tick when it was small and nothing buzzed), the drive's look --
        // at once in its full width, in one movement with its growing.
        if (mini) {
            bloomNext = alert;   // the warning zone: the button's ring blooms purple as it grows (Licht-Ring)
            setMini(b, false);
            if (alert && !BlitzerDe.VIBRATE) b.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        }
        int glyph = alert ? aGlyph : hGlyph;
        long item = alert ? alertId : Long.MIN_VALUE + aheadSeq;
        boolean badge = CardBrain.worksBadge(Gps.navigatingNow(), glyph, panelOpen && item == itemShown, reportOn);
        boolean changed = b.worksBadge != badge;
        worksBadge(b, badge);
        if (!badge && !wide && cardWidth > 0 && b.getWidth() > 0 && b.getWidth() < cardWidth) widthTo(b, cardWidth);
        driveLook(b);
        // The warning and the preview of one and the same camera (the warning grew out of its preview).
        boolean same = alert && ahead && alertId == hId;
        double metres = alert ? aMetres : hMetres;
        int color = alert ? aColor : hColor;
        String emoji = alert ? aEmoji : hEmoji;
        // Whether it showed already, as the preview: then its warning is no new arrival (no pulse, no spreading).
        long wasShown = shownId;
        shownId = alert ? alertId : hId;
        boolean previewed = alert && wasShown == alertId;
        boolean newItem = item != itemShown;
        int parts = visibleParts(b);
        shownGlyph = glyph;
        shownSection = alert && alertId == -1;
        put(b.title, alert ? aTitle : "");
        show(b.title, !badge && alert && !aTitle.isEmpty() ? View.VISIBLE : View.GONE);
        put(b.sub, !badge && alert ? Glyph.decorate(aSub, false, b.dark) : "");
        // On the motorway fewer details: the symbol, the metres, what it is, your speed.
        show(b.sub, !badge && alert && !aSub.isEmpty() && !highway ? View.VISIBLE : View.GONE);
        put(b.speed, alert && aSpeed != null ? aSpeed : "");
        show(b.speed, !badge && alert && aSpeed != null ? View.VISIBLE : View.GONE);
        int vmax = !badge && ahead && (!alert || same) && BlitzerDe.BADGE_LIMIT ? hLimit : 0;
        b.sign.setValue(vmax);
        show(b.sign, vmax > 0 ? View.VISIBLE : View.GONE);
        // The section control: your average against its limit, as a gauge.
        double[] sec = shownSection ? BlitzerWarn.sectionNow() : null;
        if (sec != null && sec[1] > 0) b.section.set(sec[0], sec[1]);
        show(b.section, sec != null && sec[1] > 0 ? View.VISIBLE : View.GONE);
        // The strip follows it: the strip alone shows the way there (no ring closing, no bar besides) -- at every fix
        // while it shows, so its marks glide on what was just measured.
        if (changed || newItem || !isOpen(b.alert) || bandOn) fillBand(b);
        // The last stretch before it: in its colour (with a bar filling up to it where the strip does not show).
        boolean last = ahead && (!alert || same) && hStretch > 0 && hLast;
        // Its last metres begin: a flash goes over the symbol (once per camera -- a Blitzer flashes), and light rings
        // go out from it while they last.
        if (last && !badge && hId != flashedFor) {
            flashedFor = hId;
            b.ring.setNight(b.dark);
            b.ring.flash(b.dark ? 0.5f : 1f);   // at night softer: a white flash dazzles in a dark car
        }
        b.ring.setUrgent(last && !badge, highway);
        int shade;
        if (last) {
            int ink = Look.on(hStretchColor);
            if (shaping != null) shaping.cancel();   // no fade of the resting colour over the last metres' one
            shapeWant = -1;
            b.urgentGlass(hStretchColor, ink);
            b.edge(0, 0);
            ((GradientDrawable) b.bar.getBackground()).setColor(Look.alpha(ink, 0.3f));
            ((GradientDrawable) b.fill.getBackground()).setColor(ink);
            b.rule.setBackgroundColor(Look.alpha(ink, 0.3f));
            b.refresh.setColors(Look.alpha(ink, 0.18f), ink);
            b.ring.set(glyph, emoji, ink, hStretchColor, ink, Look.alpha(ink, 0.3f));
            show(b.bar, badge || bandTracks ? View.GONE : View.VISIBLE);
            inkAll(b, ink, Look.alpha(ink, 0.82f));
            shade = hStretchColor;
        } else {
            restingLook(a, b);
            // A warning: edged in its colour; what only lies ahead: its symbol says it.
            if (alert) b.edge(dp(a, 2), color);
            ((GradientDrawable) b.bar.getBackground()).setColor(Look.alpha(p.onSurface, 0.12f));
            b.ring.set(glyph, emoji, color, Look.on(color), color, Look.alpha(color, 0.22f));
            show(b.bar, View.GONE);
            inkAll(b, p.onSurface, p.onSurfaceVariant);
            shade = color;
        }
        shadow(b, shade);
        // Your speed: a green pill within the limit; too fast, a red one, so it is seen at a glance.
        boolean pill = alert && aTooFast && aSpeed != null;
        b.pill = pill;
        pillTo(b, pill ? p.error : last ? Look.alpha(Look.on(hStretchColor), 0.2f) : p.tertiaryContainer);
        inkOf(b.speed, pill ? p.onError : last ? Look.on(hStretchColor) : p.onTertiaryContainer);
        boolean opened = setOpen(b.alert, true);
        idleRow(b, line);
        // Open already, a line came or went (the warning's details as it grows out of the preview): the card's
        // height follows smoothly instead of jumping.
        if (!changed && !opened && parts != visibleParts(b)) resize(b.alert);
        if (newItem) {
            itemShown = item;
            activity();
            if (panelOpen) setPanel(false);
            // A new one (not the warning growing out of its own preview): its ring drawn round, its symbol springing in.
            if (!badge && !previewed && morphing == null) b.ring.arrive();   // growing from the button, it glides in instead
        }
        // Too fast in the warning: your speed shakes its head, once (again only after a few seconds).
        if (alert && aTooFast && aSpeed != null && (alertId != shookFor || SystemClock.uptimeMillis() - shookAt > 6000)) {
            boolean first = alertId != shookFor;
            shookFor = alertId;
            if (first || !wasTooFast) {
                shookAt = SystemClock.uptimeMillis();
                shake(b.speed);
            }
        }
        wasTooFast = alert && aTooFast;
        // The warning's zone (as far as the coloured line before it): the camera symbol out of the card, back once passed.
        long outFor = alert && !shownSection && !badge ? alertId : Long.MIN_VALUE;
        if (outFor != steppedOutFor) {
            steppedOutFor = outFor;
            stepOut(b, outFor != Long.MIN_VALUE);
        }
        // A new warning: once. Shown already as the preview, it only grows its details there; else a short pulse --
        // or, when chosen, over the screen's width for 5 seconds.
        if (alert && alertId != burstFor) {
            burstFor = alertId;
            if (!badge) {
                if (BlitzerDe.CARD_BURST && aLoud) setWide(true, true);
                else if (!previewed && !opened) pulse(b);
            }
        }
        count(metres, item, last ? hStretch : 0);
        if (opened || changed) line(b);
        if (changed && !badge) fillExtra(a, b);
        String label = alert ? aTitle + ", " : glyph == Icons.ROADWORKS ? BlitzerDe.t("Baustelle", "Roadworks") + ", " : "";
        b.setContentDescription("Blitzer.de: " + label + BlitzerDe.distance(metres)
                + (vmax > 0 ? ", " + BlitzerDe.f("Tempolimit %s", "Speed limit %s", vmax) : ""));
    }

    /**
     * Tempo-Gefühl (ColorOS 17's progressive motion): the card's movements follow your speed -- calm in town, brisk on
     * the motorway: a little shorter and a little livelier the faster you drive.
     */
    static final class Motion {
        private Motion() {}

        private static final CardDynamics.Speed speed = new CardDynamics.Speed();

        static void sample(float kmh, long now) { speed.sample(kmh, now); }

        static float profile() { return speed.paceAt(SystemClock.elapsedRealtime()); }

        /** 0 at 50 km/h and below, 1 from 110 km/h on. */
        static float pace(float kmh) {
            return CardDynamics.pace(kmh);
        }

        /** [base] ms at town speed, down to 62 % of it on the motorway (the design: about twice as quick). */
        static long ms(long base) {
            return CardDynamics.duration(base, profile());
        }

        /**
         * A spring's [base] tension: soft in town (0.6 of it -- hardly past where it goes, as the design's calm glide),
         * lively on the motorway (1.8 times it -- a short swing past, as the design's).
         */
        static float tension(float base) {
            return base * (0.6f + 1.2f * profile());
        }
    }

    /**
     * How big the camera symbol gets as it steps out of the card, how big at most at its spring's peak (the design: 1.24,
     * on the motorway a little more), and how far it rises (dp) -- its row has room for all of it.
     */
    static final float STEP_SCALE = 1.16f, STEP_PEAK = 1.27f, STEP_RISE_DP = 1f;
    /** The step out running (its size, rise and shadow frame by frame). */
    private static android.animation.ValueAnimator stepping;
    /** The camera whose symbol stepped out (Long.MIN_VALUE: none). */
    private static long steppedOutFor = Long.MIN_VALUE;
    /** The camera whose last metres flashed (once each), whose too fast shook the speed, and when. */
    private static long flashedFor = Long.MIN_VALUE, shookFor = Long.MIN_VALUE, shookAt;
    private static boolean wasTooFast;
    /** Passed: the tick shows until then (uptime; 0: not passing). */
    private static long passingUntil;
    private static final Runnable PASSED_END = BlitzerBanner::render;

    /** The speed pill's colour as shown and as wanted, and the blend between them. */
    private static int pillShown, pillWant;
    private static android.animation.ValueAnimator pilling;

    /**
     * The speed pill [to] a colour: within the limit to too fast (green to red) and back it blends (0.22 s) instead of
     * switching -- the moment is seen, not a flicker.
     */
    private static void pillTo(CardView b, int to) {
        try {
            if (to == pillWant) {
                // The same: set again unless it is on its way there (a card built anew has its own pill).
                if (pilling == null || !pilling.isRunning()) {
                    b.speedPill.setColor(to);
                    pillShown = to;
                }
                return;
            }
            int from = pillShown;
            pillWant = to;
            if (pilling != null) pilling.cancel();
            if (from == 0 || from == to || !android.animation.ValueAnimator.areAnimatorsEnabled() || !b.speed.isShown()) {
                b.speedPill.setColor(to);
                pillShown = to;
                return;
            }
            android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(0f, 1f);
            an.setDuration(220);
            an.setInterpolator(Look.Motion.CHANGE);
            an.addUpdateListener(x -> {
                int c = Look.mix(from, to, (Float) x.getAnimatedValue());
                pillShown = c;
                b.speedPill.setColor(c);
            });
            pilling = an;
            an.start();
        } catch (Throwable t) {
            b.speedPill.setColor(to);
            pillShown = pillWant = to;
        }
    }

    /** [v] shakes its head: a few quick, fading swings to the side (too fast) -- seen without reading. */
    private static void shake(View v) {
        try {
            if (!android.animation.ValueAnimator.areAnimatorsEnabled() || v.getVisibility() != View.VISIBLE) return;
            float amp = dpf(v.getContext(), 5);
            android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(0f, 1f);
            an.setDuration(420);
            an.setInterpolator(new android.view.animation.LinearInterpolator());
            an.addUpdateListener(x -> {
                float t = (Float) x.getAnimatedValue();
                v.setTranslationX(amp * (float) Math.sin(t * Math.PI * 6) * (1f - t));
            });
            an.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator x) {
                    v.setTranslationX(0f);
                }
            });
            an.start();
        } catch (Throwable t) {
            v.setTranslationX(0f);
        }
    }

    /**
     * The warning came -- the coloured line on the route starts here: the camera symbol steps out of the card as the
     * "Heraustreten" design shows it -- up past its size with a spring you see, settling a little smaller, rising out of
     * the card's plane with its shadow, a streak of light crossing it (ColorOS 17: elastic, light that answers); [out]
     * false: back in, once it is passed. Its row leaves room for all of it, so nothing of it is cut.
     */
    private static void stepOut(CardView b, boolean out) {
        // Growing out of the button: it steps out once the card is there (not while it glides to its place).
        if (out && morphing != null && !mini) {
            stepAfterMorph = true;
            return;
        }
        stepAfterMorph = false;
        try {
            View r = b.ring;
            r.animate().cancel();
            if (stepping != null) stepping.cancel();
            stepping = null;
            r.setPivotX(0f);
            r.setPivotY(r.getHeight() > 0 ? r.getHeight() / 2f : dpf(b.getContext(), 23) * b.scale);
            float rise = dpf(b.getContext(), STEP_RISE_DP);
            if (!android.animation.ValueAnimator.areAnimatorsEnabled() || !r.isShown()) {
                // No movement wanted (or not in sight): there at once.
                float k = out ? STEP_SCALE : 1f;
                r.setScaleX(k);
                r.setScaleY(k);
                r.setTranslationY(out ? -rise : 0f);
                b.ring.setLift(out ? 1f : 0f);
                return;
            }
            float from = r.getScaleX();
            if (out) {
                // The design: up to 1.24 with a spring you see, then 1.16 -- in town a little softer and slower, on
                // the motorway quicker and livelier (Tempo-Gefühl). Its shadow and its rise follow its size; a streak
                // of light crosses it just after it starts out.
                float pace = Motion.profile();
                float rest = STEP_SCALE - 0.04f * (1f - pace);
                float peak = Math.max(from, 1.21f + 0.05f * pace);
                long up = Math.round(300 - 125 * pace), settle = Math.round(235 - 65 * pace);
                float riseShare = up / (float) (up + settle);
                android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(0f, 1f);
                an.setDuration(up + settle);
                an.setInterpolator(new android.view.animation.LinearInterpolator());   // the keyframes ease themselves
                an.addUpdateListener(x -> {
                    float k = CardBrain.stepScale((Float) x.getAnimatedValue(), riseShare, from, peak, rest);
                    float lift = (k - 1f) / (STEP_SCALE - 1f);
                    r.setScaleX(k);
                    r.setScaleY(k);
                    r.setTranslationY(-rise * Math.max(0f, Math.min(1.3f, lift)));
                    b.ring.setLift(lift);
                });
                stepping = an;
                an.start();
                b.ring.setNight(b.dark);
                b.ring.shine(Math.round(0.20f * up), up + settle);
                Trace.event("card: symbol steps out");
            } else {
                // Back into the card: eased, as the design (0.42 s), quicker at speed.
                float fromRise = r.getTranslationY();
                android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(0f, 1f);
                an.setDuration(Motion.ms(420));
                an.setInterpolator(new android.view.animation.LinearInterpolator());
                an.addUpdateListener(x -> {
                    float e = CardBrain.ease((Float) x.getAnimatedValue());
                    float k = from + (1f - from) * e;
                    r.setScaleX(k);
                    r.setScaleY(k);
                    r.setTranslationY(fromRise * (1f - e));
                    b.ring.setLift((k - 1f) / (STEP_SCALE - 1f));
                });
                stepping = an;
                an.start();
            }
        } catch (Throwable t) {
            BlitzerDe.log("card step out: " + t);
            try {
                b.ring.setScaleX(1f);
                b.ring.setScaleY(1f);
                b.ring.setTranslationY(0f);
                b.ring.setLift(0f);
            } catch (Throwable ignored) {
            }
        }
    }

    /** The symbol of the warning shown, and whether it is the section control (no ring then: its gauge shows). */
    private static int shownGlyph = -1;
    private static boolean shownSection;
    /** The camera the warning part showed at its last drawing (Long.MIN_VALUE: none). */
    private static long shownId = Long.MIN_VALUE;

    /** Which of the warning part's lines show, as bits: a change of it is a change of its height. */
    private static int visibleParts(CardView b) {
        View[] v = {b.title, b.sub, b.speed, b.sign, b.section, b.bar};
        int bits = 0;
        for (int i = 0; i < v.length; i++) if (v[i].getVisibility() == View.VISIBLE) bits |= 1 << i;
        return bits;
    }

    /** The card comes into view: from a little smaller and clear, from its top right corner, as Maps' own cards do. */
    private static void enter(CardView b) {
        try {
            b.setPivotX(b.getWidth() > 0 ? b.getWidth() : cardWidth);
            b.setPivotY(0);
            b.setScaleX(0.94f);
            b.setScaleY(0.94f);
            float alpha = faded ? 0.35f : 1f;
            b.setAlpha(0f);
            b.animate().cancel();
            // A soft spring as it settles (ColorOS 17's fluid motion), quicker at speed.
            b.animate().scaleX(1f).scaleY(1f).alpha(alpha).setDuration(Motion.ms(280))
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.1f)).withLayer().start();
        } catch (Throwable t) {
            b.setScaleX(1f);
            b.setScaleY(1f);
            b.setAlpha(1f);
        }
    }

    /** The card grows for a moment and back, from its top right corner. */
    private static void pulse(CardView b) {
        b.animate().cancel();
        b.setScaleX(1f);
        b.setScaleY(1f);
        b.setAlpha(faded ? 0.35f : 1f);
        b.setPivotX(b.getWidth());
        b.setPivotY(0);
        b.animate().scaleX(1.04f).scaleY(1.04f).setDuration(110).setInterpolator(Look.Motion.CHANGE).withLayer().withEndAction(() ->
                b.animate().scaleX(1f).scaleY(1f).setDuration(190).setInterpolator(Look.Motion.ENTER).withLayer().start()).start();
    }

    /** The texts' colours: the warning's and the line's. */
    private static void inkAll(CardView b, int ink, int soft) {
        inkOf(b.distance, ink);
        inkOf(b.title, ink);
        inkOf(b.main, ink);
        inkOf(b.sub, soft);
        inkOf(b.status, soft);
        inkOf(b.explain, soft);
        for (int i = 0; i < b.extra.getChildCount(); i++) {
            View row = b.extra.getChildAt(i);
            if (row instanceof TextView && !Boolean.TRUE.equals(row.getTag())) inkOf((TextView) row, soft);
        }
    }

    /** The line and the data's freshness; never throws into Maps. */
    private static void updateChip() {
        try {
            updateChipNow();
        } catch (Throwable t) {
            BlitzerDe.log("card line: " + t);
        }
    }

    /** The line and the data's freshness, for what is going on: the map, the route being chosen, the drive. */
    private static void updateChipNow() {
        TextView db = driveButton.get();
        if (db != null) driveLook(db);
        CardView cb = box.get();
        if (cb != null) drivePill(cb);
        TextView sb = searchButton.get();
        if (sb != null) {
            boolean show = !covered && BlitzerDe.searchable();
            if (show != (sb.getVisibility() == View.VISIBLE)) {
                sb.setVisibility(show ? View.VISIBLE : View.GONE);
                if (show) sb.post(() -> keepOnScreen(sb));
            }
        }
        Activity a = host.get();
        CardView b = box.get();
        if (a == null || b == null) return;
        long t0 = System.nanoTime();
        begin();
        try {
            if (paletteIfChanged(a, b)) render();
            int m = mode();
            if (m != shownMode) {
                int was = shownMode;
                shownMode = m;
                modeChanged(a, b, was, m);
            }
            quietCheck(b);
            line(b);
            fillExtra(a, b);
            updateAvoid();
            miniCheck();
        } finally {
            end();
        }
        Trace.slow("card: update", t0);
    }

    /** Until when (uptime) a new place out of the way is taken at the first look: just after another mode. */
    private static long settleUntil;

    /**
     * The card to its place for the mode now (navigation's, or the map's), gliding there from where it shows -- up or
     * down, as the place lies -- instead of a jump a while later.
     */
    private static void glideHome(CardView b) {
        try {
            if (!(b.getParent() instanceof View) || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams) || dragging) return;
            View parent = (View) b.getParent();
            int pw = parent.getWidth(), ph = parent.getHeight();
            if (pw == 0 || ph == 0 || b.getWidth() == 0) {
                BlitzerDe.MAIN.post(BlitzerBanner::fitToScreen);
                return;
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
            float oldLeft = b.getLeft() + b.getTranslationX(), oldTop = b.getTop() + b.getTranslationY();
            int width = lp.width > 0 ? lp.width : b.getWidth();
            if (!placeCard(lp, pw, ph, chipX(), chipY())) placeDefault(b.getContext(), lp, ph);
            if (evading != null) evading.cancel();
            evadeX = evadeY = evadeSeen = 0;
            fitAt = 0;   // the room found for the other mode is not this one's
            b.setLayoutParams(lp);
            float dx = oldLeft - (pw - lp.rightMargin - width), dy = oldTop - lp.topMargin;
            b.setTranslationX(dx);
            b.setTranslationY(dy);
            if (Math.abs(dx) < 2 && Math.abs(dy) < 2) return;
            evading = new android.animation.AnimatorSet();
            evading.playTogether(android.animation.ObjectAnimator.ofFloat(b, View.TRANSLATION_X, 0f),
                    android.animation.ObjectAnimator.ofFloat(b, View.TRANSLATION_Y, 0f));
            evading.setDuration(260);
            evading.setInterpolator(Look.Motion.CHANGE);
            evading.start();
            Trace.event("card: glides to its place for " + (Gps.navigatingNow() ? "navigation" : "the map") + " (" + Math.round(dy) + " px)");
        } catch (Throwable t) {
            BlitzerDe.log("card glide: " + t);
        }
    }

    // ---- the quiet drive ---------------------------------------------------------------------------

    /** Navigating (or in the drive mode) with nothing within the preview's reach: one quiet line ("Frei für 12 km"), or small. */
    private static boolean quiet;
    private static final CardDynamics.Attention attention = new CardDynamics.Attention();

    private static boolean currentData() {
        return CardDynamics.reliable(freshness(), System.currentTimeMillis(), BlitzerDe.appFallback());
    }

    /** Quiet as the card shows it now: never while it warns, shows a button or its actions (at once, not at the next update). */
    private static boolean quietNow() {
        return quiet && !alertOn && !aheadOn && !avoidOn && !reportOn && !panelOpen && !hintOn;
    }

    /**
     * Quiet or not, as the way ahead is (CardBrain.quiet: nothing within the preview's reach -- back in full as
     * something comes within it, with the preview, so the card grows once). Never while it warns, shows a button or
     * its actions.
     */
    private static void quietCheck(CardView b) {
        boolean want = false;
        int m = mode();
        if (BlitzerDe.CARD_QUIET && BlitzerDe.ON && (m == M_NAV || m == M_DRIVE) && !alertOn && !aheadOn
                && !avoidOn && !reportOn && !panelOpen && !hintOn && (m == M_DRIVE ? Drive.route() != null : BlitzerDe.routeLive())) {
            List<Object[]> next = upcoming(b);
            want = currentData() && checked() >= 1000 && CardBrain.quiet(quiet, next.isEmpty() ? -1 : (Double) next.get(0)[1], BlitzerDe.cardLead(BlitzerWarn.cruise()));
        }
        if (want == quiet) return;
        quiet = want;
        extraShown = "";
        Trace.event(want ? "card: quiet (nothing within the preview's reach)" : "card: in full again");
    }

    // ---- worked out once per update ---------------------------------------------------------------

    /**
     * Above 0 while one update of the card runs: the route's list and the freshness are worked out once in it, however
     * many of its parts ask (the line, the small lines, the avoid button, the dot) -- each update anew.
     */
    private static int updating;
    private static List<Object[]> routeMemo;
    private static long[] freshMemo;

    private static void begin() {
        if (updating++ == 0) {
            routeMemo = null;
            freshMemo = null;
            checkedMemo = -1;
        }
    }

    private static void end() {
        if (--updating <= 0) {
            updating = 0;
            routeMemo = null;
            freshMemo = null;
            checkedMemo = -1;
        }
    }

    /**
     * What lies on the route ahead as the card shows it -- only the kinds chosen for the card ("Im Kästchen"), not the
     * cameras never to warn about nor those dismissed -- worked out once per update.
     */
    private static List<Object[]> routeList() {
        if (updating == 0) return BlitzerDe.cardOnly(BlitzerDe.routeList());
        if (routeMemo == null) routeMemo = BlitzerDe.cardOnly(BlitzerDe.routeList());
        return routeMemo;
    }

    /** The drive mode's way ahead as the card shows it (its kinds, see routeList). */
    private static List<Object[]> driveList() {
        return BlitzerDe.cardOnly(BlitzerDe.driveList());
    }

    /** How fresh what the card shows is (BlitzerDe.cardFreshness: the route when there is one), once per update. */
    private static long[] freshness() {
        if (updating == 0) return cardFreshness();
        if (freshMemo == null) freshMemo = cardFreshness();
        return freshMemo;
    }

    private static long[] cardFreshness() {
        int m = mode();
        return BlitzerDe.cardFreshness(m == M_ROUTE, m == M_NAV);
    }

    /** How many closures lie on the route ahead (BlitzerDe.closuresOnRoute, from this update's list). */
    private static int closuresOnRoute() {
        int n = 0;
        try {
            for (Object[] o : routeList()) if ("closure".equals(((BlitzerDe.Cam) o[0]).code)) n++;
        } catch (Throwable ignored) {
        }
        return n;
    }

    // ---- what is going on: the map, a route being chosen, the drive ------------------------------

    static final int M_MAP = 0, M_ROUTE = 1, M_NAV = 2, M_DRIVE = 3;
    /** The mode the card shows now (-1: none yet). */
    private static int shownMode = -1;

    /** Navigating; choosing a route (the directions screen open with a route); or looking at the map. */
    private static int mode() {
        if (Gps.navigatingNow()) return M_NAV;
        if (Steer.canAvoid() && BlitzerDe.routeLive()) return M_ROUTE;
        if (Drive.active()) return M_DRIVE;
        return M_MAP;
    }

    /** When the card's mode last changed (uptime). */
    private static long modeSince;

    /** Another mode: the actions close, the card is big again, gliding to its place for the mode, with its touch sizes. */
    private static void modeChanged(Activity a, CardView b, int was, int now) {
        Trace.event("card: mode " + new String[]{"Karte", "Routenwahl", "Navigation", "Fahrmodus"}[now]);
        detailPeek.reset();
        BlitzerDe.MAIN.removeCallbacks(END_DETAIL);
        modeSince = SystemClock.uptimeMillis();
        quietNavSince = 0;
        activity();
        if (panelOpen) setPanel(false);
        if (mini) setMini(b, false);
        resetColumn();
        if (now != M_NAV && now != M_DRIVE) quiet = false;
        nightAt = 0;   // navigating or not: day or night looked at again
        touchSizes(a, b, now == M_NAV || now == M_DRIVE);
        // Navigation has its own place for the card (where it was moved to while navigating): it glides there.
        if (was >= 0 && (was == M_NAV) != (now == M_NAV)) {
            glideHome(b);
            if (shownGlyph == Icons.ROADWORKS) renderSoon();
        }
        settleUntil = SystemClock.uptimeMillis() + 3000;   // out of Maps' way at the first look for a while
        BlitzerDe.MAIN.removeCallbacks(FPS_CHECK);
        if (now == M_NAV) BlitzerDe.MAIN.postDelayed(FPS_CHECK, 15_000);
    }

    /**
     * 15 s into a navigation: what holds Maps' picture back, told on the card -- the battery saver (Maps draws the
     * navigation at 10 frames a second then) once a day, bearinmind's "120 refresh rate" switched off once only (it may
     * be off on purpose), heat once per start of Maps. Tap: the diagnosis, with the way to lift it.
     */
    private static final Runnable FPS_CHECK = () -> {
        Activity a = host.get();
        if (a == null || !Gps.navigatingNow()) return;
        try {
            Trace.event("frame rate: " + FrameRate.line(a));
            int limit = FrameRate.limit(a);
            if (limit == FrameRate.LIMIT_NONE) return;
            String key = limit == FrameRate.LIMIT_SAVER ? "blitzer_fps_saver_day" : limit == FrameRate.LIMIT_120_OFF ? "blitzer_fps_120_told" : null;
            if (key != null) {
                long mark = limit == FrameRate.LIMIT_SAVER ? System.currentTimeMillis() / 86_400_000L : 1;
                if (BlitzerDe.prefs(a).getLong(key, -1) == mark) return;
                BlitzerDe.prefs(a).edit().putLong(key, mark).apply();
            }
            hint(FrameRate.limitText(limit) + BlitzerDe.t(" (antippen)", " (tap)"));
        } catch (Throwable t) {
            BlitzerDe.log("frame rate check: " + t);
        }
    };

    /** The line of what matters and the freshness under it, written again (each only when it changed). */
    private static void line(CardView b) {
        try {
            setChip(b, mainLine(b));
            setStatus(b, statusNow(), tinyNow());
            explainNow(b);
        } catch (Throwable t) {
            BlitzerDe.log("card line: " + t);
        }
        if (!isOpen(b.alert)) {
            CharSequence st = b.statusRow.getVisibility() == View.VISIBLE ? b.status.getText() : "";
            b.setContentDescription("Blitzer.de: " + CardBrain.spoken(b.main.getText()) + (st.length() > 0 ? ", " + CardBrain.spoken(st) : ""));
        }
        snugSoon();
    }

    /** The line's last text only said that nothing comes after the warning ("Danach frei", "… für 12 km", "wird geprüft"). */
    private static boolean afterQuiet;
    /** The line's row is folded away for that (only the dot stays, in the warning's row). */
    private static boolean hushed;

    /**
     * Whether the line's row has nothing to add now: a warning (or what lies ahead) shows, and the line would only say
     * that nothing comes after it -- the dot says how fresh that is. Not while the freshness is in words, or a wait's
     * seconds or muted's symbol stand beside the dot (they stay, to be read), nor on the small card.
     */
    private static boolean hushWanted(CardView b) {
        return !mini && afterQuiet && isOpen(b.alert) && b.alert.getVisibility() == View.VISIBLE
                && ((alertOn && BlitzerDe.CARD) || (aheadOn && BlitzerDe.BADGE))
                && b.statusRow.getVisibility() != View.VISIBLE && tinyShown.isEmpty();
    }

    /**
     * The line's row ([line]: chosen) as it should be: there -- or, during a warning with nothing after it, folded away
     * with the line above it, the freshness dot moving up into the warning's row: the card a row smaller. Folding both
     * ways, so the card's edge glides. Never throws into Maps.
     */
    private static void idleRow(CardView b, boolean line) {
        try {
            if (!line || b.worksBadge) {
                hushed = false;
                unfold(b.idle, View.GONE);
                unfold(b.ruleBox, View.GONE);
                popPip(b, false);
                return;
            }
            boolean hush = hushWanted(b);
            if (hush != hushed) {
                hushed = hush;
                Trace.event(hush ? "card: the line's row folds away (nothing after the warning)" : "card: the line's row back");
                setOpen(b.idle, !hush);
                if (FOLDS.containsKey(b.alert)) {
                    // The warning folding open or shut right now: the line under it goes (or comes) at once, and an
                    // opening warning grows to its height without it (or with it) -- no jump at its end.
                    unfold(b.ruleBox, hush ? View.GONE : View.VISIBLE);
                    if (isOpen(b.alert)) fold(b.alert, true);
                } else {
                    setOpen(b.ruleBox, !hush);
                }
            } else if (!hush) {
                if (!FOLDS.containsKey(b.idle)) show(b.idle, View.VISIBLE);
                if (!FOLDS.containsKey(b.ruleBox)) show(b.ruleBox, View.VISIBLE);
            }
            popPip(b, hush && dotColor(statusShown == null ? "" : statusShown) != 0);
        } catch (Throwable t) {
            BlitzerDe.log("card line's row: " + t);
            hushed = false;
            unfold(b.idle, line ? View.VISIBLE : View.GONE);
            unfold(b.ruleBox, line ? View.VISIBLE : View.GONE);
            show(b.aPip, View.GONE);
        }
    }

    /** [part] at once [visibility], whatever fold ran on it (its height its own again, nothing left half way). */
    private static void unfold(View part, int visibility) {
        android.animation.ValueAnimator running = FOLDS.remove(part);
        if (running != null) {
            running.cancel();
            ViewGroup.LayoutParams l = part.getLayoutParams();
            l.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            part.setLayoutParams(l);
            part.setAlpha(1f);
            part.setTranslationY(0f);
        }
        OPEN.remove(part);
        show(part, visibility);
    }

    /** The dot in the warning's row coming ([on]: from small, with a little spring, as the row below folds) or going. */
    private static void popPip(CardView b, boolean on) {
        View v = b.aPip, d = b.aDot;
        boolean shown = v.getVisibility() == View.VISIBLE;
        if (on == shown) return;
        try {
            d.animate().cancel();
            d.setAlpha(1f);
            d.setScaleX(1f);
            d.setScaleY(1f);
            show(v, on ? View.VISIBLE : View.GONE);
            if (!on || !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            d.setAlpha(0f);
            d.setScaleX(0.3f);
            d.setScaleY(0.3f);
            d.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(80).setDuration(Motion.ms(320))
                    .setInterpolator(new android.view.animation.OvershootInterpolator(Motion.tension(2f)))
                    .withEndAction(() -> d.animate().setStartDelay(0)).start();
        } catch (Throwable t) {
            show(v, on ? View.VISIBLE : View.GONE);
            d.setAlpha(1f);
            d.setScaleX(1f);
            d.setScaleY(1f);
        }
    }

    /**
     * The freshness as it shows now. In words, while quiet only when something is wrong with it (amber, red: muted,
     * offline ...); as the dot alone it is always there -- it is small.
     */
    private static CharSequence statusNow() {
        CharSequence st = statusLine();
        return BlitzerDe.CARD_STATUS_TEXT && quietNow() && !trouble(st) ? "" : st;
    }

    /**
     * What stands small beside the dot: muted, its symbol; waiting for the next try (Blitzer.de's limit, offline), the
     * seconds until then -- counting down (WAIT_TICK); else nothing.
     */
    private static String tinyNow() {
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) return "🔇";
        long[] f = freshness();
        if (f[0] == BlitzerDe.FRESH_LIMIT || f[0] == BlitzerDe.FRESH_OFFLINE) return CardBrain.waitShort(f[1] - System.currentTimeMillis());
        return "";
    }

    /** While a wait is shown, its seconds count down once a second (beside the dot, on the small card). */
    private static final Runnable WAIT_TICK = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            CardView b = box.get();
            if (b == null || b.getParent() == null || covered) return;
            String tiny;
            begin();
            try {
                tiny = tinyNow();
                if (mini) miniFace(b);
                else {
                    setStatus(b, statusNow(), tiny);
                    explainNow(b);
                }
            } catch (Throwable t) {
                return;
            } finally {
                end();
            }
            if (tiny.endsWith(" s")) BlitzerDe.MAIN.postDelayed(this, 1000);
            else if (!tiny.isEmpty() && !tiny.equals("🔇")) BlitzerDe.MAIN.postDelayed(this, 15_000);
        }
    };

    /** The freshness dot's colours: fresh, older, loading, a problem, too far out. */
    private static final int DOT_GREEN = 0xFF34A853, DOT_AMBER = 0xFFF9AB00, DOT_BLUE = 0xFF4285F4, DOT_RED = 0xFFEA4335, DOT_GREY = 0xFF9AA0A6;

    /** Whether the freshness line [s] tells of a problem (its dot amber or red). */
    private static boolean trouble(CharSequence s) {
        int c = dotColor(s);
        return c == DOT_AMBER || c == DOT_RED;
    }

    // ---- the card as wide as its contents ----------------------------------------------------------

    private static final Runnable SNUG = () -> {
        CardView b = box.get();
        if (b != null) snug(b);
    };

    /** The card's width looked at again right after this change (one look for a burst of changes, on the next frame). */
    static void snugSoon() {
        BlitzerDe.MAIN.removeCallbacks(SNUG);
        BlitzerDe.MAIN.post(SNUG);
    }

    /** How wide [t] wants to be on one line (its own padding included), with its side margins. */
    private static int natural(TextView t) {
        if (t == null || t.getVisibility() == View.GONE || t.getText() == null || t.getText().length() == 0) return 0;
        return naturalView(t);
    }

    /** How wide [v] wants to be, with its side margins. */
    private static int naturalView(View v) {
        if (v == null || v.getVisibility() == View.GONE) return 0;
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int w = v.getMeasuredWidth();
        if (v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            w += m.leftMargin + m.rightMargin;
        }
        return w;
    }

    /**
     * The card as wide as what it shows, no wider than its usual width: "📷 0 · 🚨 0 / aktuell" leaves no empty space on
     * the right. A warning, the open actions, a spread or small card keep their own width. Steps of 8 dp, and only a
     * change of more than 6 dp: it does not twitch as a distance counts down.
     */
    private static void snug(CardView b) {
        snug(b, false);
    }

    /** As above; [now]: at once, not animated (the card just came into view at its full width). */
    private static void snug(CardView b, boolean now) {
        try {
            if (b.worksBadge || mini || wide || dragging || panelOpen || b.getVisibility() != View.VISIBLE || cardWidth <= 0) return;
            Context c = b.getContext();
            int want;
            // A warning, and the strip of what lies ahead, need the card's whole width.
            if (isOpen(b.alert) || isOpen(b.band)) {
                want = cardWidth;
            } else {
                int inner = 0;
                if (b.idle.getVisibility() != View.GONE) {
                    int refresh = naturalView(b.refresh);
                    int status = b.statusRow.getVisibility() != View.GONE ? natural(b.status) + naturalView(b.dot) : 0;
                    int texts = Math.max(natural(b.main), status);
                    inner = refresh + texts + naturalView(b.pip) + b.idle.getPaddingLeft() + b.idle.getPaddingRight()
                            + b.texts.getPaddingLeft() + b.texts.getPaddingRight();
                    if (b.texts.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                        ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) b.texts.getLayoutParams();
                        inner += m.leftMargin + m.rightMargin;
                    }
                }
                if (isOpen(b.extra)) {
                    for (int i = 0; i < b.extra.getChildCount(); i++) {
                        View v = b.extra.getChildAt(i);
                        if (v instanceof TextView) inner = Math.max(inner, natural((TextView) v) + b.extra.getPaddingLeft() + b.extra.getPaddingRight());
                    }
                }
                for (TextView t : new TextView[]{b.explain, b.hint, b.avoid, b.report, b.drive}) {
                    if (isOpen(t)) inner = Math.max(inner, natural(t));
                }
                int step = dp(c, 8);
                want = inner + b.getPaddingLeft() + b.getPaddingRight() + dp(c, 4);
                want = (want + step - 1) / step * step;
                want = Math.max(dp(c, 120), Math.min(cardWidth, want));
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
            int was = lp.width > 0 ? lp.width : b.getWidth();
            if (Math.abs(was - want) <= dp(c, 6)) return;
            if (now) {
                if (widener != null) widener.cancel();
                if (b.getParent() instanceof View && ((View) b.getParent()).getWidth() > 0) anchorRight(b, lp, (View) b.getParent());
                lp.width = want;
                b.setLayoutParams(lp);
            } else {
                widthTo(b, want);
            }
        } catch (Throwable t) {
            BlitzerDe.log("card snug: " + t);
        }
    }

    /** Between the parts of a line drawn with symbols on discs: room, no dots (the discs part them). */
    private static final String SEP = "\u2003";

    /** The line of what matters now. */
    private static CharSequence mainLine(CardView b) {
        afterQuiet = false;
        if (!BlitzerDe.ON) return "Blitzer.de " + BlitzerDe.t("aus", "off");
        if (passLine != null && SystemClock.uptimeMillis() < passUntil) return colored(passLine, b.ok());
        if (wazeLine != null && SystemClock.uptimeMillis() < wazeUntil) return wazeLine;
        String sep = BlitzerDe.CHIP_VERTICAL ? "\n" : SEP;
        int m = mode();
        // The pins off: on the map that is what to say; with a route or driving, the card goes on as ever (the pins
        // are the map's, the card and the warnings stay -- as the setting says).
        if (!BlitzerDe.MAP && m == M_MAP) return CardBrain.CAMS + " " + BlitzerDe.t("Pins aus · antippen", "pins off · tap");
        // "Hinweise und Warnungen unterwegs" off, or a country chosen for no warnings: nothing of what lies ahead (as the
        // switch says; the warnings themselves stop there too) -- and never "Route frei" for a route nobody looked along.
        if (!aheadAllowed() && (m == M_NAV || m == M_DRIVE)) {
            return "🔇 " + (BlitzerWarn.countryMuted() ? BlitzerDe.t("Keine Warnungen in diesem Land", "No warnings in this country")
                    : BlitzerDe.t("Warnungen unterwegs aus", "Warnings on the way off"));
        }
        if (m == M_DRIVE) return driveLine(b);
        // No route: the cameras in view only when chosen (as before); else the card counts for a route only.
        if (m == M_MAP) return BlitzerDe.CARD_IN_VIEW ? around(sep) : CardBrain.CAMS + " Blitzer.de";
        if (!BlitzerDe.routeLive()) {
            if (m != M_NAV) return BlitzerDe.CARD_IN_VIEW ? around(sep) : CardBrain.CAMS + " Blitzer.de";
            // Maps' route comes a moment after the navigation starts; without it for longer, the heading warns.
            boolean coming = Hooks.has("directions") && SystemClock.uptimeMillis() - modeSince < 20_000;
            return coming ? BlitzerDe.t("Route wird geladen …", "Loading the route …") : BlitzerDe.t("Ohne Route – warnt geradeaus", "No route -- warning straight ahead");
        }
        if (m == M_NAV) {
            List<Object[]> next = upcoming(b);
            if (next.isEmpty()) return clearLine(b);
            return nextLine(b, "", next);
        }
        // Choosing a route: what lies on the route tapped (Maps' first until another is tapped) -- all of it, the
        // cameras by kind as on the map, the hazards shown in the card, the jams' delay.
        BlitzerDe.Route r = shownRoute();
        int[] n = BlitzerDe.routeSummary(r, 0, true);
        if (!CardBrain.anything(n)) return clearLine(b);
        return CardBrain.routeCounts(n, BlitzerDe.BY_KIND, BlitzerDe.EMOJI_FIXED, BlitzerDe.EMOJI_MOBILE, sep);
    }

    /** The route the card counts for: the one navigated (or driven), choosing, the one tapped (first in the list). */
    private static BlitzerDe.Route shownRoute() {
        if (mode() == M_ROUTE) {
            List<BlitzerDe.Route> routes = BlitzerDe.ROUTES;
            if (!routes.isEmpty()) return routes.get(0);
        }
        return BlitzerDe.route();
    }

    /** Where you are on the route shown (metres from its start; 0 choosing, or not known). */
    private static double shownFrom(BlitzerDe.Route r) {
        return mode() == M_ROUTE || r == null ? 0 : Math.max(0, BlitzerWarn.progressOn(r));
    }

    /**
     * How far ahead the route shown is known whole (BlitzerDe.routeChecked), once per update: "Route frei" only for all
     * of it, "Frei für 12 km" for a part -- never a claim for what was not loaded (at Blitzer.de's limit, offline).
     */
    private static double checked() {
        if (updating > 0 && checkedMemo >= 0) return checkedMemo;
        BlitzerDe.Route r = shownRoute();
        boolean drive = mode() == M_DRIVE;
        if (drive) r = Drive.route();
        double c = r == null || !currentData() ? 0
                : BlitzerDe.routeChecked(r, drive ? Math.max(0, Drive.hereOn(r)) : shownFrom(r));
        if (updating > 0) checkedMemo = c;
        return c;
    }

    private static double checkedMemo = -1;

    /** When the card last wrote to the log why a clear route is clear (once a minute at most). */
    private static long clearToldAt;

    /** Nothing on the route (ahead): clear -- as far as it is known. */
    private static CharSequence clearLine(CardView b) {
        boolean showing = isOpen(b.alert) && (alertOn || aheadOn);
        double known = checked();
        if (showing) {
            // After the one shown: clear -- as far as the route is known there, no further. Nothing the dot would not
            // say as well: the row folds away for it (idleRow), the text stays for when it shows all the same.
            afterQuiet = true;
            if (Double.isInfinite(known)) return BlitzerDe.t("Keine weitere Meldung", "No further reports");
            double after = known - (alertOn && BlitzerDe.CARD ? aMetres : hMetres);
            if (after >= 1000) return CardBrain.clearFor(after);
            return BlitzerDe.t("Danach: wird geprüft …", "After that: checking …");
        }
        long up = SystemClock.uptimeMillis();
        if (up - clearToldAt > 60_000) {
            // Something on the route all the same, left out of the card: why, into the log (a pin on the route, "frei").
            clearToldAt = up;
            String why = BlitzerDe.clearWhy();
            if (!why.isEmpty()) BlitzerDe.log("card: clear, though " + why + "; known " + (Double.isInfinite(known) ? "to the end" : Math.round(known) + " m"));
        }
        if (Double.isInfinite(known)) return colored("✓ " + BlitzerDe.t("Keine Meldungen auf der Route", "No reports along the route"), b.ok());
        // Choosing a route, it is clear only all of it; on the way, as far as it is known.
        if (known >= 1000 && mode() != M_ROUTE) return colored("✓ " + CardBrain.clearFor(known), b.ok());
        return coverageNote();
    }

    private static String coverageNote() {
        return freshness()[0] == BlitzerDe.FRESH_LOADING
                ? BlitzerDe.t("Route wird geprüft …", "Checking the route …")
                : BlitzerDe.t("Strecke teilweise geprüft", "Route partially checked");
    }

    /**
     * Whether the route shown is known clear as the card says it (the small card's tick): choosing one, all of it;
     * on the way, at least the next kilometre.
     */
    private static boolean routeClear() {
        int m = mode();
        if (m == M_MAP) return false;
        if (m != M_DRIVE && !BlitzerDe.routeLive()) return false;
        return CardDynamics.covered(checked(), m == M_ROUTE);
    }

    /**
     * Navigating (the drive mode: [prefix], its car): what comes next ([next], not empty), how far and how long until
     * it -- "📷 50 · 4,2 km · 3 Min." -- or, with the warning showing one, what comes after it; quiet, how far the way
     * is clear ("✓ Frei für 12 km").
     */
    private static CharSequence nextLine(CardView b, String prefix, List<Object[]> next) {
        boolean showing = isOpen(b.alert) && (alertOn || aheadOn);
        double at = (Double) next.get(0)[1];
        if (quietNow() && !showing && at > Math.max(5000, BlitzerDe.cardLead(BlitzerWarn.cruise()))) {
            // Clear up to the next one -- as far as the route is known, no further.
            double known = Math.min(at, checked());
            if (known >= 1000) return colored(prefix + "✓ " + CardBrain.clearFor(known), b.ok());
        }
        BlitzerDe.Cam cam = (BlitzerDe.Cam) next.get(0)[0];
        String what = BlitzerDe.emojiOf(cam) + (cam.vmax > 0 && !cam.hazard() ? " " + cam.vmax : "") + " · " + BlitzerDe.distance(at);
        if (showing) return prefix + BlitzerDe.t("Danach: ", "Then: ") + what;
        return prefix + what + " · " + CardBrain.eta(at, BlitzerWarn.speed());
    }

    /** The drive mode: what comes next on the way ahead -- or that it is clear, or why there is no way yet. */
    private static CharSequence driveLine(CardView b) {
        String car = CardBrain.CAR + " ";
        BlitzerDe.Route r = Drive.route();
        if (r == null) {
            int st = Drive.state();
            return car + (st == Drive.S_LOADING ? BlitzerDe.t("lädt die Straßen …", "loading the roads …")
                    : st == Drive.S_NO_ROAD ? BlitzerDe.t("keine Straße – warnt geradeaus", "no road – warning straight ahead")
                    : st == Drive.S_OFFLINE ? BlitzerDe.t("Straßen nicht ladbar – warnt geradeaus", "roads not loadable – warning straight ahead")
                    : BlitzerDe.t("sucht deine Straße …", "finding your road …"));
        }
        boolean showing = isOpen(b.alert) && (alertOn || aheadOn);
        List<Object[]> next = upcoming(b);
        if (next.isEmpty()) {
            double left = r.cum[r.cum.length - 1] - Drive.hereOn(r);
            if (showing) afterQuiet = true;
            double known = Math.min(left, checked());
            if (known < 1000 && !Double.isInfinite(checked())) return car + coverageNote();
            String summary = showing ? BlitzerDe.t("Keine weitere Meldung", "No further reports") : CardBrain.clearFor(known);
            return colored(car + "✓ " + summary, b.ok());
        }
        return nextLine(b, car, next);
    }

    /** What comes on the route after the warning the card shows (all of it without one): {cam, metres}, nearest first. */
    /** Whether the card may tell what lies ahead: the notes on the way on, not in a country chosen for no warnings. */
    private static boolean aheadAllowed() {
        return BlitzerDe.ALERT && !BlitzerWarn.countryMuted();
    }

    private static List<Object[]> upcoming(CardView b) {
        if (!aheadAllowed()) return new ArrayList<>();   // notes on the way off: nothing ahead in the card
        boolean showing = isOpen(b.alert) && (alertOn || aheadOn);
        double past = showing ? (alertOn && BlitzerDe.CARD ? aMetres : hMetres) + 30 : -1;
        List<Object[]> next = new ArrayList<>();
        for (Object[] o : mode() == M_DRIVE ? driveList() : routeList()) if ((Double) o[1] > past) next.add(o);
        return next;
    }

    /** The small lines' texts last written (written again only when they changed). */
    private static String extraShown = "";
    /** Each small line's text and colour as written in its view (by place), and whether in the motorway's size. */
    private static final List<String> extraRows = new ArrayList<>();
    /** What each small line tells of (null: no one thing -- a route, hazards together, the section control): a tap shows it. */
    private static final List<BlitzerDe.Cam> rowCams = new ArrayList<>();
    private static boolean extraBig;
    /** Whether the card was built for a small window (split screen, a pop-up): fewer lines, no strip. */
    private static boolean builtCompact;

    /**
     * The small lines under the line: navigating, the section control and what comes after the next one (hazards close
     * together as one line); choosing a route, the other routes and how each compares with the first, the one with the
     * fewest cameras ticked. Before them, navigating: the strip of the way ahead (what it shows, they leave out).
     */
    private static final CardDynamics.DetailPeek detailPeek = new CardDynamics.DetailPeek();
    private static final Runnable END_DETAIL = () -> {
        Activity a = host.get();
        CardView b = box.get();
        if (a == null || b == null || b.getParent() == null) return;
        fillExtra(a, b);
        snugSoon();
    };

    private static void fillExtra(Activity a, CardView b) {
        if (b.worksBadge) return;
        // The strip first: what it shows, the small lines leave out.
        fillBand(b);
        List<BlitzerDe.Cam> cams = new ArrayList<>();
        List<CharSequence> rows = rowsNow(b, cams);
        StringBuilder key = new StringBuilder();
        for (CharSequence r : rows) key.append(rowKey(r)).append('\n');
        if (!key.toString().equals(extraShown)) {
            extraShown = key.toString();
            boolean was = isOpen(b.extra) && b.extra.getVisibility() == View.VISIBLE && !rows.isEmpty();
            writeRows(a, b, rows);
            // Open already, a line more or fewer: its height follows smoothly.
            if (was) resize(b.extra);
        }
        rowCams.clear();
        rowCams.addAll(cams);
        // A line that tells of one camera or hazard: a tap shows its details (the others leave the tap to the card).
        for (int i = 0; i < b.extra.getChildCount(); i++) {
            View row = b.extra.getChildAt(i);
            boolean tap = i < cams.size() && cams.get(i) != null;
            if (row.isClickable() == tap) continue;
            row.setClickable(tap);
            if (tap) ripple(a, row);
            else row.setBackground(null);
        }
        setOpen(b.extra, !rows.isEmpty() && !mini);
    }

    /** A small line tapped: the details of what it tells of. */
    private static void rowTapped(Activity a, int index) {
        BlitzerDe.Cam cam = index < rowCams.size() ? rowCams.get(index) : null;
        if (cam == null) return;
        activity();
        Trace.event("card: line " + index + " tapped, details");
        try {
            Details.show(a, cam);
        } catch (Throwable t) {
            BlitzerDe.log("card line tapped: " + t);
        }
    }

    /** The strip's length held for what is on it now (metres; 0: none yet), and whether it shows. */
    private static int bandSpan;
    private static boolean bandOn;
    /** Whether the strip shows the one the warning part shows: then the strip alone shows the way there (no ring, no bar). */
    private static boolean bandTracks;

    /** The camera the warning part tells of (a section control's gauge aside), for the strip to mark; Long.MIN_VALUE: none. */
    private static long markedId() {
        if (alertOn && BlitzerDe.CARD && alertId != -1) return alertId;
        if (aheadOn && BlitzerDe.BADGE) return hId;
        return Long.MIN_VALUE;
    }

    /**
     * The strip of the way ahead (navigating, the drive mode; its setting on, not quiet, not in a small window): as
     * far as the preview reaches (BlitzerDe.cardLead -- by the speed, or as set), everything on the route in its
     * place, the one the warning part shows marked. It comes as the first thing comes onto it -- with the preview, so
     * the card grows once -- and keeps its length while anything is on it, so what you get closer to glides to you.
     */
    private static void fillBand(CardView b) {
        int m = mode();
        boolean want = !b.worksBadge && BlitzerDe.CARD_BAND && BlitzerDe.ON && aheadAllowed() && (m == M_NAV || m == M_DRIVE) && !quietNow() && !mini
                && !builtCompact && !covered && (m == M_DRIVE ? Drive.route() != null : BlitzerDe.routeLive());
        boolean tracks = false;
        if (want) {
            List<Object[]> all = m == M_DRIVE ? driveList() : routeList();
            int lead = BlitzerDe.cardLead(BlitzerWarn.cruise());
            double nearest = all.isEmpty() ? -1 : (Double) all.get(0)[1];
            int span = CardBrain.span(bandSpan, lead, bandOn);
            want = CardBrain.bandShows(bandOn, nearest, span)
                    && (alertOn || aheadOn || !BlitzerDe.CHIP || nearest > Math.max(5000, lead));
            if (want) {
                int n = Math.min(all.size(), 12);
                long[] ids = new long[n];
                double[] metres = new double[n];
                int[] glyphs = new int[n], colors = new int[n];
                long marked = markedId();
                for (int i = 0; i < n; i++) {
                    BlitzerDe.Cam cam = (BlitzerDe.Cam) all.get(i)[0];
                    ids[i] = cam.id;
                    metres[i] = (Double) all.get(i)[1];
                    glyphs[i] = CardBrain.glyphOf(cam);
                    colors[i] = Look.categoryColor(CardBrain.category(glyphs[i]), b.dark);
                    if (ids[i] == marked && metres[i] <= span * 1.1 + 50) tracks = true;
                }
                if (span != bandSpan) Trace.event("card: strip " + span + " m");
                bandSpan = span;
                b.band.set(ids, metres, glyphs, colors, span, CardBrain.spanLabel(span), marked, BlitzerWarn.speed() / 3.6f);
            }
        }
        bandOn = want;
        bandTracks = tracks;
        boolean bandOpened = setOpen(b.band, want);
        if (bandOpened && want && SystemClock.uptimeMillis() - bigSince < 700) stretchIn(b.band);
    }

    /** Whether something [metres] ahead is drawn on the strip (then a small line need not tell it again). */
    private static boolean onBand(double metres) {
        return bandOn && metres <= bandSpan;
    }

    /** A small line's text with its colour (a coloured one apart from the same words plain). */
    private static String rowKey(CharSequence r) {
        if (!(r instanceof Spanned)) return r.toString();
        ForegroundColorSpan[] s = ((Spanned) r).getSpans(0, r.length(), ForegroundColorSpan.class);
        return r + "|" + (s.length > 0 ? s[0].getForegroundColor() : 0);
    }

    /**
     * The small lines into their views: the ones there keep their views and only a changed text is written (in a line
     * as wide as the card that is no new layout of Maps' window); views come or go only when the number of lines does.
     */
    private static void writeRows(Activity a, CardView b, List<CharSequence> rows) {
        LinearLayout lines = b.extra;
        if (extraRows.size() != lines.getChildCount()) extraRows.clear();   // a card built anew: every line written
        boolean count = lines.getChildCount() != rows.size();
        while (lines.getChildCount() > rows.size()) lines.removeViewAt(lines.getChildCount() - 1);
        float sp = 12.5f * (highway ? 1.15f : 1f);
        boolean resize = extraBig != highway;
        extraBig = highway;
        for (int i = 0; i < rows.size(); i++) {
            CharSequence r = rows.get(i);
            String k = rowKey(r);
            TextView t;
            if (i < lines.getChildCount()) {
                t = (TextView) lines.getChildAt(i);
                if (resize) CardView.size(t, sp);
                if (i < extraRows.size() && k.equals(extraRows.get(i))) continue;
            } else {
                t = CardView.wrap(CardView.text(a, sp, false));
                t.setPadding(0, dp(a, 3), 0, dp(a, 3));
                t.setLineSpacing(0, 1.1f);
                final int index = i;
                t.setOnClickListener(v -> rowTapped(a, index));
                t.setClickable(false);
                lines.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            t.setText(Glyph.decorate(r, true, b.dark));
            if (r instanceof Spanned) {
                t.setTag(Boolean.TRUE);   // its own colour (inkAll leaves it)
            } else {
                t.setTag(null);
                t.setTextColor(b.soft());
            }
            if (i < extraRows.size()) extraRows.set(i, k);
            else extraRows.add(k);
        }
        while (extraRows.size() > rows.size()) extraRows.remove(extraRows.size() - 1);
        if (count) activity();
    }

    /** The small lines' texts for what is going on now (none on the plain map, none while quiet), [cams] what each tells of. */
    private static List<CharSequence> rowsNow(CardView b, List<BlitzerDe.Cam> cams) {
        List<CharSequence> rows = new ArrayList<>();
        int m = mode();
        if (!alertOn && !aheadOn && !mini && !covered && BlitzerDe.ON && BlitzerDe.CHIP
                && (m == M_NAV || m == M_DRIVE) && BlitzerWarn.sectionNow() == null) {
            List<Object[]> next = upcoming(b);
            if (!next.isEmpty() && (Double) next.get(0)[1] <= Math.max(5000, BlitzerDe.cardLead(BlitzerWarn.cruise()))) {
                BlitzerDe.Cam cam = (BlitzerDe.Cam) next.get(0)[0];
                long left = detailPeek.remaining(cam.id, SystemClock.uptimeMillis());
                if (left > 0) {
                    // A tap on the question opens details. Distance and time already appear in the main line.
                    rows.add(BlitzerDe.nameOf(cam) + "   ?");
                    cams.add(cam);
                    BlitzerDe.MAIN.removeCallbacks(END_DETAIL);
                    BlitzerDe.MAIN.postDelayed(END_DETAIL, left);
                }
                return rows;
            }
        }
        if (quietNow()) return rows;
        if (BlitzerDe.ON && (BlitzerDe.routeLive() || m == M_DRIVE)) {
            if (m == M_NAV || m == M_DRIVE) {
                double[] sec = BlitzerWarn.sectionNow();
                // The section control's own card shows it already, with its gauge.
                boolean sectionCard = isOpen(b.alert) && alertOn && alertId == -1;
                if (sec != null && !sectionCard) {
                    String keep = BlitzerWarn.requiredLine(sec[3]);
                    String line = "⏱️ Ø " + Math.round(sec[0]) + (sec[1] > 0 ? " / " + Math.round(sec[1]) : "") + " km/h"
                            + (sec[2] >= 0 ? BlitzerDe.t(" · noch ", " · ") + BlitzerDe.distance(sec[2]) : "") + (keep.isEmpty() ? "" : " · " + keep);
                    rows.add(sec[1] > 0 && sec[0] > sec[1] ? colored(line, b.bad()) : line);
                    cams.add(null);
                }
                List<Object[]> next = upcoming(b);
                // On the motorway, lying on its side or in a small window: one line (the map needs the room).
                boolean landscape = b.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
                int room = highway || landscape || builtCompact ? 1 : 2;
                for (int i = 1; i < next.size() && room > 0; i++) {
                    BlitzerDe.Cam cam = (BlitzerDe.Cam) next.get(i)[0];
                    double at = (Double) next.get(i)[1];
                    // On the strip already, in its place: told once is enough.
                    if (onBand(at)) continue;
                    room--;
                    // Hazards close together: one line for all of them.
                    int together = 1;
                    if (cam.hazard()) {
                        for (int k = i + 1; k < next.size(); k++) {
                            BlitzerDe.Cam c = (BlitzerDe.Cam) next.get(k)[0];
                            if (!c.hazard() || (Double) next.get(k)[1] - at > 2000) break;
                            together++;
                        }
                    }
                    if (together >= 3) {
                        rows.add("⚠️ " + together + BlitzerDe.t(" Gefahren auf 2 km ab ", " hazards within 2 km from ") + BlitzerDe.distance(at));
                        cams.add(null);
                        i += together - 1;
                    } else {
                        rows.add(BlitzerDe.emojiOf(cam) + " " + (cam.vmax > 0 && !cam.hazard() ? cam.vmax + " · " : "")
                                + BlitzerDe.nameOf(cam) + " · " + BlitzerDe.distance(at));
                        cams.add(cam);
                    }
                }
            }
        }
        return rows;
    }

    private static CharSequence colored(String text, int color) {
        SpannableStringBuilder s = new SpannableStringBuilder(text);
        s.setSpan(new ForegroundColorSpan(color), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    /** The cameras (fixed and mobile apart) and hazards in view -- or around you while the view is not known. */
    private static String around(String sep) {
        int[] n = BlitzerDe.counts(true);
        boolean inView = n[0] >= 0;
        List<String> parts = new ArrayList<>();
        if (BlitzerDe.BY_KIND) {
            parts.add(CardBrain.CAMS + " " + Math.max(0, inView ? n[0] : n[1]));
        } else {
            int all = Math.max(0, inView ? n[0] : n[1]), fixed = Math.max(0, Math.min(all, inView ? n[3] : n[4]));
            parts.add(BlitzerDe.EMOJI_FIXED + " " + fixed);
            parts.add(BlitzerDe.EMOJI_MOBILE + " " + (all - fixed));
        }
        if (BlitzerDe.HAZARDS != 0 && n.length > 5 && n[5] > 0) parts.add("⚠️ " + n[5]);
        if (WazeAlerts.ON && WazeAlerts.MAP) {
            int w = WazeAlerts.shownCount();
            if (w > 0) parts.add("🔵 " + w);
        }
        return TextUtils.join(sep, parts);
    }

    /** The freshness line, with a small car at its end while the drive mode is on -- unless the main line already starts with one. */
    private static CharSequence statusLine() {
        CharSequence s = freshLine();
        if (!Drive.on() || (mode() == M_DRIVE && BlitzerDe.ON)) return s;
        SpannableStringBuilder t = new SpannableStringBuilder(s);
        if (t.length() > 0) t.append(" · ");
        return t.append(CardBrain.CAR);
    }

    /**
     * The freshness: muted until when, else how fresh what the card shows is (BlitzerDe.cardFreshness: with a route,
     * the route) -- green "aktuell" only when all of it was downloaded whole within two minutes ("Stand" within five);
     * yellow with the time of its oldest part, or where parts are missing; blue while loading; Blitzer.de's limit and
     * offline only when they leave something of it missing.
     */
    private static CharSequence freshLine() {
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) {
            return dot(DOT_AMBER, "🔇 " + BlitzerDe.t("stumm bis ", "muted until ") + BlitzerDe.clock(BlitzerDe.MUTED_UNTIL)
                    + BlitzerDe.t(" · antippen: Ton an", " · tap: sound on"));
        }
        long[] f = freshness();
        long now = System.currentTimeMillis();
        if (BlitzerDe.appFallback() && BlitzerDe.green(f, now)) return dot(DOT_AMBER, BlitzerDe.sourceLabel());
        if (BlitzerDe.appSource() && (f[0] == BlitzerDe.FRESH_PARTLY || f[0] == BlitzerDe.FRESH_OLDER
                || f[0] == BlitzerDe.FRESH_LOADING)) {
            long at = BlitzerDe.cameraTime(mode() == M_NAV || mode() == M_DRIVE);
            if (AppData.withinAge(at,now,BlitzerDe.FRESH_MS)) {
                String local = BlitzerDe.f("Kameras hier · %s", "Local cameras · %s", BlitzerDe.clock(at));
                return dot(0xFF00897B, local + (f[0] == BlitzerDe.FRESH_LOADING
                        ? BlitzerDe.t(" · Rest lädt", " · more loading")
                        : BlitzerDe.t(" · Rest unvollständig", " · other data incomplete")));
            }
        }
        switch ((int) f[0]) {
            case BlitzerDe.FRESH_NOW:
                return dot(DOT_GREEN, BlitzerDe.t("aktuell", "up to date"));
            case BlitzerDe.FRESH_OLDER:
                // A few minutes is the refresh's own rhythm (and Blitzer.de's): green; amber once it is older.
                return dot(BlitzerDe.green(f, now) ? DOT_GREEN : DOT_AMBER, BlitzerDe.t("Stand ", "as of ") + BlitzerDe.clock(f[1]));
            case BlitzerDe.FRESH_WAITING:
                return dot(DOT_GREY, BlitzerDe.t("Wartet auf deinen Standort oder die Karte", "Waiting for your location or the map"));
            case BlitzerDe.FRESH_LOADING:
                return dot(DOT_BLUE, BlitzerDe.t("lädt …", "loading …"));
            case BlitzerDe.FRESH_PARTLY:
                return dot(DOT_AMBER, mode() == M_ROUTE || mode() == M_NAV ? BlitzerDe.t("Route noch nicht ganz geladen", "route not all loaded yet")
                        : BlitzerDe.t("nicht alles geladen", "not all loaded"));
            case BlitzerDe.FRESH_FAR:
                return dot(DOT_GREY, BlitzerDe.t("zum Laden näher heranzoomen", "zoom in to load"));
            case BlitzerDe.FRESH_LIMIT:
            case BlitzerDe.FRESH_OFFLINE: {
                long sec = Math.max(1, (f[1] - now + 999) / 1000);
                String in = sec < 60 ? sec + " s" : (sec + 59) / 60 + " min";
                return f[0] == BlitzerDe.FRESH_LIMIT ? dot(DOT_AMBER, BlitzerDe.t("Limit, weiter in ", "limit, again in ") + in + kept())
                        : dot(DOT_RED, BlitzerDe.offlineLabel() + in + kept());
            }
            default:
                return "";
        }
    }

    /** Offline: what the phone still has, honestly -- " · 12 auf der Route gespeichert", " · 34 im Bild gespeichert". */
    private static String kept() {
        try {
            if (mode() != M_MAP && BlitzerDe.routeLive()) {
                BlitzerDe.Route r = BlitzerDe.route();
                int n = BlitzerDe.routeSummary(r, r == null ? 0 : Math.max(0, BlitzerWarn.progressOn(r)), true)[0];
                return " · " + n + BlitzerDe.t(" auf der Route gespeichert", " on the route, kept");
            }
            int[] c = BlitzerDe.counts(true);
            int n = Math.max(0, c[0] >= 0 ? c[0] : c[1]);
            return " · " + n + (c[0] >= 0 ? BlitzerDe.t(" im Bild gespeichert", " in view, kept") : BlitzerDe.t(" in der Nähe gespeichert", " nearby, kept"));
        } catch (Throwable t) {
            return "";
        }
    }

    private static CharSequence dot(int color, String text) {
        SpannableStringBuilder s = new SpannableStringBuilder("● ").append(text);
        s.setSpan(new ForegroundColorSpan(color), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    /** Until when the refresh's result stays on the line under it. */
    private static long statusHold;

    /** The freshness line now, over a held one (the refresh's own words while it waits). */
    private static void setStatusNow(CardView b, CharSequence text) {
        long hold = statusHold;
        statusHold = 0;
        setStatus(b, text);
        statusHold = hold;
    }

    /** The freshness line as last written, its dot included (the view shows it without, beside the live dot). */
    private static CharSequence statusShown;
    /** What stood small beside the dot, and whether the freshness was in words, as last written. */
    private static String tinyShown = "";
    private static boolean wordsShown;

    private static void setStatus(CardView b, CharSequence text) {
        setStatus(b, text, "");
    }

    /**
     * The freshness: as the dot alone beside the line, with [tiny] small beside it (the seconds of a wait) -- or, chosen,
     * in words under the line, its dot's colour on the live dot (sending out rings while it loads). Written only when
     * it changed, words or colour.
     */
    private static void setStatus(CardView b, CharSequence text, CharSequence tiny) {
        if (SystemClock.uptimeMillis() < statusHold) return;
        CharSequence t = text == null ? "" : text;
        String small = tiny == null ? "" : tiny.toString();
        boolean words = BlitzerDe.CARD_STATUS_TEXT;
        int color = dotColor(t);
        if (statusShown == null || !TextUtils.equals(statusShown, t) || !sameDot(statusShown, t) || !small.equals(tinyShown) || words != wordsShown) {
            // Only another length of what stands beside the line can change the card's width.
            boolean wider = statusShown == null || words != wordsShown || !TextUtils.equals(statusShown, t) || small.length() != tinyShown.length();
            statusShown = t;
            tinyShown = small;
            wordsShown = words;
            CharSequence w = color != 0 && t.length() >= 2 && t.charAt(0) == '●' ? t.subSequence(2, t.length()) : t;
            b.dot.setColor(color);
            b.dot.setPulsing(color == DOT_BLUE && words);
            show(b.dot, color != 0 ? View.VISIBLE : View.GONE);
            put(b.status, Glyph.decorate(w, false, b.dark));
            b.pipDot.setColor(color);
            b.pipDot.setPulsing(color == DOT_BLUE && !words);
            b.aDot.setColor(color);
            b.aDot.setPulsing(color == DOT_BLUE);
            put(b.pipText, Glyph.decorate(small, false, b.dark));
            show(b.pipText, small.isEmpty() ? View.GONE : View.VISIBLE);
            inkOf(b.pipText, color == DOT_RED ? b.bad() : color == DOT_AMBER ? b.look.warning : b.soft());
            b.pip.setContentDescription(CardBrain.spoken(w));
            if (wider) snugSoon();
            if (!small.isEmpty() && !words) {
                BlitzerDe.MAIN.removeCallbacks(WAIT_TICK);
                BlitzerDe.MAIN.postDelayed(WAIT_TICK, 1000);
            }
        }
        show(b.statusRow, words && t.length() > 0 ? View.VISIBLE : View.GONE);
        show(b.pip, !words && !mini && color != 0 ? View.VISIBLE : View.GONE);
        // A wait running (Blitzer.de's limit, no answer): the dot's ring empties towards the next try.
        float over = waitOver();
        b.pipDot.setWait(over);
        b.dot.setWait(over);
        b.aDot.setWait(over);
        idleRow(b, BlitzerDe.CHIP);   // words or seconds to read keep the line's row; none, it may fold away
    }

    /** The wait the card shows ends then (wall clock; 0: none), and when it was first seen. */
    private static long waitUntil, waitSince;

    /** How much of the wait running now is over (0 to 1), -1 for none: the dot's ring (LiveDot.setWait). */
    private static float waitOver() {
        try {
            long[] f = freshness();
            long now = System.currentTimeMillis();
            if ((f[0] != BlitzerDe.FRESH_LIMIT && f[0] != BlitzerDe.FRESH_OFFLINE) || f[1] <= now) {
                waitUntil = 0;
                return -1f;
            }
            // Another wait, or a longer one than the last: it starts now.
            if (f[1] != waitUntil) {
                if (waitUntil == 0 || f[1] > waitUntil + 1500 || waitSince >= f[1]) waitSince = now;
                waitUntil = f[1];
            }
            long total = Math.max(1, waitUntil - waitSince);
            return CardBrain.waitOver(now - waitSince, total);
        } catch (Throwable t) {
            return -1f;
        }
    }

    /** Whether two lines' dots have one colour (the same words can come in another colour). */
    private static boolean sameDot(CharSequence x, CharSequence y) {
        return dotColor(x) == dotColor(y);
    }

    private static int dotColor(CharSequence s) {
        if (!(s instanceof Spanned)) return 0;
        ForegroundColorSpan[] spans = ((Spanned) s).getSpans(0, 1, ForegroundColorSpan.class);
        return spans.length == 0 ? 0 : spans[0].getForegroundColor();
    }

    private static CharSequence chipText;

    /**
     * The line's text, only when it changed (a new text can lay out the whole window again), drawn with Maps' symbols:
     * cameras and hazards on discs in their colours.
     */
    private static void setChip(CardView b, CharSequence text) {
        idleRow(b, BlitzerDe.CHIP);   // the line just worked out may have nothing to add to the warning
        TextView c = b.main;
        if (chipText != null && TextUtils.equals(chipText, text) && TextUtils.equals(c.getText(), text) && rowKey(chipText).equals(rowKey(text))) return;
        CharSequence was = chipText;
        chipText = text;
        c.setText(Glyph.decorate(text, true, b.dark));
        if (was != null && !mini && b.getVisibility() == View.VISIBLE) lineChanged(c, was, text);
        if (!mini) activity();   // something new: it stays big a while (small, it only counts on)
        if (routePulse) {
            routePulse = false;
            if (!mini && !b.worksBadge && b.getVisibility() == View.VISIBLE) pulse(b);
        }
    }

    /**
     * The line says something new: it comes in from a little below, fading up (ColorOS 17: content flows in, it does
     * not just swap) -- a whole new message more, only a number changing ("Frei für 5 km" to 4 km) a mere nudge.
     */
    private static void lineChanged(TextView v, CharSequence was, CharSequence now) {
        try {
            if (!android.animation.ValueAnimator.areAnimatorsEnabled() || !v.isShown()) return;
            boolean other = !CardBrain.skeleton(was).equals(CardBrain.skeleton(now));
            v.animate().cancel();
            v.setTranslationY(dpf(v.getContext(), other ? 8 : 3));
            v.setAlpha(other ? 0f : 0.6f);
            v.animate().translationY(0f).alpha(1f).setDuration(Motion.ms(other ? 260 : 180)).setInterpolator(Look.Motion.ENTER).start();
        } catch (Throwable t) {
            v.setTranslationY(0f);
            v.setAlpha(1f);
        }
    }

    // ---- small while there is nothing to tell ----------------------------------------------------------

    /** Whether the card is small (a button with the symbol, a tick or a wait, the dot), and when something last went on. */
    private static boolean mini;
    private static long lastActivity = SystemClock.uptimeMillis();
    /** After something went on (a tap, news, another mode), the card stays big this long before it is small again. */
    private static final long MINI_AFTER_MS = 1500;
    private static boolean folded;
    private static long foldedAlert, foldedAhead, quietNavSince;

    /** Manual folding is independent of route coverage and of the automatic folding preference. */
    private static void foldByHand(CardView b) {
        if (panelOpen) setPanelNow(false);
        if (wide) setWideNow(false, false);
        if (hintOn) HINT_END.run();
        if (isOpen(b.explain)) EXPLAIN_END.run();
        setOpen(b.alert, false);
        setOpen(b.report, false);
        setOpen(b.avoid, false);
        folded = true;
        foldedAlert = alertOn ? alertId : Long.MIN_VALUE;
        foldedAhead = aheadOn ? hId : Long.MIN_VALUE;
        setMini(b, true);
    }

    private static boolean holdFold() {
        if (!folded) return false;
        if (!alertOn) foldedAlert = Long.MIN_VALUE;
        if (!aheadOn) foldedAhead = Long.MIN_VALUE;
        return CardDynamics.stayFolded(alertOn, alertId, foldedAlert, aheadOn, hId, foldedAhead);
    }
    /** As before, with the cameras in view counted on the map (its setting): small after a short look at the count. */
    private static final long MINI_AFTER_COUNTING_MS = 2400;

    /** Something went on (a touch, new text, another mode): the card stays big a while. */
    private static void activity() {
        lastActivity = SystemClock.uptimeMillis();
    }

    /** From the card itself: touched. */
    static void cardTouched() {
        quietNavSince = 0;
        activity();
        if (panelOpen) {
            BlitzerDe.MAIN.removeCallbacks(PANEL_CLOSE);
            BlitzerDe.MAIN.postDelayed(PANEL_CLOSE, panelMs());
        }
    }

    /**
     * Whether the card has nothing to tell now: the map without a route (unless the cameras in view are counted, as
     * chosen), a route with nothing on it -- known clear, or not known yet --, nothing within the preview's reach while navigating
     * or in the drive mode. Never with the pins off on the map, the warnings off on the way, a section control on.
     */
    private static boolean nothingToTell(CardView b, int m) {
        if (!BlitzerDe.ON) return false;
        if (m == M_MAP) return BlitzerDe.MAP;
        if (m == M_NAV || m == M_DRIVE) {
            // Unknown coverage is a neutral circle, never the green "route clear" check.
            return BlitzerWarn.sectionNow() == null && !alertOn && !aheadOn && !avoidOn && !reportOn
                    && !hintOn && !wide && outsideHorizon(b);
        }
        if (!BlitzerDe.routeLive()) return false;
        return foldable(b, m);
    }

    private static boolean foldable(CardView b, int m) {
        if (alertOn || aheadOn || avoidOn || reportOn || hintOn || wide || BlitzerWarn.sectionNow() != null) return false;
        if (m == M_MAP) return BlitzerDe.MAP;
        if (!aheadAllowed() || (m == M_DRIVE ? Drive.route() == null : !BlitzerDe.routeLive())) return false;
        double horizon = Math.max(5000, BlitzerDe.cardLead(BlitzerWarn.cruise()));
        return checked() >= horizon && outsideHorizon(b);
    }

    private static boolean outsideHorizon(CardView b) {
        double horizon = Math.max(5000, BlitzerDe.cardLead(BlitzerWarn.cruise()));
        List<Object[]> next = upcoming(b);
        return next.isEmpty() || (Double) next.get(0)[1] > horizon;
    }

    /**
     * Small or big, as things are: small when there is nothing to tell (nothingToTell) and nothing goes on -- no
     * warning, button, actions, note --, a few seconds after the last news or touch; big again at once for anything.
     */
    private static final Runnable FOLD_WHEN_QUIET = BlitzerBanner::miniCheck;

    private static void miniCheck() {
        BlitzerDe.MAIN.removeCallbacks(FOLD_WHEN_QUIET);
        CardView b = box.get();
        if (b == null || b.getParent() == null) return;
        if (mini && BlitzerDe.CHIP && BlitzerDe.ON && holdFold()) {
            miniFace(b);
            return;
        }
        if (!BlitzerDe.CARD_MINI || !BlitzerDe.CHIP || !BlitzerDe.ON) {
            if (mini) setMini(b, false);
            return;
        }
        int m = mode();
        boolean busy = alertOn || aheadOn || avoidOn || reportOn || panelOpen || wide || covered || hintOn || dragging
                || isOpen(b.explain) || (passLine != null && SystemClock.uptimeMillis() < passUntil)
                || (wazeLine != null && SystemClock.uptimeMillis() < wazeUntil);
        boolean explain = attention.hold((int) freshness()[0], SystemClock.uptimeMillis());
        boolean nothing = !busy && !explain && nothingToTell(b, m);
        // No room above Maps' sheet for the whole card: small at once (the button fits where the card does not), and
        // small while the sheet stays up -- big again it would not fit again.
        if (tucked && !busy && !mini) miniForSheet = true;
        if (lastSheet == 0 || busy) miniForSheet = false;
        long wait = m == M_MAP && BlitzerDe.CARD_IN_VIEW ? MINI_AFTER_COUNTING_MS : MINI_AFTER_MS;
        long now = SystemClock.uptimeMillis();
        boolean travelling = m == M_NAV || m == M_DRIVE;
        if (!nothing || !travelling) quietNavSince = 0;
        else if (quietNavSince == 0) quietNavSince = now;
        // GPS changes the distance text every second. Only user input or an event resets navigation idle time.
        long since = travelling ? quietNavSince : lastActivity;
        long remaining = wait - (now - since);
        boolean want = !busy && (miniForSheet || (nothing && remaining <= 0));
        if (!mini && !want && !busy && (nothing || explain))
            BlitzerDe.MAIN.postDelayed(FOLD_WHEN_QUIET, explain ? 500 : Math.max(1, remaining));
        if (want != mini) setMini(b, want);
        else if (mini) miniFace(b);
    }

    /** Small because Maps' sheet left no room for the whole card (until the sheet goes down). */
    private static boolean miniForSheet;

    /**
     * The small card's ring, driving (navigation or the drive mode): how far the next camera on the way has come
     * towards the card's reach (CardBrain.ringOf); -1 standing on the map or with nothing on the way.
     */
    private static float miniRing(int m) {
        if ((m != M_NAV && m != M_DRIVE) || !aheadAllowed() || BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) return -1f;
        try {
            List<Object[]> ahead = m == M_DRIVE ? driveList() : routeList();
            int lead = BlitzerDe.cardLead(BlitzerWarn.cruise());
            for (Object[] o : ahead) {
                if (((BlitzerDe.Cam) o[0]).hazard()) continue;
                return CardBrain.ringOf((Double) o[1], lead);
            }
        } catch (Throwable t) {
            BlitzerDe.log("card ring: " + t);
        }
        return -1f;
    }

    /**
     * The small card's face: Blitzer.de's camera (the drive mode's car while it runs, a crossed-out bell while muted);
     * a tick for a route known clear, else the seconds until the next try while one waits; the freshness's dot.
     */
    private static void miniFace(CardView b) {
        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
        int m = mode();
        int glyph = muted ? Icons.MUTED : Drive.on() && m != M_NAV && m != M_ROUTE ? Icons.CAR : Icons.CAMERA_FIXED;
        boolean clear = !muted && m != M_MAP && aheadAllowed() && routeClear()
                && ((m != M_NAV && m != M_DRIVE) || checked() >= Math.max(5000, BlitzerDe.cardLead(BlitzerWarn.cruise())))
                && nothingToTell(b, m) && upcoming(b).isEmpty();
        long[] f = freshness();
        String wait = f[0] == BlitzerDe.FRESH_LIMIT || f[0] == BlitzerDe.FRESH_OFFLINE ? CardBrain.waitShort(f[1] - System.currentTimeMillis()) : "";
        CharSequence st = statusLine();
        int dot = dotColor(st);
        int waitColor = f[0] == BlitzerDe.FRESH_OFFLINE ? DOT_RED : DOT_AMBER;
        b.face.set(glyph, clear, wait, waitColor, dot, dot == DOT_BLUE);
        b.face.setRing(miniRing(m));
        // Fresh data just came (it was loading): a light goes over the symbol once.
        if (miniFreshWas == BlitzerDe.FRESH_LOADING && (f[0] == BlitzerDe.FRESH_NOW || f[0] == BlitzerDe.FRESH_OLDER)) b.face.glint();
        miniFreshWas = f[0];
        String what = muted ? BlitzerDe.t("stumm", "muted") : clear ? CardBrain.spoken(b.main.getText()) : BlitzerDe.sourceLabel();
        b.face.setContentDescription("Blitzer.de: " + what + ", " + CardBrain.spoken(st) + BlitzerDe.t(" – antippen: öffnen", " – tap: open"));
        if (mini) b.setContentDescription(b.face.getContentDescription());
        if (wait.endsWith(" s")) {
            BlitzerDe.MAIN.removeCallbacks(WAIT_TICK);
            BlitzerDe.MAIN.postDelayed(WAIT_TICK, 1000);
        }
    }

    /** The small card's size: as Maps' own buttons on the right, else the usual 48 dp touch target. */
    private static int miniSize(Context c) {
        int px = mapsButton;
        int least = dp(c, 44), most = dp(c, 64);
        return px >= least && px <= most ? px : dp(c, 48);
    }

    /** The width of Maps' square buttons at the right edge, as last seen (pixels; 0: none seen yet). */
    private static int mapsButton;

    /**
     * The card small ([on]): a button as Maps' own -- as big, as round or as square as they are -- with the symbol, a
     * tick or a wait, the dot, its right edge where it was; or big again. Both animated: the width glides, the corners
     * follow, the contents fade across.
     */
    private static void setMini(CardView b, boolean on) {
        try {
            if (on && b.worksBadge) worksBadge(b, false);
            mini = on;
            if (!on) { folded = false; quietNavSince = 0; }
            Trace.event(on ? "card: small (nothing to tell)" : "card: big again");
            Context c = b.getContext();
            boolean bloom = bloomNext;
            bloomNext = false;
            if (on) {
                if (panelOpen) setPanel(false);
                if (gliding != null) gliding.cancel();
                // The row holds the button's face: there, whatever folded it away.
                hushed = false;
                unfold(b.idle, View.VISIBLE);
                unfold(b.ruleBox, View.VISIBLE);
                show(b.aPip, View.GONE);
                int size = miniSize(c);
                b.face.setSize(size);
                miniFace(b);
                setOpen(b.extra, false);
                setOpen(b.band, false);
                b.setContentDescription(b.face.getContentDescription());
                if (morphable(b, false)) {
                    // Fließend (the design): the card shrinks into the button -- what it says goes first, sliding
                    // away, then its shape closes round the symbol, its edge narrowing into the button's ring. The
                    // button as such at its end (miniLayout).
                    morph(b, false, size, false);
                } else {
                    clearMorph(b);   // a morph half way (now spread, held ...): over, the button at once
                    miniLayout(b, size, true);
                }
                // Its place in Maps' column known from the last look: there at once, as it narrows (not a second later).
                if (slotAt > 0 && SystemClock.uptimeMillis() - slotAt < 3000 && !dragging) moveAside(b, slotDx, slotDy);
            } else {
                // Fließend (the design): the button grows into the card in one movement -- its shape widening and
                // rounding into the card's, its ring stretching into the card's edge, its symbol gliding to its place in
                // the card and taking its disc there; what the card says slides in after it. Without movement (or not
                // laid out): the card at once, its symbol gliding as before.
                boolean morph = morphable(b, true);
                int from = b.face.getWidth();
                int size = morphing != null ? b.mSize : from > 0 ? from : miniSize(c);
                if (!morph) clearMorph(b);   // a morph half way (now spread, held ...): over, the card at once
                android.graphics.drawable.BitmapDrawable symbol = morph ? null : snapshot(b.face);
                b.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
                if (morph) {
                    if (cornering != null) cornering.cancel();
                    b.shape.setCornerRadius(dpf(c, Look.cornerDp(24)));
                } else {
                    corners(b, dpf(c, Look.cornerDp(24)));
                }
                show(b.face, View.GONE);
                show(b.texts, View.VISIBLE);
                show(b.refresh, View.VISIBLE);
                b.texts.animate().cancel();
                if (morph) {
                    b.texts.setAlpha(1f);
                    b.texts.setTranslationX(0f);
                } else {
                    b.texts.setAlpha(0f);
                    b.texts.setTranslationX(dpf(c, 12));
                    b.texts.animate().alpha(1f).translationX(0f).setStartDelay(60).setDuration(Motion.ms(220))
                            .setInterpolator(Look.Motion.ENTER).withEndAction(() -> b.texts.animate().setStartDelay(0)).start();
                }
                bigSince = SystemClock.uptimeMillis();
                if (morph) morph(b, true, size, bloom);
                else if (symbol != null && from > 0) glideIn(b, symbol, from);
                // Grown out of its place in Maps' column: to its own place at once, gliding as it widens -- not first
                // big over Maps' buttons there until the next looks move it (a second or two, every time).
                if (evadeX != 0 || evadeY != 0) moveAside(b, 0, 0);
                activity();
                chipText = null;
                statusShown = null;
                line(b);   // then as wide as it needs (snug)
                // Morphing: as wide as it needs at once (laid out narrow for a frame, its texts would wrap and it would
                // be tall for nothing -- moved about for that).
                if (morph) snug(b, true);
            }
            drivePill(b);   // small: the drive mode's button folds away with the rest
        } catch (Throwable t) {
            BlitzerDe.log("card small: " + t);
            // Whatever went wrong: no morph left half way, the card as it should be.
            try {
                clearMorph(b);
                if (mini) miniLayout(b, miniSize(b.getContext()), false);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * The card as the button: its face alone, no padding, as round (or square) as Maps' buttons, as wide as they are --
     * [animate]: the face springing in, its width and corners gliding (no morph); else all at once (a morph's end).
     */
    private static void miniLayout(CardView b, int size, boolean animate) {
        Context c = b.getContext();
        show(b.texts, View.GONE);
        show(b.refresh, View.GONE);
        show(b.pip, View.GONE);
        show(b.face, View.VISIBLE);
        b.setPadding(0, 0, 0, 0);
        float radius = size / 2f;
        b.face.animate().cancel();
        if (animate) {
            // The button comes out of the card as it narrows -- from the left, a little small, settling with a soft
            // spring -- instead of only fading in.
            b.face.setAlpha(0f);
            b.face.setPivotX(size / 2f);
            b.face.setPivotY(size / 2f);
            b.face.setScaleX(0.82f);
            b.face.setScaleY(0.82f);
            b.face.setTranslationX(-dpf(c, 18));
            b.face.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f).setDuration(Motion.ms(260))
                    .setInterpolator(new android.view.animation.OvershootInterpolator(Motion.tension(1.2f))).start();
            corners(b, radius);
            widthTo(b, size);
            return;
        }
        b.face.setAlpha(1f);
        b.face.setScaleX(1f);
        b.face.setScaleY(1f);
        b.face.setTranslationX(0f);
        if (cornering != null) cornering.cancel();
        b.shape.setCornerRadius(radius);
        if (widener != null) widener.cancel();
        if (b.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
            if (b.getParent() instanceof View && ((View) b.getParent()).getWidth() > 0) anchorRight(b, lp, (View) b.getParent());
            lp.width = size;
            b.setLayoutParams(lp);
        }
    }

    // ---- Fließend: the button grows into the card, the card shrinks back into it -----------------------

    /** The morph running (null: none). */
    private static android.animation.ValueAnimator morphing;
    /** The warning zone's purple bloom over the button as it starts to grow (Licht-Ring), running. */
    private static android.animation.ValueAnimator blooming;
    /** The next growing is for a warning: the button's ring blooms purple first. */
    private static boolean bloomNext;
    /** The symbol steps out once the card has grown (stepOut waits for the morph). */
    private static boolean stepAfterMorph;
    /** The morph's picture over the card. */
    private static MorphLook morphLook;

    /** Whether the card can morph now ([grow]: out of the button): moving wanted, in view, laid out, not held or spread. */
    private static boolean morphable(CardView b, boolean grow) {
        try {
            if (!android.animation.ValueAnimator.areAnimatorsEnabled() || dragging || wide || !b.isShown()
                    || b.getWidth() <= 0 || b.getHeight() <= 0 || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) return false;
            if (morphing != null) return true;   // turning round half way: on from where it is
            return grow ? b.face.getVisibility() == View.VISIBLE && b.face.getWidth() > 0 : b.face.getVisibility() != View.VISIBLE;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The morph between the button ([size] px, at the card's top right) and the card: [grow] out of it, else back
     * into it; [bloom]: the button's ring blooms purple first (a warning). The card is laid out as the card all the
     * while -- cut to the morph's shape, its contents faded and slid as the morph has them; the button's look, its
     * ring becoming the card's edge and the gliding symbol drawn over it (MorphLook). From where a morph running is.
     */
    private static void morph(CardView b, boolean grow, int size, boolean bloom) {
        Context c = b.getContext();
        float slide = dpf(c, 10);
        boolean fresh = morphing == null;
        float k0, bare0, a0, s0;
        if (fresh) {
            k0 = grow ? 0f : 1f;
            bare0 = grow ? 1f : 0f;
            a0 = grow ? 0f : 1f;
            s0 = grow ? 1f : 0f;
        } else {
            k0 = Math.max(0f, Math.min(1f, b.mK));
            bare0 = b.mBare;
            a0 = b.mAlpha;
            s0 = slide > 0 ? Math.max(0f, Math.min(1f, b.mDx / slide)) : 0f;
            android.animation.ValueAnimator old = morphing;
            morphing = null;
            old.cancel();
        }
        b.mSize = size;
        b.mFromR = size / 2f;
        b.mToR = dpf(c, Look.cornerDp(24));
        b.mK = k0;
        b.mBare = bare0;
        b.mAlpha = a0;
        b.mDx = s0 * slide;
        if (fresh) {
            // Its own edge held back (the morph draws it along its shape), everything cut to the morph's shape (its
            // shadow too), its symbol drawn by the morph while it glides.
            b.shape.setStroke(0, 0);
            b.setOutlineProvider(b.morphOutline);
            b.setClipToOutline(true);
            b.ring.setAlpha(0f);
            morphLook = new MorphLook(b);
            morphLook.setBounds(0, 0, Math.max(1, b.getWidth()), Math.max(1, b.getHeight()));
            b.getOverlay().add(morphLook);
        }
        b.invalidateOutline();
        b.invalidate();
        android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(0f, 1f);
        an.setDuration(CardDynamics.morphMs(grow, bloom, k0, a0, Motion.profile()));
        float[] m = new float[4];
        an.setInterpolator(new android.view.animation.LinearInterpolator());   // the morph's phases ease themselves
        if (grow && bloom && k0 < 0.01f) {
            // The warning zone reached: the button's ring turns purple and glows once before it grows (Licht-Ring).
            an.setStartDelay(Motion.ms(48));
            bloom(b);
        }
        MorphLook look = morphLook;
        an.addUpdateListener(x -> {
            if (morphing != x) return;
            try {
                CardBrain.morphFrame(m, grow, bloom, (Float) x.getAnimatedValue(), k0, bare0, a0, s0);
                b.mK = m[0];
                b.mBare = m[1];
                b.mAlpha = m[2];
                b.mDx = m[3] * slide;
                if (look != null) look.setBounds(0, 0, Math.max(1, b.getWidth()), Math.max(1, b.getHeight()));
                b.invalidateOutline();
                b.invalidate();
            } catch (Throwable t) {
                // A broken frame ends it: the card as it should be at once.
                BlitzerDe.log("card morph: " + t);
                x.cancel();
                endMorph(b, grow);
            }
        });
        an.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator x) {
                cancelled = true;
            }
            @Override public void onAnimationEnd(android.animation.Animator x) {
                if (!cancelled && morphing == an) endMorph(b, grow);
            }
        });
        morphing = an;
        an.start();
        Trace.event(grow ? "card: grows out of the button" : "card: shrinks into the button");
    }

    /** The warning zone's bloom over the button: its ring purple, a glow out and settling (1.1 s; the design's). */
    private static void bloom(CardView b) {
        if (blooming != null) blooming.cancel();
        android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(0f, 1f);
        an.setDuration(Motion.ms(370));
        an.setInterpolator(new android.view.animation.LinearInterpolator());
        an.addUpdateListener(x -> {
            b.face.setZone((Float) x.getAnimatedValue());
            b.invalidate();
        });
        an.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator x) {
                b.face.setZone(-1f);
                if (blooming == an) blooming = null;
                b.invalidate();
            }
        });
        blooming = an;
        an.start();
    }

    /** The morph done: [grown] the card as such, else the button as such -- its own outline, edge and symbol again. */
    private static void endMorph(CardView b, boolean grown) {
        morphing = null;
        try {
            if (!grown) miniLayout(b, b.mSize, false);
        } catch (Throwable t) {
            BlitzerDe.log("card morph end: " + t);
        }
        clearMorph(b);
        boolean step = stepAfterMorph;
        stepAfterMorph = false;
        // Grown for a warning: now its symbol steps out (it waited, not to pop while it glided).
        if (grown && step && steppedOutFor != Long.MIN_VALUE) stepOut(b, true);
        if (grown) snugSoon();
    }

    /** No morph on [b]: any left stopped, its outline, edge, symbol and contents its own again. Never throws. */
    private static void clearMorph(CardView b) {
        android.animation.ValueAnimator m = morphing;
        morphing = null;
        if (m != null) m.cancel();
        android.animation.ValueAnimator z = blooming;
        blooming = null;
        if (z != null) z.cancel();
        try {
            b.mK = -1f;
            b.mAlpha = 1f;
            b.mDx = 0f;
            b.mBare = 0f;
            if (morphLook != null) b.getOverlay().remove(morphLook);
            morphLook = null;
            b.setClipToOutline(false);
            b.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
            b.invalidateOutline();
            b.shape.setStroke(b.edgeW, b.edgeColor);
            b.ring.setAlpha(1f);
            b.face.setZone(-1f);
            b.invalidate();
        } catch (Throwable t) {
            BlitzerDe.log("card morph clear: " + t);
        }
    }

    /** The morph's picture over the card (its overlay): see drawMorph. Draws nothing it cannot. */
    private static final class MorphLook extends android.graphics.drawable.Drawable {
        private final CardView b;
        /** Its pen (made with it: nothing of Android's is made before a card is). */
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);

        MorphLook(CardView b) {
            this.b = b;
        }

        @Override
        public void draw(Canvas c) {
            try {
                drawMorph(c, b, pen);
            } catch (Throwable ignored) {
                // A frame of the morph lost, never Maps' picture.
            }
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * The morph's picture: the button's look where it was (its ring, its tick or wait, the warning zone's bloom),
     * fading as the card grows; its ring stretching into the card's edge (its colour into the edge's); the symbol
     * gliding between the button and its place in the card.
     */
    private static void drawMorph(Canvas c, CardView b, Paint pen) {
        float k = Math.max(0f, Math.min(1f, b.mK));
        int w = b.getWidth(), h = b.getHeight();
        float size = b.mSize;
        if (w <= 0 || h <= 0 || size <= 0) return;
        float fx = w - size, fcx = w - size / 2f, fcy = size / 2f;
        CardParts.MiniFace face = b.face;
        float faceA = 1f - CardDynamics.smooth(CardBrain.span(k, 0f, 0.42f));
        if (faceA > 0.01f) {
            int saved = c.saveLayerAlpha(fx, 0, w, size, Math.round(255 * faceA));
            c.translate(fx, 0);
            face.paint(c, size, size, false);
            c.restoreToCount(saved);
        }
        float fs = CardParts.MiniFace.ringStroke(size), rr = CardParts.MiniFace.ringRadius(size);
        int from = face.ringColor();
        boolean edge = b.edgeW > 0 && Look.alphaOf(b.edgeColor) > 0.01f;
        float ew = edge ? CardBrain.lerp(fs, b.edgeW, k) : fs;
        int col = edge ? Look.mix(from, b.edgeColor, k) : Look.alpha(from, Look.alphaOf(from) * (1f - CardBrain.span(k, 0.55f, 1f)));
        float ea = (1f - faceA) * Look.alphaOf(col);
        if (ea > 0.01f) {
            // As the card's own edge at its end: on its outline inset by half its width, its corners the card's.
            float inset = ew / 2f;
            float l = CardBrain.lerp(fcx - rr, inset, k), t = CardBrain.lerp(fcy - rr, inset, k);
            float r = CardBrain.lerp(fcx + rr, w - inset, k), bt = CardBrain.lerp(fcy + rr, h - inset, k);
            float rad = CardBrain.lerp(rr, b.mToR, k);
            pen.setShader(null);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(ew);
            pen.setColor(Look.alpha(col, ea));
            c.drawRoundRect(l, t, r, bt, rad, rad, pen);
        }
        drawMorphSymbol(c, b, k, fcx, fcy, size);
    }

    /**
     * The symbol on its way: from the button's middle (bare, as the button shows it) to the warning's ring in the card,
     * taking its disc and ring there (the button's symbol giving way to the warning's where they differ) -- or, no
     * warning, towards the refresh button, fading as what the card says comes.
     */
    private static void drawMorphSymbol(Canvas c, CardView b, float k, float fcx, float fcy, float size) {
        CardParts.MiniFace face = b.face;
        float gs = CardParts.MiniFace.glyphSize(size);
        int ink = face.ink();
        View r = b.ring;
        boolean ring = r.getVisibility() == View.VISIBLE && b.alert.getVisibility() == View.VISIBLE && isOpen(b.alert) && r.getWidth() > 0;
        int[] at = ring ? placeIn(r, b) : null;
        if (at != null) {
            float sx = r.getScaleX(), sy = r.getScaleY();
            float tcx = at[0] + r.getPivotX() + (r.getWidth() / 2f - r.getPivotX()) * sx;
            float tcy = at[1] + r.getPivotY() + (r.getHeight() / 2f - r.getPivotY()) * sy;
            float ts = Math.min(r.getWidth(), r.getHeight()) * sx;
            // The symbol follows a shallow arc inside the reveal, tangent to the text at rest.
            float x = CardBrain.lerp(fcx, tcx, k);
            float y = CardBrain.lerp(fcy, tcy, CardDynamics.smooth(k)) - size * 0.22f * k * (1f - k);
            float s = CardBrain.lerp(size, ts, k);
            boolean other = b.ring.glyph() != face.glyph();
            float swap = other ? CardBrain.span(k, 0.1f, 0.45f) : 1f;
            if (swap < 1f) Glyph.draw(c, face.glyph(), x, y, CardBrain.lerp(gs, ts * 0.464f, k), Look.alpha(ink, Look.alphaOf(ink) * (1f - swap)));
            if (swap > 0.01f) {
                int saved = swap < 1f ? c.saveLayerAlpha(x - s, y - s, x + s, y + s, Math.round(255 * swap)) : -1;
                try {
                    b.ring.drawAt(c, x, y, s, b.mBare, ink, gs);
                } finally {
                    if (saved >= 0) c.restoreToCount(saved);
                }
            }
            return;
        }
        int[] rf = b.refresh.getVisibility() == View.VISIBLE && b.refresh.getWidth() > 0 ? placeIn(b.refresh, b) : null;
        float tcx = rf != null ? rf[0] + b.refresh.getWidth() / 2f : b.getPaddingLeft() + gs / 2f;
        float tcy = rf != null ? rf[1] + b.refresh.getHeight() / 2f : b.getPaddingTop() + gs / 2f;
        float a = 1f - CardBrain.span(k, 0.2f, 0.75f);
        if (a > 0.01f) Glyph.draw(c, face.glyph(), CardBrain.lerp(fcx, tcx, k), CardBrain.lerp(fcy, tcy, k),
                CardBrain.lerp(gs, gs * 0.7f, k), Look.alpha(ink, Look.alphaOf(ink) * a));
    }

    /** The freshness the small card last showed (to see fresh data come). */
    private static long miniFreshWas = -1;

    /** When the card last grew from the button (uptime): the strip opening just then grows out of it. */
    private static long bigSince;
    private static android.animation.ValueAnimator gliding;

    /** What [v] shows now, as a picture (null when it is not laid out or shown). */
    private static android.graphics.drawable.BitmapDrawable snapshot(View v) {
        try {
            if (v.getVisibility() != View.VISIBLE || v.getWidth() <= 0 || v.getHeight() <= 0) return null;
            android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(v.getWidth(), v.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
            v.draw(new android.graphics.Canvas(bm));
            return new android.graphics.drawable.BitmapDrawable(v.getResources(), bm);
        } catch (Throwable t) {
            return null;
        }
    }

    /** [part]'s place inside [b] (pixels from its top left), through the layouts between; null when it is none of b's. */
    private static int[] placeIn(View part, View b) {
        int x = 0, y = 0;
        View v = part;
        while (v != null && v != b) {
            x += v.getLeft() + Math.round(v.getTranslationX());
            y += v.getTop() + Math.round(v.getTranslationY());
            android.view.ViewParent p = v.getParent();
            v = p instanceof View ? (View) p : null;
        }
        return v == b ? new int[]{x, y} : null;
    }

    /**
     * The button's [symbol] (as it was, [from] px square, at the card's right edge) glides over the card to the warning's
     * ring where that shows -- which comes in under it as it lands -- else to the card's start, fading as it goes.
     */
    private static void glideIn(CardView b, android.graphics.drawable.BitmapDrawable symbol, int from) {
        try {
            if (gliding != null) gliding.cancel();
            b.getOverlay().add(symbol);
            android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(0f, 1f);
            an.setDuration(Motion.ms(320));
            an.setInterpolator(Look.Motion.CHANGE);
            an.addUpdateListener(x -> {
                try {
                    float t = (Float) x.getAnimatedValue();
                    int w = b.getWidth();
                    boolean ring = b.ring.getVisibility() == View.VISIBLE && isOpen(b.alert) && b.ring.getWidth() > 0;
                    int[] at = ring ? placeIn(b.ring, b) : null;
                    float tx = at != null ? at[0] : b.getPaddingLeft(), ty = at != null ? at[1] : b.getPaddingTop();
                    float ts = at != null ? b.ring.getWidth() : from * 0.7f;
                    float l = (w - from) + (tx - (w - from)) * t, top = ty * t, size = from + (ts - from) * t;
                    symbol.setBounds(Math.round(l), Math.round(top), Math.round(l + size), Math.round(top + size));
                    symbol.setAlpha(Math.round(255 * (1f - t * t)));
                    if (ring) b.ring.setAlpha(Math.min(1f, Math.max(0f, (t - 0.45f) / 0.55f)));
                } catch (Throwable e) {
                    // Never a broken frame: the picture goes, the ring shows as it is.
                    x.cancel();
                }
            });
            an.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator x) {
                    b.getOverlay().remove(symbol);
                    b.ring.setAlpha(1f);
                    if (gliding == an) gliding = null;
                }
            });
            gliding = an;
            an.start();
        } catch (Throwable t) {
            b.ring.setAlpha(1f);
            BlitzerDe.log("card glide in: " + t);
        }
    }

    /** The strip opening just after the card grew from the button: it stretches out from the right, as the ring's light. */
    private static void stretchIn(View band) {
        try {
            int w = band.getWidth() > 0 ? band.getWidth() : innerWidth(band);
            band.setPivotX(w);
            band.setScaleX(0.06f);
            band.animate().scaleX(1f).setDuration(Motion.ms(380)).setInterpolator(Look.Motion.ENTER).start();
        } catch (Throwable t) {
            band.setScaleX(1f);
        }
    }

    private static android.animation.ValueAnimator cornering;

    /** The card's corners to [px], smoothly (the button's round to the card's and back). */
    private static void corners(CardView b, float px) {
        if (cornering != null) cornering.cancel();
        if (morphing != null) {
            b.shape.setCornerRadius(px);   // morphing: the morph's shape rounds itself
            return;
        }
        float from = b.shape.getCornerRadius();
        if (Math.abs(from - px) < 0.5f) return;
        cornering = android.animation.ValueAnimator.ofFloat(from, px);
        cornering.setDuration(170);
        cornering.setInterpolator(Look.Motion.CHANGE);
        cornering.addUpdateListener(an -> b.shape.setCornerRadius((Float) an.getAnimatedValue()));
        cornering.start();
    }

    /** Where the width's animation goes (pixels): asked again for the same, it runs on rather than starting over. */
    private static int widenTarget;

    /** The card's width animated to [to], its right edge staying where it is. */
    private static void widthTo(CardView b, int to) {
        if (!(b.getLayoutParams() instanceof FrameLayout.LayoutParams) || !(b.getParent() instanceof View)) return;
        View parent = (View) b.getParent();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        if (parent.getWidth() > 0) anchorRight(b, lp, parent);
        if (morphing != null) {
            // Morphing: its width at once -- the morph's shape is what moves (no second movement under it).
            if (widener != null) widener.cancel();
            if (lp.width != to) {
                lp.width = to;
                b.setLayoutParams(lp);
            }
            return;
        }
        int from = lp.width > 0 ? lp.width : b.getWidth() > 0 ? b.getWidth() : cardWidth;
        if (widener != null && widener.isRunning() && widenTarget == to) return;
        if (widener != null) widener.cancel();
        if (from == to) return;
        widenTarget = to;
        widener = android.animation.ValueAnimator.ofInt(from, to);
        widener.setDuration(160);
        widener.setInterpolator(Look.Motion.CHANGE);
        widener.addUpdateListener(an -> {
            FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) b.getLayoutParams();
            l.width = (Integer) an.getAnimatedValue();
            b.setLayoutParams(l);
        });
        widener.start();
    }

    // ---- the dot explains itself ---------------------------------------------------------------------

    private static final Runnable EXPLAIN_END = () -> {
        CardView b = box.get();
        if (b != null) setOpen(b.explain, false);
    };

    /** Why the dot has its colour, as the card says it (BlitzerDe.cardFreshnessWhy, for the mode now). */
    private static CharSequence explainText(CardView b) {
        int m = mode();
        return Glyph.decorate(BlitzerDe.cardFreshnessWhy(m == M_ROUTE, m == M_NAV), false, b.dark);
    }

    /**
     * The explanation open: written again as it is now -- its seconds count down with the ones beside the dot (it used
     * to keep the ones from the tap: "18 s" by the dot, "weiter in 24 s" under it), and it tells what changed since.
     */
    private static void explainNow(CardView b) {
        if (!isOpen(b.explain) || b.explain.getVisibility() != View.VISIBLE) return;
        CharSequence now = explainText(b);
        if (TextUtils.equals(b.explain.getText(), now)) return;
        put(b.explain, now);
        resize(b.explain);
    }

    /** The status line tapped: not green, why (folding open for 12 s, 7 s at speed); green, as a tap on the card. */
    private static void statusTapped(CardView b) {
        activity();
        // Muted: the tap gives the sound back (the line says so).
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) {
            Activity a = host.get();
            if (a != null) {
                BlitzerWarn.muteAll(a, 0);
                b.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                android.widget.Toast.makeText(a, BlitzerDe.t("Warnungen wieder mit Ton", "Warnings with sound again"), android.widget.Toast.LENGTH_SHORT).show();
                Trace.event("card: unmuted by the status line");
                lastChipUpdate = 0;
                dataChanged();
            }
            return;
        }
        long[] f = freshness();
        // In words, a green line needs no explaining (a tap on it is one on the card); the dot alone always does.
        if (BlitzerDe.CARD_STATUS_TEXT && f[0] == BlitzerDe.FRESH_NOW && !isOpen(b.explain)) {
            b.performClick();
            return;
        }
        if (isOpen(b.explain)) {
            EXPLAIN_END.run();
            return;
        }
        put(b.explain, explainText(b));
        setOpen(b.explain, true);
        BlitzerDe.MAIN.removeCallbacks(EXPLAIN_END);
        // Long text is read standing or in town; at speed it goes sooner (eyes on the road): 12 s, from 60 km/h 7 s.
        float kmh = BlitzerWarn.speed();
        BlitzerDe.MAIN.postDelayed(EXPLAIN_END, !Float.isNaN(kmh) && kmh >= 60 ? 7_000 : 12_000);
        Trace.event("card: status explained");
    }

    // ---- once: what does not work here ------------------------------------------------------------

    private static boolean hintOn, hintsDone;
    private static final Runnable HINT_END = () -> {
        hintOn = false;
        CardView b = box.get();
        if (b != null) setOpen(b.hint, false);
    };

    /** A line in the card for 12 s (amber), tap: the settings' diagnosis. Each text once per start of Maps. */
    private static final java.util.Set<String> HINTS_SHOWN = new java.util.HashSet<>();

    static void hint(String text) {
        BlitzerDe.MAIN.post(() -> {
            CardView b = box.get();
            if (b == null || covered || text == null || !HINTS_SHOWN.add(text)) return;
            put(b.hint, Glyph.decorate("⚠ " + text, false, b.dark));
            hintOn = true;
            if (mini) setMini(b, false);
            if (!b.worksBadge) setOpen(b.hint, true);
            BlitzerDe.MAIN.removeCallbacks(HINT_END);
            BlitzerDe.MAIN.postDelayed(HINT_END, 12_000);
            Trace.event("card hint: " + text);
        });
    }

    /** Once per start of Maps: the patch's hooks missing in this Maps version, no location, the guard held back. */
    private static void hints(Activity a) {
        if (hintsDone) return;
        hintsDone = true;
        List<String> lost = new ArrayList<>();
        if (!Hooks.applied().isEmpty()) {
            if (!Hooks.has("pins")) lost.add(BlitzerDe.t("Pins auf der Karte", "pins on the map"));
            if (!Hooks.has("camera")) lost.add(BlitzerDe.t("Pins antippen, „Hier melden“, der Karte folgen", "tapping pins, \"report here\", following the map"));
            if (!Hooks.has("directions")) lost.add(BlitzerDe.t("Route und Sperrungen umfahren", "the route and avoiding closures"));
            if (!Hooks.has("navigation")) lost.add(BlitzerDe.t("Navigation erkennen", "knowing navigation"));
        }
        if (!lost.isEmpty()) {
            hint(BlitzerDe.t("In dieser Maps-Version geht nicht: ", "Not in this Maps version: ") + TextUtils.join(", ", lost)
                    + BlitzerDe.t(" (antippen: Diagnose)", " (tap: diagnostics)"));
            return;
        }
        if (a.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED
                && a.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            hint(BlitzerDe.t("Maps hat keinen Standort: keine Warnungen", "Maps has no location: no warnings"));
            return;
        }
        if (Pocket.on()) {
            try {
                android.os.PowerManager pm = (android.os.PowerManager) a.getSystemService(Context.POWER_SERVICE);
                long day = System.currentTimeMillis() / 86_400_000L;
                if (pm != null && !pm.isIgnoringBatteryOptimizations(a.getPackageName())
                        && BlitzerDe.prefs(a).getLong("blitzer_guard_hint_day", -1) != day) {
                    BlitzerDe.prefs(a).edit().putLong("blitzer_guard_hint_day", day).apply();
                    hint(BlitzerDe.t("Vibrationswarnung: Akku-Optimierung für Maps ausschalten, sonst kann das Handy sie beenden (antippen)",
                            "Vibration warning: switch battery optimisation off for Maps, or the phone may stop it (tap)"));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    // ---- out of the way of Maps' buttons ---------------------------------------------------------

    /** Where the card was moved out of the way to (pixels from its own place), and the animation getting it there. */
    private static int evadeX, evadeY;
    private static android.animation.AnimatorSet evading;
    private static boolean dragging;
    /** A place out of the way worked out but not moved to yet, and how many looks in a row it came out the same. */
    private static int evadeNextX, evadeNextY, evadeSeen;

    /**
     * Twice a second, not while navigating: Maps' own buttons, bars and cards under the card (drawn over the map, not
     * the map itself) -- the card moves below them (or to their left) while they stay, then back to its own place. Only
     * for what stays: a place is moved to when two looks in a row found it, and back only after three. Navigating the
     * card stays at its place for navigation (where it was put, or its own): nothing moves on the screen but the map,
     * and Maps' screen is not looked through while it drives the map along.
     */
    private static void evade(Activity a, CardView b) {
        if (Gps.navigatingNow()) {
            evadeNav(a, b);
            return;
        }
        // Not while it is moved, spread, its actions are open (they may reach over Maps' buttons for a moment), or a
        // finger moves the map (Maps' buttons come and go with it).
        if (dragging || wide || panelOpen || covered || faded || (b.getVisibility() != View.VISIBLE && !tucked) || !(b.getParent() instanceof View)
                || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            evadeSeen = 0;
            return;
        }
        View parent = (View) b.getParent();
        // Its top part counts (what it always shows): a warning folding open below does not push it around.
        int pw = parent.getWidth(), ph = parent.getHeight(), w = b.getWidth(), h = Math.min(b.getHeight(), dp(a, 120));
        if (pw == 0 || ph == 0 || w == 0 || h == 0) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        int left = (lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT ? pw - lp.rightMargin - w : lp.leftMargin;
        android.graphics.Rect home = new android.graphics.Rect(left, lp.topMargin, left + w, lp.topMargin + h);
        List<android.graphics.Rect> things = obstacles(a, pw, ph);
        int gap = dp(a, 8), dx = 0, dy = 0;
        android.graphics.Rect at = new android.graphics.Rect(home);
        // Big, where it would go small: ready for the moment it does (setMini glides there at once).
        noteSlot(a, things, ph, pw, lp);
        // Small in its own place: one more of Maps' round buttons, in their column with their spacing.
        android.graphics.Rect slot = mini && (chipX() < 0 || atEdge(chipX())) ? columnSlot(a, things, ph, home) : null;
        if (slot != null) at.set(slot);
        fitAt = 0;
        // Big: all of it clear of what stands in its stretch of the screen, at its side -- grown taller (a warning, the
        // dot's explanation) it grows upwards where there is room, rather than down over Maps' buttons or aside into the
        // map; and back to its place as it gets shorter.
        boolean placed = false;
        {
            // Small, the room is worked out for the card big (its width then): ready for the moment it grows (fitNow).
            int bigLeft = mini && (lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT ? home.right - Math.max(w, cardWidth) : home.left;
            List<int[]> spans = new ArrayList<>();
            int maxBottom = (lastSheet > 0 ? lastSheet : ph - dp(a, 96)) - gap;
            for (android.graphics.Rect r : things) {
                if (r.left >= home.right || r.right <= bigLeft) continue;
                if (lastSheet > 0 && r.top >= lastSheet - gap) continue;   // inside the sheet itself
                spans.add(new int[]{r.top, r.bottom});
            }
            int minTop = dp(a, 24) + gap, reach = Math.round(ph * 0.35f);
            fitSpans = spans;
            fitMinTop = minTop;
            fitMaxBottom = maxBottom;
            fitGap = gap;
            fitAt = SystemClock.uptimeMillis();
            if (slot == null) {
                int t = CardBrain.clearTop(home.top, b.getHeight(), minTop, maxBottom, spans, gap);
                if (t == CardBrain.NOWHERE || Math.abs(t - home.top) > reach) t = CardBrain.clearTop(home.top, h, minTop, maxBottom, spans, gap);
                if (t != CardBrain.NOWHERE && Math.abs(t - home.top) <= reach) {
                    at.offsetTo(home.left, t);
                    placed = true;
                }
            }
        }
        for (int round = 0; round < 3 && slot == null && !placed; round++) {
            int bottom = -1, leftmost = Integer.MAX_VALUE;
            for (android.graphics.Rect r : things) {
                if (!android.graphics.Rect.intersects(r, at)) continue;
                bottom = Math.max(bottom, r.bottom);
                leftmost = Math.min(leftmost, r.left);
            }
            if (bottom < 0) break;
            if (bottom + gap + h <= ph - dp(a, 96)) {
                at.offsetTo(at.left, bottom + gap);
            } else if (leftmost - gap - w >= gap) {
                at.offsetTo(leftmost - gap - w, at.top);
            } else {
                at.set(home);   // no room: stays where it is
                break;
            }
        }
        // Maps' sheet pulled half up (search results, a place): the whole card stays above its top edge -- moved up, and
        // left of Maps' buttons there; no room above it at all: out of sight until the sheet goes down again.
        int full = b.getHeight(), sheet = lastSheet;
        boolean tuck = false;
        if (slot == null && sheet > 0 && at.top + full > sheet - gap) {
            at.offsetTo(at.left, sheet - gap - full);
            for (int round = 0; round < 3; round++) {
                android.graphics.Rect whole = new android.graphics.Rect(at.left, at.top, at.right, at.top + full);
                int leftmost = Integer.MAX_VALUE;
                for (android.graphics.Rect r : things) {
                    if (r.top >= sheet - gap) continue;   // inside the sheet itself
                    if (android.graphics.Rect.intersects(r, whole)) leftmost = Math.min(leftmost, r.left);
                }
                if (leftmost == Integer.MAX_VALUE) break;
                if (leftmost - gap - w >= gap) at.offsetTo(leftmost - gap - w, at.top);
                else {
                    tuck = true;
                    break;
                }
            }
            if (at.top < dp(a, 56)) tuck = true;   // up under the search bar: no room
            // A warning is never put out of sight: then it stays where it was, over the sheet.
            if (tuck && (alertOn || aheadOn)) {
                tuck = false;
                at.set(home);
            }
        }
        if (tuck != tucked) {
            tucked = tuck;
            Trace.event(tuck ? "card: no room above Maps' sheet, out of sight" : "card: room again");
            render();
            if (tuck) {
                miniCheck();   // on the map: small at once -- the round button may well fit
                return;
            }
        }
        if (tuck) return;
        // While folding, the left edge still moves. The right edge is fixed throughout the animation.
        dx = slot != null ? slot.right - home.right : at.left - home.left;
        dy = at.top - home.top;
        // Keep hysteresis for large cards, but settle exactly on a measured button centre.
        int still = slot != null ? 1 : dp(a, 6);
        if (Math.abs(dx - evadeX) < still && Math.abs(dy - evadeY) < still) {
            evadeSeen = 0;
            return;
        }
        if (evadeSeen > 0 && Math.abs(dx - evadeNextX) < still && Math.abs(dy - evadeNextY) < still) {
            evadeSeen++;
        } else {
            evadeNextX = dx;
            evadeNextY = dy;
            evadeSeen = 1;
        }
        // Further out of the way at the second look; back (or less far) only once that stayed so a while. Just after
        // another mode (Maps' screen built anew for it), at the first look.
        boolean back = Math.abs(dx) + Math.abs(dy) < Math.abs(evadeX) + Math.abs(evadeY);
        boolean settling = SystemClock.uptimeMillis() < settleUntil;
        if (evadeSeen < (settling ? 1 : back ? 3 : 2)) return;
        evadeSeen = 0;
        moveAside(b, dx, dy);
    }

    /**
     * Navigating: only Maps' green banner at the top (the next turn, lanes, "then") is kept clear -- the card goes
     * below it, and back up when it gets short again. Maps' other buttons come and go too often there to dodge them.
     */
    private static void evadeNav(Activity a, CardView b) {
        if (dragging || wide || panelOpen || covered || faded || (b.getVisibility() != View.VISIBLE && !tucked) || !(b.getParent() instanceof View)
                || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            evadeSeen = 0;
            return;
        }
        View parent = (View) b.getParent();
        int pw = parent.getWidth(), ph = parent.getHeight(), h = Math.min(b.getHeight(), dp(a, 120));
        if (pw == 0 || ph == 0 || h == 0) return;
        List<android.graphics.Rect> things = obstacles(a, pw, ph);   // notes lastTopBar too
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        int gap = dp(a, 8), dy = 0, dx = 0;
        // Big, where it would go small: ready for the moment it does (setMini glides there at once).
        noteSlot(a, things, ph, pw, lp);
        if (b.worksBadge) {
            // Reserve the entire badge, including beside wide controls like "Melden". Never move it sideways
            // over the route. An open sheet can leave no slot: yield until the next look finds one.
            int right = pw - lp.rightMargin, left = right - b.getWidth();
            List<int[]> spans = new ArrayList<>();
            for (android.graphics.Rect r : things) {
                if (r.left < right + gap && r.right > left - gap) spans.add(new int[]{r.top, r.bottom});
            }
            int top = CardBrain.worksTop(lp.topMargin, b.getWidth(), b.getHeight(), lastTopBar,
                    lastSheet, ph, a.getResources().getDisplayMetrics().density, spans);
            tucked = top == CardBrain.NOWHERE;
            if (!tucked) {
                if (evading != null) evading.cancel();
                evadeSeen = evadeX = 0;
                evadeY = top - lp.topMargin;
                b.setTranslationX(0);
                b.setTranslationY(evadeY);
            }
            show(b, tucked ? View.INVISIBLE : View.VISIBLE);
            return;
        }
        // Small in its own place: one more of Maps' round buttons, in their column with their spacing.
        android.graphics.Rect slot = null;
        if (mini && (chipX() < 0 || atEdge(chipX())) && (lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT) {
            int homeLeft = pw - lp.rightMargin - b.getWidth();
            slot = columnSlot(a, things, ph, new android.graphics.Rect(homeLeft, lp.topMargin, homeLeft + b.getWidth(), lp.topMargin + h));
            if (slot != null) {
                dx = slot.right - (pw - lp.rightMargin);
                dy = slot.top - lp.topMargin;
            }
        }
        // Big at the right edge: it stays there, clear of Maps' column of round buttons (sound, search, report ...) --
        // grown taller (a warning, the dot's explanation) it grows upwards into the room under the green banner instead
        // of over the buttons, and back down as it gets shorter. It used to slide left of the column for that, into the
        // middle of the screen, over the map. Only where there is no room up there either does it still go aside.
        boolean placed = false;
        fitAt = 0;
        if ((lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT) {
            // Small, the room is worked out for the card big (its width then): ready for the moment it grows (fitNow).
            int right = pw - lp.rightMargin, left = right - (mini ? Math.max(b.getWidth(), cardWidth) : b.getWidth());
            List<int[]> spans = new ArrayList<>();
            int maxBottom = (lastSheet > 0 ? lastSheet : ph - dp(a, 96)) - gap;
            for (android.graphics.Rect r : things) {
                if (r.left >= right || r.right <= left) continue;
                // Maps' bar along the bottom (the time and distance left): the card ends above it.
                if (r.top > ph / 2 && r.width() > dp(a, 88)) maxBottom = Math.min(maxBottom, r.top - gap);
                // What hangs below the green banner in the card's stretch (the next turn after it, "Dann:", the lanes):
                // the card stays under that too, as it grows upwards.
                if (lastTopBar > 0 && r.top <= lastTopBar + dp(a, 12) && r.bottom > lastTopBar && r.bottom < ph / 2) {
                    spans.add(new int[]{r.top, r.bottom});
                    continue;
                }
                if (r.right < pw - dp(a, 28) || r.width() > dp(a, 88) || r.height() > dp(a, 88) || r.top < lastTopBar) continue;
                spans.add(new int[]{r.top, r.bottom});
            }
            int minTop = (lastTopBar > 0 ? lastTopBar : dp(a, 24)) + gap, reach = Math.round(ph * 0.4f);
            fitSpans = spans;
            fitMinTop = minTop;
            fitMaxBottom = maxBottom;
            fitGap = gap;
            fitAt = SystemClock.uptimeMillis();
            if (slot == null) {
                int t = CardBrain.clearTop(lp.topMargin, b.getHeight(), minTop, maxBottom, spans, gap);
                // Not all of it fits there: at least what it always shows (a long warning may reach over a button for a moment).
                if (t == CardBrain.NOWHERE || Math.abs(t - lp.topMargin) > reach) t = CardBrain.clearTop(lp.topMargin, h, minTop, maxBottom, spans, gap);
                if (t != CardBrain.NOWHERE && Math.abs(t - lp.topMargin) <= reach) {
                    dx = 0;
                    dy = t - lp.topMargin;
                    placed = true;
                }
            }
        }
        if (!placed && slot == null && lastTopBar > 0 && lp.topMargin < lastTopBar + gap && lastTopBar + gap + h <= ph - dp(a, 96)) dy = lastTopBar + gap - lp.topMargin;
        // No room at the right edge at all: the card keeps to the column's left, where there is room for it -- the
        // buttons stay reachable.
        if (!placed && slot == null && (lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT) {
            int right = pw - lp.rightMargin, left = right - b.getWidth(), top = lp.topMargin + dy, bottom = top + h;
            int column = Integer.MAX_VALUE;
            for (android.graphics.Rect r : things) {
                if (r.right < pw - dp(a, 28) || r.width() > dp(a, 88) || r.height() > dp(a, 88) || r.top < lastTopBar) continue;
                if (r.bottom <= top || r.top >= bottom) continue;
                column = Math.min(column, r.left);
            }
            if (column != Integer.MAX_VALUE && column - gap < right && left + (column - gap - right) >= gap) dx = column - gap - right;
        }
        // Navigation's sheet pulled up (its menu: search along the route, the route's list, traffic ...): above it when
        // there is room, else out of sight while it is up -- a warning stays, over it.
        int full = b.getHeight(), sheet = lastSheet;
        boolean tuck = false;
        if (slot == null && sheet > 0 && lp.topMargin + dy + full > sheet - gap) {
            int up = sheet - gap - full;
            if (up >= Math.max(dp(a, 56), lastTopBar + gap)) dy = up - lp.topMargin;
            else tuck = !(alertOn || aheadOn);
        }
        if (tuck != tucked) {
            tucked = tuck;
            Trace.event(tuck ? "card: navigation's sheet is up, out of sight" : "card: navigation's sheet down, back");
            render();
            if (tuck) {
                miniCheck();   // small at once: the button may well fit above the sheet
                return;
            }
        }
        if (tuck) return;
        int still = slot != null ? 1 : dp(a, 6);
        if (Math.abs(dx - evadeX) < still && Math.abs(dy - evadeY) < still) {
            evadeSeen = 0;
            return;
        }
        if (evadeSeen > 0 && Math.abs(dx - evadeNextX) < still && Math.abs(dy - evadeNextY) < still) evadeSeen++;
        else {
            evadeNextX = dx;
            evadeNextY = dy;
            evadeSeen = 1;
        }
        // Out of the way at the second look (a second apart); back only once that stayed so a while -- just after the
        // navigation started (its banner coming), at the first.
        boolean back = Math.abs(dx) + Math.abs(dy) < Math.abs(evadeX) + Math.abs(evadeY);
        boolean settling = SystemClock.uptimeMillis() < settleUntil;
        if (evadeSeen < (settling ? 1 : back ? 3 : 2)) return;
        evadeSeen = 0;
        moveAside(b, dx, dy);
    }

    /**
     * The bottom of a bar as wide as the screen at its top (navigation's green banner, the directions' from-and-to
     * panel), found by the last look at Maps' screen; 0: none. The card keeps below it.
     */
    private static int lastTopBar;

    /**
     * The free room at the card's side from the last look (evadeNav): what stands there ({top, bottom}), the band it
     * keeps inside, and when that was (uptime; 0: none) -- for the card growing or shrinking in between (fitNow).
     */
    private static List<int[]> fitSpans = new ArrayList<>();
    private static int fitMinTop, fitMaxBottom, fitGap;
    private static long fitAt;

    /** No room for the card above Maps' sheet: it is out of sight (rendered invisible) until there is again. */
    private static boolean tucked;

    /** The top of Maps' sheet pulled part way up, found by the last look at Maps' screen (obstacles); 0: none. */
    private static int lastSheet;
    private static long lastSheetAt;
    /** The screen's size for the look under way (collect). */
    private static int walkW, walkH;

    /** For the drive mode: Maps' sheet (search results, a place) is half up now -- the map is not pulled back to you. */
    static boolean sheetUpNow() {
        return lastSheet > 0 && SystemClock.uptimeMillis() - lastSheetAt < 2000 && box.get() != null;
    }

    /**
     * The card grew or shrank between two looks (a part folding open or shut): where the last look found room at its
     * side, its bottom stays clear of Maps' buttons -- it grows upwards, frame by frame with the fold, and back down to
     * its place as it gets shorter. Not while it moves otherwise: the next look sees to it then.
     */
    private static void fitNow(CardView b) {
        try {
            if (fitAt == 0 || SystemClock.uptimeMillis() - fitAt > 3000 || dragging || wide || panelOpen
                    || mini || tucked || evadeX != 0 || (evading != null && evading.isRunning())
                    || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
            if ((lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) != Gravity.RIGHT || b.getHeight() <= 0) return;
            int t = CardBrain.clearTop(lp.topMargin, b.getHeight(), fitMinTop, fitMaxBottom, fitSpans, fitGap);
            if (t == CardBrain.NOWHERE) return;   // all of it does not fit: the next look decides
            int dy = t - lp.topMargin;
            if (Math.abs(dy - b.getTranslationY()) < 1f) return;
            evadeY = dy;
            evadeSeen = 0;
            b.setTranslationY(dy);
        } catch (Throwable t) {
            BlitzerDe.log("card fit now: " + t);
        }
    }

    /** Where the card would sit small in Maps' column ([slotDx], [slotDy] from its own place), seen while big; when (0: none). */
    private static int slotDx, slotDy;
    private static long slotAt;

    /** Big at the right edge (or never moved): its place small in Maps' column, from this look -- for setMini. */
    private static void noteSlot(Activity a, List<android.graphics.Rect> things, int ph, int pw, FrameLayout.LayoutParams lp) {
        slotAt = 0;
        try {
            if (mini || !(chipX() < 0 || atEdge(chipX())) || (lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) != Gravity.RIGHT) return;
            int size = miniSize(a), homeLeft = pw - lp.rightMargin - size;
            android.graphics.Rect s = columnSlot(a, things, ph, new android.graphics.Rect(homeLeft, lp.topMargin, homeLeft + size, lp.topMargin + size));
            if (s == null) return;
            slotDx = s.left - homeLeft;
            slotDy = s.top - lp.topMargin;
            slotAt = SystemClock.uptimeMillis();
        } catch (Throwable ignored) {
        }
    }

    /** The card moved [dx], [dy] from its own place, smoothly. */
    private static void moveAside(View b, int dx, int dy) {
        evadeX = dx;
        evadeY = dy;
        Trace.event("card: out of the way by " + dx + "," + dy);
        logPlace("aside " + dx + "," + dy, b);
        if (evading != null) evading.cancel();
        android.animation.AnimatorSet set = new android.animation.AnimatorSet();
        set.playTogether(android.animation.ObjectAnimator.ofFloat(b, View.TRANSLATION_X, dx),
                android.animation.ObjectAnimator.ofFloat(b, View.TRANSLATION_Y, dy));
        // Fluid (ColorOS 17): it glides, slowing into place, a little quicker at speed.
        set.setDuration(Motion.ms(300));
        set.setInterpolator(Look.Motion.CHANGE);
        set.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator an) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator an) {
                // It grew or shrank on the way: clear of the buttons for its height now.
                CardView c = box.get();
                if (!cancelled && c == b) fitNow(c);
            }
        });
        evading = set;
        set.start();
    }

    /** The last place written to the log, so that the same is written once only (Diagnose: where the card went). */
    private static String placeLogged = "";

    /** Where the card is and why ([why]): to the log when it changed -- for the Diagnose page, rare by nature. */
    private static void logPlace(String why, View b) {
        try {
            if (!(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
            View parent = b.getParent() instanceof View ? (View) b.getParent() : null;
            String line = "card: " + why + " (right " + lp.rightMargin + ", top " + lp.topMargin + ", w " + lp.width
                    + (parent != null ? ", in " + parent.getWidth() + "x" + parent.getHeight() : "") + (mini ? ", small" : "") + ")";
            if (line.equals(placeLogged)) return;
            placeLogged = line;
            BlitzerDe.log(line);
        } catch (Throwable ignored) {
        }
    }

    /** The card back at its own place at once (a drag starts, it is built again). */
    private static void unevade(View b) {
        if (evading != null) evading.cancel();
        evadeX = evadeY = 0;
        evadeSeen = 0;
        fitAt = slotAt = 0;
        b.setTranslationX(0);
        b.setTranslationY(0);
    }

    /**
     * Maps' buttons, bars and small cards over the map (in its window, pixels): views drawn above the map's branch that
     * show something (a background) or take a touch -- not the clear layers as large as the map, not sheets over most of it.
     */
    private static List<android.graphics.Rect> obstacles(Activity a, int pw, int ph) {
        List<android.graphics.Rect> out = new ArrayList<>();
        lastSheet = 0;
        sheetView = new WeakReference<>(null);
        buttonsSeen = 0;
        COLUMN.clear();
        colMembers.clear();
        colSize = colCenterX = colStep = 0;
        controlsRight = compassTop = 0;
        lastTopBar = 0;
        lastSheetAt = SystemClock.uptimeMillis();
        walkW = pw;
        walkH = ph;
        readInsets(a, pw, ph);
        View s = NavPins.mapSurface(a);
        if (s == null) return out;
        long screen = (long) pw * ph;
        View child = s;
        android.view.ViewParent p = s.getParent();
        while (p instanceof ViewGroup && out.size() < 60) {
            ViewGroup g = (ViewGroup) p;
            int at = g.indexOfChild(child);
            for (int i = at + 1; i < g.getChildCount(); i++) collect(g.getChildAt(i), screen, out, 0);
            child = g;
            p = g.getParent();
        }
        if (controlsRight > 0 && compassTop > 0 && !Gps.navigatingNow()) {
            int[] layers = addLayers(COLUMN, Math.min(controlsRight, safeRight), compassTop,
                    lastSheet > 0 ? Math.min(lastSheet, safeBottom) : safeBottom,
                    a.getResources().getDisplayMetrics().density);
            // If there is no free slot, the usual collision check must still see Layers.
            if (layers != null && mini) out.add(new android.graphics.Rect(layers[0], layers[1], layers[2], layers[3]));
        }
        columnStats(a);
        // The round buttons' own size (the most common one, as they show), not the widest touch frame at the edge.
        if (colSize > 0) buttonsSeen = colSize;
        if (buttonsSeen > 0) {
            mapsButton = buttonsSeen;
            CardView b = box.get();
            if (b != null && mini && morphing == null && b.face.size() != miniSize(a)) {
                b.face.setSize(miniSize(a));
                corners(b, miniSize(a) / 2f);
                widthTo(b, miniSize(a));
            }
        }
        return out;
    }

    /** Maps' square buttons at the right edge seen in this look (the widest), 0: none. */
    private static int buttonsSeen;

    /** Positions in window coordinates, measured again on each look (also in split screen and landscape). */
    private static int controlsRight, compassTop, safeLeft, safeTop, safeRight, safeBottom;

    private static void readInsets(Activity a, int w, int h) {
        safeLeft = safeTop = 0;
        safeRight = w;
        safeBottom = h;
        android.view.WindowInsets in = a.getWindow().getDecorView().getRootWindowInsets();
        if (in == null) return;
        safeLeft = in.getSystemWindowInsetLeft();
        safeTop = in.getSystemWindowInsetTop();
        safeRight -= in.getSystemWindowInsetRight();
        safeBottom -= in.getSystemWindowInsetBottom();
        if (android.os.Build.VERSION.SDK_INT >= 28 && in.getDisplayCutout() != null) {
            android.view.DisplayCutout cut = in.getDisplayCutout();
            safeLeft = Math.max(safeLeft, cut.getSafeInsetLeft());
            safeTop = Math.max(safeTop, cut.getSafeInsetTop());
            safeRight = Math.min(safeRight, w - cut.getSafeInsetRight());
            safeBottom = Math.min(safeBottom, h - cut.getSafeInsetBottom());
        }
    }

    private static void resetColumn() {
        mapsButton = 0;
        edgeMargin = -1;
        slotAt = 0;
    }

    /**
     * Maps draws Layers and the lower buttons in a single Compose view. Its individual touch targets
     * are absent from the ViewGroup walk. The upper row starts at compass_container, which moves with
     * the omnibox and route header. Only use this geometry for the full-width Compose controls layer.
     */
    private static void measureControls(View v) {
        if (v.getId() == View.NO_ID || !(v instanceof ViewGroup)) return;
        String name;
        try {
            name = v.getResources().getResourceEntryName(v.getId());
        } catch (android.content.res.Resources.NotFoundException ignored) {
            return;
        }
        if ("compass_container".equals(name)) {
            v.getLocationInWindow(XY);
            compassTop = XY[1];
        } else if ("map_controls_container".equals(name)) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getVisibility() != View.VISIBLE || child.getAlpha() < 0.5f
                        || child.getWidth() < walkW * 0.85f || !child.getClass().getName().contains("Compose")) continue;
                child.getLocationInWindow(XY);
                controlsRight = XY[0] + child.getWidth();
                break;
            }
        }
    }

    /** The Layers touch frame is 48 dp, centred 33 dp from both edges of the controls area.
     * Prefer real buttons near it. A sheet's close button or the lower location controls belong
     * to other groups and must not shift this column, but still block a candidate in columnSlot. */
    static int[] addLayers(List<int[]> seen, int right, int top, int bottom, float density) {
        int size = Math.round(48 * density), inset = Math.round(9 * density);
        int x = right - inset - size, y = top + inset;
        if (x < 0 || top <= 0 || y + size > bottom || size <= 0) return null;
        seen.removeIf(m -> m[1] < top || m[3] > bottom || m[1] > y + 2 * size);
        for (int[] m : seen) {
            if (Math.abs(mid(m) - (y + size / 2)) <= size / 2) return null;
        }
        int[] layers = {x, y, x + size, y + size, x, y, x + size, y + size};
        seen.add(layers);
        return layers;
    }

    /**
     * Maps' buttons at the right edge in this look: {left, top, right, bottom} of what shows (shownPart), then the same
     * of the view taking the touch -- window pixels.
     */
    private static final List<int[]> COLUMN = new ArrayList<>();
    /** Maps' column on the right from the last look, its members by their middle (top to bottom); none: empty. */
    private static final List<int[]> colMembers = new ArrayList<>();
    /** The column's round buttons: their size, the middle of the column, the step from one middle to the next (px; 0: none). */
    private static int colSize, colCenterX, colStep;
    private static String colLogged = "";

    /**
     * What of Maps' button [v] (at [x],[y], [w] x [h] in the window) shows: its background without the background's own
     * insets (a round button drawn smaller than its touch frame), or the painted view inside a frame that only takes
     * the touch; else the view itself.
     */
    private static int[] shownPart(View v, int x, int y, int w, int h) {
        int[] all = {x, y, x + w, y + h};
        try {
            android.content.Context c = v.getContext();
            android.graphics.drawable.Drawable bg = v.getBackground();
            if (paints(bg)) {
                android.graphics.Rect pad = new android.graphics.Rect();
                if (!bg.getPadding(pad)) return all;
                int l = x + pad.left, t = y + pad.top, r = x + w - pad.right, b = y + h - pad.bottom;
                boolean round = Math.abs((r - l) - (b - t)) <= dp(c, 6);
                return r - l >= w * 0.6f && b - t >= h * 0.6f && round ? new int[]{l, t, r, b} : all;
            }
            View inner = paintedInside(v, w, h, 0);
            if (inner == null) return all;
            int[] xy = new int[2];
            inner.getLocationInWindow(xy);
            return new int[]{xy[0], xy[1], xy[0] + inner.getWidth(), xy[1] + inner.getHeight()};
        } catch (Throwable t) {
            return all;
        }
    }

    /** Whether [bg] paints something (not a clear or nearly clear colour). */
    private static boolean paints(android.graphics.drawable.Drawable bg) {
        return bg != null && bg.getOpacity() != android.graphics.PixelFormat.TRANSPARENT
                && !(bg instanceof android.graphics.drawable.ColorDrawable
                && android.graphics.Color.alpha(((android.graphics.drawable.ColorDrawable) bg).getColor()) < 16);
    }

    /** A painted view inside [v] (at most three levels down) that is most of its [w] x [h]; null: none. */
    private static View paintedInside(View v, int w, int h, int depth) {
        if (!(v instanceof ViewGroup) || depth > 2) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View k = g.getChildAt(i);
            if (k.getVisibility() != View.VISIBLE) continue;
            if (paints(k.getBackground()) && k.getWidth() >= w * 0.6f && k.getHeight() >= h * 0.6f) return k;
            View deeper = paintedInside(k, w, h, depth + 1);
            if (deeper != null) return deeper;
        }
        return null;
    }

    /**
     * Maps' column of buttons on the right, from this look's members (column()); the card's size follows it.
     */
    private static void columnStats(Context c) {
        colSize = colCenterX = colStep = 0;
        colMembers.clear();
        int[] col = column(COLUMN, colMembers, dp(c, 12), dp(c, 6), dp(c, 16));
        if (col == null) return;
        colSize = col[0];
        colCenterX = col[1];
        colStep = col[2];
        // How far in Maps' buttons stand from the right edge: a card put at the edge stands as far in.
        int rightmost = 0;
        for (int[] m : colMembers) rightmost = Math.max(rightmost, m[2]);
        int margin = walkW - rightmost;
        if (rightmost > 0 && rightmost <= safeRight && safeRight - rightmost <= dp(c, 40)) edgeMargin = margin;
        String key = colMembers.size() + "/" + colSize + "/" + colStep;
        if (!key.equals(colLogged)) {
            colLogged = key;
            BlitzerDe.log("card: Maps' column " + colMembers.size() + " buttons, size " + colSize + " px, step " + colStep + " px");
        }
    }

    /**
     * Maps' column from the buttons [seen] at the right edge ({left, top, right, bottom} of what shows, then of the
     * touch frame): those whose right edges line up (within [tol]) go into [kept], top to bottom; returns {size,
     * middle, step} -- the size and middle of the round ones (the most common, not the widest: within [squareTol] of
     * square), the step from one middle to the next where they stand one above the other, else their size and
     * [gapIfAlone]. null: no round button among them.
     */
    static int[] column(List<int[]> seen, List<int[]> kept, int tol, int squareTol, int gapIfAlone) {
        kept.clear();
        if (seen.isEmpty()) return null;
        List<Integer> rights = new ArrayList<>();
        for (int[] m : seen) rights.add(m[2]);
        int right = median(rights);
        List<Integer> sizes = new ArrayList<>(), middles = new ArrayList<>();
        for (int[] m : seen) {
            if (Math.abs(m[2] - right) > tol) continue;
            kept.add(m);
            int w = m[2] - m[0], h = m[3] - m[1];
            if (Math.abs(w - h) <= squareTol) {
                sizes.add(w);
                middles.add((m[0] + m[2]) / 2);
            }
        }
        if (sizes.isEmpty()) {
            kept.clear();
            return null;
        }
        int size = median(sizes), middle = median(middles);
        java.util.Collections.sort(kept, (x, y) -> Integer.compare(x[1] + x[3], y[1] + y[3]));
        List<Integer> steps = new ArrayList<>();
        for (int i = 1; i < kept.size(); i++) {
            // Neighbours: the gap between what shows at most half a button (Maps' own is a third of one).
            int gap = kept.get(i)[1] - kept.get(i - 1)[3];
            if (gap >= 0 && gap <= size / 2) steps.add(mid(kept.get(i)) - mid(kept.get(i - 1)));
        }
        return new int[]{size, middle, steps.isEmpty() ? size + gapIfAlone : median(steps)};
    }

    private static int mid(int[] m) {
        return (m[1] + m[3]) / 2;
    }

    private static int median(List<Integer> v) {
        List<Integer> s = new ArrayList<>(v);
        java.util.Collections.sort(s);
        return s.get(s.size() / 2);
    }

    /**
     * Small and in its own place (never moved by hand): the card as one more of Maps' round buttons on the right --
     * their size, its middle on their column, one step above or below a run of them (so the same gap as between
     * theirs), the free place nearest its own. null: no column in the last look, or no free place by it within reach.
     */
    private static android.graphics.Rect columnSlot(Context c, List<android.graphics.Rect> things, int ph,
                                                    android.graphics.Rect home) {
        int size = miniSize(c);   // the small card's own size (theirs, where it is in range)
        int gap = dp(c, 8), top = Math.max(safeTop, Math.max(lastTopBar, dp(c, 24))) + gap;
        int bottom = Math.min(safeBottom, lastSheet > 0 ? lastSheet : ph) - gap;
        if (colSize <= 0 || colStep <= 0 || colMembers.isEmpty()) {
            // No measurable column. Keep the saved height, clear of the cutout and system bars.
            int right = Math.min(home.right, safeRight - gap);
            int y = Math.max(top, Math.min(home.top, bottom - size));
            if ((right == home.right && y == home.top) || right - size < safeLeft || y + size > bottom) return null;
            android.graphics.Rect fallback = new android.graphics.Rect(right - size, y, right, y + size);
            for (android.graphics.Rect t : things) if (android.graphics.Rect.intersects(fallback, t)) return null;
            return fallback;
        }
        List<int[]> blockers = new ArrayList<>();
        outer:
        for (android.graphics.Rect t : things) {
            for (int[] m : colMembers) {
                if (t.left == m[4] && t.top == m[5] && t.right == m[6] && t.bottom == m[7]) continue outer;   // theirs
            }
            blockers.add(new int[]{t.left, t.top, t.right, t.bottom});
        }
        int[] r = slot(colMembers, size, colCenterX, colStep, home.top + size / 2, top, bottom,
                Math.round(ph * 0.3f), blockers, Math.max(colStep - colSize, dp(c, 8)) / 2);
        return r == null || r[0] < safeLeft || r[2] > safeRight ? null : new android.graphics.Rect(r[0], r[1], r[2], r[3]);
    }

    /**
     * Where one more button of [size] goes by the column [members] (top to bottom, see column()): its middle on
     * [middle], one [step] above the first or below the last of a run (neighbours one step apart); of those within
     * [top]..[bottom], within [reach] of [homeMid] and clear of [blockers] by [pad], the nearest to [homeMid].
     * {left, top, right, bottom}, or null.
     */
    static int[] slot(List<int[]> members, int size, int middle, int step, int homeMid, int top, int bottom, int reach,
                      List<int[]> blockers, int pad) {
        if (members.isEmpty() || size <= 0 || step <= 0) return null;
        int half = size / 2, bestD = Integer.MAX_VALUE, first = 0, gap = Math.max(0, step - size);
        int[] best = null;
        for (int i = 1; i <= members.size(); i++) {
            // A run: neighbours with about Maps' gap between what shows.
            if (i < members.size() && members.get(i)[1] - members.get(i - 1)[3] <= gap * 3 / 2 + pad) continue;
            int[] ends = {mid(members.get(first)) - step, mid(members.get(i - 1)) + step};
            first = i;
            for (int m : ends) {
                int[] r = {middle - half, m - half, middle - half + size, m - half + size};
                int d = Math.abs(m - homeMid);
                if (r[1] < top || r[3] > bottom || r[0] < 0 || d > reach || d >= bestD) continue;
                boolean free = true;
                for (int[] b : blockers) {
                    if (b[0] < r[2] + pad && b[2] > r[0] - pad && b[1] < r[3] + pad && b[3] > r[1] - pad) {
                        free = false;
                        break;
                    }
                }
                // Never on one of the column's own buttons (one of another size, further off than a step).
                for (int[] b : members) {
                    if (!free) break;
                    if (b[0] < r[2] && b[2] > r[0] && b[1] < r[3] && b[3] > r[1]) free = false;
                }
                if (!free) continue;
                bestD = d;
                best = r;
            }
        }
        return best;
    }
    /** Maps' sheet found by the last look (SHEET_WATCH follows where its top is, between the looks), and that top. */
    private static WeakReference<View> sheetView = new WeakReference<>(null);
    private static int watchedTop;

    /**
     * Whether [bg] surely paints a solid area: a colour, a shape or Material's shape in an opaque colour. Unknown
     * kinds are not (a gradient, a scrim).
     */
    private static boolean solid(android.graphics.drawable.Drawable bg) {
        try {
            if (bg instanceof android.graphics.drawable.ColorDrawable) {
                return android.graphics.Color.alpha(((android.graphics.drawable.ColorDrawable) bg).getColor()) >= 200;
            }
            if (bg.getOpacity() == android.graphics.PixelFormat.OPAQUE) return true;
            if (bg instanceof GradientDrawable && android.os.Build.VERSION.SDK_INT >= 24) {
                android.content.res.ColorStateList c = ((GradientDrawable) bg).getColor();
                return c != null && android.graphics.Color.alpha(c.getDefaultColor()) >= 200;
            }
            // Material's own shape (a bottom sheet's): its fill colour, by name.
            java.lang.reflect.Method fill = bg.getClass().getMethod("getFillColor");
            Object c = fill.invoke(bg);
            return c instanceof android.content.res.ColorStateList && android.graphics.Color.alpha(((android.content.res.ColorStateList) c).getDefaultColor()) >= 200;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Four times a second while Maps' sheet is known: has its top moved (pulled up or down)? Then the card looks
     * again at once -- out of sight as the sheet comes up, back as it goes down, not up to a second later.
     */
    private static final Runnable SHEET_WATCH = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            CardView b = box.get();
            if (b == null || b.getParent() == null) return;
            View sv = sheetView.get();
            if (sv != null && lastSheet > 0) {
                int top;
                if (!sv.isShown() || !sv.isAttachedToWindow()) {
                    top = 0;
                } else {
                    sv.getLocationInWindow(XY);
                    top = XY[1];
                }
                // Moved since it was last seen (once per move: the look then notes the new top).
                if (Math.abs(top - watchedTop) > dp(b.getContext(), 16)) {
                    watchedTop = top;
                    BlitzerDe.MAIN.removeCallbacks(COVER);
                    BlitzerDe.MAIN.post(COVER);
                }
            }
            BlitzerDe.MAIN.postDelayed(this, 250);
        }
    };

    /** Where a view is in its window (main thread only; one array for every look). */
    private static final int[] XY = new int[2];

    private static void collect(View v, long screen, List<android.graphics.Rect> out, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.5f || depth > 25 || out.size() >= 60) return;
        if (v == box.get() || v == searchButton.get() || v == edge.get() || v == driveButton.get()) return;
        int w = v.getWidth(), h = v.getHeight();
        if (w <= 0 || h <= 0) return;
        if (w >= walkW * 0.85f) measureControls(v);
        long area = (long) w * h;
        android.graphics.drawable.Drawable bg = v.getBackground();
        boolean painted = bg != null && bg.getOpacity() != android.graphics.PixelFormat.TRANSPARENT
                && !(bg instanceof android.graphics.drawable.ColorDrawable && android.graphics.Color.alpha(((android.graphics.drawable.ColorDrawable) bg).getColor()) < 16);
        // Maps' sheet pulled part way up (as wide as the screen, from the bottom up, painted): its top is noted, and
        // what is in it is no obstacle of its own -- the card keeps above the whole sheet (evade). In the same look.
        if (w >= walkW * 0.85f && bg != null && bg.getAlpha() >= 200
                && !(bg instanceof android.graphics.drawable.ColorDrawable && android.graphics.Color.alpha(((android.graphics.drawable.ColorDrawable) bg).getColor()) < 200)) {
            v.getLocationInWindow(XY);
            int top = XY[1];
            // Pulled up high (navigation's menu, a list nearly all the way up): a sheet too, when it is surely solid --
            // a clear layer as large as the screen must not hide the card.
            boolean high = top <= walkH * 0.12f && top > dp(v.getContext(), 24) && solid(bg);
            if (top + h >= walkH - 4 && (top > walkH * 0.12f || high) && top < walkH - dp(v.getContext(), 40)) {
                if (lastSheet == 0 || top < lastSheet) {
                    lastSheet = top;
                    watchedTop = top;
                    sheetView = new WeakReference<>(v);
                }
                return;
            }
            // A bar across the top (navigation's green banner, the directions' panel): an obstacle as wide as it is --
            // too large to count as one of Maps' buttons, it used to be ignored and the card sat on it.
            if (top <= walkH * 0.15f && top + h <= walkH * 0.6f && h >= dp(v.getContext(), 40)) {
                lastTopBar = Math.max(lastTopBar, top + h);
                out.add(new android.graphics.Rect(XY[0], top, XY[0] + w, top + h));
                return;
            }
        }
        boolean takes = v.isClickable() && area <= screen / 12;
        if ((painted && area <= screen / 5) || takes) {
            // Where it is, only for what counts (not for every layer on the way to it).
            v.getLocationInWindow(XY);
            out.add(new android.graphics.Rect(XY[0], XY[1], XY[0] + w, XY[1] + h));
            // One of Maps' square buttons at the right edge (layers, compass, sound ...): the small card takes its size.
            android.content.Context c = v.getContext();
            if (takes && XY[0] + w >= safeRight - dp(c, 40) && Math.abs(w - h) <= dp(c, 6) && w >= dp(c, 40) && w <= dp(c, 72)) {
                buttonsSeen = buttonsSeen == 0 ? w : Math.max(buttonsSeen, w);
            }
            // Maps' column on the right (round buttons and pills such as "Melden"): what of each shows, for the card's
            // place among them (columnSlot).
            if (takes && XY[0] + w >= safeRight - dp(c, 40) && h >= dp(c, 36) && h <= dp(c, 72) && w <= h * 9 / 2 && w <= walkW / 2
                    && COLUMN.size() < 24) {
                int[] seen = shownPart(v, XY[0], XY[1], w, h);
                COLUMN.add(new int[]{seen[0], seen[1], seen[2], seen[3], XY[0], XY[1], XY[0] + w, XY[1] + h});
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), screen, out, depth + 1);
        }
    }

    // ---- faint while the map moves ---------------------------------------------------------------

    private static android.animation.ObjectAnimator fading;
    private static boolean faded;
    /** The finger off the map: the card back, and what is in view counted at once (not up to 1.5 s later). */
    private static final Runnable UNFADE = () -> {
        fade(false);
        lastChipUpdate = 0;
        dataChanged();
    };

    /**
     * From PinTaps: the map is being dragged or pinched ([on]), or let go (the card comes back a moment later) -- with
     * nothing to tell, small then at once: the map is what you turned to.
     */
    static void mapGesture(boolean on) {
        BlitzerDe.MAIN.removeCallbacks(UNFADE);
        if (on) {
            fade(true);
            if (!panelOpen) lastActivity = SystemClock.uptimeMillis() - MINI_AFTER_COUNTING_MS;
        } else {
            BlitzerDe.MAIN.postDelayed(UNFADE, 500);
        }
    }

    private static void fade(boolean on) {
        CardView b = box.get();
        if (b == null || faded == on) return;
        faded = on;
        if (fading != null) fading.cancel();
        fading = android.animation.ObjectAnimator.ofFloat(b, View.ALPHA, on ? 0.35f : 1f);
        fading.setDuration(on ? 150 : 250);
        fading.start();
    }

    private static volatile long mapTouchedAt = -100_000L;

    /** From PinTaps: a finger on the map itself (down, up). */
    static void mapTouched() {
        mapTouchedAt = SystemClock.uptimeMillis();
    }

    /** When a finger was last on the map (uptime ms). */
    static long mapTouchedAt() {
        return mapTouchedAt;
    }

    /**
     * From PinTaps: a finger went down at [rawX], [rawY]; not on the card: its actions close, and with nothing to tell
     * it is small again at once -- the map is what you turned to.
     */
    static void touchedAt(float rawX, float rawY) {
        CardView b = box.get();
        if (b == null || !panelOpen) return;
        int[] xy = new int[2];
        b.getLocationOnScreen(xy);
        if (rawX < xy[0] || rawY < xy[1] || rawX > xy[0] + b.getWidth() || rawY > xy[1] + b.getHeight()) {
            setPanel(false);
            lastActivity = SystemClock.uptimeMillis() - MINI_AFTER_COUNTING_MS;
            BlitzerDe.MAIN.post(BlitzerBanner::miniCheck);
        }
    }

    // ---- the drive's look: larger on the motorway, bigger touch targets while navigating ---------------

    private static boolean highway;
    private static long fastSince, slowSince;

    /** Faster than 90 km/h for 8 s: larger metres, fewer details; below 70 for 20 s: as before. */
    private static void driveLook(CardView b) {
        float v = BlitzerWarn.speed();
        long now = SystemClock.uptimeMillis();
        if (v >= 90) {
            slowSince = 0;
            if (fastSince == 0) fastSince = now;
            if (!highway && now - fastSince > 8000) setHighway(b, true);
        } else if (v < 70) {
            fastSince = 0;
            if (slowSince == 0) slowSince = now;
            if (highway && now - slowSince > 20_000) setHighway(b, false);
        }
    }

    private static void setHighway(CardView b, boolean on) {
        highway = on;
        float k = on ? 1.2f : 1f;
        Context c = b.getContext();
        if (!b.worksBadge) {
            CardView.size(b.distance, 26 * b.scale * k);
            b.ring.setSize(Math.round(dp(c, 46) * b.scale * k));
        }
        b.sign.setSize(Math.round(dp(c, 36) * b.scale * k));
        CardView.size(b.title, 15 * b.scale * (on ? 1.1f : 1f));
        extraShown = "";   // the small lines written again in their size
        Trace.event(on ? "card: motorway look" : "card: town look");
    }

    /** Bigger buttons while navigating (a finger in a moving car), as before otherwise. */
    private static boolean bigTouch;

    private static void touchSizes(Activity a, CardView b, boolean big) {
        if (bigTouch == big) return;
        bigTouch = big;
        int v = dp(a, big ? 12 : 8), hz = dp(a, 16);
        for (TextView t : new TextView[]{b.avoid, b.report, b.drive}) {
            t.setPadding(hz, v, hz, v);
            t.setMinHeight(dp(a, big ? 48 : 40));
        }
        // Navigating, Material's 48 dp for a finger in a moving car.
        b.refresh.setSize(dp(a, big ? 44 : 36));
    }

    // ---- the parts: folding open and shut, the width ------------------------------------------------

    private static final WeakHashMap<View, android.animation.ValueAnimator> FOLDS = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> OPEN = new WeakHashMap<>();

    /** Whether [part] is open, or opening. */
    private static boolean isOpen(View part) {
        Boolean open = OPEN.get(part);
        return open != null ? open : part.getVisibility() == View.VISIBLE;
    }

    /** [part] opening or closing, unless it already is (or is on its way there); true when it changed. */
    private static boolean setOpen(View part, boolean open) {
        if (isOpen(part) == open) return false;
        OPEN.put(part, open);
        fold(part, open);
        return true;
    }

    /**
     * [part] opening ([open]) or closing: its height grows from nothing to what it needs (or back) and it fades in
     * (or out), so the card grows and shrinks smoothly, downwards from its top -- never sideways.
     */
    private static void fold(View part, boolean open) {
        android.animation.ValueAnimator running = FOLDS.remove(part);
        if (running != null) running.cancel();
        ViewGroup.LayoutParams lp = part.getLayoutParams();
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            part.setLayoutParams(lp);
            part.setVisibility(open ? View.VISIBLE : View.GONE);
            part.setAlpha(1f);
            part.setTranslationY(0f);
            return;
        }
        int from = part.getVisibility() != View.VISIBLE ? 0 : lp.height >= 0 ? lp.height : part.getHeight();
        int to = 0;
        if (open) {
            part.measure(View.MeasureSpec.makeMeasureSpec(innerWidth(part), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            to = part.getMeasuredHeight();
        }
        lp.height = from;
        part.setLayoutParams(lp);
        // Opening from nothing: it fades in from clear -- and slides down a little into its room as that opens (ColorOS
        // 17: content flows in, it is not uncovered); otherwise from where it is now.
        boolean fresh = open && (from == 0 || part.getVisibility() != View.VISIBLE);
        if (fresh) part.setAlpha(0f);
        float slide = fresh ? -dpf(part.getContext(), 6) : part.getTranslationY();
        part.setTranslationY(slide);
        part.setVisibility(View.VISIBLE);
        final int end = to;
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofInt(from, to);
        // Quick and soft, as Maps' own sheets: opening a little slower than closing; a part resizing in between.
        anim.setDuration(open ? (from == 0 ? 210 : 170) : 150);
        anim.setInterpolator(open ? Look.Motion.ENTER : Look.Motion.CHANGE);
        float alphaFrom = part.getAlpha();
        anim.addUpdateListener(an -> {
            ViewGroup.LayoutParams l = part.getLayoutParams();
            l.height = (Integer) an.getAnimatedValue();
            part.setLayoutParams(l);
            float f = an.getAnimatedFraction();
            part.setAlpha(end == 0 ? alphaFrom * (1f - f) : alphaFrom + (1f - alphaFrom) * f);
            part.setTranslationY(slide * (1f - f));
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator an) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator an) {
                if (cancelled) return;
                FOLDS.remove(part);
                ViewGroup.LayoutParams l = part.getLayoutParams();
                l.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                part.setLayoutParams(l);
                part.setAlpha(1f);
                part.setTranslationY(0f);
                if (end == 0) part.setVisibility(View.GONE);
            }
        });
        FOLDS.put(part, anim);
        anim.start();
    }

    /**
     * [part], open already, after its contents changed (a line more or fewer): from the height it had to the one it
     * needs now, smoothly -- the card's edge glides instead of jumping. Nothing when its height stays.
     */
    private static void resize(View part) {
        try {
            if (!isOpen(part) || part.getVisibility() != View.VISIBLE) return;
            ViewGroup.LayoutParams lp = part.getLayoutParams();
            int now = lp.height >= 0 ? lp.height : part.getHeight();
            if (now <= 0) return;
            part.measure(View.MeasureSpec.makeMeasureSpec(innerWidth(part), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            if (Math.abs(part.getMeasuredHeight() - now) <= 1) return;
            fold(part, true);
        } catch (Throwable t) {
            BlitzerDe.log("card resize: " + t);
        }
    }

    /** The width a part of the card has inside it (the card's, without its padding). */
    private static int innerWidth(View part) {
        View card = part.getParent() instanceof View ? (View) part.getParent() : null;
        int w = card != null && card.getWidth() > 0 ? card.getWidth() : cardWidth;
        // Actions opening from the badge: the last measured width still belongs to the single row.
        if (card instanceof CardView && ((CardView) card).refitAfterBadge) w = cardWidth;
        int pad = card != null ? card.getPaddingLeft() + card.getPaddingRight() : dp(part.getContext(), 24);
        return Math.max(1, w - pad);
    }

    private static boolean wide;
    private static android.animation.ValueAnimator widener;
    private static final Runnable NARROW = () -> setWide(false, false);

    /**
     * The card over the screen's width ([on]), or back to its own width -- its right edge staying where it is, so it
     * is exactly where it was afterwards. [auto]: for 5 seconds (a new warning), else until tapped again.
     */
    private static void setWide(boolean on, boolean auto) {
        try {
            setWideNow(on, auto);
        } catch (Throwable t) {
            BlitzerDe.log("card width: " + t);
        }
    }

    private static void setWideNow(boolean on, boolean auto) {
        CardView b = box.get();
        if (b == null || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        View parent = (View) b.getParent();
        if (parent == null || parent.getWidth() == 0) return;
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        if (on && auto) BlitzerDe.MAIN.postDelayed(NARROW, BURST_MS);
        if (on && mini) setMini(b, false);
        if (on == wide) return;
        wide = on;
        Trace.event("card " + (on ? "wide" : "narrow") + (auto ? " (5 s)" : ""));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        anchorRight(b, lp, parent);
        int from = lp.width > 0 ? lp.width : b.getWidth() > 0 ? b.getWidth() : cardWidth;
        int to = on ? Math.max(cardWidth, parent.getWidth() - lp.rightMargin - dp(b.getContext(), 8)) : cardWidth;
        if (widener != null) widener.cancel();
        widenTarget = to;
        widener = android.animation.ValueAnimator.ofInt(from, to);
        widener.setDuration(220);
        widener.setInterpolator(Look.Motion.CHANGE);
        widener.addUpdateListener(an -> {
            FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) b.getLayoutParams();
            l.width = (Integer) an.getAnimatedValue();
            b.setLayoutParams(l);
        });
        final int end = to;
        widener.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator an) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator an) {
                if (cancelled) return;
                FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) b.getLayoutParams();
                l.width = end;
                b.setLayoutParams(l);
            }
        });
        widener.start();
    }

    /** A card kept by its left side (moved by a finger just now): from now on by its right edge, where it is. */
    private static void anchorRight(View b, FrameLayout.LayoutParams lp, View parent) {
        if ((lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT) return;
        lp.rightMargin = Math.max(0, parent.getWidth() - b.getRight());
        lp.leftMargin = 0;
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        b.setLayoutParams(lp);
    }

    // ---- the actions, a tap away --------------------------------------------------------------------

    private static boolean panelOpen;
    private static final Runnable PANEL_CLOSE = () -> setPanel(false);

    /** How long the actions stay open untouched: 10 s, from 60 km/h 6 s (nothing to fiddle with at speed). */
    private static long panelMs() {
        float kmh = BlitzerWarn.speed();
        return !Float.isNaN(kmh) && kmh >= 60 ? 6_000 : PANEL_MS;
    }

    /** The actions opening (filled for what is going on now) or closing; they close by themselves after 10 s. */
    private static void setPanel(boolean open) {
        try {
            setPanelNow(open);
        } catch (Throwable t) {
            panelOpen = false;
            BlitzerDe.log("card actions: " + t);
        }
    }

    private static void setPanelNow(boolean open) {
        Activity a = host.get();
        CardView b = box.get();
        BlitzerDe.MAIN.removeCallbacks(PANEL_CLOSE);
        if (a == null || b == null) {
            panelOpen = false;
            return;
        }
        panelOpen = open;
        if (open) {
            if (b.worksBadge) render();   // the actions and details need the normal card
            fillPanel(a, b);
            BlitzerDe.MAIN.postDelayed(PANEL_CLOSE, panelMs());
            if (!wide && cardWidth > 0 && b.getWidth() < cardWidth) widthTo(b, cardWidth);   // the actions need the room
        } else {
            snugSoon();
        }
        if (setOpen(b.panel, open) && open) stagger(b.panel);
        if (!open && shownGlyph == Icons.ROADWORKS) renderSoon();
    }

    /**
     * The rows of [g] come in one after the other, each from a little above, fading up -- the way the actions unfold,
     * downwards (ColorOS 17: a list unfolds, it does not just appear) -- all in within a quarter of a second.
     */
    private static void stagger(ViewGroup g) {
        try {
            if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            int n = g.getChildCount();
            float dy = -dpf(g.getContext(), 6);
            long step = n > 1 ? Math.min(14, 80 / (n - 1)) : 0;
            for (int i = 0; i < n; i++) {
                View row = g.getChildAt(i);
                row.animate().cancel();
                row.setAlpha(0f);
                row.setTranslationY(dy);
                row.animate().alpha(1f).translationY(0f).setStartDelay(i * step).setDuration(160)
                        .setInterpolator(Look.Motion.ENTER).withEndAction(() -> row.animate().setStartDelay(0)).start();
            }
        } catch (Throwable t) {
            for (int i = 0; i < g.getChildCount(); i++) {
                g.getChildAt(i).setAlpha(1f);
                g.getChildAt(i).setTranslationY(0f);
            }
        }
    }

    private static void fillPanel(Activity a, CardView b) {
        b.panel.removeAllViews();
        View top = new View(a);
        top.setBackgroundColor(b.look.outlineVariant);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1)));
        tl.topMargin = dp(a, 2);
        tl.bottomMargin = dp(a, 8);
        b.panel.addView(top, tl);
        // Quick switches: pins, mute, chime, voice, the screen-off guard.
        toggles(a, b);
        if (Gps.navigatingNow()) {
            action(a, b, "🎙 " + BlitzerDe.t("Sprachassistent des Handys", "Phone voice assistant"), () -> {
                // User action only. Let Android choose the assistant. Maps' own microphone is independent.
                try {
                    if (a.showAssist(null)) return;
                    a.startActivity(new Intent(Intent.ACTION_ASSIST));
                } catch (RuntimeException unavailable) {
                    android.widget.Toast.makeText(a, BlitzerDe.t("Kein Sprachassistent verfügbar",
                            "No voice assistant available"), android.widget.Toast.LENGTH_SHORT).show();
                }
            });
        }
        // What the card shows now: its details, away for now, and never again (a camera).
        BlitzerDe.Cam cam = isOpen(b.alert) && (alertOn || aheadOn) ? BlitzerWarn.current() : null;
        if (cam != null) {
            action(a, b, "ℹ️ " + BlitzerDe.t("Details: ", "Details: ") + BlitzerDe.emojiOf(cam) + " " + BlitzerDe.title(cam), () -> Details.show(a, cam));
            action(a, b, "✕ " + BlitzerDe.t("Diese Warnung ausblenden", "Dismiss this warning"), () -> BlitzerWarn.dismiss(a, cam));
            if (!cam.hazard()) action(a, b, "🚫 " + BlitzerDe.t("Vor diesem Blitzer nie mehr warnen", "Never warn about this camera"), () -> BlitzerWarn.mute(a, cam));
        }
        List<Object[]> route = BlitzerDe.routeList();
        List<Object[]> way = mode() == M_DRIVE ? BlitzerDe.driveList() : java.util.Collections.emptyList();
        if (!route.isEmpty()) {
            action(a, b, "📋 " + BlitzerDe.t("Auf der Route", "On the route") + " (" + route.size() + ")", () -> routeList(a));
        } else if (!way.isEmpty()) {
            action(a, b, "📋 " + BlitzerDe.t("Auf deinem Weg", "On your way") + " (" + way.size() + ")",
                    () -> Details.list(a, BlitzerDe.t("Auf deinem Weg", "On your way"), BlitzerDe.driveList(), true));
        } else if (mode() == M_MAP && BlitzerDe.MAP) {
            List<Object[]> seen = BlitzerDe.inViewList();
            if (!seen.isEmpty()) {
                action(a, b, "📋 " + BlitzerDe.t("Alles im Bild", "All in view") + " (" + seen.size() + ")",
                        () -> Details.list(a, BlitzerDe.t("Im Bild", "In view"), BlitzerDe.inViewList(), false));
            }
        }
        if (Drive.ENABLED && !Gps.navigatingNow()) {
            action(a, b, CardBrain.CAR + " " + (Drive.on() ? BlitzerDe.t("Fahrmodus ausschalten", "Switch the drive mode off")
                    : BlitzerDe.t("Fahrmodus: Blitzer auf meinem Weg", "Drive mode: cameras on my way")), () -> {
                Drive.toggle(a);
                driveChanged();
            });
        }
        if (!Gps.navigatingNow() && BlitzerDe.MAP) action(a, b, "🔍 " + BlitzerDe.t("In diesem Gebiet suchen", "Search this area"), () -> searchHere(a));
        action(a, b, "📣 " + BlitzerDe.t("Melden (wo ich bin)", "Report (where I am)"), () -> Report.here(a));
        // One switch for the manual trip. Automatic background policy stays in Settings.
        android.widget.Switch trip = new android.widget.Switch(a);
        trip.setText(BlitzerSettings.blitzerTitle(BlitzerSettings.PAGE_BACKGROUND));
        trip.setTextColor(b.ink());
        trip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        trip.setSwitchPadding(dp(a, 8));
        trip.setMinHeight(dp(a, 48));
        trip.setPadding(dp(a, 6), dp(a, 6), dp(a, 6), dp(a, 6));
        Glass.toggle(trip, b.look);
        trip.setChecked(QuickRide.requested());
        trip.setOnCheckedChangeListener((button, checked) -> {
            if (checked == QuickRide.requested()) return;
            setPanel(false);
            QuickRide.toggle(a);
            trip.setChecked(QuickRide.requested());
            dataChanged();
        });
        b.panel.addView(trip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        action(a, b, "⚙️ " + BlitzerDe.t("Einstellungen", "Settings"), () -> BlitzerSettings.open(a, null));
        FrameRate.neutral(b.panel);
    }

    /** A switch in the quick row: on or off. */
    private interface Flip {
        void set(boolean on);
    }

    /** The quick row: a symbol and a word each, lit while on (as Maps' own filter chips); a tap switches it (the actions stay open). */
    private static void toggles(Activity a, CardView b) {
        LinearLayout row = Glass.bar(a, b.look);
        row.setElevation(0f);
        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
        toggle(a, b, row, "📍", BlitzerDe.t("Pins", "Pins"), BlitzerDe.MAP, on -> BlitzerDe.set(a, BlitzerDe.KEY_MAP, on));
        toggle(a, b, row, "🔕", BlitzerDe.t("Stumm 1 h", "Mute 1 h"), muted, on -> BlitzerWarn.muteAll(a, on ? 60 : 0));
        toggle(a, b, row, "🔊", BlitzerDe.t("Ton", "Chime"), BlitzerDe.CHIME, on -> BlitzerDe.set(a, BlitzerDe.KEY_CHIME, on));
        toggle(a, b, row, "🗣️", BlitzerDe.t("Ansage", "Voice"), BlitzerDe.VOICE, on -> BlitzerDe.set(a, BlitzerDe.KEY_VOICE, on));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.bottomMargin = dp(a, 6);
        b.panel.addView(row, rl);
    }

    private static void toggle(Activity a, CardView b, LinearLayout row, String icon, String label, boolean on, Flip flip) {
        LinearLayout cell = new LinearLayout(a);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(a, 2), dp(a, bigTouch ? 9 : 7), dp(a, 2), dp(a, bigTouch ? 9 : 7));
        cell.setClickable(true);
        cell.setMinimumHeight(dp(a, 48));
        TextView i = CardView.text(a, bigTouch ? 20 : 18, false);
        i.setText(Glyph.decorate(icon, false, b.dark));
        i.setGravity(Gravity.CENTER);
        i.setIncludeFontPadding(false);
        TextView l = CardView.text(a, 10.5f, true);
        // The entire mute action stays in the accessible label, even on narrow cards.
        l.setText("🔕".equals(icon) ? "1 h" : label);
        l.setHorizontallyScrolling(false);
        l.setAutoSizeTextTypeUniformWithConfiguration(9, 11, 1, TypedValue.COMPLEX_UNIT_SP);
        l.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = dp(a, 2);
        cell.addView(i);
        cell.addView(l, ll);
        final boolean[] state = {on};
        Look.Palette p = b.look;
        GradientDrawable fill = Glass.solid(a, 0, 26);
        RippleDrawable feedback = new RippleDrawable(ColorStateList.valueOf(Look.alpha(p.onSurface, 0.12f)),
                fill, Glass.solid(a, 0xFFFFFFFF, 26));
        cell.setBackground(feedback);
        Runnable paint = () -> {
            cell.setSelected(state[0]);
            fill.setColor(state[0] ? p.secondaryContainer : 0x00000000);
            int ink = state[0] ? p.onSecondaryContainer : p.onSurfaceVariant;
            i.setTextColor(ink);
            l.setTextColor(ink);
            cell.setContentDescription(label + (state[0] ? BlitzerDe.t(": an", ": on") : BlitzerDe.t(": aus", ": off")));
        };
        paint.run();
        cell.setOnClickListener(v -> {
            state[0] = !state[0];
            Glass.select(cell);
            paint.run();
            tick(v);
            BlitzerDe.MAIN.removeCallbacks(PANEL_CLOSE);
            BlitzerDe.MAIN.postDelayed(PANEL_CLOSE, panelMs());
            try {
                flip.set(state[0]);
            } catch (Throwable t) {
                BlitzerDe.log("card switch: " + t);
            }
            Trace.event("card: " + label + (state[0] ? " an" : " aus"));
            lastChipUpdate = 0;
            dataChanged();
        });
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cl.leftMargin = cl.rightMargin = dp(a, 2);
        row.addView(cell, cl);
    }

    /** One of the actions: its symbol, its words; a tap closes the actions and does it. */
    private static TextView action(Activity a, CardView b, String label, Runnable run) {
        TextView t = CardView.wrap(CardView.text(a, 14, false));
        t.setText(Glyph.decorate(label, false, b.dark));
        t.setTextColor(b.ink());
        t.setLineSpacing(0, 1.1f);
        t.setCompoundDrawablePadding(dp(a, 12));
        t.setPadding(dp(a, 6), dp(a, bigTouch ? 13 : 10), dp(a, 6), dp(a, bigTouch ? 13 : 10));
        t.setMinHeight(dp(a, bigTouch ? 48 : 40));
        t.setGravity(Gravity.CENTER_VERTICAL);
        ripple(a, t);
        t.setOnClickListener(v -> {
            setPanel(false);
            try {
                run.run();
            } catch (Throwable e) {
                BlitzerDe.log("card action: " + e);
            }
            dataChanged();
        });
        b.panel.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    private static void ripple(Activity a, View v) {
        TypedValue r = new TypedValue();
        if (a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, r, true) && r.resourceId != 0) v.setBackgroundResource(r.resourceId);
    }

    // ---- the buttons -------------------------------------------------------------------------------

    /** The refresh tapped how often: only the newest tap's check goes on. */
    private static int refreshRound, avoidRound;

    /**
     * The refresh button: everything on the screen (at any zoom) and around you downloaded again now; it turns until
     * the downloads are done (or 20 s), then shows ✓ and the line under it the time.
     */
    private static void refreshTapped(Activity a) {
        if (!BlitzerDe.MAP) {
            BlitzerDe.set(a, BlitzerDe.KEY_MAP, true);
            android.widget.Toast.makeText(a, BlitzerDe.t("Blitzer eingeblendet", "Cameras shown"), android.widget.Toast.LENGTH_SHORT).show();
        }
        long[] before = BlitzerDe.freshness();
        if (before[0] == BlitzerDe.FRESH_WAITING || before[0] == BlitzerDe.FRESH_LIMIT || BlitzerDe.serverBusy()) {
            dataChanged();
            return;
        }
        BlitzerDe.refreshNow();
        Trace.event("card: refresh tapped");
        CardView b = box.get();
        if (b == null) return;
        CardParts.GlyphButton r = b.refresh;
        r.setGlyph(Icons.REFRESH);
        r.spin(true);
        statusHold = 0;
        int m = mode();
        setStatus(b, dot(DOT_BLUE, m == M_ROUTE || m == M_NAV ? BlitzerDe.t("aktualisiere die Route …", "refreshing the route …")
                : BlitzerDe.t("aktualisiere, was du siehst …", "refreshing what you see …")));
        statusHold = SystemClock.uptimeMillis() + 25_000;
        long started = SystemClock.uptimeMillis();
        final int mine = ++refreshRound;   // tapped again: the older check stops, one line of news only
        Runnable check = new Runnable() {
            /** When the last answer came, and when it was seen to come: progress keeps the refresh waiting. */
            long answerAt = BlitzerDe.lastAnswerAt(), progressAt = started;

            @Override public void run() {
                if (box.get() != b || mine != refreshRound) return;
                // Done once every part of what the screen shows (the part the tap asked for) was answered after the tap.
                // Only animate while the target is pending. On a pause show its reason immediately.
                // Eventual retries are the scheduler's responsibility.
                long up = SystemClock.uptimeMillis(), took = up - started;
                if (BlitzerDe.lastAnswerAt() != answerAt) {
                    answerAt = BlitzerDe.lastAnswerAt();
                    progressAt = up;
                }
                boolean done = BlitzerDe.refreshedSince(BlitzerDe.refreshAt);
                long[] f = BlitzerDe.freshness();
                boolean stuck = f[0] == BlitzerDe.FRESH_OFFLINE || f[0] == BlitzerDe.FRESH_LIMIT;
                long next = stuck ? f[1] - System.currentTimeMillis() : 0;
                boolean keepWaiting = !done && !stuck && BlitzerDe.refreshPending()
                        && took < 90_000 && up - progressAt < 30_000;
                if (took < 800 || keepWaiting) {
                    if (stuck) {
                        long sec = Math.max(1, (next + 999) / 1000);
                        setStatusNow(b, dot(DOT_BLUE, f[0] == BlitzerDe.FRESH_LIMIT
                                ? BlitzerDe.t("Blitzer.de bremst – weiter in ", "Blitzer.de slows down – again in ") + sec + " s"
                                : BlitzerDe.t("Verbindung hakt – neuer Versuch in ", "connection drops – trying again in ") + sec + " s"));
                    }
                    BlitzerDe.MAIN.postDelayed(this, 400);
                    return;
                }
                r.spin(false);
                r.setGlyph(done ? Icons.CHECK : Icons.ERROR);
                statusHold = 0;
                if (done) {
                    setStatus(b, dot(DOT_GREEN, BlitzerDe.t("gerade aktualisiert ", "just refreshed ") + BlitzerDe.clock(System.currentTimeMillis())));
                    statusHold = SystemClock.uptimeMillis() + 6000;
                } else if (!stuck) {
                    setStatus(b, dot(DOT_AMBER, BlitzerDe.t("nicht alles geladen", "not all loaded")));
                    statusHold = SystemClock.uptimeMillis() + 6000;
                } else {
                    setStatus(b, statusLine(), tinyNow());   // offline or at the limit, with when it tries again
                }
                Trace.event("card: refresh " + (done ? "done" : "not done") + " after " + took / 1000 + " s");
                BlitzerDe.MAIN.postDelayed(() -> { if (box.get() == b) r.setGlyph(Icons.REFRESH); }, 3000);
                lastChipUpdate = 0;
                dataChanged();
            }
        };
        BlitzerDe.MAIN.postDelayed(check, 400);
    }

    /** The "Sperrung umfahren" button's tap: the route planned around its closures; the button shows how it goes. */
    private static void avoidTapped(Activity a) {
        Trace.event("card: avoid closures tapped");
        String why = Steer.avoidClosuresNow();
        if (why != null) {
            android.widget.Toast.makeText(a, "⛔ " + why, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        android.widget.Toast.makeText(a, "⛔ " + BlitzerDe.t("Suche einen Weg um die Sperrung …", "Finding a way around the closure …"),
                android.widget.Toast.LENGTH_SHORT).show();
        // The button follows the work: once a second until it is done (at most two minutes).
        long started = SystemClock.uptimeMillis();
        final int mine = ++avoidRound;
        Runnable follow = new Runnable() {
            @Override public void run() {
                if (mine != avoidRound) return;   // tapped again: that one follows the work now
                updateAvoid();
                if (Steer.avoidBusy() && SystemClock.uptimeMillis() - started < 120_000) BlitzerDe.MAIN.postDelayed(this, 1000);
                else BlitzerDe.MAIN.postDelayed(BlitzerBanner::updateAvoid, 3000);
            }
        };
        BlitzerDe.MAIN.post(follow);
    }

    /** The button shown while a route with a closure on it is chosen or driven; busy while a way around is sought. */
    private static void updateAvoid() {
        CardView b = box.get();
        if (b == null) return;
        TextView av = b.avoid;
        // Only with a route: the directions screen open, or navigating -- never on the plain map.
        boolean route = BlitzerDe.ON && BlitzerDe.AVOID_BUTTON && Steer.canAvoid();
        if (!route) Steer.dropIfGone();   // the route closed: what the button started ends with it
        boolean busy = route && Steer.avoidBusy();
        int closures = route ? closuresOnRoute() : 0;
        boolean on = !covered && (closures > 0 || busy);
        if (on) {
            put(av, Glyph.decorate(busy ? "⏳ " + BlitzerDe.t("Umweg wird gesucht …", "Finding a way around …")
                    : "⛔ " + (closures == 1 ? BlitzerDe.t("Sperrung umfahren", "Avoid the closure")
                    : BlitzerDe.f("%s Sperrungen umfahren", "Avoid %s closures", closures)), false, b.dark));
            av.setEnabled(!busy);
            av.setAlpha(busy ? 0.75f : 1f);
        }
        if (on != avoidOn) {
            avoidOn = on;
            render();
        }
        pills();
    }

    /**
     * The buttons under the line, one at a time, the more urgent first: "Hier melden" (a long press just asked for it)
     * before "Sperrung umfahren" -- that one comes back as soon as the other goes.
     */
    private static void pills() {
        CardView b = box.get();
        if (b == null) return;
        boolean report = reportOn && reportAt != null && !covered, avoid = avoidOn && !covered && !report;
        if (b.worksBadge || (mini && folded && !report)) return;
        if ((report || avoid) && mini) setMini(b, false);   // a button: the card big for it
        setOpen(b.report, report);
        setOpen(b.avoid, avoid);
    }

    /**
     * How long "Hier melden" stays when Maps shows no dropped pin for the spot (navigating, say); with one, as long as
     * it is there (at most 10 minutes).
     */
    private static final long REPORT_MS = 8000, REPORT_MAX_MS = 10 * 60_000L;
    /** Within how many metres Maps' dropped pin counts as the spot held (a finger's width at the zoom then). */
    private static double reportTolerance = 40;
    /** When the map was held (uptime), when Maps last showed the dropped pin there, and whether it ever did. */
    private static long reportSince, reportSeenAt;
    private static boolean reportSeen;

    /**
     * "Hier melden" follows Maps' dropped pin: while Maps writes the spot's coordinates (the search bar, the place's
     * sheet), it stays; once they are gone -- back pressed, the sheet closed, another place opened -- it goes. Maps
     * showing no pin for it (a long press while navigating): it goes after a few seconds.
     */
    private static final Runnable PIN_WATCH = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            double[] at = reportAt;
            Activity a = host.get();
            if (at == null) return;
            if (a == null || a.isFinishing()) {
                clearReport();
                return;
            }
            long now = SystemClock.uptimeMillis();
            boolean there = false;
            try {
                there = pinShown(a.getWindow().getDecorView(), at[0], at[1], 0);
            } catch (Throwable t) {
                BlitzerDe.log("report pin: " + t);
            }
            if (there) {
                if (!reportSeen) Trace.event("card: Maps shows the dropped pin for the report");
                reportSeen = true;
                reportSeenAt = now;
            } else if (reportSeen ? now - reportSeenAt > 900 : now - reportSince > REPORT_MS) {
                Trace.event(reportSeen ? "card: dropped pin gone, report button too" : "card: report button timed out (no dropped pin)");
                clearReport();
                return;
            }
            if (now - reportSince > REPORT_MAX_MS) {
                clearReport();
                return;
            }
            BlitzerDe.MAIN.postDelayed(this, 350);
        }
    };

    /** Whether a text Maps shows (not the card's) names the spot held: Maps' dropped pin is still there. */
    private static boolean pinShown(View v, double lat, double lng, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE || depth > 60) return false;
        if (v == box.get() || v == searchButton.get() || v == edge.get() || v == driveButton.get()) return false;
        if (v instanceof TextView) return Report.names(((TextView) v).getText(), lat, lng, reportTolerance);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (pinShown(g.getChildAt(i), lat, lng, depth + 1)) return true;
        }
        return false;
    }

    /**
     * Main thread, from PinTaps: the map was held at [lat], [lng] -- "📣 Hier melden" in the card while Maps' dropped
     * pin is there (the card comes up for it if it was hidden); held again elsewhere, that spot instead.
     */
    static boolean reportHere(Activity a, double lat, double lng) {
        CardView b = box.get();
        if (b == null || host.get() != a || covered || b.getParent() == null) return false;
        reportAt = new double[]{lat, lng};
        // A finger's width at the zoom then: Maps' pin and the point worked out here can be that far apart.
        BlitzerDe.View v = BlitzerDe.lastView();
        View decor = a.getWindow().getDecorView();
        double perPixel = v != null && decor.getHeight() > 0 ? v.latSpan * 111_320 / decor.getHeight() : 0;
        reportTolerance = Math.max(40, Math.min(5000, perPixel * 60));
        reportSince = SystemClock.uptimeMillis();
        reportSeen = false;
        put(b.report, Glyph.decorate("📣 " + BlitzerDe.t("Hier melden", "Report here"), false, b.dark));
        if (!reportOn) {
            reportOn = true;
            render();
        }
        pills();
        BlitzerDe.MAIN.removeCallbacks(PIN_WATCH);
        BlitzerDe.MAIN.postDelayed(PIN_WATCH, 350);
        Trace.event(String.format(java.util.Locale.ROOT, "card: report here at %.5f,%.5f (pin within %.0f m)", lat, lng, reportTolerance));
        return true;
    }

    /** "Hier melden" gone from the card (tapped, the dropped pin gone, or Maps' screen went). */
    private static void clearReport() {
        BlitzerDe.MAIN.removeCallbacks(PIN_WATCH);
        reportAt = null;
        if (reportOn) {
            reportOn = false;
            pills();
            render();
        } else {
            pills();
        }
    }

    // ---- the counting metres --------------------------------------------------------------------

    /** Sets a text only when it changed: every new text can lay the whole window out again (Maps' too). */
    private static void put(TextView v, CharSequence text) {
        if (v != null && !TextUtils.equals(v.getText(), text)) v.setText(text);
    }

    private static void show(View v, int visibility) {
        if (v != null && v.getVisibility() != visibility) v.setVisibility(visibility);
    }

    private static void inkOf(TextView v, int color) {
        if (v != null && v.getCurrentTextColor() != color) v.setTextColor(color);
    }

    /**
     * The metres on the card: from one fix to the next they count down smoothly (about a second each), as does the
     * bar over the last [stretch] metres; another item, or a jump, shows at once.
     */
    private static void count(double target, long item, int stretch) {
        long now = SystemClock.uptimeMillis();
        boolean fresh = item != shownFor || Math.abs(target - countTarget) > 0.5;
        // Drawn again without news (no new fix): coasting on, it keeps coasting.
        if (!fresh && coaster != null && coaster.isRunning()) return;
        if (fresh) {
            countTarget = target;
            countTargetAt = now;
        }
        countStretch = stretch;
        if (coaster != null) coaster.cancel();
        BlitzerDe.MAIN.removeCallbacks(COAST);
        if (counter != null) counter.cancel();
        double from = shownMetres;
        if (from < 0 || item != shownFor || Math.abs(from - target) > 400 || target > from) {
            boolean back = from >= 0 && item == shownFor && fresh && target > from && target - from < 80;
            shownFor = item;
            if (back) {
                // Coasted a little too far (the fix came late): back up quickly, not a jump.
                counter = android.animation.ValueAnimator.ofFloat((float) from, (float) target);
                counter.setDuration(250);
                counter.setInterpolator(Look.Motion.CHANGE);
                counter.addUpdateListener(an -> setMetres((Float) an.getAnimatedValue(), stretch));
                counter.start();
            } else {
                setMetres(target, stretch);
            }
            BlitzerDe.MAIN.postDelayed(COAST, COAST_AFTER_MS);
            return;
        }
        counter = android.animation.ValueAnimator.ofFloat((float) from, (float) target);
        counter.setDuration(950);
        counter.setInterpolator(new android.view.animation.LinearInterpolator());
        counter.addUpdateListener(an -> setMetres((Float) an.getAnimatedValue(), stretch));
        counter.start();
        BlitzerDe.MAIN.postDelayed(COAST, COAST_AFTER_MS);
    }

    /** The last metres BlitzerWarn gave (a fix's), when they changed (uptime), and the stretch they were shown with. */
    private static double countTarget = -1;
    private static long countTargetAt;
    private static int countStretch;
    private static android.animation.ValueAnimator coaster;
    /** No news this long after a fix's metres: they coast on (COAST). */
    private static final long COAST_AFTER_MS = 1700;
    private static final Runnable COAST = BlitzerBanner::coast;

    /**
     * No fix for a while (a tunnel, the GPS lost for a moment, fixes far apart): the metres go on counting down at your
     * last speed instead of standing still -- from 30 km/h on, for at most 6 s or 120 m, never below 15 m; the next fix
     * sets them right.
     */
    private static void coast() {
        try {
            CardView b = box.get();
            if (b == null || shownMetres < 20 || !isOpen(b.alert) || passingUntil != 0) return;
            if (SystemClock.uptimeMillis() - countTargetAt < COAST_AFTER_MS - 50) return;   // news came meanwhile
            float mps = BlitzerWarn.speed() / 3.6f;
            double from = shownMetres, to = CardBrain.coastTo(from, mps);
            if (Double.isNaN(to) || from - to < 1) return;
            if (counter != null) counter.cancel();
            int stretch = countStretch;
            android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat((float) from, (float) to);
            an.setDuration(Math.max(1, Math.round((from - to) / mps * 1000)));
            an.setInterpolator(new android.view.animation.LinearInterpolator());
            an.addUpdateListener(x -> setMetres((Float) x.getAnimatedValue(), stretch));
            coaster = an;
            an.start();
            Trace.event("card: no fix, the metres coast on at " + Math.round(mps * 3.6f) + " km/h");
        } catch (Throwable t) {
            BlitzerDe.log("card coast: " + t);
        }
    }

    /** The 5-metre step the metres were last written for: their text changes only at such a step, not every frame. */
    private static long metresStep = Long.MIN_VALUE;

    private static void setMetres(double m, int stretch) {
        shownMetres = m;
        CardView b = box.get();
        if (b == null) return;
        // Counting down, the text is made only when it can have changed (it rounds to 10 m, or to 100 m from 1 km on).
        long step = (long) Math.floor(m / 5);
        if (step != metresStep || b.distance.length() == 0) {
            metresStep = step;
            put(b.distance, metresText(m));
        }
        if (stretch > 0) {
            b.fill.setPivotX(0f);
            b.fill.setScaleX((float) Math.max(0.03, Math.min(1.0, 1.0 - m / stretch)));
        }
        ring(b, m);
    }

    /** "450 m": the number big, the unit small and a little fainter beside it, as Maps writes its distances. */
    private static CharSequence metresText(double m) {
        String[] parts = CardBrain.distanceParts(BlitzerDe.distance(m));
        SpannableStringBuilder s = new SpannableStringBuilder(parts[0]);
        if (!parts[1].isEmpty()) {
            int at = s.length();
            s.append('\u2009').append(parts[1]);
            s.setSpan(new android.text.style.RelativeSizeSpan(0.55f), at, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new Faint(0.75f), at, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }

    /** Where the ring around the warning's symbol started (metres; it closes from there to 0), for which symbol. */
    private static double ringFrom = -1, ringLast = -1;
    private static int ringGlyph = Integer.MIN_VALUE;

    /**
     * The ring round the symbol closing as you get there: from where it first showed (at least 200 m) to it. Another
     * one -- another symbol, or further than the last one by more than 150 m -- starts it again. A section control has
     * none (its gauge shows how it goes), nor has one the strip follows (its mark gliding to you shows it).
     */
    private static void ring(CardView b, double m) {
        if (shownSection || bandTracks) {
            b.ring.setProgress(-1f);
            ringFrom = -1;
            return;
        }
        if (shownGlyph != ringGlyph || ringFrom < 0 || m > ringLast + 150) {
            ringGlyph = shownGlyph;
            ringFrom = Math.max(200, m);
        }
        ringLast = m;
        b.ring.setProgress((float) (1 - m / ringFrom));
    }

    // ---- only over the map --------------------------------------------------------------------

    /** Whether a page of Maps' lies over the map (its settings, the search, a sheet pulled up): the card steps away. */
    private static boolean covered;

    /** For PinTaps: whether a page of Maps' lies over the map now (known while the card is there). */
    static boolean coveredNow() {
        return covered && box.get() != null;
    }

    /**
     * Twice a second while the card is there (once a second while navigating), and as Maps lays its screen out anew: is
     * the map still what shows, and is the card out of the way of Maps' own buttons?
     */
    private static final Runnable COVER = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            Activity a = host.get();
            if (a == null || box.get() == null) return;
            long t0 = System.nanoTime();
            // Another mode (navigation started or ended, the directions screen closed): the card follows at once.
            try {
                if (mode() != shownMode) updateChip();
            } catch (Throwable t) {
                BlitzerDe.log("card mode: " + t);
            }
            try {
                checkCovered(a);
            } catch (Throwable t) {
                BlitzerDe.log("card cover: " + t);
            }
            CardView b = box.get();
            try {
                if (b != null) evade(a, b);
            } catch (Throwable t) {
                BlitzerDe.log("card out of the way: " + t);
            }
            Trace.slow("card: looking at Maps' screen", t0);
            // Navigating, once a second: Maps' own screen is busy enough while it drives the map along.
            BlitzerDe.MAIN.postDelayed(this, Gps.navigatingNow() ? 1000 : 500);
        }
    };
    /** Every 5 s while the card is there: the freshness line again ("aktuell" turns into "Stand …" with no news too). */
    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            CardView b = box.get();
            if (b == null) return;
            long t0 = System.nanoTime();
            begin();
            try {
                setStatus(b, statusNow(), tinyNow());
                // The line too: what lies ahead, how far it is known clear -- not only when new data comes.
                if (shownMode == M_NAV || shownMode == M_ROUTE || shownMode == M_DRIVE) setChip(b, mainLine(b));
                updateAvoid();
                // BlitzerDe.TICK owns the refresh interval. An old display is not a user tap.
                Activity ha = host.get();
                if (mode() != shownMode) updateChip();
                else if ((shownMode == M_NAV || shownMode == M_DRIVE) && ha != null) fillExtra(ha, b);   // the section's average, the metres
                miniCheck();
            } catch (Throwable t) {
                BlitzerDe.log("card tick: " + t);
            } finally {
                end();
            }
            Trace.slow("card: every 5 s", t0);
            BlitzerDe.MAIN.postDelayed(this, 5000);
        }
    };
    private static boolean coverSoon;
    /** After a new layout (a page opens or closes): looked at a moment later, once for a burst of layouts. */
    private static final Runnable COVER_SOON = () -> {
        coverSoon = false;
        Activity a = host.get();
        try {
            if (a != null && box.get() != null) checkCovered(a);
        } catch (Throwable t) {
            BlitzerDe.log("card cover: " + t);
        }
    };
    /** Navigating, Maps lays its screen out again all the time (its distances, its banner): looked at less often then. */
    private static final android.view.ViewTreeObserver.OnGlobalLayoutListener LAID_OUT = () -> {
        if (coverSoon) return;
        coverSoon = true;
        BlitzerDe.MAIN.postDelayed(COVER_SOON, Gps.navigatingNow() ? 400 : 120);
    };

    private static void checkCovered(Activity a) {
        boolean now;
        try {
            now = !mapShows(a);
        } catch (Throwable t) {
            now = false;
        }
        if (now == covered) return;
        covered = now;
        Trace.event(now ? "card: hidden, a page lies over the map" : "card: back, the map shows");
        if (now) {
            if (panelOpen) setPanel(false);
            if (wide) setWide(false, false);
            if (reportAt != null) clearReport();
        }
        render();
        TextView sb = searchButton.get();
        if (sb != null && now) sb.setVisibility(View.GONE);
        Glow g = edge.get();
        if (g != null && now) g.setVisibility(View.GONE);
        if (!now) {
            Glow lit = edge.get();
            if (lit != null && lit.lit) {
                lit.setAlpha(1f);
                lit.setVisibility(View.VISIBLE);
            }
            updateChip();
        }
    }

    /**
     * Whether Maps' map is what the screen shows: its surface shown, and nothing opaque drawn over most of it -- a
     * page of Maps' own (settings, the search, a sheet pulled all the way up) is a view above the map's branch.
     */
    private static boolean mapShows(Activity a) {
        // Maps small in a corner (picture-in-picture), or the keyboard up (typing in Maps' search): no room for it.
        if (a.isInPictureInPictureMode() || keyboardUp(a)) return false;
        View s = NavPins.mapSurface(a);
        if (s == null || !s.isShown()) return false;
        android.graphics.Rect map = new android.graphics.Rect();
        if (!s.getGlobalVisibleRect(map) || map.isEmpty()) return false;
        long need = (long) map.width() * map.height() * 8 / 10;
        View child = s;
        android.view.ViewParent p = s.getParent();
        while (p instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) p;
            int at = g.indexOfChild(child);
            for (int i = at + 1; i < g.getChildCount(); i++) {
                if (coversMap(g.getChildAt(i), map, need, 0)) return false;
            }
            child = g;
            p = g.getParent();
        }
        return true;
    }

    private static java.lang.reflect.Method imeVisible;
    private static int imeType;
    private static boolean imeTried;

    /**
     * Whether the keyboard is up in Maps' window: Android 11 on as Android says it (WindowInsets.isVisible(ime), by
     * reflection: built against an older Android here); before, the window's bottom inset taller than a quarter of it.
     */
    private static boolean keyboardUp(Activity a) {
        try {
            View d = a.getWindow().getDecorView();
            android.view.WindowInsets in = d.getRootWindowInsets();
            if (in == null) return false;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                if (!imeTried) {
                    imeTried = true;
                    imeType = (Integer) Class.forName("android.view.WindowInsets$Type").getMethod("ime").invoke(null);
                    imeVisible = android.view.WindowInsets.class.getMethod("isVisible", int.class);
                }
                if (imeVisible != null) return (Boolean) imeVisible.invoke(in, imeType);
            }
            return d.getHeight() > 0 && in.getSystemWindowInsetBottom() > d.getHeight() / 4;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Whether [v] (or a view in it) is opaque, shown and covers [need] of the map's area [map]. */
    private static boolean coversMap(View v, android.graphics.Rect map, long need, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.9f || depth > 12) return false;
        if (v == box.get() || v == searchButton.get() || v == edge.get() || v == driveButton.get()) return false;
        android.graphics.Rect r = new android.graphics.Rect();
        if (!v.getGlobalVisibleRect(r) || !r.intersect(map) || (long) r.width() * r.height() < need) return false;
        if (opaque(v)) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (coversMap(g.getChildAt(i), map, need, depth + 1)) return true;
        }
        return false;
    }

    private static boolean opaque(View v) {
        android.graphics.drawable.Drawable bg = v.getBackground();
        if (bg instanceof android.graphics.drawable.ColorDrawable) {
            return android.graphics.Color.alpha(((android.graphics.drawable.ColorDrawable) bg).getColor()) >= 235 && bg.getAlpha() >= 235;
        }
        if (bg != null && bg.getOpacity() == android.graphics.PixelFormat.OPAQUE) return true;
        return v.isOpaque() && !(v instanceof android.view.SurfaceView) && !(v instanceof android.view.TextureView);
    }

    // ---- the edges: a blink as a warning starts, a glow over the last metres ----------------------------

    /**
     * Main thread: the screen's edges blink three times in [color] -- a frame only, so the route in the
     * middle stays in view, and touches go through to the map.
     */
    static void flash(int color) {
        Activity a = host.get();
        if (a == null || a.isFinishing() || covered) return;
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            View frame = new View(a);
            GradientDrawable edge = new GradientDrawable();
            edge.setColor(0x00000000);
            edge.setStroke(dp(a, 12), (color & 0x00FFFFFF) | 0xCC000000);
            edge.setCornerRadius(dp(a, 28));
            frame.setBackground(edge);
            frame.setClickable(false);
            frame.setFocusable(false);
            frame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            frame.setAlpha(0f);
            FrameRate.neutral(frame);
            decor.addView(frame, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            // The card and the button stay above it.
            View card = box.get();
            if (card != null && card.getParent() == decor) card.bringToFront();
            android.animation.ObjectAnimator blink = android.animation.ObjectAnimator.ofFloat(frame, "alpha", 0f, 1f, 0f, 1f, 0f, 1f, 0f);
            blink.setDuration(1800);
            blink.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    remove(frame);
                }
            });
            blink.start();
        } catch (Throwable t) {
            BlitzerDe.log("flash: " + t);
        }
    }

    /** Whether white reads better on [color] than near-black (WCAG contrast). */
    private static boolean whiteReads(int color) {
        double l = 0.2126 * linear((color >> 16) & 0xFF) + 0.7152 * linear((color >> 8) & 0xFF) + 0.0722 * linear(color & 0xFF);
        return 1.05 / (l + 0.05) > (l + 0.05) / 0.066;
    }

    private static double linear(int v) {
        double c = v / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /**
     * Main thread: while [on], the screen's edges glow in [color] -- the last metres before a camera, until it is
     * passed. Only the edges, so the route in the middle stays clear; touches go through.
     */
    static void glow(boolean on, int color) {
        final Glow current = edge.get();
        if (!on) {
            if (current != null && current.lit) {
                current.lit = false;
                current.animate().cancel();
                current.animate().alpha(0f).setDuration(300).withEndAction(() -> current.setVisibility(View.GONE)).start();
            }
            return;
        }
        Activity a = host.get();
        if (a == null || a.isFinishing() || !isMapsScreen(a)) return;
        try {
            Glow g = current;
            if (g == null || g.getParent() == null) {
                remove(g);
                g = new Glow(a);
                g.setVisibility(View.GONE);
                FrameRate.neutral(g);
                ((ViewGroup) a.getWindow().getDecorView()).addView(g, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                edge = new WeakReference<>(g);
                // The card and the button stay above it.
                View v = box.get();
                if (v != null && v.getParent() != null) v.bringToFront();
                View s = searchButton.get();
                if (s != null && s.getParent() != null) s.bringToFront();
            }
            g.tint(color);
            if (!g.lit) {
                g.lit = true;
                g.animate().cancel();
                if (covered) return;   // lit, shown once the map is back
                if (g.getVisibility() != View.VISIBLE) g.setAlpha(0f);
                g.setVisibility(View.VISIBLE);
                g.animate().alpha(1f).setDuration(300).start();
            }
        } catch (Throwable t) {
            BlitzerDe.log("glow: " + t);
        }
    }

    /** The edges' glow: each side shades from the colour to clear, 40 dp in. */
    static final class Glow extends View {
        boolean lit;
        private final Paint paint = new Paint();
        private final float depth;
        private int color;
        private Shader top, bottom, left, right;

        Glow(Context c) {
            super(c);
            depth = 40 * c.getResources().getDisplayMetrics().density;
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setWillNotDraw(false);
        }

        void tint(int c) {
            if (c == color && top != null) return;
            color = c;
            top = null;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            top = null;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            if (top == null) {
                int solid = (color & 0x00FFFFFF) | 0xD9000000, clear = color & 0x00FFFFFF;
                top = new LinearGradient(0, 0, 0, depth, solid, clear, Shader.TileMode.CLAMP);
                bottom = new LinearGradient(0, h, 0, h - depth, solid, clear, Shader.TileMode.CLAMP);
                left = new LinearGradient(0, 0, depth, 0, solid, clear, Shader.TileMode.CLAMP);
                right = new LinearGradient(w, 0, w - depth, 0, solid, clear, Shader.TileMode.CLAMP);
            }
            paint.setShader(top);
            canvas.drawRect(0, 0, w, depth, paint);
            paint.setShader(bottom);
            canvas.drawRect(0, h - depth, w, h, paint);
            paint.setShader(left);
            canvas.drawRect(0, 0, depth, h, paint);
            paint.setShader(right);
            canvas.drawRect(w - depth, 0, w, h, paint);
        }
    }

    // ---- putting the card on Maps' screen ------------------------------------------------------

    private static boolean isMaps(Activity a) {
        return a != null && MAPS_ACTIVITY.equals(a.getClass().getName());
    }

    /** Any of Maps' own screens (navigation included), not one of ours such as the settings. */
    private static boolean isMapsScreen(Activity a) {
        return a != null && a.getClass().getName().startsWith("com.google.");
    }

    /**
     * The card's width for a window [screenW] x [screenH]: 240 dp (by the size chosen), at most 3/4 of an upright
     * window and 40 % of one on its side (CardBrain.cardWidth).
     */
    private static int widthFor(Context c, float scale, int screenW, int screenH) {
        return CardBrain.cardWidth(screenW, screenH, c.getResources().getDisplayMetrics().density, scale);
    }

    /** The card's place when never moved: top right, under Maps' search bar and layers button. */
    private static void placeDefault(Context c, FrameLayout.LayoutParams lp, int screenH) {
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.leftMargin = 0;
        lp.bottomMargin = 0;
        lp.rightMargin = dp(c, 10);
        lp.topMargin = Math.round(screenH * BlitzerDe.BADGE_TOP[Math.max(0, Math.min(BlitzerDe.BADGE_TOP.length - 1, BlitzerDe.BADGE_POS))]);
        homeTop = lp.topMargin;
    }

    /** The card's top where it was put (its place, or where it was dragged): grown taller it moves up, smaller back to it. */
    private static int homeTop = -1;

    /** The screen turned or the window changed size: the card's width and place worked out for it again. */
    private static final View.OnLayoutChangeListener RESIZED = (v, l, t, r, btm, ol, ot, or, ob) -> {
        if (r - l == or - ol && btm - t == ob - ot) return;
        BlitzerDe.MAIN.post(BlitzerBanner::fitToScreen);
    };

    private static void fitToScreen() {
        try {
            fitToScreenNow();
        } catch (Throwable t) {
            BlitzerDe.log("card fit: " + t);
        }
    }

    private static void fitToScreenNow() {
        CardView b = box.get();
        if (b == null || !(b.getParent() instanceof View) || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        View parent = (View) b.getParent();
        int w = parent.getWidth(), h = parent.getHeight();
        if (w == 0 || h == 0) return;
        resetColumn();
        // The window got small (split screen) or big again: the card built anew for it.
        boolean compact = CardBrain.compact(w, h, b.getResources().getDisplayMetrics().density);
        Activity ha = host.get();
        if (compact != builtCompact && ha != null) {
            Trace.event("card: window " + (compact ? "small" : "large") + ", built anew");
            removeAll();
            attachMapViews(ha);
            return;
        }
        int width = widthFor(b.getContext(), b.scale, w, h);
        if (widener != null) widener.cancel();
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        wide = false;
        cardWidth = width;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        lp.width = b.worksBadge ? worksWidth(b, w) : width;
        if (mini) setMini(b, false);
        if (!placeCard(lp, w, h, chipX(), chipY())) placeDefault(b.getContext(), lp, h);
        unevade(b);
        b.setLayoutParams(lp);
        Trace.event("card fitted to " + w + "x" + h + ": w=" + width);
        logPlace("fitted", b);
        b.post(() -> keepCardOnScreen(b));
    }

    private static void attachMapViews(Activity a) {
        if (!isMaps(a)) return;
        BlitzerSettings.maybeSetup(a);   // the first start with the patch: the setup, once
        BlitzerWarn.learnLater(a);       // a question learnt while driving, now that Maps shows its map standing
        FrameRate.performance(a);        // Höchstleistung (or its window mode given back)
        Update.check(a);                 // a newer release of the patch
        if (!BlitzerDe.ON) return;
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            DisplayMetrics dm = a.getResources().getDisplayMetrics();
            int screenW = decor.getWidth() > 0 ? decor.getWidth() : dm.widthPixels;
            int screenH = decor.getHeight() > 0 ? decor.getHeight() : dm.heightPixels;
            if ((BlitzerDe.CHIP || BlitzerDe.CARD || BlitzerDe.BADGE || BlitzerDe.AVOID_BUTTON) && box.get() == null) {
                float scale = new float[]{0.85f, 1f, 1.2f}[Math.max(0, Math.min(2, BlitzerDe.CARD_SIZE))];
                // A small window (split screen, a pop-up): the small card, one small line, no strip.
                builtCompact = decor.getWidth() > 0 && CardBrain.compact(screenW, screenH, dm.density);
                if (builtCompact) scale = Math.min(scale, 0.85f);
                CardView c = new CardView(a, scale);
                resetColumn();
                edgeDefault = dp(a, 10);
                // One width, always: it never creeps across the screen as its texts change.
                cardWidth = widthFor(a, scale, screenW, screenH);
                // Grown taller (whole texts, a button): never past the screen's bottom -- it moves up as far as needed.
                c.addOnLayoutChangeListener((v, l, t, r, bottom, ol, ot, or, ob) -> {
                    // Growing or shrinking (a part folding open or shut): clear of Maps' buttons frame by frame.
                    boolean refit = c.refitAfterBadge;
                    c.refitAfterBadge = false;
                    boolean moved = l != ol || r != or || t != ot || bottom != ob;
                    if ((refit || (c.worksBadge && moved)) && !mini && Gps.navigatingNow()) {
                        try {
                            if (refit) settleUntil = SystemClock.uptimeMillis() + 500;
                            evadeNav(a, c);   // fit the actual measured badge or next warning before its first draw
                        } catch (Throwable problem) {
                            BlitzerDe.log("roadworks placement: " + problem);
                        }
                    } else if (bottom - t != ob - ot) fitNow(c);
                    if (bottom != ob) BlitzerDe.MAIN.post(() -> keepAboveBottom(c));
                });
                paletteIfChanged(a, c);
                c.refresh.setOnClickListener(v -> {
                    tick(v);
                    try {
                        refreshTapped(a);
                    } catch (Throwable t) {
                        BlitzerDe.log("card refresh: " + t);
                    }
                });
                c.avoid.setOnClickListener(v -> {
                    tick(v);
                    try {
                        avoidTapped(a);
                    } catch (Throwable t) {
                        BlitzerDe.log("card avoid: " + t);
                    }
                });
                c.drive.setOnClickListener(v -> {
                    tick(v);
                    try {
                        Drive.toggle(a);
                        driveChanged();
                    } catch (Throwable t) {
                        BlitzerDe.log("card drive: " + t);
                    }
                });
                c.report.setOnClickListener(v -> {
                    try {
                        double[] at = reportAt;
                        clearReport();
                        if (at != null) Report.at(a, at[0], at[1], false);
                    } catch (Throwable t) {
                        BlitzerDe.log("card report: " + t);
                    }
                });
                // The status line (its dot too), or the dot alone beside the line: why it has its colour; muted, the sound back.
                View.OnClickListener why = v -> {
                    try {
                        statusTapped(c);
                    } catch (Throwable t) {
                        BlitzerDe.log("card status: " + t);
                    }
                };
                c.statusRow.setOnClickListener(why);
                c.pip.setOnClickListener(why);
                c.aPip.setOnClickListener(why);
                c.hint.setOnClickListener(v -> {
                    HINT_END.run();
                    BlitzerSettings.open(a, BlitzerSettings.PAGE_BLITZER_DIAG);
                });
                // A tap: small, big again (small for want of room above Maps' sheet: with its actions, over the sheet);
                // big, the actions (with a warning on the card, its details first).
                c.setOnClickListener(v -> {
                    if (mini) {
                        // Small: open, with its actions at once (refresh, pins, mute ... -- one tap, not two).
                        miniForSheet = false;
                        setMini(c, false);
                        render();
                        pills();
                        setPanel(true);
                        return;
                    }
                    if (wide) setWide(false, false);
                    setPanel(!panelOpen);
                });
                // A long press: no sound for an hour -- or, muted, the sound back. Felt, and said in a line.
                c.setLongClickable(true);
                c.setOnLongClickListener(v -> {
                    try {
                        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
                        BlitzerWarn.muteAll(a, muted ? 0 : 60);
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                        android.widget.Toast.makeText(a, muted ? BlitzerDe.t("Warnungen wieder mit Ton", "Warnings with sound again")
                                : BlitzerDe.t("Stumm für 1 Stunde – lange drücken: wieder Ton", "Muted for 1 hour – long press: sound again"),
                                android.widget.Toast.LENGTH_SHORT).show();
                        Trace.event("card: long press, " + (muted ? "sound on" : "muted 1 h"));
                        lastChipUpdate = 0;
                        dataChanged();
                    } catch (Throwable t) {
                        BlitzerDe.log("card long press: " + t);
                    }
                    return true;
                });
                draggable(a, c, BlitzerDe.KEY_CHIP_X, BlitzerDe.KEY_CHIP_Y);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
                if (!placeCard(lp, screenW, screenH, chipX(), chipY())) placeDefault(a, lp, screenH);
                covered = false;
                wide = false;
                mini = false; folded = false; quietNavSince = 0;
                miniForSheet = false;
                quiet = false;
                statusShown = null;
                ringFrom = -1;
                highway = false;
                bigTouch = false;
                faded = false;
                dragging = false;
                evadeX = evadeY = evadeSeen = 0;
                fitAt = slotAt = 0;          // the room and the column seen for the card before
                passingUntil = 0;
                hushed = afterQuiet = false; // its line's row there (a new card's own)
                if (morphing != null) morphing.cancel();
                morphing = null;             // no morph of the card before, nor its symbol's step
                morphLook = null;
                stepAfterMorph = bloomNext = false;
                if (stepping != null) stepping.cancel();
                stepping = null;
                pillWant = pillShown = 0;    // its own pill and colours: set afresh
                shapeWant = shapeShown = -1;
                steppedOutFor = Long.MIN_VALUE;
                shownMode = -1;
                extraShown = "";
                extraRows.clear();
                hintOn = false;
                // Nothing to tell at the start: small at once (not first big for a few seconds).
                lastActivity = SystemClock.uptimeMillis() - MINI_AFTER_COUNTING_MS;
                tinyShown = "";
                sheetView = new WeakReference<>(null);
                avoidOn = false;
                reportOn = false;
                reportAt = null;
                burstFor = Long.MIN_VALUE;
                itemShown = Long.MIN_VALUE;
                panelOpen = false;
                chipText = null;
                statusHold = 0;
                // Shown by its first drawing, coming into view (enter) -- or not at all, when there is nothing to show.
                c.setVisibility(View.GONE);
                decor.addView(c, lp);
                FrameRate.neutral(c);   // its lines changing take no part in Android's choice of the screen's rate
                box = new WeakReference<>(c);
                builtFor = buildKey();
                c.post(() -> {
                    keepCardOnScreen(c);
                    logPlace("built", c);
                });
                decor.getViewTreeObserver().addOnGlobalLayoutListener(LAID_OUT);
                decor.addOnLayoutChangeListener(RESIZED);
                BlitzerDe.MAIN.postDelayed(COVER, 300);
                BlitzerDe.MAIN.postDelayed(TICK, 5000);
                BlitzerDe.MAIN.postDelayed(SHEET_WATCH, 600);
                touchSizes(a, c, Gps.navigatingNow());
                updateChip();
                render();
                BlitzerDe.MAIN.postDelayed(() -> {
                    if (box.get() == c) hints(a);
                }, 2500);
            }
            // Its own button, top middle like Maps' own: "🔍 In diesem Gebiet suchen", once the map looks
            // somewhere not loaded.
            if (BlitzerDe.SEARCH_BUTTON && searchButton.get() == null) {
                // As Maps' own "Search this area": a pill in its card colour, the words in its blue, a soft shadow.
                TextView sb = CardView.text(a, 14, true);
                sb.setText(Glyph.decorate("🔍 " + BlitzerDe.t("Blitzer in diesem Gebiet suchen", "Search this area for cameras"), false, false));
                GradientDrawable sbg = new GradientDrawable();
                sbg.setCornerRadius(dpf(a, Look.cornerDp(20)));
                sb.setBackground(sbg);
                styleSearch(sb, darkLook(a));
                sb.setElevation(dp(a, 4));
                sb.setGravity(Gravity.CENTER_VERTICAL);
                sb.setMinHeight(dp(a, 40));
                sb.setPadding(dp(a, 16), dp(a, 8), dp(a, 18), dp(a, 8));
                sb.setOnClickListener(v -> searchHere(a));
                sb.setVisibility(View.GONE);
                draggable(a, sb, BlitzerDe.KEY_SEARCH_X, BlitzerDe.KEY_SEARCH_Y);
                FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                if (!placeMoved(slp, screenW, screenH, BlitzerDe.SEARCH_X, BlitzerDe.SEARCH_Y)) slp.topMargin = Math.round(screenH * 0.16f);
                decor.addView(sb, slp);
                searchButton = new WeakReference<>(sb);
                updateChip();
            }
            // The drive mode's button: on the left, above Maps' sheet; moved where the finger leaves it.
            if (Drive.ENABLED && Drive.BUTTON_MAP && BlitzerDe.ON && driveButton.get() == null) {
                TextView db = CardView.text(a, 14, true);
                GradientDrawable dbg = new GradientDrawable();
                dbg.setCornerRadius(dpf(a, Look.cornerDp(24)));
                db.setBackground(dbg);
                db.setElevation(dp(a, 4));
                db.setGravity(Gravity.CENTER_VERTICAL);
                db.setMinHeight(dp(a, 48));
                db.setPadding(dp(a, 16), dp(a, 10), dp(a, 18), dp(a, 10));
                db.setOnClickListener(v -> {
                    tick(v);
                    Drive.toggle(a);
                    driveChanged();
                });
                draggable(a, db, BlitzerDe.KEY_DRIVE_X, BlitzerDe.KEY_DRIVE_Y);
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT);
                if (!placeMoved(dlp, screenW, screenH, BlitzerDe.DRIVE_X, BlitzerDe.DRIVE_Y)) {
                    dlp.leftMargin = dp(a, 12);
                    dlp.topMargin = Math.round(screenH * 0.56f);
                }
                decor.addView(db, dlp);
                FrameRate.neutral(db);
                driveButton = new WeakReference<>(db);
                driveLook(db);
            }
            // OpenStreetMap's speed limit: a sign at the left (shown once a limit is known).
            SpeedLimit.attach(a, decor, screenW, screenH);
        } catch (Throwable t) {
            BlitzerDe.log("map card: " + t);
        }
    }

    static void driveChanged() {
        try {
            TextView db = driveButton.get();
            Activity a = host.get();
            if (db == null && a != null && Drive.ENABLED && Drive.BUTTON_MAP && BlitzerDe.ON) {
                attachMapViews(a);
                db = driveButton.get();
            } else if (db != null && (!Drive.ENABLED || !Drive.BUTTON_MAP || !BlitzerDe.ON)) {
                remove(db);
                driveButton = new WeakReference<>(null);
                db = null;
            }
            if (db != null) driveLook(db);
            CardView cb = box.get();
            if (cb != null) drivePill(cb);
            awake(Drive.on() && Drive.AWAKE && !Gps.navigatingNow());   // also without card and button
        } catch (Throwable t) {
            BlitzerDe.log("drive button: " + t);
        }
        dataChanged();
    }

    /**
     * The drive mode's button in the card: there when its setting says so, Blitzer.de on, not navigating, not while a
     * route is being chosen, the card big. The card keeps the screen on while the drive mode runs (whether or not the
     * button on the map is there).
     */
    /** The drive mode's button belongs in the card now (it alone keeps the card up, the line switched off or not). */
    private static boolean drivePillWanted() {
        return Drive.ENABLED && Drive.BUTTON_CARD && BlitzerDe.ON && !Gps.navigatingNow() && !covered
                && !(Steer.canAvoid() && BlitzerDe.routeLive());
    }

    private static void drivePill(CardView b) {
        boolean nav = Gps.navigatingNow();
        boolean on = Drive.on();
        boolean show = drivePillWanted() && !mini;
        boolean wasShown = isOpen(b.drive);
        TextView d = b.drive;
        if (show) {
            String text = CardBrain.CAR + " " + (on ? BlitzerDe.t("Fahrmodus an · tippen zum Ausschalten", "Drive mode on · tap to switch off")
                    : BlitzerDe.t("Fahrmodus starten", "Start the drive mode"));
            put(d, Glyph.decorate(text, false, b.dark));
            Look.Palette p = b.look;
            // Running: filled in Maps' blue; else a quiet tonal button.
            inkOf(d, on ? p.onPrimary : p.onSecondaryContainer);
            if (d.getBackground() instanceof GradientDrawable) ((GradientDrawable) d.getBackground()).setColor(on ? p.primary : p.secondaryContainer);
            d.setContentDescription(CardBrain.spoken(text));
        }
        setOpen(d, show);
        if (show != wasShown) render();   // the card may be up for the button alone (or go with it)
        awake(on && Drive.AWAKE && !nav);
    }

    /** A view of 1 pixel, see-through, that keeps the screen on while the drive mode runs -- card or button there or not. */
    private static WeakReference<View> awakeView = new WeakReference<>(null);

    private static void awake(boolean on) {
        View v = awakeView.get();
        if (v != null && !v.isAttachedToWindow()) {   // went with a screen of Maps built anew: a new one on the new screen
            awakeView = new WeakReference<>(null);
            v = null;
        }
        Activity a = host.get();
        if (on && v == null && a != null) {
            View w = new View(a);
            w.setAlpha(0f);
            w.setKeepScreenOn(true);
            ((ViewGroup) a.getWindow().getDecorView()).addView(w, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT));
            awakeView = new WeakReference<>(w);
            BlitzerDe.log("drive mode: screen kept on");
        } else if (!on && v != null) {
            remove(v);
            awakeView = new WeakReference<>(null);
        }
    }

    /**
     * As Maps' own buttons on the map: its card colour with a blue car while off; filled blue while on (the screen kept
     * on through it); away while Maps navigates.
     */
    private static void driveLook(TextView db) {
        boolean on = Drive.on();
        boolean show = !Gps.navigatingNow();
        db.setVisibility(show ? View.VISIBLE : View.GONE);
        Activity ha = host.get();
        Look.Palette p = Look.of(ha != null && darkLook(ha));
        String text = CardBrain.CAR + " " + (on ? BlitzerDe.t("Fahrmodus an", "Drive mode on") : BlitzerDe.t("Fahrmodus", "Drive mode"));
        if (!TextUtils.equals(db.getText(), text) || !Boolean.valueOf(p.dark).equals(db.getTag())) {
            db.setText(Glyph.decorate(text, false, p.dark));
            db.setTag(p.dark);
        }
        db.setTextColor(on ? p.onPrimary : p.primary);
        if (db.getBackground() instanceof GradientDrawable) ((GradientDrawable) db.getBackground()).setColor(on ? p.primary : p.card);
        db.setContentDescription(on ? BlitzerDe.t("Fahrmodus an – tippen zum Ausschalten", "Drive mode on – tap to switch off")
                : BlitzerDe.t("Fahrmodus: Blitzer auf deinem Weg ohne Route – tippen", "Drive mode: cameras on your way without a route – tap"));
        // The screen stays on while the drive mode runs (a view's own wish, gone with it; Maps' navigation keeps its own).
        awake(on && Drive.AWAKE && show);
        if (show) db.post(() -> keepOnScreen(db));
    }

    /** The search button in Maps' colours for a light or dark look. */
    private static void styleSearch(TextView sb, boolean dark) {
        Look.Palette p = Look.of(dark);
        sb.setTextColor(p.primary);
        if (sb.getBackground() instanceof GradientDrawable) ((GradientDrawable) sb.getBackground()).setColor(p.card);
    }

    /** The button's 🔍: Blitzer.de loads where the map looks. */
    private static void searchHere(Activity a) {
        boolean ok = BlitzerDe.searchHere();
        android.widget.Toast.makeText(a, ok ? BlitzerDe.t("Suche Blitzer in diesem Gebiet …", "Searching this area for cameras …")
                : BlitzerDe.t("Wo die Karte hinschaut, ist nicht bekannt", "Where the map looks is not known"), android.widget.Toast.LENGTH_SHORT).show();
        TextView sb = searchButton.get();
        if (ok && sb != null) sb.setVisibility(View.GONE);
    }

    /** The route's cameras and hazards, nearest first, in a sheet; a tap shows one's details. */
    static void routeList(Activity a) {
        List<Object[]> route = BlitzerDe.routeList();
        if (route.isEmpty()) {
            android.widget.Toast.makeText(a, BlitzerDe.t("Nichts auf der Route", "Nothing on the route"), android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        Details.routeList(a, route);
    }

    /**
     * Reporting and confirming need Blitzer.de's own app (its server takes reports only from it): opens the app
     * when installed, else blitzer.de.
     */
    /**
     * Starts Blitzer.de's app (Plus first); false when neither is on the phone. Started without asking the package
     * manager first: a copy of Maps whose manifest does not name the app (a root mount install) is not shown it, but
     * may still start it.
     */
    static boolean launchApp(Activity a) {
        for (String pkg : new String[]{"de.blitzer.plus", "de.blitzer"}) {
            try {
                a.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    /** Blitzer.de's app when installed (Plus first), else null. */
    static String blitzerApp(Activity a) {
        for (String pkg : new String[]{"de.blitzer.plus", "de.blitzer"}) {
            try {
                Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
                if (i.resolveActivity(a.getPackageManager()) != null) return pkg;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * A pin's spot in Blitzer.de: its app at that place where it takes a place link (geo:), else the app as it opens;
     * without the app, Blitzer.de's map -- its website has no link to a single report or a place.
     */
    static void openAt(Activity a, double lat, double lng) {
        String pkg = blitzerApp(a);
        if (pkg != null) {
            try {
                Intent geo = new Intent(Intent.ACTION_VIEW, Uri.parse(String.format(java.util.Locale.ROOT, "geo:%.6f,%.6f?q=%.6f,%.6f", lat, lng, lat, lng)))
                        .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (geo.resolveActivity(a.getPackageManager()) != null) {
                    a.startActivity(geo);
                    BlitzerDe.log("details: opened " + pkg + " at the spot");
                    return;
                }
            } catch (Throwable ignored) {
            }
            report(a);
            return;
        }
        // Not seen (a copy of Maps whose manifest does not name it): started all the same, if it is there.
        if (launchApp(a)) return;
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.blitzer.de/karte/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            BlitzerDe.log("details: " + t);
        }
    }

    static void report(Activity a) {
        if (launchApp(a)) return;
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.blitzer.de/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            BlitzerDe.log("report: " + t);
        }
    }

    // ---- moving the card and the button ---------------------------------------------------

    /**
     * [v] follows a finger once it moves (when moving is on) and remembers where it was left, as parts of the
     * screen in [keyX] and [keyY]; a tap without moving is a click, a long press the long click.
     */
    static void draggable(Activity a, View v, String keyX, String keyY) {
        final int slop = android.view.ViewConfiguration.get(a).getScaledTouchSlop();
        final long longPress = android.view.ViewConfiguration.getLongPressTimeout();
        v.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean moving, longDone, slid;
            private Runnable pending;
            /** The finger's last place and time, and its smoothed speed (px/ms): for the stretch and the spring back. */
            private float lastX, lastY, vx, vy;
            private long lastT;

            @Override
            public boolean onTouch(View view, android.view.MotionEvent e) {
                try {
                    return touch(view, e);
                } catch (Throwable t) {
                    BlitzerDe.log("card touch: " + t);
                    return false;
                }
            }

            private boolean touch(View view, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        // Where it shows (moved out of the way of Maps' buttons, maybe): it follows the finger from there.
                        startX = view.getLeft() + Math.round(view.getTranslationX());
                        startY = view.getTop() + Math.round(view.getTranslationY());
                        moving = false;
                        longDone = false;
                        slid = false;
                        lastX = downX;
                        lastY = downY;
                        lastT = e.getEventTime();
                        vx = vy = 0;
                        view.setPressed(true);
                        press(view, true, 0f);
                        if (view.isLongClickable()) {
                            pending = () -> {
                                if (moving) return;
                                longDone = true;
                                view.setPressed(false);
                                view.performLongClick();
                            };
                            view.postDelayed(pending, longPress);
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        long dt = Math.max(1, e.getEventTime() - lastT);
                        vx = 0.6f * vx + 0.4f * (e.getRawX() - lastX) / dt;
                        vy = 0.6f * vy + 0.4f * (e.getRawY() - lastY) / dt;
                        lastX = e.getRawX();
                        lastY = e.getRawY();
                        lastT = e.getEventTime();
                        if (!moving && !longDone && !slid && !BlitzerDe.DRAG && Math.hypot(dx, dy) > slop) {
                            // Moving it is switched off: a finger sliding over it is neither a tap nor a long press
                            // (held on, it muted the warnings for an hour).
                            slid = true;
                            view.setPressed(false);
                            press(view, false, 1.2f);
                            if (pending != null) view.removeCallbacks(pending);
                        }
                        if (!moving && !longDone && BlitzerDe.DRAG && Math.hypot(dx, dy) > slop) {
                            moving = true;
                            view.setPressed(false);
                            if (view == box.get()) {
                                dragging = true;
                                unevade(view);
                            }
                            if (pending != null) view.removeCallbacks(pending);
                            // Moving a spread card: it is narrow again first, its right edge under the finger.
                            if (view == box.get() && wide) {
                                BlitzerDe.MAIN.removeCallbacks(NARROW);
                                if (widener != null) widener.cancel();
                                wide = false;
                                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
                                startX = view.getRight() - cardWidth;
                                lp.width = cardWidth;
                                view.setLayoutParams(lp);
                            }
                        }
                        if (moving) {
                            moveTo(view, startX + Math.round(dx), startY + Math.round(dy));
                            stretch(view, vx, vy);
                        }
                        return true;
                    }
                    case android.view.MotionEvent.ACTION_UP:
                        view.setPressed(false);
                        if (pending != null) view.removeCallbacks(pending);
                        if (view == box.get()) dragging = false;
                        // Let go: back to its shape with a spring, livelier the faster the finger was (Flexible Feedback).
                        press(view, false, 1.4f + Math.min(2.2f, (float) Math.hypot(vx, vy) * 0.6f));
                        if (longDone || slid) return true;
                        if (!moving) {
                            view.performClick();
                            return true;
                        }
                        View parent = (View) view.getParent();
                        if (parent != null && parent.getWidth() > 0 && parent.getHeight() > 0) {
                            boolean card = view == box.get();
                            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
                            // The card keeps its right edge: it grows to the left and down, never off its place.
                            int left = lp.leftMargin, top = lp.topMargin;
                            int width = lp.width > 0 ? lp.width : view.getWidth();
                            float fx = (card ? left + width : left) / (float) parent.getWidth();
                            float fy = top / (float) parent.getHeight();
                            // Let go near the right edge: it is at the edge (magnetic) -- where Maps' buttons stand,
                            // with a light tick as it snaps there.
                            if (card && parent.getWidth() - (left + width) <= dp(a, 28)) {
                                fx = 1f;
                                tick(view);
                            }
                            // Navigating, the card has a place of its own.
                            boolean nav = card && Gps.navigatingNow();
                            BlitzerDe.prefs(a).edit().putFloat(nav ? BlitzerDe.KEY_CHIP_NAV_X : keyX, fx)
                                    .putFloat(nav ? BlitzerDe.KEY_CHIP_NAV_Y : keyY, fy).apply();
                            if (!card && BlitzerDe.KEY_DRIVE_X.equals(keyX)) {
                                BlitzerDe.DRIVE_X = fx;
                                BlitzerDe.DRIVE_Y = fy;
                            } else if (!card && BlitzerDe.KEY_SEARCH_X.equals(keyX)) {
                                BlitzerDe.SEARCH_X = fx;
                                BlitzerDe.SEARCH_Y = fy;
                            } else if (card) {
                                if (nav) {
                                    BlitzerDe.CHIP_NAV_X = fx;
                                    BlitzerDe.CHIP_NAV_Y = fy;
                                } else {
                                    BlitzerDe.CHIP_X = fx;
                                    BlitzerDe.CHIP_Y = fy;
                                }
                                placeCard(lp, parent.getWidth(), parent.getHeight(), fx, fy);
                                if (mini) lp.width = width;
                                view.setLayoutParams(lp);
                                // From where it was let go to its place, gliding (not a jump).
                                int jump = left - (parent.getWidth() - lp.rightMargin - width);
                                if (jump != 0 && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                                    view.setTranslationX(jump);
                                    view.animate().translationX(0f).setDuration(Motion.ms(280))
                                            .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f)).start();
                                }
                            }
                            if (box.get() != null) builtFor = buildKey();
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_CANCEL:
                        view.setPressed(false);
                        if (pending != null) view.removeCallbacks(pending);
                        if (view == box.get()) dragging = false;
                        press(view, false, 1.2f);
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    /**
     * Flexible Feedback (ColorOS 17): pressed ([down]) the card or button gives a little -- a small button more --
     * and let go it springs back to its shape with [tension] (0: just back). Never stuck: any failure leaves it whole.
     */
    private static void press(View v, boolean down, float tension) {
        try {
            if (down) {
                v.setPivotX(v.getWidth() / 2f);
                v.setPivotY(v.getHeight() / 2f);
                // The design: a small button gives way to 0.86 at once (0.08 s); the big card only a little.
                float s = v.getWidth() <= dp(v.getContext(), 72) ? 0.86f : 0.96f;
                squashTo(v, s, s, 80, new android.view.animation.DecelerateInterpolator(1.5f));
            } else if (tension > 0) {
                // Let go: back past its size and a little short of it, then still -- the design's 0.86, 1.07, 0.98, 1
                // (a big card's smaller give in proportion); a quicker finger, a little livelier and quicker.
                float lively = Math.min(1f, Math.max(0f, (tension - 1.2f) / 2.4f));
                springBack(v, Math.round(420 - 95 * lively), 0.5f + 0.06f * lively, 1f / 7f);
            } else {
                squashTo(v, 1f, 1f, Motion.ms(240), Look.Motion.CHANGE);
            }
            sink(v, down, tension);
        } catch (Throwable t) {
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setTranslationZ(0f);
        }
    }

    /**
     * [v] back to its size from where it is ([ms] long, each axis on its own -- a drag's stretch too): past it by
     * [over] of the way, back short of it by [under], then still (CardBrain.springBack, the "Federnd" design).
     */
    private static void springBack(View v, long ms, float over, float under) {
        android.animation.Animator old = SQUASH.remove(v);
        if (old != null) old.cancel();
        float fx = v.getScaleX(), fy = v.getScaleY();
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() || (Math.abs(fx - 1f) < 0.002f && Math.abs(fy - 1f) < 0.002f)) {
            v.setScaleX(1f);
            v.setScaleY(1f);
            return;
        }
        android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(0f, 1f);
        an.setDuration(Math.max(1, ms));
        an.setInterpolator(new android.view.animation.LinearInterpolator());   // the keyframes ease themselves
        an.addUpdateListener(x -> {
            float t = (Float) x.getAnimatedValue();
            v.setScaleX(CardBrain.springBack(t, fx, 1f, over, under));
            v.setScaleY(CardBrain.springBack(t, fy, 1f, over, under));
        });
        an.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator x) {
                cancelled = true;
            }
            @Override public void onAnimationEnd(android.animation.Animator x) {
                if (cancelled) return;
                v.setScaleX(1f);
                v.setScaleY(1f);
            }
        });
        SQUASH.put(v, an);
        an.start();
    }

    private static final java.util.Map<View, android.animation.Animator> SINK = new java.util.WeakHashMap<>();

    /**
     * Pressed, it sinks towards the map a little (its shadow draws in); let go, it rises back with the same spring --
     * felt as much as seen. Never below the map's own layer: at most its own elevation down.
     */
    private static void sink(View v, boolean down, float tension) {
        android.animation.Animator old = SINK.remove(v);
        if (old != null) old.cancel();
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
            v.setTranslationZ(0f);
            return;
        }
        float to = down ? -Math.min(v.getElevation(), dpf(v.getContext(), 2.5f)) : 0f;
        android.animation.ObjectAnimator z = android.animation.ObjectAnimator.ofFloat(v, View.TRANSLATION_Z, to);
        z.setDuration(down ? 80 : 420);
        z.setInterpolator(down ? Look.Motion.CHANGE
                : tension > 0 ? new android.view.animation.OvershootInterpolator(tension) : Look.Motion.CHANGE);
        SINK.put(v, z);
        z.start();
    }

    /** The press and stretch animations running, by view (their own: the card's other scale animations stay as they are). */
    private static final java.util.Map<View, android.animation.Animator> SQUASH = new java.util.WeakHashMap<>();

    /** [v] to [sx], [sy] in [ms] (0: at once), the one before stopped where it was. */
    private static void squashTo(View v, float sx, float sy, long ms, android.animation.TimeInterpolator curve) {
        android.animation.Animator old = SQUASH.remove(v);
        if (old != null) old.cancel();
        if (ms <= 0) {
            v.setScaleX(sx);
            v.setScaleY(sy);
            return;
        }
        android.animation.AnimatorSet set = new android.animation.AnimatorSet();
        set.playTogether(android.animation.ObjectAnimator.ofFloat(v, View.SCALE_X, sx),
                android.animation.ObjectAnimator.ofFloat(v, View.SCALE_Y, sy));
        set.setDuration(ms);
        set.setInterpolator(curve);
        SQUASH.put(v, set);
        set.start();
    }

    /**
     * Moved by the finger at [vx], [vy] px/ms: stretched a little in that direction, more the faster (at most 8 %), and
     * three quarters of that narrower across (the design's 1.08 by 0.94) -- it follows the finger as something soft would.
     */
    private static void stretch(View v, float vx, float vy) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        float sx = CardDynamics.stretch(vx, vy), sy = CardDynamics.stretch(vy, vx);
        squashTo(v, v.getScaleX() + (sx - v.getScaleX()) * 0.35f, v.getScaleY() + (sy - v.getScaleY()) * 0.35f, 0, null);
    }

    /** Where the card was moved to for the mode now: while navigating its own place (once moved there), else the map's. */
    private static float chipX() {
        return Gps.navigatingNow() && BlitzerDe.CHIP_NAV_X >= 0 ? BlitzerDe.CHIP_NAV_X : BlitzerDe.CHIP_X;
    }

    private static float chipY() {
        return Gps.navigatingNow() && BlitzerDe.CHIP_NAV_X >= 0 ? BlitzerDe.CHIP_NAV_Y : BlitzerDe.CHIP_Y;
    }

    /** The moved card's place: its right edge [fx] and top [fy] as parts of the screen; false when never moved. */
    private static boolean placeCard(FrameLayout.LayoutParams lp, int w, int h, float fx, float fy) {
        if (fx < 0 || fy < 0) return false;
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.leftMargin = 0;
        lp.bottomMargin = 0;
        // Put at the right edge (by a finger, or so set): as far in as Maps' own buttons there, not on the screen's edge.
        lp.rightMargin = atEdge(fx) ? edgeRight(w)
                : Math.max(0, Math.min(Math.max(0, w - cardWidth), Math.round((1 - Math.min(1f, fx)) * w)));
        lp.topMargin = Math.max(0, Math.round(fy * h));
        homeTop = lp.topMargin;
        return true;
    }

    /** Whether a card's saved right edge [fx] is the screen's right edge (let go there, or so set): see placeCard. */
    static boolean atEdge(float fx) {
        return fx >= 0.985f;
    }

    /**
     * How far in from the screen's right edge a card at the edge sits: as Maps' buttons there (their right edge, seen in
     * the last look), else 10 dp -- never more than a sixth of the window.
     */
    private static int edgeRight(int w) {
        int px = edgeMargin >= 0 ? edgeMargin : edgeDefault;
        return Math.max(0, Math.min(px, w / 6));
    }

    /** Maps' buttons' distance from the right edge (px, -1: not seen), and 10 dp as the default (set as the card is built). */
    private static int edgeMargin = -1, edgeDefault;

    /** A moved view's place: [fx],[fy] parts of the screen; false when it was never moved. */
    static boolean placeMoved(FrameLayout.LayoutParams lp, int w, int h, float fx, float fy) {
        if (fx < 0 || fy < 0) return false;
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = Math.round(fx * w);
        lp.topMargin = Math.round(fy * h);
        lp.rightMargin = 0;
        return true;
    }

    /** Puts [view] at [x],[y] in its parent, all of it on screen. */
    private static void moveTo(View view, int x, int y) {
        View parent = (View) view.getParent();
        if (parent == null || !(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        int w = lp.width > 0 ? lp.width : view.getWidth();
        int maxX = Math.max(0, parent.getWidth() - w), maxY = Math.max(0, parent.getHeight() - view.getHeight());
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = Math.max(0, Math.min(maxX, x));
        lp.topMargin = Math.max(0, Math.min(maxY, y));
        lp.rightMargin = 0;
        lp.bottomMargin = 0;
        view.setLayoutParams(lp);
    }

    /** A moved view that would stick out past the screen's edge comes back in. */
    private static void keepOnScreen(View view) {
        if (!(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (lp.gravity != (Gravity.TOP | Gravity.LEFT)) return;
        moveTo(view, lp.leftMargin, lp.topMargin);
    }

    /** The card wholly on the screen (a turned phone, a smaller window): its right edge and top kept where they fit. */
    private static void keepCardOnScreen(View view) {
        View parent = (View) view.getParent();
        if (parent == null || parent.getWidth() == 0 || !(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        if ((lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) != Gravity.RIGHT) {
            keepOnScreen(view);
            return;
        }
        int right = Math.max(0, Math.min(lp.rightMargin, parent.getWidth() - cardWidth));
        int top = Math.max(0, Math.min(lp.topMargin, parent.getHeight() - Math.max(view.getHeight(), dp(view.getContext(), 64))));
        if (right != lp.rightMargin || top != lp.topMargin) {
            lp.rightMargin = right;
            lp.topMargin = top;
            view.setLayoutParams(lp);
        }
    }

    /** The card's bottom on the screen (it grew): moved up by what reaches past it, not while a finger moves it. */
    private static void keepAboveBottom(CardView b) {
        try {
            if (dragging || !(b.getParent() instanceof View) || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
            if ((lp.gravity & Gravity.VERTICAL_GRAVITY_MASK) == Gravity.BOTTOM) return;   // grows upwards anyway
            int ph = ((View) b.getParent()).getHeight();
            if (ph == 0) return;
            // As high as it must be to end above the screen's bottom -- and back down to its own place once it is
            // smaller again (it used to stay up for good after the actions or a long warning had opened).
            int home = homeTop >= 0 ? homeTop : lp.topMargin;
            int want = Math.max(0, Math.min(home, ph - dp(b.getContext(), 8) - b.getHeight()));
            if (want == lp.topMargin) return;
            lp.topMargin = want;
            b.setLayoutParams(lp);
        } catch (Throwable t) {
            BlitzerDe.log("card bottom: " + t);
        }
    }

    /** A light tick under the finger for the card's and the map's buttons (felt in a moving car, without looking). */
    private static void tick(View v) {
        try {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (Throwable ignored) {
        }
    }

    // ---- helpers ----------------------------------------------------------------------------

    private static void removeAll() {
        View aw = awakeView.get();
        if (aw != null) remove(aw);
        awakeView = new WeakReference<>(null);
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        BlitzerDe.MAIN.removeCallbacks(COVER);
        BlitzerDe.MAIN.removeCallbacks(COVER_SOON);
        BlitzerDe.MAIN.removeCallbacks(PANEL_CLOSE);
        BlitzerDe.MAIN.removeCallbacks(WAZE_END);
        BlitzerDe.MAIN.removeCallbacks(TICK);
        BlitzerDe.MAIN.removeCallbacks(PIN_WATCH);
        BlitzerDe.MAIN.removeCallbacks(EXPLAIN_END);
        BlitzerDe.MAIN.removeCallbacks(HINT_END);
        BlitzerDe.MAIN.removeCallbacks(UNFADE);
        BlitzerDe.MAIN.removeCallbacks(FPS_CHECK);
        BlitzerDe.MAIN.removeCallbacks(PASS_END);
        BlitzerDe.MAIN.removeCallbacks(SHEET_WATCH);
        BlitzerDe.MAIN.removeCallbacks(WAIT_TICK);
        BlitzerDe.MAIN.removeCallbacks(COAST);
        BlitzerDe.MAIN.removeCallbacks(PASSED_END);
        if (coaster != null) coaster.cancel();
        if (stepping != null) stepping.cancel();
        stepping = null;
        if (morphing != null) morphing.cancel();
        morphing = null;
        if (blooming != null) blooming.cancel();
        blooming = null;
        morphLook = null;
        stepAfterMorph = bloomNext = false;
        sheetView = new WeakReference<>(null);
        tinyShown = "";
        if (cornering != null) cornering.cancel();
        if (fading != null) fading.cancel();
        if (evading != null) evading.cancel();
        faded = false;
        mini = false; folded = false; quietNavSince = 0;
        miniForSheet = false;
        quiet = false;
        passUntil = 0;
        statusShown = null;
        ringFrom = -1;
        dragging = false;
        evadeX = evadeY = evadeSeen = 0;
        shownMode = -1;
        extraShown = "";
        extraRows.clear();
        hintOn = false;
        Report.dismissChip();
        reportAt = null;
        reportOn = false;
        wazeUntil = 0;
        coverSoon = false;
        panelOpen = false;
        try {
            CardView old = box.get();
            if (old != null && old.getParent() instanceof View) {
                View decor = (View) old.getParent();
                decor.removeOnLayoutChangeListener(RESIZED);
                decor.getViewTreeObserver().removeOnGlobalLayoutListener(LAID_OUT);
            }
        } catch (Throwable ignored) {
        }
        if (widener != null) widener.cancel();
        wide = false;
        avoidOn = false;
        burstFor = Long.MIN_VALUE;
        itemShown = Long.MIN_VALUE;
        if (counter != null) counter.cancel();
        shownMetres = -1;
        CardView spun = box.get();
        if (spun != null) spun.refresh.spin(false);
        for (android.animation.ValueAnimator anim : new ArrayList<>(FOLDS.values())) anim.cancel();
        FOLDS.clear();
        OPEN.clear();
        remove(box.get());
        box = new WeakReference<>(null);
        remove(searchButton.get());
        searchButton = new WeakReference<>(null);
        remove(driveButton.get());
        driveButton = new WeakReference<>(null);
        BlitzerDe.MAIN.removeCallbacks(FOLD_WHEN_QUIET);
        remove(edge.get());
        edge = new WeakReference<>(null);
    }

    private static void remove(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private static float dpf(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }
}
