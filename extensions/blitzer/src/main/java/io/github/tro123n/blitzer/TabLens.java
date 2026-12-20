package io.github.tro123n.blitzer;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;

/**
 * BitChord GlassSelectionPill adapted to Maps. Refraction operates on the
 * native tab strip alone. The thin rim can rise above its compact bounds
 * without adding a touch target, moving a tab or resizing the map.
 */
final class TabLens extends Drawable {
    private final View strip;
    private final float density;
    private final RectF rect=new RectF();
    private final Paint rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix=new Matrix();
    private final int[] xy=new int[2], window=new int[2];
    private View overlay;
    private Effect effect;
    private boolean failed, applied;
    private int alpha;

    TabLens(View strip) {
        this.strip=strip;
        density=strip.getResources().getDisplayMetrics().density;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1,.7f*density));
        rim.setShader(new LinearGradient(0,0,1,1,
                new int[]{0xffffffff,0x55ffffff,0x99ffffff,0x25ffffff,0xc0ffffff},
                null,Shader.TileMode.CLAMP));
        rim.setShadowLayer(12*density,0,2*density,0x4d000000);
    }

    void clear() {
        if(overlay!=null) {
            overlay.getOverlay().remove(this);
            overlay=null;
        }
        if(applied) {
            if(Build.VERSION.SDK_INT>=33) Effect.clear(strip);
            applied=false;
        }
    }

    boolean update(RectF pill,GlassPill motion,boolean fast) {
        if(!strip.isShown() || !strip.isAttachedToWindow() || motion.material()<=0) {
            clear();
            return false;
        }
        if(Build.VERSION.SDK_INT>=33 && strip.isHardwareAccelerated() && !fast && !failed) {
            try {
                if(effect==null) effect=new Effect();
                effect.apply(strip,pill,12*density*motion.presence(),14*density*motion.material());
                applied=true;
            } catch(RuntimeException | LinkageError unsupported) {
                failed=true;
                clear();
            }
        } else if(applied && Build.VERSION.SDK_INT>=33) {
            Effect.clear(strip);
            applied=false;
        }
        alpha=Math.round(255*motion.rim());
        if(alpha>0) {
            if(overlay==null) {
                overlay=strip.getRootView();
                overlay.getOverlay().add(this);
            }
            strip.getLocationInWindow(xy);
            overlay.getLocationInWindow(window);
            rect.set(pill);
            rect.offset(xy[0]-window[0],xy[1]-window[1]);
            int pad=Math.round(15*density);
            setBounds((int)rect.left-pad,(int)rect.top-pad,(int)rect.right+pad,(int)rect.bottom+pad);
            matrix.setScale(rect.width(),rect.height());
            matrix.postTranslate(rect.left,rect.top);
            rim.getShader().setLocalMatrix(matrix);
            invalidateSelf();
        } else if(overlay!=null) {
            overlay.getOverlay().remove(this);
            overlay=null;
        }
        return applied;
    }

    @Override public void draw(Canvas canvas) {
        rim.setAlpha(alpha);
        float radius=rect.height()*.5f;
        canvas.drawRoundRect(rect,radius,radius,rim);
    }
    @Override public void setAlpha(int a) {alpha=a;}
    @Override public void setColorFilter(ColorFilter f) {rim.setColorFilter(f);}
    @Override public int getOpacity() {return PixelFormat.TRANSLUCENT;}

    /** The moving pill uses the same BitChord shader as the glass surface,
     * with depth disabled and a smaller, animated refraction amount. */
    static final class Effect {
        final BitChordLens lens=new BitChordLens();

        void apply(View root,RectF rect,float height,float amount) {
            lens.configure(rect.width(),rect.height(),rect.left,rect.top,height,amount,false);
            root.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(lens.shader,"content"));
        }
        static void clear(View root) {root.setRenderEffect(null);}
    }
}
