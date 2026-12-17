package io.github.tro123n.blitzer;

import android.content.Context;
import android.graphics.Typeface;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

/** BitChord-inspired contrast, neutral surfaces and category accents, using Maps' local fonts. */
final class Look {
    private Look() {}

    /** One of Maps' two sets of colours. */
    static final class Palette {
        final boolean dark;
        /** The card itself (Maps' search bar and floating buttons), and the shades above it. */
        final int card, cardHigh, cardHighest;
        final int onSurface, onSurfaceVariant, outline, outlineVariant;
        final int primary, onPrimary, primaryContainer, onPrimaryContainer;
        final int secondaryContainer, onSecondaryContainer;
        final int tertiary, tertiaryContainer, onTertiaryContainer;
        final int error, onError, errorContainer, onErrorContainer;
        /** Amber for notes ("not all loaded"), readable on the card. */
        final int warning;

        Palette(boolean dark, int[] c) {
            this.dark = dark;
            card = c[0];
            cardHigh = c[1];
            cardHighest = c[2];
            onSurface = c[3];
            onSurfaceVariant = c[4];
            outline = c[5];
            outlineVariant = c[6];
            primary = c[7];
            onPrimary = c[8];
            primaryContainer = c[9];
            onPrimaryContainer = c[10];
            secondaryContainer = c[11];
            onSecondaryContainer = c[12];
            tertiary = c[13];
            tertiaryContainer = c[14];
            onTertiaryContainer = c[15];
            error = c[16];
            onError = c[17];
            errorContainer = c[18];
            onErrorContainer = c[19];
            warning = c[20];
        }
    }

    // BitChord Theme.kt: neutral day/night surfaces. Secondary ink is lifted for contrast on
    // translucent and selected surfaces. Warning, error and status colours keep separate meanings.
    static final Palette LIGHT = new Palette(false, new int[]{
            0xFFFFFFFF, 0xFFF2F2F7, 0xFFE5E5EA,
            0xFF08080A, 0xFF55555D, 0xFF797981, 0xFFD8D8DE,
            0xFF0D0D0F, 0xFFFFFFFF, 0xFF1C1C1E, 0xFFFFFFFF,
            0xFF242429, 0xFFFFFFFF,
            0xFF006C42, 0xFFDAF7E8, 0xFF004D30,
            0xFFBA1835, 0xFFFFFFFF, 0xFFFFDFE4, 0xFF720A20,
            0xFF894500});
    static final Palette DARK = new Palette(true, new int[]{
            0xFF0D0D0F, 0xFF1C1C1E, 0xFF303035,
            0xFFFFFFFF, 0xFFBDBDC6, 0xFF8E8E93, 0xFF414147,
            0xFFFFFFFF, 0xFF000000, 0xFFF2F2F7, 0xFF101012,
            0xFFF4F4F7, 0xFF0D0D0F,
            0xFF6AE3A3, 0xFF163F30, 0xFFADFFCF,
            0xFFFF899D, 0xFF40000E, 0xFF65192A, 0xFFFFD6DE,
            0xFFFFCD6B});
    static final Palette BLACK = new Palette(true, new int[]{
            0xFF000000, 0xFF19191B, 0xFF2C2C2E,
            0xFFFFFFFF, 0xFFBDBDC6, 0xFF8E8E93, 0xFF414147,
            0xFFFFFFFF, 0xFF000000, 0xFFF2F2F7, 0xFF101012,
            0xFFF4F4F7, 0xFF0D0D0F,
            0xFF6AE3A3, 0xFF163F30, 0xFFADFFCF,
            0xFFFF899D, 0xFF40000E, 0xFF65192A, 0xFFFFD6DE,
            0xFFFFCD6B});

    static Palette of(boolean dark) {
        return dark ? (mapsBlack() ? BLACK : DARK) : LIGHT;
    }

    // ---- as bearinmind's patch shapes Maps -----------------------------------------------------------

    private static long shapesAt = -60_000;
    private static boolean black;

    /** Whether bearinmind's "black theme" is on: Maps' dark greys are black then (BLACK). */
    static boolean mapsBlack() {
        shapes();
        return black;
    }

