package io.github.tro123n.blitzer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/**
 * BitChord's surface, typography and floating-bar proportions, implemented for platform Views.
 * Static surfaces. MapGlass handles the dynamic underlay on Maps controls.
 */
final class Glass {
    private Glass() {}

    static int dp(Context c, float n) {
        return Math.round(c.getResources().getDisplayMetrics().density * n);
    }

    static int stroke(Context c) { return Math.max(1, dp(c, 0.5f)); }
    static int edge(boolean dark) { return dark ? 0x20FFFFFF : 0x19000000; }

    /** Light comes from the leading corner. The tint follows the incident, never the download status. */
    static int[] tones(Look.Palette p, int tint, int alpha) {
        int base = p.card;
        int top = tint == 0 ? Look.mix(base, p.cardHighest, 0.45f)
                : Look.mix(base, tint, p.dark ? 0.20f : 0.12f);
        int a = Math.min(255, Math.max(0, alpha)) << 24;
        return new int[]{a | (top & 0xFFFFFF), a | (base & 0xFFFFFF)};
    }

    static GradientDrawable surface(Context c, Look.Palette p, int tint, int opacity, float radius) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, tones(p, tint, opacity));
        g.setCornerRadius(dp(c, radius));
        g.setStroke(stroke(c), edge(p.dark));
        return g;
    }

    static GradientDrawable solid(Context c, int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radius));
        return g;
    }

    static void tile(View view, Look.Palette p) {
        Context c = view.getContext();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(c, 16), dp(c, 3), dp(c, 16), dp(c, 3));
        view.setLayoutParams(lp);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(Look.alpha(p.onSurface, 0.09f)),
                solid(c, p.cardHigh, 19), null));
    }

    static void typography(TextView v, float sp, boolean strong) {
        v.setTextSize(sp);
        v.setLetterSpacing(sp >= 20 ? -0.012f : sp >= 16 ? 0.003f : 0.016f);
        v.setTypeface(strong ? Look.textMedium(v.getContext()) : Look.text(v.getContext()));
        if (sp >= 20) v.setTypeface(Look.medium(v.getContext()), android.graphics.Typeface.BOLD);
    }

    static void toggle(Switch sw, Look.Palette p) {
        int[][] states = {{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}};
        // OEM track drawables may have an embedded alpha that hides the active state on black.
        Context c = sw.getContext();
        GradientDrawable track = solid(c, p.outlineVariant, 18);
        track.setSize(dp(c, 48), dp(c, 28));
        track.setColor(new ColorStateList(states, new int[]{
                p.outlineVariant, p.dark ? 0xFF38D182 : 0xFF057B4D, p.outline}));
        GradientDrawable thumb = solid(c, 0xFFFFFFFF, 16);
        thumb.setSize(dp(c, 22), dp(c, 22));
        sw.setTrackTintList(null);
        sw.setThumbTintList(null);
        sw.setShowText(false);
        sw.setTrackDrawable(track);
        sw.setThumbDrawable(new android.graphics.drawable.InsetDrawable(thumb, dp(c, 3)));
        sw.refreshDrawableState();
        sw.setSwitchMinWidth(dp(c, 50));
        sw.setMinHeight(dp(c, 48));
    }

    static View symbol(Context c, int icon, int color, int size) {
        return new View(c) {
            @Override protected void onDraw(Canvas canvas) {
                Glyph.draw(canvas, icon, getWidth() / 2f, getHeight() / 2f, dp(c, size), color);
            }
        };
    }

    /** Lightly underdamped, as in BitChord's selected tab. No motion if disabled in Android. */
    static void select(View view) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        view.animate().cancel();
        view.setScaleX(0.94f);
        view.setScaleY(0.94f);
        view.animate().scaleX(1f).scaleY(1f).setDuration(360)
                .setInterpolator(CardDynamics::glassSpring).start();
    }

    static LinearLayout bar(Context c, Look.Palette p) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setBackground(surface(c, p, 0, 248, 40));
        bar.setElevation(dp(c, 6));
        int gap = dp(c, 4);
        bar.setPadding(gap, gap, gap, gap);
        return bar;
    }

    static void tab(LinearLayout bar, Look.Palette p, int icon, String label, boolean active, Runnable action) {
        Context c = bar.getContext();
        int ink = p.onSurface;
        LinearLayout tab = new LinearLayout(c) {
            @Override public CharSequence getAccessibilityClassName() {
                return android.widget.Button.class.getName();
            }
        };
        tab.setFocusable(true);
        tab.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        tab.setOrientation(LinearLayout.VERTICAL);
        tab.setGravity(Gravity.CENTER);
        tab.setMinimumHeight(dp(c, 54));
        tab.setSelected(active);
        tab.setContentDescription(label);
        tab.setBackground(new RippleDrawable(ColorStateList.valueOf(Look.alpha(p.onSurface, 0.10f)),
                null, solid(c, 0xFFFFFFFF, 32)));
        // The dock stays mounted while settings pages change. Keep the hit box stable,
        // and draw from the current selection even after a keyboard or Back action.
        View glyph = new View(c) {
            @Override protected void drawableStateChanged() {
                super.drawableStateChanged();
                invalidate();
            }
            @Override protected void onDraw(Canvas canvas) {
                Glyph.draw(canvas, icon, getWidth() / 2f, getHeight() / 2f,
                        dp(c, tab.isSelected() ? 28 : 26), ink);
            }
        };
        glyph.setDuplicateParentStateEnabled(true);
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tab.addView(glyph, new LinearLayout.LayoutParams(dp(c, 28), dp(c, 28)));
        TextView title = new TextView(c);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        typography(title, 10, true);
        title.setTextColor(ink);
        title.setLetterSpacing(0.045f);
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setText(label);
        tab.addView(title);
        // MapsTabs already animates the indicator. A second whole-tab scale
        // would move the label as the new page appears.
        tab.setOnClickListener(v -> action.run());
        bar.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
    }
}
