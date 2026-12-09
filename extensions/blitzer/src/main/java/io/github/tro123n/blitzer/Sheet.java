package io.github.tro123n.blitzer;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Blitzer.de's sheets (a pin's details, the route's list, a Waze alert) as Claude's app shows its thoughts: up from the
 * bottom to at most three quarters of the screen; pulled up -- by the grabber or anywhere on it -- all the way; pulled
 * down a step or away, a flick counts; scrolled to its top, the content's own drag pulls the sheet down. A tap above it
 * closes it, so does Back. The map dims behind it as far as it is up.
 */
final class Sheet extends FrameLayout {
    /** How far up it comes at first: three quarters of the screen at most. */
    static final float FIRST = 0.75f;
    /** How dark the map gets behind it. */
    private static final float DIM = 0.32f;
    /** A flick faster than this (px/s) goes on to the next step in its direction. */
    private static final float FLICK = 900f;

    private final Dialog dialog;
    private final View scrim, panel, scroller;
    private final int slop, grab;
    /** The panel's height as laid out, its first step (FIRST of the window, at most all of it), the window's height. */
    private int panelH, firstH, viewH;
    /** How much of the panel is up (px). */
    private float shown;
    private boolean opened, expanded, closing, dragging, outside, onGrab;
    private float downY, startShown;
    private ValueAnimator anim;
    private VelocityTracker tracker;
    private int topInset, bottomInset;

