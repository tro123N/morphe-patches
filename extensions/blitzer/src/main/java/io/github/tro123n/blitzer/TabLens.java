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

    /** Android 13+. Capsule-specific form of the Kyant backdrop lens used in
     * BitChord (Apache 2.0). Restrict dispersion to the moving 12 dp rim. */
    static final class Effect {
        static final String PROGRAM=
                "uniform shader content; uniform float4 bounds; uniform float2 lens;\n"+
                "half4 main(float2 p) {\n"+
                " float2 q=p-bounds.xy; float2 halfSize=bounds.zw;\n"+
                " float radius=min(halfSize.x,halfSize.y);\n"+
                " float2 axis=max(halfSize-float2(radius),float2(0));\n"+
                " float2 n=q-clamp(q,-axis,axis); float len=length(n);\n"+
                " float depth=radius-len;\n"+
                " if(depth<0.0 || depth>=lens.x || len<0.001) return content.eval(p);\n"+
                " float u=1.0-depth/max(lens.x,0.001);\n"+
                " float2 d=-lens.y*(1.0-sqrt(max(0.0,1.0-u*u)))*n/len;\n"+
                " float2 v=p+d; float2 spread=d*(q.x*q.y/(halfSize.x*halfSize.y));\n"+
                " half4 r=content.eval(v+spread); half4 o=content.eval(v+spread*0.666667);\n"+
                " half4 y=content.eval(v+spread*0.333333); half4 g=content.eval(v);\n"+
                " half4 c=content.eval(v-spread*0.333333); half4 b=content.eval(v-spread*0.666667);\n"+
                " half4 m=content.eval(v-spread);\n"+
                " half4 color=half4((r.r+o.r+y.r+0.5*m.r)/3.5,(0.5*o.g+y.g+g.g+c.g)/3.5,\n"+
                " (c.b+b.b+m.b)/3.0,(r.a+o.a+y.a+g.a+c.a+b.a+m.a)/7.0);\n"+
                " return half4(min(color.rgb,half3(color.a)),color.a); }";
        final android.graphics.RuntimeShader lens=new android.graphics.RuntimeShader(PROGRAM);

        void apply(View root,RectF rect,float height,float amount) {
            lens.setFloatUniform("bounds",rect.centerX(),rect.centerY(),rect.width()/2,rect.height()/2);
            lens.setFloatUniform("lens",height,amount);
            root.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(lens,"content"));
        }
        static void clear(View root) {root.setRenderEffect(null);}
    }
}
