package io.github.tro123n.blitzer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.widget.LinearLayout;

/** A static radar illustration. No pulsing, and no implied connection or reported location. */
final class SignalArtwork extends LinearLayout {
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Look.Palette palette;
    private RadialGradient wash;
    private final boolean compact;

    SignalArtwork(Context context, Look.Palette p) {
        super(context);
        palette = p;
        setOrientation(VERTICAL);
        setBackground(Glass.surface(context, p, p.dark ? 0xFFE95F26 : 0xFFFFB459, 255, 26));
        setClipToOutline(true);
        setWillNotDraw(false);
        int space = Glass.dp(context, 18);
        // Preserve the text column in a narrow split-screen or at larger font scales.
        android.content.res.Configuration config = getResources().getConfiguration();
        compact = config.screenWidthDp < 325 || config.fontScale > 1.3f;
        setPaddingRelative(space, space, compact ? space : Glass.dp(context, 90), space);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w == 0 || h == 0) return;
        float radius = Math.min(w * .63f, Glass.dp(getContext(), 210));
        wash = new RadialGradient(0, 0, radius, palette.dark
                ? new int[]{0xE2FFAD42, 0xBAE3471C, 0x705D172B, 0x005D172B}
                : new int[]{0xFFFFAE30, 0xABFF7654, 0x39FF8069, 0x00FF8069},
                new float[]{0f, .22f, .56f, 1f}, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.save();
        int w = getWidth(), h = getHeight(), unit = Glass.dp(getContext(), 18);
        float inset = compact ? 0 : unit * 2.4f;
        float x = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? inset : w - inset;
        canvas.translate(x, h * .5f);
        brush.setStyle(Paint.Style.FILL);
        brush.setAlpha(compact ? 65 : 255);
        brush.setShader(wash);
        float r = Glass.dp(getContext(), 26);
        canvas.drawRoundRect(-x, -h * .5f, w - x, h * .5f, r, r, brush);
        brush.setShader(null);
        if (compact) {
            canvas.restore();
            return;
        }
        brush.setStyle(Paint.Style.STROKE);
        brush.setStrokeWidth(Glass.stroke(getContext()));
        for (int i = 1; i <= 5; i++) {
            brush.setColor(Look.alpha(palette.dark ? 0xFFFFFFFF : 0xFF692407, .36f / i));
            canvas.drawCircle(0, 0, i * unit, brush);
        }
        brush.setStyle(Paint.Style.FILL);
        brush.setColor(palette.onSurface);
        canvas.drawCircle(0, 0, unit * .93f, brush);
        Glyph.draw(canvas, Icons.CAMERA_MOBILE, 0, 0, unit * 1.12f, palette.card);
        canvas.restore();
    }
}
