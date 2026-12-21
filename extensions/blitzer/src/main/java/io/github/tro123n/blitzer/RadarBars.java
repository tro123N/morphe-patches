package io.github.tro123n.blitzer;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import java.util.function.IntConsumer;

/** Native focusable buttons, one for each date. Switch to rows when seven labels
 * would collide, including after a font-scale or split-screen change. */
final class RadarBars extends ViewGroup {
    private final Look.Palette palette;
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int line, ascent, accent, neutral;
    private int nameWidth, countWidth;
    private boolean rows;

    RadarBars(Context c, Look.Palette p, int selectedColor, IntConsumer pick) {
        super(c);
        palette = p;
        accent = selectedColor;
        neutral = p.dark ? 0xFF7997AC : 0xFF718998;
        label.setTypeface(Look.textMedium(c));
        label.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13,
                getResources().getDisplayMetrics()));
        label.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetricsInt fm = label.getFontMetricsInt();
        line = fm.bottom - fm.top;
        ascent = -fm.top;
        for (int i = 0; i < 7; i++) {
            DayButton day = new DayButton(c);
            day.setOnClickListener(v -> pick.accept(day.date));
            addView(day, new LayoutParams(-2, -2));
        }
    }

    private int dp(int n) { return Glass.dp(getContext(), n); }

    void bind(int index, int date, String weekday, String count, String description,
              int sites, int peak, boolean available, boolean selected) {
        DayButton day = (DayButton)getChildAt(index);
        day.date = date;
        day.name = weekday;
        day.value = count;
        day.fraction = sites <= 0 ? 0 : (float)sites / Math.max(1, peak);
        day.setContentDescription(description);
        day.setEnabled(available);
        day.setSelected(selected);
        day.invalidate();
        if (index == 6) requestLayout();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        nameWidth = countWidth = 0;
        for (int i = 0; i < 7; i++) {
            DayButton day = (DayButton)getChildAt(i);
            nameWidth = Math.max(nameWidth, (int)Math.ceil(label.measureText(day.name)));
            countWidth = Math.max(countWidth, (int)Math.ceil(label.measureText(day.value)));
        }
        rows = w / 7 < Math.max(dp(36), Math.max(nameWidth + dp(12), countWidth + dp(5)));
        int h = rows ? Math.max(dp(48), line + dp(22)) : dp(112) + 2 * line;
        for (int i = 0; i < 7; i++) {
            int width = rows ? w : w * (i + 1) / 7 - w * i / 7;
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(w, resolveSize(rows ? 7 * h : h, heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < 7; i++) {
            View v = getChildAt(i);
            int x = rows ? 0 : getWidth() * i / 7;
            int y = rows ? i * v.getMeasuredHeight() : 0;
            v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
        }
    }

    private final class DayButton extends View {
        String name = "", value = "";
        int date;
        float fraction;

        DayButton(Context c) {
            super(c);
            setFocusable(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setBackground(new RippleDrawable(ColorStateList.valueOf(Look.alpha(accent, .20f)),
                    null, Glass.solid(c, 0xFFFFFFFF, 14)));
        }

        @Override public CharSequence getAccessibilityClassName() { return Button.class.getName(); }

        @Override protected void onDraw(Canvas canvas) {
            boolean active = isSelected();
            int ink = active ? accent : palette.onSurfaceVariant;
            int w = getWidth(), h = getHeight();
            float x = w / 2f, y = h / 2f;
            float radius = (line + dp(8)) / 2f;
            int fill = active ? accent : neutral;
            if (rows) {
                if (active) {
                    paint.setColor(Look.alpha(accent, .14f));
                    canvas.drawRoundRect(0, 0, w, h, dp(14), dp(14), paint);
                }
                float start = nameWidth + dp(18), end = w - countWidth - dp(18);
                label.setColor(ink);
                float baseline = y - line / 2f + ascent;
                canvas.drawText(name, dp(6) + nameWidth / 2f, baseline, label);
                canvas.drawText(value, w - dp(6) - countWidth / 2f, baseline, label);
                if (end > start) {
                    paint.setColor(Look.alpha(neutral, .18f));
                    canvas.drawRoundRect(start, y - dp(4), end, y + dp(4), dp(4), dp(4), paint);
                    if (fraction > 0) {
                        paint.setColor(fill);
                        canvas.drawRoundRect(start, y - dp(4), start + (end - start) * fraction,
                                y + dp(4), dp(4), dp(4), paint);
                    }
                }
                return;
            }

            float base = h - line - dp(16);
            float top = base - dp(88) * fraction;
            float half = Math.min(dp(11), w * .245f);
            paint.setColor(Look.alpha(palette.onSurface, .09f));
            for (int i = 0; i < 3; i++) {
                float grid = base - i * dp(44);
                canvas.drawRect(0, grid, w, grid + Glass.stroke(getContext()), paint);
            }
            if (fraction > 0) {
                paint.setColor(fill);
                canvas.drawRoundRect(x - half, top, x + half, base, half, half, paint);
            }
            label.setColor(ink);
            canvas.drawText(value, x, top - dp(5) - line + ascent, label);
            if (active) {
                paint.setColor(accent);
                canvas.drawRoundRect(dp(2), h - 2 * radius, w - dp(2), h, radius, radius, paint);
                label.setColor(palette.dark ? 0xFF07151D : 0xFFFFFFFF);
            }
            canvas.drawText(name, x, h - dp(4) - line + ascent, label);
        }
    }
}
