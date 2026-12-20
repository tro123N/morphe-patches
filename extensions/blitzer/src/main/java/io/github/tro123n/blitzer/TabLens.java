package io.github.tro123n.blitzer;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/** Draw the moving BitChord lens inside the bar background, before the tab
 * labels and icons. Never attach a RenderEffect to Maps' own view or window. */
final class TabLens {
    private final float density;
    private final Paint rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix=new Matrix();
    private final Path clip=new Path();
    private BitChordLens effect;
    private boolean failed;

    TabLens(View strip) {
        density=strip.getResources().getDisplayMetrics().density;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1,.7f*density));
        rim.setShader(new LinearGradient(0,0,1,1,
                new int[]{0xffffffff,0x55ffffff,0x99ffffff,0x25ffffff,0xc0ffffff},
                null,Shader.TileMode.CLAMP));
    }

    void clear() { effect=null; }

    /** The input is the small, filtered strip that MapGlass already has.
     * Clip to both capsules, including during overshoot at the screen edges. */
    boolean refract(Canvas canvas,Bitmap frame,float l,float t,float r,float b,RectF pill,GlassPill motion) {
        if(failed || frame==null || Build.VERSION.SDK_INT<33 || !canvas.isHardwareAccelerated()
                || pill.isEmpty() || b<=t || r<=l) return false;
        int save=canvas.save();
        try {
            if(effect==null) effect=new BitChordLens();
            float rad=(b-t)/2;
            clip.rewind();
            clip.addRoundRect(l,t,r,b,rad,rad,Path.Direction.CW);
            canvas.clipPath(clip);
            clip.rewind();
            rad=pill.height()/2;
            clip.addRoundRect(pill,rad,rad,Path.Direction.CW);
            canvas.clipPath(clip);
            effect.pill(canvas,frame,l,t,r,b,pill,12*density*motion.presence(),14*density*motion.material());
            return true;
        } catch(RuntimeException | LinkageError unsupported) {
            failed=true;
            clear();
            return false;
        } finally { canvas.restoreToCount(save); }
    }

    void rim(Canvas canvas,RectF pill,GlassPill motion) {
        int alpha=Math.round(255*motion.rim());
        if(alpha<=0) return;
        matrix.setScale(pill.width(),pill.height());
        matrix.postTranslate(pill.left,pill.top);
        rim.getShader().setLocalMatrix(matrix);
        rim.setAlpha(alpha);
        float radius=pill.height()*.5f;
        canvas.drawRoundRect(pill,radius,radius,rim);
    }
}