    private static void shapes() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - shapesAt < 5000) return;
        shapesAt = now;
        try {
            Class<?> c = Class.forName("org.ungoogled.ui.Shapes");
            black = c.getField("BLACK").getBoolean(null);
        } catch (Throwable t) {
            black = false;
        }
    }

    static float cornerDp(float dp) { return dp; }


    // ---- what a symbol stands for, in Google's colours -------------------------------------------

    /** The kinds of symbol (CardBrain.category): no colour of its own, or the colour of its kind. */
    static final int CAT_NONE = 0, CAT_RED = 1, CAT_AMBER = 2, CAT_BLUE = 3, CAT_ORANGE = 4, CAT_GREEN = 5;

    /** A kind's colour behind its symbol (as Maps' own incident symbols: filled circles). */
    static int categoryColor(int category, boolean dark) {
        switch (category) {
            case CAT_RED: return dark ? 0xFFFF637B : 0xFFC81B3C;
            case CAT_AMBER: return dark ? 0xFFFFCA54 : 0xFFFFB31C;
            case CAT_BLUE: return dark ? 0xFF77BEFF : 0xFF1768CB;
            case CAT_ORANGE: return 0xFFFF932F;
            case CAT_GREEN: return dark ? 0xFF47DA96 : 0xFF00764B;
            default: return dark ? 0xFF9AA0A6 : 0xFF5F6368;
        }
    }

    // ---- colour arithmetic --------------------------------------------------------------------

    /** [a] and [b] mixed: [t] 0 is [a], 1 is [b] (alpha too). */
    static int mix(int a, int b, float t) {
        float u = Math.max(0f, Math.min(1f, t));
        int r = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int x = (a >>> shift) & 0xFF, y = (b >>> shift) & 0xFF;
            r |= Math.round(x + (y - x) * u) << shift;
        }
        return r;
    }

    /** [color]'s own alpha, 0..1. */
    static float alphaOf(int color) {
        return ((color >>> 24) & 0xFF) / 255f;
    }

    /** [color] with [alpha] (0..1) instead of its own. */
    static int alpha(int color, float alpha) {
        return (Math.round(Math.max(0f, Math.min(1f, alpha)) * 255) << 24) | (color & 0x00FFFFFF);
    }

    /** WCAG's relative luminance of [color] (alpha left aside). */
    static double luminance(int color) {
        return 0.2126 * linear((color >> 16) & 0xFF) + 0.7152 * linear((color >> 8) & 0xFF) + 0.0722 * linear(color & 0xFF);
    }

    private static double linear(int v) {
        double c = v / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** WCAG's contrast of two colours: 1 (the same) to 21 (black on white). */
    static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    /** What reads on [background]: white, or Maps' near-black -- the one with more contrast. */
    static int on(int background) {
        return contrast(0xFFFFFFFF, background) >= contrast(0xFF1F1F1F, background) ? 0xFFFFFFFF : 0xFF1F1F1F;
    }

    // ---- Google Sans, from Maps itself ------------------------------------------------------------

    /** Maps' own font files (res/font: GoogleSansMedium.ttf ...); null where this Maps has none (then Android's). */
    private static Typeface medium, text, textMedium;
    private static boolean fontsLoaded;

    /** Google Sans Medium: the card's big numbers and titles. */
    static Typeface medium(Context c) {
        fonts(c);
        return medium != null ? medium : Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    /** Google Sans Text: the card's small lines. */
    static Typeface text(Context c) {
        fonts(c);
        return text != null ? text : Typeface.DEFAULT;
    }

    /** Google Sans Text Medium: the card's line of what matters, buttons. */
    static Typeface textMedium(Context c) {
        fonts(c);
        return textMedium != null ? textMedium : Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    /** Whether Maps' own fonts were found (for the log). */
    static boolean mapsFonts() {
        return medium != null;
    }

    private static void fonts(Context c) {
        if (fontsLoaded || c == null) return;
        fontsLoaded = true;
        medium = mapsFont(c, "GoogleSansMedium", "google_sans_medium");
        text = mapsFont(c, "GoogleSansTextRegular", "google_sans_text");
        textMedium = mapsFont(c, "GoogleSansTextMedium", "google_sans_text_medium");
        if (textMedium == null) textMedium = medium;
        BlitzerDe.log("card: Google Sans " + (medium != null ? "from Maps" : "not found, Android's font"));
    }

    private static Typeface mapsFont(Context c, String... names) {
        android.content.res.Resources r = c.getResources();
        for (String name : names) {
            for (String pkg : new String[]{c.getPackageName(), "com.google.android.apps.maps"}) {
                try {
                    int id = r.getIdentifier(name, "font", pkg);
                    if (id == 0) continue;
                    Typeface t = r.getFont(id);
                    if (t != null) return t;
                } catch (Throwable ignored) {
                    // not this one (a downloadable font, another Maps): the next name
                }
            }
        }
        return null;
    }

    // ---- motion ---------------------------------------------------------------------------------

    /** Material 3's curves (made on first use: Android's classes). */
    static final class Motion {
        private Motion() {}

        /** Things arriving: fast, then settling (emphasized decelerate). */
        static final Interpolator ENTER = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
        /** Things leaving: slow, then away (emphasized accelerate). */
        static final Interpolator EXIT = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);
        /** Things changing in place (standard). */
        static final Interpolator CHANGE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    }
}
