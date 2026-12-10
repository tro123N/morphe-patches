package io.github.tro123n.blitzer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * The card's drawn parts, each a small view of its own -- the symbol in its ring, the limit sign, the round buttons,
 * the live dot, the strip of what lies ahead, the section control's gauge, the small card's face. Each draws only
 * what it is given; BlitzerBanner decides what and when. Main thread.
 */
final class CardParts {
    private CardParts() {}

    private static float dp(View v, float dp) {
        return dp * v.getResources().getDisplayMetrics().density;
    }

    /** A square view [size] pixels wide whatever its parent offers. */
    private static int square(int size, int spec) {
        return View.resolveSize(size, spec);
    }

    /**
     * [old] stopped (its end run), a new run from 0 to 1 started: [ms] long along [curve], each frame [frame] and [v]
     * drawn again, at its end (or when stopped) [end]. Nothing of it can throw into Maps.
     */
    static ValueAnimator run(View v, ValueAnimator old, long ms, android.animation.TimeInterpolator curve,
                             java.util.function.Consumer<Float> frame, Runnable end) {
        if (old != null) old.cancel();
        ValueAnimator n = ValueAnimator.ofFloat(0f, 1f);
        n.setDuration(Math.max(1, ms));
        n.setInterpolator(curve);
        n.addUpdateListener(an -> {
            try {
                frame.accept((Float) an.getAnimatedValue());
            } catch (Throwable ignored) {
            }
            v.invalidate();
        });
        n.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator an) {
                try {
                    end.run();
                } catch (Throwable ignored) {
                }
                v.invalidate();
            }
        });
        n.start();
        return n;
    }

    /** Whether [v] should move: shown, laid out, and the system's animations on (off: everything at once). */
    static boolean moving(View v) {
        try {
            return ValueAnimator.areAnimatorsEnabled() && v.isShown() && v.getWidth() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The warning's symbol on a disc in its colour, in a ring that closes as you get there (the way from where it
     * first showed). Its kind at a glance, how near at a glance. It moves as ColorOS 17 does: a new symbol springs in
     * while the old one gives way, colours flow into each other, it lifts out of the card with a shadow under it, the
     * ring is drawn round as it comes, a light rides the ring's end, rings of light run over its disc over the last
     * metres and a flash goes over it as they begin -- a Blitzer flashes. Never anything that could stop Maps drawing.
     */
    static final class IconRing extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint emojiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private int glyph = -1, fill, ink, ring, track, size;
        private String emoji = "";
        private float progress = -1f;
        /** The light passing over the disc (0 to 1), -1: none. */
        private float shine = -1f;
        private ValueAnimator shining;
        private final android.graphics.Path disc = new android.graphics.Path();
        private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        /** What the shadow's shader was made for (it is made again only when that changes, not every frame). */
        private float shadeKey = Float.NaN;
        private int shadeTint;
        /** Something drawn already: the first symbol and colours come without a transition. */
        private boolean shown;
        /** The symbol before the last change, giving way while the new one springs in ([morph] 0 to 1; 1: done). */
        private int oldGlyph = -1, oldInk;
        private String oldEmoji = "";
        private float morph = 1f;
        private ValueAnimator morphing;
        /** The colours being left for the ones set, by [blend] (0 to 1; 1: the ones set). */
        private int fromFill, fromInk, fromRing, fromTrack;
        private float blend = 1f;
        private ValueAnimator blending;
        /** How far the symbol stands out of the card (0 to 1): the shadow under it. */
        private float lift;
        /** The last metres: rings of light running over the disc, one after the other ([wave] 0 to 1; -1: none). */
        private boolean urgent;
        private float wave = -1f;
        private ValueAnimator waving;
        /** A camera's flash over the disc (1 fading to 0). */
        private float flash;
        private ValueAnimator flashing;
        /** Coming in: the ring drawn round from the top ([drawn] 0 to 1; 1: whole). */
        private float drawn = 1f;
        private ValueAnimator drawing;
        /** Passed: the symbol gives way to a tick (set by passed(), undone by the next set()). */
        private boolean done;

        IconRing(Context c, int size) {
            super(c);
            this.size = size;
            emojiPaint.setTextAlign(Paint.Align.CENTER);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setSize(int px) {
            if (px == size) return;
            size = px;
            requestLayout();
            invalidate();
        }

        /** Whether moving is wanted at all: not when the system's animations are switched off (then all is at once). */
        private boolean moving() {
            try {
                return ValueAnimator.areAnimatorsEnabled() && isShown() && getWidth() > 0;
            } catch (Throwable t) {
                return false;
            }
        }

        /** [glyph] (none: [emoji], a symbol of the settings' own) in [ink] on a disc of [fill]; the ring [ring] on [track]. */
        void set(int glyph, String emoji, int fill, int ink, int ring, int track) {
            String e = emoji == null ? "" : emoji;
            boolean sameSymbol = glyph == this.glyph && e.equals(this.emoji) && !done;
            boolean sameColours = fill == this.fill && ink == this.ink && ring == this.ring && track == this.track;
            if (sameSymbol && sameColours) return;
            boolean animate = shown && moving();
            if (!sameColours) {
                if (animate) {
                    // From the colours as they show now (half way through another change, too).
                    fromFill = Look.mix(fromFill, this.fill, blend);
                    fromInk = Look.mix(fromInk, this.ink, blend);
                    fromRing = Look.mix(fromRing, this.ring, blend);
                    fromTrack = Look.mix(fromTrack, this.track, blend);
                    blending = run(blending, 300, Look.Motion.CHANGE, v -> blend = v, () -> blend = 1f);
                    blend = 0f;
                } else {
                    stop(blending);
                    blend = 1f;
                }
            }
            if (!sameSymbol) {
                boolean had = this.glyph >= 0 || !this.emoji.isEmpty() || done;
                if (animate && had) {
                    oldGlyph = done ? Icons.CHECK : this.glyph;
                    oldEmoji = done ? "" : this.emoji;
                    oldInk = Look.mix(fromInk, this.ink, blend);
                    morphing = run(morphing, 340, new LinearInterpolator(), v -> morph = v, () -> morph = 1f);
                    morph = 0f;
                } else {
                    stop(morphing);
                    morph = 1f;
                }
            }
            done = false;
            this.glyph = glyph;
            this.emoji = e;
            this.fill = fill;
            this.ink = ink;
            this.ring = ring;
            this.track = track;
            if (!shown) {
                fromFill = fill;
                fromInk = ink;
                fromRing = ring;
                fromTrack = track;
            }
            shown = true;
            invalidate();
        }

        /**
         * One streak of light crossing the disc from left to right (ColorOS 17's light moving over a surface): the moment
         * the symbol steps out of the card, or is passed.
         */
        void shine() {
            shine(0, 700);
        }

        /**
         * As the "Heraustreten" design: a narrow streak, leaning a little, crossing the disc -- after [delay] ms, [ms]
         * long (the design: 84 ms after the symbol starts out, 756 ms), eased as there.
         */
        void shine(long delay, long ms) {
            if (!moving()) return;
            stop(shining);
            shine = -1f;   // nothing yet while it waits
            ValueAnimator n = ValueAnimator.ofFloat(0f, 1f);
            n.setDuration(Math.max(1, ms));
            n.setStartDelay(Math.max(0, delay));
            n.setInterpolator(new LinearInterpolator());   // eased where it is drawn (CardBrain.ease)
            n.addUpdateListener(an -> {
                shine = (Float) an.getAnimatedValue();
                invalidate();
            });
            n.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator an) {
                    shine = -1f;
                    invalidate();
                }
            });
            shining = n;
            n.start();
        }

        /** The light's strength for shine() and flash() at night ([dark]): softer in a dark car. */
        void setNight(boolean dark) {
            night = dark;
        }

        private boolean night;

        /** How far it stands out of the card now ([k]: 0 in it, 1 out; more at a spring's peak): the shadow under it. */
        void setLift(float k) {
            float to = Float.isNaN(k) ? 0f : Math.max(0f, k);
            if (Math.abs(to - lift) < 0.003f) return;
            lift = to;
            invalidate();
        }

        /**
         * The last metres ([on]): rings of light run over the disc one after the other, a little quicker the faster
         * you drive ([fast]) -- seen from the corner of an eye. Off: the one running finishes, no new one.
         */
        void setUrgent(boolean on, boolean fast) {
            if (on == urgent && (!on || waving != null)) return;
            urgent = on;
            if (!on) return;   // the wave running ends by itself (onRepeat)
            if (!moving() || !isAttachedToWindow()) return;
            stop(waving);
            ValueAnimator w = ValueAnimator.ofFloat(0f, 1f);
            w.setDuration(fast ? 900 : 1200);
            w.setRepeatCount(ValueAnimator.INFINITE);
            w.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
            w.addUpdateListener(an -> {
                wave = (Float) an.getAnimatedValue();
                invalidate();
            });
            w.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationRepeat(android.animation.Animator an) {
                    if (!urgent) an.cancel();
                }
                @Override public void onAnimationCancel(android.animation.Animator an) {
                    wave = -1f;
                    if (waving == an) waving = null;
                    invalidate();
                }
            });
            waving = w;
            w.start();
        }

        /**
         * A flash over the disc, bright at once and fading: a Blitzer flashes -- when its last metres begin. [strength]
         * 0 to 1: at night less (a white flash dazzles in a dark car).
         */
        void flash(float strength) {
            if (!moving()) return;
            flashStrength = Math.max(0f, Math.min(1f, strength));
            flashing = run(flashing, 420, new android.view.animation.DecelerateInterpolator(1.6f), v -> flash = 1f - v, () -> flash = 0f);
            flash = 1f;
        }

        /** How strong the flash is (flash()). */
        private float flashStrength = 1f;

        /** A new warning comes: the ring drawn round from the top as the symbol springs in. */
        void arrive() {
            if (!moving()) return;
            drawing = run(drawing, 460, Look.Motion.ENTER, v -> drawn = v, () -> drawn = 1f);
            drawn = 0f;
            if (glyph >= 0 || !emoji.isEmpty()) {
                // The symbol from small, as out of nothing (no old one to give way).
                oldGlyph = -1;
                oldEmoji = "";
                morphing = run(morphing, 380, new LinearInterpolator(), v -> morph = v, () -> morph = 1f);
                morph = 0f;
            }
        }

        /** Passed: the ring closes, the symbol gives way to a tick, a light goes over it -- done, until the next set(). */
        void passed() {
            if (done) return;
            if (!moving()) {
                done = true;
                progress = 1f;
                invalidate();
                return;
            }
            oldGlyph = glyph;
            oldEmoji = emoji;
            oldInk = Look.mix(fromInk, ink, blend);
            done = true;
            float from = Math.max(0f, progress);
            morphing = run(morphing, 340, new LinearInterpolator(), v -> {
                morph = v;
                progress = from + (1f - from) * Math.min(1f, v * 1.6f);
            }, () -> {
                morph = 1f;
                progress = 1f;
            });
            morph = 0f;
            shine();
        }

        /** How far along the way to it (0 to 1); below 0: not known, the ring empty. */
        void setProgress(float p) {
            if (done) return;   // passed: it stays closed until the next warning
            float q = p < 0 || Float.isNaN(p) ? -1f : Math.max(0f, Math.min(1f, p));
            if (Math.abs(q - progress) < 0.004f) return;
            progress = q;
            invalidate();
        }

        /** [a] started again (the one before stopped): [ms] long, [curve], each frame [frame], at its end [end]. */
        private ValueAnimator run(ValueAnimator a, long ms, android.animation.TimeInterpolator curve,
                                  java.util.function.Consumer<Float> frame, Runnable end) {
            stop(a);
            ValueAnimator n = ValueAnimator.ofFloat(0f, 1f);
            n.setDuration(Math.max(1, ms));
            n.setInterpolator(curve);
            n.addUpdateListener(an -> {
                try {
                    frame.accept((Float) an.getAnimatedValue());
                } catch (Throwable ignored) {
                }
                invalidate();
            });
            n.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator an) {
                    try {
                        end.run();
                    } catch (Throwable ignored) {
                    }
                    invalidate();
                }
            });
            n.start();
            return n;
        }

        private static void stop(ValueAnimator a) {
            if (a != null) a.cancel();
        }

        @Override
        protected void onDetachedFromWindow() {
            // Nothing keeps running for a card that is gone; all as it should end.
            for (ValueAnimator a : new ValueAnimator[]{morphing, blending, flashing, drawing, shining}) {
                if (a != null) a.end();
            }
            stop(waving);
            waving = null;
            wave = -1f;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (urgent && waving == null) {
                urgent = false;
                setUrgent(true, false);
            }
        }

        @Override
        protected void onVisibilityChanged(View changed, int visibility) {
            super.onVisibilityChanged(changed, visibility);
            // Out of sight (the card folded away or covered): no rings running for nobody; back with it.
            if (visibility != VISIBLE || !isShown()) {
                if (waving != null) waving.cancel();
            } else if (urgent && waving == null) {
                urgent = false;
                setUrgent(true, false);
            }
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(square(size, w), square(size, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) return;
            try {
                drawAt(c, getWidth() / 2f, getHeight() / 2f, s, 0f, 0, 0f);
            } catch (Throwable t) {
                // A frame of the symbol lost, never Maps' picture.
            }
        }

        /**
         * Its look [s] wide, centred on [cx], [cy] of [c] -- for the card growing out of its button too, which draws it
         * gliding: [bare] 0 as it shows, 1 the symbol alone ([bareGlyph] wide, in [bareInk]: as the button shows it),
         * in between its disc and ring coming (or going) round it.
         */
        void drawAt(Canvas c, float cx, float cy, float s, float bare, int bareInk, float bareGlyph) {
            float solid = 1f - Math.max(0f, Math.min(1f, bare));
            float stroke = Math.max(2f, s * 0.07f);
            float r = s / 2f - stroke / 2f;
            int curFill = fade(Look.mix(fromFill, fill, blend), solid), curInk = Look.mix(fromInk, ink, blend);
            int curRing = fade(Look.mix(fromRing, ring, blend), solid), curTrack = fade(Look.mix(fromTrack, track, blend), solid);
            float inner = s / 2f - stroke * 1.8f;
            // Lifted out of the card: a soft shadow under the disc, a little below it.
            if (lift > 0.01f && solid > 0.01f) {
                float l = Math.min(1.2f, lift), dy = s * 0.045f * l, rs = inner * (1.02f + 0.16f * l);
                // Tinted a little with the disc's colour, as a coloured thing casts it.
                int tint = Look.mix(0xFF000000, curFill | 0xFF000000, 0.3f);
                float key = cx * 31f + (cy + dy) * 17f + rs * 7f + Math.min(1f, l) + solid * 5f;
                if (shadeKey != key || shadeTint != tint || shade.getShader() == null) {
                    shadeKey = key;
                    shadeTint = tint;
                    shade.setShader(new android.graphics.RadialGradient(cx, cy + dy, rs,
                            new int[]{Look.alpha(tint, 0.36f * Math.min(1f, l) * solid), Look.alpha(tint, 0f)}, new float[]{0.62f, 1f},
                            android.graphics.Shader.TileMode.CLAMP));
                }
                c.drawCircle(cx, cy + dy, rs, shade);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(curTrack);
            arc.set(cx - r, cy - r, cx + r, cy + r);
            if (solid > 0.01f) {
                if (drawn >= 1f) c.drawCircle(cx, cy, r, paint);
                else if (drawn > 0f) c.drawArc(arc, -90f, 360f * drawn, false, paint);
            }
            float p = Math.min(progress, drawn >= 1f ? 1f : Math.max(0f, drawn));
            if (p > 0 && solid > 0.01f) {
                paint.setColor(curRing);
                c.drawArc(arc, -90f, 360f * p, false, paint);
                // A light riding the ring's end (ColorOS 17's luminous head), while it closes.
                if (p < 0.995f && !done) {
                    double a = Math.toRadians(-90 + 360 * p);
                    float hx = cx + r * (float) Math.cos(a), hy = cy + r * (float) Math.sin(a);
                    paint.setStyle(Paint.Style.FILL);
                    boolean lightRing = Look.luminance(curRing | 0xFF000000) > 0.55;
                    paint.setColor(Look.alpha(lightRing ? curTrack | 0xFF000000 : 0xFFFFFFFF, 0.28f * solid));
                    c.drawCircle(hx, hy, stroke * 1.05f, paint);
                    paint.setColor(fade(lightRing ? Look.mix(curRing | 0xFF000000, 0xFF000000, 0.18f) : Look.mix(curRing | 0xFF000000, 0xFFFFFFFF, 0.75f), solid));
                    c.drawCircle(hx, hy, stroke * 0.42f, paint);
                }
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(curFill);
            // The disc breathes a little with the rings of light running over it.
            float breath = wave >= 0f ? 0.035f * (float) Math.sin(Math.PI * Math.min(1f, wave * 2f)) : 0f;
            float rd = inner * (1f + breath) * (0.6f + 0.4f * solid);   // coming round the symbol, it grows out from it
            if (solid > 0.01f) c.drawCircle(cx, cy, rd, paint);
            // The last metres: a ring of light goes out over the disc from its middle to its rim, fading as it goes --
            // a ping, again and again (inside the disc: around it there is no room to see one).
            if (wave >= 0f && solid > 0.01f) {
                int ping = Look.on(Look.mix(fromFill, fill, blend));
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, stroke * (0.9f - 0.5f * wave)));
                paint.setColor(Look.alpha(ping, 0.42f * (1f - wave) * solid));
                c.drawCircle(cx, cy, rd * (0.3f + 0.68f * wave), paint);
                paint.setStyle(Paint.Style.FILL);
            }
            // The symbol: the new one springs in from small as the old one shrinks away (both fade). Bare, it is the
            // button's: its size and ink.
            float base = inner * 1.24f;
            if (bare > 0f) {
                base += (bareGlyph - base) * Math.min(1f, bare);
                curInk = Look.mix(curInk, bareInk, Math.min(1f, bare));
            }
            if (morph < 1f && (oldGlyph >= 0 || !oldEmoji.isEmpty())) {
                float out = Math.min(1f, morph / 0.55f);
                int oi = bare > 0f ? Look.mix(oldInk, bareInk, Math.min(1f, bare)) : oldInk;
                drawSymbol(c, oldGlyph, oldEmoji, cx, cy, base, 1f - 0.45f * out, Look.alpha(oi, Look.alphaOf(oi) * (1f - out)), inner);
            }
            float in = morph >= 1f ? 1f : Math.max(0f, (morph - 0.25f) / 0.75f);
            if (in > 0f) {
                float k = morph >= 1f ? 1f : CardBrain.springOut(in, 2.2f);
                int g = done ? Icons.CHECK : glyph;
                String e = done ? "" : emoji;
                drawSymbol(c, g, e, cx, cy, base, 0.55f + 0.45f * k, Look.alpha(curInk, Look.alphaOf(curInk) * Math.min(1f, in * 1.6f)), inner);
            }
            if (solid > 0.5f && ((shine >= 0f && shine <= 1f) || flash > 0.01f)) {
                disc.reset();
                disc.addCircle(cx, cy, inner, android.graphics.Path.Direction.CW);
                int saved = c.save();
                c.clipPath(disc);
                if (shine >= 0f && shine <= 1f) {
                    // The design's streak: 14 of the disc's 34 wide, leaning 25 degrees, from well left of the disc to
                    // well right of it -- bright in its middle, clear at its sides; inside the disc only.
                    float e = CardBrain.ease(shine);
                    float bx = cx + inner * (-3.41f + 6.59f * e), half = inner * 0.41f;
                    float nx = 0.9063f, ny = 0.4226f;   // across the streak: cos 25, sin 25
                    light.setShader(new android.graphics.LinearGradient(bx - nx * half, cy - ny * half, bx + nx * half, cy + ny * half,
                            new int[]{0x00FFFFFF, Look.alpha(0xFFFFFFFF, night ? 0.34f : 0.55f), 0x00FFFFFF}, null,
                            android.graphics.Shader.TileMode.CLAMP));
                    c.drawRect(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f, light);
                }
                if (flash > 0.01f) {
                    // The flash: white from the middle out, all over the disc for an instant (softer at night).
                    float f = flash * flashStrength;
                    light.setShader(new android.graphics.RadialGradient(cx, cy, inner * 1.2f,
                            new int[]{Look.alpha(0xFFFFFFFF, 0.9f * f), Look.alpha(0xFFFFFFFF, 0.35f * f)}, null,
                            android.graphics.Shader.TileMode.CLAMP));
                    c.drawRect(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f, light);
                }
                c.restoreToCount(saved);
            }
        }

        /** Its symbol: Icons' (-1: an emoji of the settings' own instead). */
        int glyph() {
            return done ? Icons.CHECK : emoji.isEmpty() ? glyph : -1;
        }

        /** [color] with its alpha times [k]. */
        private static int fade(int color, float k) {
            return k >= 1f ? color : Look.alpha(color, Look.alphaOf(color) * Math.max(0f, k));
        }

        /** [glyph] (or [emoji]) [base] wide at [k] of its size, in [color]. */
        private void drawSymbol(Canvas c, int glyph, String emoji, float cx, float cy, float base, float k, int color, float inner) {
            if (Look.alphaOf(color) <= 0.01f) return;
            int saved = c.save();
            c.scale(k, k, cx, cy);
            if (glyph >= 0) {
                Glyph.draw(c, glyph, cx, cy, base, color);
            } else if (emoji != null && !emoji.isEmpty()) {
                emojiPaint.setTextSize(inner * 1.05f);
                emojiPaint.setAlpha(Math.round(255 * Look.alphaOf(color)));
                Paint.FontMetrics m = emojiPaint.getFontMetrics();
                c.drawText(emoji, cx, cy - (m.ascent + m.descent) / 2f, emojiPaint);
            }
            c.restoreToCount(saved);
        }
    }

    /** The limit as a road sign: white, a red ring, the number in black -- light card or dark. */
    static final class LimitSign extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private int value, size;
        /** The limit's number as wanted, and as drawn now (the old one until the sign has turned half way). */
        private String label = "", shown = "";

        LimitSign(Context c, int size, Typeface face) {
            super(c);
            this.size = size;
            text.setTypeface(face);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(0xFF1F1F1F);
            text.setFakeBoldText(face == null);
        }

        void setSize(int px) {
            if (px == size) return;
            size = px;
            requestLayout();
            invalidate();
        }

        void setValue(int v) {
            if (v == value) return;
            int was = value;
            value = v;
            setContentDescription(v > 0 ? BlitzerDe.f("Tempolimit %s", "Speed limit %s", v) : null);
            if (was > 0 && v > 0 && moving()) {
                // Another limit: the sign turns over, the new number on its back (as a sign on a post, seen turning).
                label = String.valueOf(v);
                animate().cancel();
                setScaleY(1f);   // a spring-in cut short ends whole
                animate().scaleX(0f).setDuration(110).setInterpolator(Look.Motion.CHANGE).withEndAction(() -> {
                    shown = label;
                    invalidate();
                    animate().scaleX(1f).setDuration(220)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(1.6f)).start();
                }).start();
                return;
            }
            animate().cancel();
            setScaleX(1f);
            setScaleY(1f);
            label = v > 0 ? String.valueOf(v) : "";
            shown = label;
            invalidate();
        }

        /** Whether moving is wanted: shown, laid out, and the system's animations on. */
        private boolean moving() {
            try {
                return ValueAnimator.areAnimatorsEnabled() && isShown() && getWidth() > 0;
            } catch (Throwable t) {
                return false;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            animate().cancel();
            setScaleX(1f);
            setScaleY(1f);
            shown = label;
            super.onDetachedFromWindow();
        }

        @Override
        public void setVisibility(int visibility) {
            boolean appears = visibility == VISIBLE && getVisibility() != VISIBLE;
            super.setVisibility(visibility);
            if (!appears || label.isEmpty()) return;
            try {
                if (!ValueAnimator.areAnimatorsEnabled()) return;
                // A sign comes up: it springs in from small (with the number it has now).
                animate().cancel();
                shown = label;
                setScaleX(0.55f);
                setScaleY(0.55f);
                animate().scaleX(1f).scaleY(1f).setDuration(320)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
            } catch (Throwable t) {
                setScaleX(1f);
                setScaleY(1f);
            }
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(square(size, w), square(size, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0 || shown.isEmpty()) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = s / 2f - 1f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(cx, cy, r, paint);
            float ring = s * 0.115f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(ring);
            paint.setColor(0xFFD93025);
            c.drawCircle(cx, cy, r - ring / 2f, paint);
            // A hairline round it: the white sign stays a sign on a white card too.
            paint.setStrokeWidth(Math.max(1f, s * 0.02f));
            paint.setColor(0x33000000);
            c.drawCircle(cx, cy, r, paint);
            text.setTextSize(s * (shown.length() >= 3 ? 0.34f : 0.44f));
            Paint.FontMetrics m = text.getFontMetrics();
            c.drawText(shown, cx, cy - (m.ascent + m.descent) / 2f, text);
        }
    }

    /** A round button with a symbol (refresh: it turns while it works, then a tick or a "!"); a ripple when tapped. */
    static final class GlyphButton extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int glyph, bg, fg, size;
        private float angle;
        private ValueAnimator spinner;

        GlyphButton(Context c, int size, int glyph) {
            super(c);
            this.size = size;
            this.glyph = glyph;
            setClickable(true);
            setFocusable(true);
            try {
                setForeground(new RippleDrawable(ColorStateList.valueOf(0x33888888), null, new ShapeDrawable(new OvalShape())));
            } catch (Throwable ignored) {
                // no ripple: still a button
            }
        }

        void setSize(int px) {
            if (px == size) return;
            size = px;
            requestLayout();
            invalidate();
        }

        void setGlyph(int g) {
            if (g == glyph) return;
            glyph = g;
            invalidate();
        }

        void setColors(int background, int ink) {
            if (background == bg && ink == fg) return;
            bg = background;
            fg = ink;
            invalidate();
        }

        /** Turning ([on]) while it works, or still -- finishing its turn, slowing into place (never a jump back). */
        void spin(boolean on) {
            if (on) {
                if (spinner != null && spinner.getRepeatCount() == ValueAnimator.INFINITE) return;
                float start = angle % 360f;   // on from where it is (slowing just then), not from the top
                if (spinner != null) spinner.cancel();
                spinner = ValueAnimator.ofFloat(start, start + 360f);
                spinner.setDuration(900);
                spinner.setRepeatCount(ValueAnimator.INFINITE);
                spinner.setInterpolator(new LinearInterpolator());
                spinner.addUpdateListener(an -> {
                    angle = (Float) an.getAnimatedValue();
                    invalidate();
                });
                spinner.start();
            } else {
                ValueAnimator was = spinner;
                if (was == null || was.getRepeatCount() != ValueAnimator.INFINITE) return;   // still, or slowing already
                was.cancel();
                float from = angle % 360f;
                if (!moving(this) || from <= 1f) {
                    spinner = null;
                    angle = 0f;
                    invalidate();
                    return;
                }
                ValueAnimator end = ValueAnimator.ofFloat(from, 360f);
                end.setDuration(Math.max(120, Math.round((360f - from) / 360f * 700)));
                end.setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
                end.addUpdateListener(an -> {
                    angle = (Float) an.getAnimatedValue();
                    invalidate();
                });
                end.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(android.animation.Animator an) {
                        angle = 0f;
                        if (spinner == an) spinner = null;
                        invalidate();
                    }
                });
                spinner = end;
                end.start();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (spinner != null) spinner.cancel();
            spinner = null;
            angle = 0f;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(square(size, w), square(size, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(bg);
            c.drawCircle(cx, cy, s / 2f, paint);
            c.save();
            c.rotate(angle, cx, cy);
            Glyph.draw(c, glyph, cx, cy, s * 0.56f, fg);
            c.restore();
        }
    }

    /** The freshness's dot: its colour says how fresh; while loading it sends out a slow ring, like Maps' own "live". */
    static final class LiveDot extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int color, size;
        private float phase;
        private boolean wantPulse;
        private ValueAnimator pulse;
        /** A wait (Blitzer.de's limit, no answer): how much of it is over (0 to 1) as wanted and as drawn; -1: none. */
        private float wait = -1f, waitShown = -1f;
        private ValueAnimator waiting;

        LiveDot(Context c, int size) {
            super(c);
            this.size = size;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setColor(int c) {
            if (c == color) return;
            color = c;
            invalidate();
        }

        /**
         * While a wait runs ([over]: how much of it is over, 0 to 1; below 0: none): a thin ring round the dot that
         * empties as the next try comes nearer -- seen at a glance, the seconds beside it to read. It glides from one
         * second to the next.
         */
        void setWait(float over) {
            float to = over < 0 || Float.isNaN(over) ? -1f : Math.max(0f, Math.min(1f, over));
            if (Math.abs(to - wait) < 0.002f) return;
            wait = to;
            if (to < 0 || waitShown < 0 || to < waitShown || !moving(this)) {
                if (waiting != null) waiting.cancel();
                waiting = null;
                waitShown = to;
                invalidate();
                return;
            }
            float from = waitShown;
            waiting = run(this, waiting, 950, new LinearInterpolator(), v -> waitShown = from + (to - from) * v, () -> waitShown = to);
        }

        void setPulsing(boolean on) {
            if (on == wantPulse) return;
            wantPulse = on;
            if (on && isAttachedToWindow()) start();
            else if (!on) stop();
        }

        private void start() {
            if (pulse != null) return;
            try {
                if (!ValueAnimator.areAnimatorsEnabled()) return;   // animations off: calm, no rings
            } catch (Throwable ignored) {
            }
            pulse = ValueAnimator.ofFloat(0f, 1f);
            pulse.setDuration(1400);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.addUpdateListener(an -> {
                phase = (Float) an.getAnimatedValue();
                invalidate();
            });
            pulse.start();
        }

        private void stop() {
            if (pulse != null) pulse.cancel();
            pulse = null;
            phase = 0f;
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (wantPulse) start();
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            if (waiting != null) waiting.end();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(square(size, w), square(size, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0 || color == 0) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = s * 0.2f;
            paint.setStyle(Paint.Style.FILL);
            if (pulse != null) {
                paint.setColor(Look.alpha(color, (1f - phase) * 0.45f));
                c.drawCircle(cx, cy, r + (s / 2f - r) * phase, paint);
            }
            paint.setColor(color);
            c.drawCircle(cx, cy, r, paint);
            if (waitShown >= 0f) {
                // What is left of the wait, as a ring round the dot emptying clockwise from the top.
                float rr = s * 0.38f, w = Math.max(1.5f, s * 0.09f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(w);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setColor(Look.alpha(color, 0.22f));
                c.drawCircle(cx, cy, rr, paint);
                float left = 1f - waitShown;
                if (left > 0.003f) {
                    paint.setColor(color);
                    waitArc.set(cx - rr, cy - rr, cx + rr, cy + rr);
                    c.drawArc(waitArc, -90f + 360f * waitShown, 360f * left, false, paint);
                }
                paint.setStyle(Paint.Style.FILL);
            }
        }

        private final RectF waitArc = new RectF();
    }

    /**
     * The strip of the way ahead: you at its left (an arrow heading right), its end as far as the preview reaches at
     * the right, labelled; each camera and hazard on the way as its symbol in its place, close ones as one with their
     * number. Between the card's updates the marks glide towards you at your speed -- each update's small step eased
     * away -- and the strip keeps its length while something is on it (a longer one is reached smoothly): what you get
     * closer to moves to you, nothing jumps. The one the card shows is larger, ringed in its colour. A mark coming onto
     * the strip fades in at its end; one passed slides under the arrow and fades.
     */
    static final class RouteBand extends View {
        /** How long an update's step, a new length, a mark coming and one going take to settle; a frame while something moves. */
        private static final long EASE_MS = 450, SPAN_MS = 320, GROW_MS = 220, COME_MS = 260, LEAVE_MS = 380, FRAME_MS = 33;

        /** An update's step eases away calmly in town and briskly on the motorway (ColorOS 17's progressive motion). */
        private long easeMs() {
            return CardBrain.easeFor(EASE_MS, mps);
        }
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private long[] ids = new long[0];
        /** When each mark came onto the strip (uptime): it fades in from there. */
        private long[] born = new long[0];
        private double[] metres = new double[0];
        private int[] glyphs = new int[0], colors = new int[0];
        private long highlight = Long.MIN_VALUE, setAt, offsetAt, spanAt, highlightAt;
        private int span = 2000, spanFrom = 2000, height;
        private float mps;
        /** The step between where the marks were drawn and where the last update put them (metres), eased away. */
        private double offset;
        private int track, you, soft, card, ink;
        private String end = "";
        /** Marks just passed, sliding under the arrow: {glyph, colour, metres when they left, uptime then}. */
        private final java.util.ArrayList<double[]> leaving = new java.util.ArrayList<>();
        /** The next frame while something moves: one waiting at a time, however often it is asked for. */
        private final Runnable frame = this::invalidate;

        RouteBand(Context c, int height, Typeface face) {
            super(c);
            this.height = height;
            label.setTypeface(face);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setHeight(int px) {
            if (px == height) return;
            height = px;
            requestLayout();
            invalidate();
        }

        void setColors(int track, int you, int ink, int soft, int card) {
            this.track = track;
            this.you = you;
            this.ink = ink;
            this.soft = soft;
            this.card = card;
            invalidate();
        }

        /**
         * What lies ahead: [ids] (to follow each from one update to the next), [metres] away (nearest first), their
         * symbols and colours; the strip [span] metres long, labelled [end]; [highlight] the one the card shows (none:
         * Long.MIN_VALUE); [mps] your speed, the marks gliding on at it until the next update.
         */
        void set(long[] ids, double[] metres, int[] glyphs, int[] colors, int span, String end, long highlight, float mps) {
            long now = android.os.SystemClock.uptimeMillis();
            // Long since the last update (the strip was away): a fresh start, nothing carried over.
            if (now - setAt > 8000) {
                this.ids = new long[0];
                this.metres = new double[0];
                born = new long[0];
                leaving.clear();
            }
            // Where the marks are drawn now against where this update puts them: the step between, eased away.
            double step = 0;
            boolean found = false;
            for (int i = 0; i < ids.length && !found; i++) {
                int k = indexOf(this.ids, ids[i]);
                if (k < 0) continue;
                step = shown(k, now) - metres[i];
                found = true;
            }
            offset = found && Math.abs(step) < 400 ? step : 0;
            offsetAt = now;
            // Passed: gone from the list close to you -- they slide under the arrow.
            for (int k = 0; k < this.ids.length; k++) {
                if (indexOf(ids, this.ids[k]) >= 0) continue;
                double at = shown(k, now);
                if (at < 150 && leaving.size() < 6) leaving.add(new double[]{this.glyphs[k], this.colors[k], at, now});
            }
            int s = Math.max(1, span);
            if (s != this.span) {
                spanFrom = Math.round(spanNow(now));
                spanAt = now;
                this.span = s;
            }
            if (highlight != this.highlight) {
                this.highlight = highlight;
                highlightAt = now;
            }
            // New marks fade in; the ones there already keep their time. The first fill comes with the strip's own folding open.
            long[] times = new long[ids.length];
            for (int i = 0; i < ids.length; i++) {
                int k = indexOf(this.ids, ids[i]);
                times[i] = k >= 0 && k < born.length ? born[k] : this.ids.length == 0 ? 0 : now;
            }
            born = times;
            this.ids = ids;
            this.metres = metres;
            this.glyphs = glyphs;
            this.colors = colors;
            this.end = end == null ? "" : end;
            this.mps = Float.isNaN(mps) ? 0f : Math.max(0f, mps);
            setAt = now;
            invalidate();
        }

        private static int indexOf(long[] in, long id) {
            for (int i = 0; i < in.length; i++) if (in[i] == id) return i;
            return -1;
        }

        /** Where mark [k] is drawn at [now] (metres ahead): glided on since the update, the step easing away. */
        private double shown(int k, long now) {
            if (k < 0 || k >= metres.length) return 0;
            double m = CardBrain.glide(metres[k], (now - setAt) / 1000.0, mps) + CardBrain.settle(offset, now - offsetAt, easeMs());
            return Math.max(0, m);
        }

        /** The strip's length at [now]: a new one reached smoothly. */
        private float spanNow(long now) {
            long t = now - spanAt;
            if (t >= SPAN_MS || spanFrom == span) return span;
            float f = Look.Motion.CHANGE.getInterpolation(Math.max(0f, t / (float) SPAN_MS));
            return spanFrom + (span - spanFrom) * f;
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(View.MeasureSpec.getSize(w), View.resolveSize(height, h));
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            removeCallbacks(frame);
            leaving.clear();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            long now = android.os.SystemClock.uptimeMillis();
            float cy = h / 2f, d = h * 0.7f;
            label.setTextSize(h * 0.42f);
            label.setColor(soft);
            float lw = label.measureText(end);
            float x0 = d * 0.9f, x1 = w - lw - dp(this, 6) - d / 2f;
            if (x1 <= x0 + d) return;
            float sp = Math.max(1f, spanNow(now)), from = x0 + d / 2f, run = x1 - from;
            // The road ahead.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Math.max(2f, h * 0.13f));
            paint.setColor(track);
            c.drawLine(x0, cy, x1, cy, paint);
            // Just passed: sliding under the arrow, fading.
            for (int i = leaving.size() - 1; i >= 0; i--) {
                double[] g = leaving.get(i);
                float f = (now - (long) g[3]) / (float) LEAVE_MS;
                if (f >= 1f) {
                    leaving.remove(i);
                    continue;
                }
                float at = (float) (g[2] * (1 - f));
                Glyph.chip(c, (int) g[0], from + run * Math.min(1f, at / sp) - d * 0.35f * f, cy, d * (1 - 0.3f * f), (int) g[1], 1 - f);
            }
            // What lies ahead, close ones as one; the one the card shows over the others.
            int n = 0;
            float[] xs = new float[metres.length];
            int[] at = new int[metres.length];
            float[] alpha = new float[metres.length];
            for (int i = 0; i < metres.length; i++) {
                double m = shown(i, now);
                if (m > sp) break;
                xs[n] = (float) (from + run * m / sp);
                at[n] = i;
                // Just come onto the strip: in from clear.
                alpha[n] = i < born.length ? Math.max(0f, Math.min(1f, (now - born[i]) / (float) COME_MS)) : 1f;
                n++;
            }
            float[] place = java.util.Arrays.copyOf(xs, n);
            int[][] groups = CardBrain.groups(place, d * 1.08f);
            int top = -1;
            for (int g = groups.length - 1; g >= 0; g--) {
                int first = groups[g][0], count = groups[g][1], shownOne = first;
                for (int k = first; k < first + count; k++) if (ids[at[k]] == highlight) shownOne = k;
                if (ids[at[shownOne]] == highlight) {
                    top = g;   // drawn last, over the others
                    continue;
                }
                mark(c, at[shownOne], xs[first], cy, d, count, alpha[first], false, now, h);
            }
            if (top >= 0) {
                int first = groups[top][0], count = groups[top][1], shownOne = first;
                for (int k = first; k < first + count; k++) if (ids[at[k]] == highlight) shownOne = k;
                mark(c, at[shownOne], xs[first], cy, d, count, alpha[first], true, now, h);
            }
            // You, heading right (over what you are passing).
            c.save();
            c.rotate(90f, d * 0.45f, cy);
            Glyph.draw(c, Icons.ARROW, d * 0.45f, cy, d * 0.85f, you);
            c.restore();
            // How far the strip reaches.
            Paint.FontMetrics fm = label.getFontMetrics();
            label.setColor(soft);
            c.drawText(end, w - lw, cy - (fm.ascent + fm.descent) / 2f, label);
            // Moving, or something settling: the next frame shortly (only while it can be seen).
            boolean moving = mps > 0.3f && now - setAt < 6000 && n > 0;
            boolean coming = false;
            for (long t : born) if (now - t < COME_MS) coming = true;
            boolean settling = coming || now - offsetAt < easeMs() || now - spanAt < SPAN_MS || now - highlightAt < GROW_MS || !leaving.isEmpty();
            removeCallbacks(frame);
            if ((moving || settling) && isShown()) postDelayed(frame, FRAME_MS);
        }

        /** One mark: [i]'s symbol on its disc at [x] (edged in the card's colour), its group's [count], [big]: the one shown. */
        private void mark(Canvas c, int i, float x, float cy, float d, int count, float alpha, boolean big, long now, int h) {
            float grow = big ? Math.min(1f, (now - highlightAt) / (float) GROW_MS) : 0f;
            float size = d * (1f + 0.16f * Look.Motion.ENTER.getInterpolation(grow));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Look.alpha(card, alpha * Color.alpha(card) / 255f));
            c.drawCircle(x, cy, size / 2f + Math.max(1.5f, h * 0.06f), paint);
            if (big) {
                // Ringed in its own colour: the one the card tells of.
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, h * 0.07f));
                paint.setColor(Look.alpha(colors[i], 0.45f * alpha * grow));
                c.drawCircle(x, cy, size / 2f + Math.max(2.5f, h * 0.11f), paint);
            }
            Glyph.chip(c, glyphs[i], x, cy, size, colors[i], alpha);
            if (count > 1) {
                float r = d * 0.3f, bx = x + size * 0.42f, by = cy - size * 0.38f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(card);
                c.drawCircle(bx, by, r + 1.5f, paint);
                paint.setColor(Look.alpha(ink, alpha));
                c.drawCircle(bx, by, r, paint);
                float was = label.getTextSize();
                label.setTextSize(r * 1.35f);
                label.setColor(card);
                label.setTextAlign(Paint.Align.CENTER);
                Paint.FontMetrics m = label.getFontMetrics();
                c.drawText(String.valueOf(Math.min(count, 9)), bx, by - (m.ascent + m.descent) / 2f, label);
                label.setTextAlign(Paint.Align.LEFT);
                label.setTextSize(was);
            }
        }
    }

    /** A section control: your average so far against its limit -- a bar, green within it, red above, the limit a mark. */
    static final class SectionBar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float average, limit;
        /** The average as drawn: it glides to each new one (0.6 s) instead of jumping once a second; -1: none yet. */
        private float shownAverage = -1f;
        private ValueAnimator gliding;
        private int ok, bad, track, mark, height;

        SectionBar(Context c, int height) {
            super(c);
            this.height = height;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setColors(int ok, int bad, int track, int mark) {
            this.ok = ok;
            this.bad = bad;
            this.track = track;
            this.mark = mark;
            invalidate();
        }

        void set(double average, double limit) {
            float a = (float) Math.max(0, average), l = (float) Math.max(0, limit);
            if (Math.abs(a - this.average) < 0.2f && l == this.limit) return;
            boolean glide = shownAverage >= 0 && l == this.limit && moving(this);
            this.average = a;
            this.limit = l;
            if (!glide) {
                if (gliding != null) gliding.cancel();
                shownAverage = a;
                invalidate();
                return;
            }
            float from = shownAverage;
            gliding = run(this, gliding, 600, Look.Motion.CHANGE, v -> shownAverage = from + (a - from) * v, () -> shownAverage = a);
        }

        @Override
        protected void onDetachedFromWindow() {
            if (gliding != null) gliding.end();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(View.MeasureSpec.getSize(w), View.resolveSize(height, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0 || limit <= 0) return;
            float bar = h * 0.5f, top = (h - bar) / 2f, r = bar / 2f;
            float avg = shownAverage >= 0 ? shownAverage : average;
            float most = Math.max(limit * 1.25f, average * 1.05f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(track);
            rect.set(0, top, w, top + bar);
            c.drawRoundRect(rect, r, r, paint);
            float x = Math.max(bar, w * Math.min(1f, avg / most));
            // Its colour turns as it crosses the limit -- within 1 % either side of it, not at a jump.
            paint.setColor(Look.mix(ok, bad, Math.max(0f, Math.min(1f, (avg - limit) / (limit * 0.02f) + 0.5f))));
            rect.set(0, top, x, top + bar);
            c.drawRoundRect(rect, r, r, paint);
            float at = w * limit / most;
            paint.setColor(mark);
            float half = Math.max(1f, dp(this, 1f));
            c.drawRect(at - half, 0, at + half, h, paint);
        }
    }

    /**
     * The small card: a button like Maps' own on the right (as big as they are), with Blitzer.de's symbol, at its upper
     * right a green tick once the route is known clear -- or, while a download waits, the seconds until it tries again
     * -- and at its lower right the freshness as a dot (sending out a slow ring while it loads).
     */
    static final class MiniFace extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private final RectF rect = new RectF();
        private int glyph = Icons.CAMERA_FIXED, dot, cornerColor, ink, badge, badgeInk, card, size, tick;
        private boolean check, wantPulse;
        private String corner = "";
        private float phase;
        private ValueAnimator pulse;
        /** How far the next camera has come towards the card's reach (0 to 1), -1: none ahead -- the ring calm. */
        private float ring = -1f;
        private final RectF arc = new RectF();
        /**
         * Its small moves (ColorOS 17): the tick and the seconds' pill spring in ([checkK], [cornerK] 0 to 1), the
         * symbol gives way to another ([oldGlyph], [morph] 0 to 1), a light goes over it as fresh data comes ([glint]).
         */
        private float checkK = 1f, cornerK = 1f, morph = 1f, glint = -1f;
        private int oldGlyph = -1;
        private ValueAnimator checking, cornering, morphing, glinting;
        /** The tick or the pill that just went, shrinking away ([leave] 1 to 0). */
        private float leave;
        private boolean leftCheck;
        private String leftCorner = "";
        private int leftCornerColor;
        private ValueAnimator leaving;
        private final android.graphics.Path round = new android.graphics.Path();
        private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);

        MiniFace(Context c, int size, Typeface face) {
            super(c);
            this.size = size;
            text.setTypeface(face);
            text.setTextAlign(Paint.Align.CENTER);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setSize(int px) {
            if (px == size) return;
            size = px;
            requestLayout();
            invalidate();
        }

        int size() {
            return size;
        }

        /** [ink] the symbol; [badge], [badgeInk] the corner's pill; [tick] the tick's disc; [card] the card under it all. */
        void setColors(int ink, int badge, int badgeInk, int card, int tick) {
            this.ink = ink;
            this.badge = badge;
            this.badgeInk = badgeInk;
            this.card = card;
            this.tick = tick;
            invalidate();
        }

        /**
         * [glyph] in the middle; [check] a green tick at the upper right, else [corner] (the seconds until the next try)
         * on a pill of [cornerColor] there; [dot] the freshness's colour at the lower right (0: none), [pulsing] while
         * it loads.
         */
        void set(int glyph, boolean check, String corner, int cornerColor, int dot, boolean pulsing) {
            String c = corner == null ? "" : corner;
            if (glyph != this.glyph || check != this.check || !c.equals(this.corner) || cornerColor != this.cornerColor || dot != this.dot) {
                boolean move = moving(this);
                // Another symbol (the camera, the drive mode's car, the crossed-out bell): the old one gives way.
                if (glyph != this.glyph && move) {
                    oldGlyph = this.glyph;
                    morphing = run(this, morphing, 320, new LinearInterpolator(), v -> morph = v, () -> morph = 1f);
                    morph = 0f;
                }
                // The route known clear: the tick springs in.
                if (check && !this.check && move) {
                    checking = run(this, checking, 380, new android.view.animation.OvershootInterpolator(2.4f), v -> checkK = v, () -> checkK = 1f);
                    checkK = 0f;
                }
                // A wait begins: its pill springs in.
                if (!c.isEmpty() && this.corner.isEmpty() && move) {
                    cornering = run(this, cornering, 300, new android.view.animation.OvershootInterpolator(2f), v -> cornerK = v, () -> cornerK = 1f);
                    cornerK = 0f;
                }
                // The tick or the wait's pill goes, nothing in its place: it shrinks away instead of vanishing.
                boolean tickGoes = this.check && !check, pillGoes = !this.check && !this.corner.isEmpty() && c.isEmpty();
                if ((tickGoes || pillGoes) && !check && c.isEmpty() && move) {
                    leftCheck = tickGoes;
                    leftCorner = pillGoes ? this.corner : "";
                    leftCornerColor = this.cornerColor;
                    leaving = run(this, leaving, 200, Look.Motion.EXIT, v -> leave = 1f - v, () -> leave = 0f);
                    leave = 1f;
                }
                this.glyph = glyph;
                this.check = check;
                this.corner = c;
                this.cornerColor = cornerColor;
                this.dot = dot;
                invalidate();
            }
            setPulsing(pulsing && dot != 0);
        }

        /** Fresh data came: a light goes over the symbol once (ColorOS 17's light answering) -- seen, not read. */
        void glint() {
            if (!moving(this)) return;
            glinting = run(this, glinting, 650, Look.Motion.CHANGE, v -> glint = v, () -> glint = -1f);
            glint = 0f;
        }

        /**
         * The light on the ring (ColorOS 17's light as a status): [progress] how far the next camera ahead has come
         * towards the card's reach (0 to 1), a point of light at its end; -1 for none: the ring calm in the freshness's
         * colour.
         */
        void setRing(float progress) {
            float p = progress < 0 || Float.isNaN(progress) ? -1f : Math.max(0f, Math.min(1f, progress));
            if (Math.abs(p - ring) < 0.004f) return;
            ring = p;
            invalidate();
        }

        private void setPulsing(boolean on) {
            if (on == wantPulse) return;
            wantPulse = on;
            if (on && isAttachedToWindow() && getVisibility() == VISIBLE) start();
            else if (!on) stop();
        }

        private void start() {
            if (pulse != null) return;
            try {
                if (!ValueAnimator.areAnimatorsEnabled()) return;   // animations off: calm, no rings
            } catch (Throwable ignored) {
            }
            pulse = ValueAnimator.ofFloat(0f, 1f);
            pulse.setDuration(1400);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.addUpdateListener(an -> {
                phase = (Float) an.getAnimatedValue();
                invalidate();
            });
            pulse.start();
        }

        private void stop() {
            if (pulse != null) pulse.cancel();
            pulse = null;
            phase = 0f;
            invalidate();
        }

        @Override
        protected void onVisibilityChanged(View changed, int visibility) {
            super.onVisibilityChanged(changed, visibility);
            if (visibility == VISIBLE && wantPulse && isShown()) start();
            else if (visibility != VISIBLE) stop();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (wantPulse) start();
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            // Nothing keeps running for a button that is gone: all as it should end.
            for (ValueAnimator a : new ValueAnimator[]{checking, cornering, morphing, glinting, leaving}) {
                if (a != null) a.end();
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(square(size, w), square(size, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            try {
                paint(c, getWidth(), getHeight(), true);
            } catch (Throwable t) {
                // A frame of the button lost, never Maps' picture.
            }
        }

        /** The bloom over the ring as the card grows out of it (0 to 1), -1: none; purple ([zoneWarn]) or light. */
        private float zone = -1f;
        private boolean zoneWarn;
        /** The point of light's glow, and what it was made for. */
        private android.graphics.Shader headShader;
        private float headKey = Float.NaN;

        /**
         * The ring full ([z] 0 to 1 of its bloom; below 0: none) -- the "Licht-Ring" design: the warning zone reached
         * ([warn]), the ring turns purple once, a purple glow blooms round it and settles, its point of light goes out;
         * a camera come into the card's reach, the same in its own light, brighter. The card growing out of the
         * button drives it (its morph), the button drawn by it then.
         */
        void setZone(float z, boolean warn) {
            float to = z < 0 || Float.isNaN(z) ? -1f : Math.min(1f, z);
            if (Math.abs(to - zone) < 0.002f && warn == zoneWarn) return;
            zone = to;
            zoneWarn = warn;
            invalidate();
        }

        /** The bloom's colours: the ring's and its glow's -- the warning zone's purple, else its own light, brighter. */
        private int zoneRing() {
            return zoneWarn ? ZONE : FULL;
        }

        private int zoneHalo() {
            return zoneWarn ? HALO : LIGHT;
        }

        /**
         * Its look in a [w] x [h] box from [c]'s origin -- the symbol too when [symbol] (the card growing out of it
         * draws its own, gliding): the same drawing the button shows, for the card's morph to start from or end on.
         */
        void paint(Canvas c, float w, float h, boolean symbol) {
            float s = Math.min(w, h);
            if (s <= 0) return;
            float cx = w / 2f, cy = h / 2f;
            float gs = s * 0.46f;
            if (symbol) {
                if (morph < 1f && oldGlyph >= 0) {
                    // The old symbol shrinks away and fades; the new one springs in from small.
                    float out = Math.min(1f, morph / 0.55f);
                    scaled(c, oldGlyph, cx, cy, gs, 1f - 0.45f * out, Look.alpha(ink, Look.alphaOf(ink) * (1f - out)));
                    float in = Math.max(0f, (morph - 0.25f) / 0.75f);
                    if (in > 0f) scaled(c, glyph, cx, cy, gs, 0.55f + 0.45f * CardBrain.springOut(in, 2.2f),
                            Look.alpha(ink, Look.alphaOf(ink) * Math.min(1f, in * 1.6f)));
                } else {
                    Glyph.draw(c, glyph, cx, cy, gs, ink);
                }
            }
            if (symbol && glint >= 0f && glint <= 1f) {
                // A soft diagonal band of light over the symbol, inside the button only.
                round.reset();
                round.addCircle(cx, cy, s * 0.42f, android.graphics.Path.Direction.CW);
                int saved = c.save();
                c.clipPath(round);
                // In the ring's light blue: seen on Maps' light button as on its dark one (white would vanish on light).
                float band = s * 0.4f, x = -band + glint * (s + 2 * band);
                light.setShader(new android.graphics.LinearGradient(x - band, x - band, x + band, x + band,
                        new int[]{Look.alpha(LIGHT, 0f), Look.alpha(LIGHT, 0.5f), Look.alpha(LIGHT, 0f)}, null,
                        android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, light);
                c.restoreToCount(saved);
            }
            float edge = Math.max(1.5f, s * 0.035f);
            paint.setStyle(Paint.Style.FILL);
            if (check) {
                drawCheck(c, s, cx, cy, edge, checkK);
            } else if (!corner.isEmpty()) {
                drawCorner(c, s, w, cx, cy, edge, corner, cornerColor, cornerK);
            } else if (leave > 0.01f) {
                // What was there goes the way it came: shrinking away.
                if (leftCheck) drawCheck(c, s, cx, cy, edge, leave);
                else if (!leftCorner.isEmpty()) drawCorner(c, s, w, cx, cy, edge, leftCorner, leftCornerColor, leave);
            }
            paintRing(c, s, cx, cy);
            paint.setStyle(Paint.Style.FILL);
        }

        /**
         * The ring, as the "Licht-Ring" design has it: the freshness as its colour (the dot it was), breathing while it
         * loads; the next camera's way to the card as a light filling it, a glowing point of light at its end; the
         * warning zone reached, purple once with a glow blooming round it.
         */
        private void paintRing(Canvas c, float s, float cx, float cy) {
            float stroke = Math.max(2f, s * 0.056f), rr = ringRadius(s);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            int base = dot != 0 ? dot : Look.alpha(ink, 0.3f);
            float calm = pulse != null ? 0.35f + 0.4f * (0.5f + 0.5f * (float) Math.cos(phase * 2 * Math.PI)) : 0.6f;
            float z = zone;
            boolean ahead = ring >= 0 || z >= 0;
            paint.setColor(Look.alpha(base, ahead ? 0.35f : calm));
            c.drawCircle(cx, cy, rr, paint);
            float p = z >= 0 ? 1f : ring;   // the zone reached: the ring whole
            if (p <= 0) return;
            boolean onLight = Look.luminance(card) > 0.5;
            // In the zone the light turns purple (the design's 0.2 s), and a purple glow blooms round the ring.
            int col = z >= 0 ? Look.mix(LIGHT, zoneRing(), CardBrain.span(z, 0f, 0.15f)) : LIGHT;
            if (z >= 0) bloom(c, s, cx, cy, rr, stroke, z);
            arc.set(cx - rr, cy - rr, cx + rr, cy + rr);
            paint.setColor(col);
            c.drawArc(arc, -90f, 360f * p, false, paint);
            // The point of light riding the ring's end (out in the zone, as the design's): a soft glow round a bright
            // core -- in the button's shape, nothing cut at its edge.
            float headA = z >= 0 ? 1f - CardBrain.span(z, 0f, 0.12f) : 1f;
            if (headA <= 0.01f) return;
            double a = Math.toRadians(-90 + 360 * p);
            float hx = cx + rr * (float) Math.cos(a), hy = cy + rr * (float) Math.sin(a);
            int saved = c.save();
            clipButton(c, s, cx, cy);
            float gr = s * 0.26f;
            int glow = onLight ? LIGHT : GLOW;
            // Its shader made again only when the point moved or changed (the ring breathes 60 times a second).
            float key = hx * 31f + hy * 17f + gr * 7f + headA * 3f + glow;
            if (headShader == null || headKey != key) {
                headKey = key;
                headShader = new android.graphics.RadialGradient(hx, hy, gr,
                        new int[]{Look.alpha(glow, (onLight ? 0.7f : 0.9f) * headA), Look.alpha(glow, (onLight ? 0.32f : 0.45f) * headA), Look.alpha(glow, 0f)},
                        new float[]{0f, 0.38f, 1f}, android.graphics.Shader.TileMode.CLAMP);
            }
            light.setShader(headShader);
            c.drawCircle(hx, hy, gr, light);
            c.restoreToCount(saved);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Look.alpha(onLight ? CORE_ON_LIGHT : 0xFFFFFFFF, headA));
            c.drawCircle(hx, hy, Math.max(stroke * 0.9f, s * 0.069f), paint);
        }

        /** The purple glow of the warning zone round the ring at [z] of its bloom: out to its widest, settling, gone. */
        private void bloom(Canvas c, float s, float cx, float cy, float rr, float stroke, float z) {
            float g, a;
            if (z < 0.2f) {
                float k = CardBrain.ease(z / 0.2f);
                g = 0.14f * k;
                a = 0.35f * k;
            } else if (z < 0.75f) {
                float k = CardBrain.ease((z - 0.2f) / 0.55f);
                g = 0.14f + (0.056f - 0.14f) * k;
                a = 0.35f + (0.2f - 0.35f) * k;
            } else {
                float k = CardBrain.ease((z - 0.75f) / 0.25f);
                g = 0.056f * (1f - k);
                a = 0.2f * (1f - k);
            }
            if (a <= 0.005f) return;
            float half = stroke / 2f + g * s, outer = rr + half, inner = Math.max(0f, rr - half);
            int saved = c.save();
            clipButton(c, s, cx, cy);
            light.setShader(new android.graphics.RadialGradient(cx, cy, outer,
                    new int[]{Look.alpha(zoneHalo(), 0f), Look.alpha(zoneHalo(), a), Look.alpha(zoneHalo(), 0f)},
                    new float[]{inner / outer, rr / outer, 1f}, android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, outer, light);
            c.restoreToCount(saved);
        }

        /** The ring's radius on a button [s] wide (the design's: 32 of 72). */
        static float ringRadius(float s) {
            return s / 2f - ringStroke(s) / 2f - s * 0.035f;
        }

        /** The ring's width on a button [s] wide (the design's: 4 of 72). */
        static float ringStroke(float s) {
            return Math.max(2f, s * 0.056f);
        }

        /** The symbol's size on a button [s] wide. */
        static float glyphSize(float s) {
            return s * 0.46f;
        }

        /** The ring's colour as the button shows it now (its freshness; purple in the warning zone), its alpha with it. */
        int ringColor() {
            if (zone >= 0) return Look.mix(LIGHT, zoneRing(), CardBrain.span(zone, 0f, 0.15f));
            int base = dot != 0 ? dot : Look.alpha(ink, 0.3f);
            return Look.alpha(base, ring >= 0 ? 0.35f : 0.6f);
        }

        int ink() {
            return ink;
        }

        int glyph() {
            return glyph;
        }

        /** [c] clipped to the button's shape: round as Maps' buttons, or their rounded square where they are square. */
        private void clipButton(Canvas c, float s, float cx, float cy) {
            round.reset();
            float r = Look.mapsRect() ? Math.min(s / 2f, dp(this, Look.RECT_DP)) : s / 2f;
            round.addRoundRect(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f, r, r, android.graphics.Path.Direction.CW);
            c.clipPath(round);
        }

        /** The green tick at the upper right, at [k] of its size. */
        private void drawCheck(Canvas c, float s, float cx, float cy, float edge, float k) {
            float r = s * 0.15f, bx = cx + s * 0.21f, by = cy - s * 0.21f;
            int saved = c.save();
            c.scale(k, k, bx, by);
            paint.setColor(card);
            c.drawCircle(bx, by, r + edge, paint);
            paint.setColor(tick);
            c.drawCircle(bx, by, r, paint);
            Glyph.draw(c, Icons.CHECK, bx, by, r * 1.5f, Look.on(tick));
            c.restoreToCount(saved);
        }

        /**
         * The pill with [label] (the seconds of a wait) on [color] at the upper right, at [k] of its size -- all of it
         * inside the button, a little in from its edge.
         */
        private void drawCorner(Canvas c, float s, float w, float cx, float cy, float edge, String label, int color, float k) {
            text.setTextSize(s * 0.2f);
            float r = s * 0.14f, tw = text.measureText(label), by = cy - s * 0.24f;
            // Inside the button's shape and clear of its edge (its border never over it): the middle of its round end
            // no further right than that shape allows there -- round as Maps' buttons, or their rounded square.
            float q = r + edge + Math.max(edge, s * 0.06f);
            float right = cx + s / 2f, top = cy - s / 2f;
            float rb = Look.mapsRect() ? Math.min(s / 2f, dp(this, Look.RECT_DP)) : s / 2f;
            float maxEnd = right - q;
            if (rb > q && by < top + rb) {
                float dy = top + rb - by;
                maxEnd = right - rb + (float) Math.sqrt(Math.max(0f, (rb - q) * (rb - q) - dy * dy));
            }
            // As wide as there is room for (as far left of the middle as right of it): a long one in smaller letters.
            float most = Math.max(r, maxEnd - cx + r), half = Math.max(r, tw / 2f + s * 0.06f);
            if (half > most) {
                float f = Math.max(0.6f, (most - s * 0.06f) * 2f / Math.max(1f, tw));
                text.setTextSize(s * 0.2f * f);
                tw = text.measureText(label);
                half = Math.max(r, Math.min(most, tw / 2f + s * 0.06f));
            }
            float bx = Math.min(maxEnd - (half - r), cx + s * 0.2f);
            int saved = c.save();
            c.scale(k, k, bx, by);
            paint.setColor(card);
            rect.set(bx - half - edge, by - r - edge, bx + half + edge, by + r + edge);
            c.drawRoundRect(rect, r + edge, r + edge, paint);
            int fill = color != 0 ? color : badge;
            paint.setColor(fill);
            rect.set(bx - half, by - r, bx + half, by + r);
            c.drawRoundRect(rect, r, r, paint);
            text.setColor(Look.on(fill));
            Paint.FontMetrics m = text.getFontMetrics();
            c.drawText(label, bx, by - (m.ascent + m.descent) / 2f, text);
            c.restoreToCount(saved);
        }

        /** [glyph] [size] wide at [k] of it, in [color], centred on [cx], [cy]. */
        private static void scaled(Canvas c, int glyph, float cx, float cy, float size, float k, int color) {
            if (Look.alphaOf(color) <= 0.01f) return;
            int saved = c.save();
            c.scale(k, k, cx, cy);
            Glyph.draw(c, glyph, cx, cy, size, color);
            c.restoreToCount(saved);
        }

        /** The light on the ring: a clear light blue, readable on Maps' dark and light cards. */
        private static final int LIGHT = 0xFF8AB4F8;
        /** The point of light's glow on a dark button, its core on a light one (white would vanish there). */
        private static final int GLOW = 0xFFAECBFA, CORE_ON_LIGHT = 0xFF1A73E8;
        /** The warning zone: the ring's purple and its glow's (the design's); full of light: the ring's light, brighter. */
        private static final int ZONE = 0xFFC58AF9, HALO = 0xFFA142F4, FULL = 0xFFD2E3FC;
    }
}