    private Sheet(Dialog d, View panel, View scroller) {
        super(d.getContext());
        this.dialog = d;
        this.panel = panel;
        this.scroller = scroller;
        Context c = d.getContext();
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        grab = dp(c, 36);
        scrim = new View(c);
        scrim.setBackgroundColor(Color.BLACK);
        scrim.setAlpha(0f);
        addView(scrim, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(panel, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        // Drawn behind the system bars (edge to edge): the sheet keeps clear of them.
        final int padBottom = panel.getPaddingBottom();
        setOnApplyWindowInsetsListener((v, insets) -> {
            topInset = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            if (bottom != bottomInset) {
                bottomInset = bottom;
                panel.setPadding(panel.getPaddingLeft(), panel.getPaddingTop(), panel.getPaddingRight(), padBottom + bottom);
            }
            requestLayout();
            return insets;
        });
    }

    /** [d] shows [panel] as such a sheet; [scroller]: the part of it that scrolls, null for none. */
    static Sheet show(Dialog d, View panel, View scroller) {
        Sheet s = new Sheet(d, panel, scroller);
        d.setContentView(s);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setGravity(Gravity.BOTTOM);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(0);
            // Typing a comment: the window gets smaller above the keyboard, the sheet goes all the way up (onLayout).
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.setOnKeyListener((di, key, e) -> {
            if (key != KeyEvent.KEYCODE_BACK) return false;
            if (e.getAction() == KeyEvent.ACTION_UP) s.close();
            return true;
        });
        d.show();
        return s;
    }

    /** Down and away, then the dialog closes. */
    void close() {
        if (closing) return;
        closing = true;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(shown, 0f);
        anim.setDuration(closeMs > 0 ? closeMs : Math.max(140, Math.min(240, Math.round(shown / Math.max(1f, viewH) * 320))));
        anim.setInterpolator(Look.Motion.EXIT);
        anim.addUpdateListener(an -> {
            shown = (Float) an.getAnimatedValue();
            apply();
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator an) {
                try {
                    dialog.dismiss();
                } catch (Throwable ignored) {
                }
            }
        });
        anim.start();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec), h = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, h);
        scrim.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        // All the way up leaves the status bar and a little of the map above it.
        int most = Math.max(dp(getContext(), 160), h - topInset - dp(getContext(), 12));
        panel.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(most, MeasureSpec.AT_MOST));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        scrim.layout(0, 0, w, h);
        int ph = panel.getMeasuredHeight();
        panel.layout(0, h - ph, w, h);
        // The keyboard came: all the way up, so what is typed stays in sight.
        if (viewH > 0 && h < viewH * 0.85f) expanded = true;
        viewH = h;
        panelH = ph;
        firstH = Math.min(ph, Math.round(h * FIRST));
        if (!opened) {
            opened = true;
            shown = 0;
            apply();
            post(() -> animateTo(firstH, Look.Motion.ENTER, 300));
            return;
        }
        if (closing) {
            apply();
            return;
        }
        shown = Math.min(shown, panelH);
        apply();
        // Grown or shrunk (comments came, the map's details): to its step again, smoothly.
        float target = expanded ? panelH : firstH;
        if (!dragging && (anim == null || !anim.isRunning()) && Math.abs(target - shown) > 1) {
            post(() -> {
                if (!dragging && !closing && (anim == null || !anim.isRunning())) animateTo(expanded ? panelH : firstH, Look.Motion.CHANGE, 220);
            });
        }
    }

    /** The panel's top in this view (px): what of it is up. */
    private float panelTop() {
        return getHeight() - shown;
    }

    private void apply() {
        panel.setTranslationY(Math.max(0f, panelH - shown));
        float f = firstH <= 0 ? 0f : Math.min(1f, shown / firstH);
        scrim.setAlpha(DIM * f);
    }

    private void animateTo(float target, android.view.animation.Interpolator curve, long ms) {
        if (closing) return;
        if (anim != null) anim.cancel();
        final float to = Math.max(0f, Math.min(panelH, target));
        anim = ValueAnimator.ofFloat(shown, to);
        anim.setDuration(ms);
        anim.setInterpolator(curve);
        anim.addUpdateListener(an -> {
            shown = (Float) an.getAnimatedValue();
            apply();
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override public void onAnimationCancel(android.animation.Animator an) {
                cancelled = true;
            }

            @Override public void onAnimationEnd(android.animation.Animator an) {
                // The content grew or shrank meanwhile (comments came): on to its step as it is now.
                if (cancelled || closing || dragging) return;
                float step = expanded ? panelH : firstH;
                if (Math.abs(step - shown) > 1) {
                    post(() -> {
                        if (!closing && !dragging && (anim == null || !anim.isRunning())) {
                            animateTo(expanded ? panelH : firstH, Look.Motion.CHANGE, 220);
                        }
                    });
                }
            }
        });
        anim.start();
        expanded = panelH > firstH + 1 && to >= panelH - 1;
    }

    /**
     * Where a drag lets go, with [vy] px/s (down positive): the next step, the first one, or away -- as fast as it was
     * let go: a slow pull settles gently, a flick briskly (ColorOS 17's progressive motion).
     */
    private void settle(float vy) {
        boolean higher = panelH > firstH + dp(getContext(), 8);
        long ms = CardBrain.settleMs(vy);
        if (higher && shown > firstH + 1) {
            float target = vy < -FLICK ? panelH : vy > FLICK ? firstH : shown > (firstH + panelH) / 2f ? panelH : firstH;
            animateTo(target, Look.Motion.CHANGE, ms);
            return;
        }
        if (higher && vy < -FLICK) {
            animateTo(panelH, Look.Motion.CHANGE, ms);
            return;
        }
        if (Details.closeSheet(firstH - Math.min(shown, firstH), firstH, vy)) {
            closeMs = Math.min(240, ms);
            close();
        } else {
            animateTo(firstH, Look.Motion.CHANGE, ms);
        }
    }

    /** The closing's length when a flick closed it (0: as usual). */
    private long closeMs;

    private boolean scrolledToTop() {
        return scroller == null || !scroller.canScrollVertically(-1);
    }

    private void startDrag(MotionEvent e) {
        dragging = true;
        downY = e.getRawY();
        startShown = shown;
        if (anim != null) anim.cancel();
    }

    private void track(MotionEvent e, boolean begin) {
        if (begin || tracker == null) {
            if (tracker != null) tracker.recycle();
            tracker = VelocityTracker.obtain();
        }
        tracker.addMovement(e);
    }

    private float velocity() {
        if (tracker == null) return 0f;
        tracker.computeCurrentVelocity(1000);
        float v = tracker.getYVelocity();
        tracker.recycle();
        tracker = null;
        return v;
    }

    private void begin(MotionEvent e) {
        downY = e.getRawY();
        dragging = false;
        float top = panelTop();
        outside = e.getY() < top;
        onGrab = !outside && e.getY() < top + grab;
        track(e, true);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (closing) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                begin(e);
                return outside;   // above the sheet: ours (a tap there closes it)
            case MotionEvent.ACTION_MOVE: {
                if (tracker != null) tracker.addMovement(e);
                if (dragging) return true;
                float dy = e.getRawY() - downY;
                if (Math.abs(dy) < slop) return false;
                // Down: the grabber, or the content at its top. Up: as long as there is more of the sheet to show.
                if (dy > 0 ? onGrab || scrolledToTop() : shown < panelH - 1) {
                    startDrag(e);
                    return true;
                }
                return false;
            }
            default:
                return dragging;
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (closing) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // Nothing in the sheet took it: the dimmed map above, or a plain part of the sheet.
                begin(e);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (tracker != null) tracker.addMovement(e);
                if (!dragging && !outside && Math.abs(e.getRawY() - downY) >= slop) startDrag(e);
                if (dragging) {
                    shown = Math.max(0f, Math.min(panelH, startShown - (e.getRawY() - downY)));
                    apply();
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (tracker != null) tracker.addMovement(e);
                float vy = velocity();
                if (dragging) {
                    dragging = false;
                    settle(vy);
                } else if (outside && e.getY() < panelTop()) {
                    close();
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                velocity();
                if (dragging) {
                    dragging = false;
                    settle(0f);
                }
                return true;
            default:
                return true;
        }
    }

    private static int dp(Context c, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }
}
