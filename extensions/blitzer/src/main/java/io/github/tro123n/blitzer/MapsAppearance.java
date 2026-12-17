package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * App-wide finishing pass for native Maps screens created in code. The resource and palette
 * patches handle XML and colour tokens, this handles dynamic sheets, search and controls.
 * Never reads the user's text, locations or pixels. No changes to layout coordinates or actions.
 */
public final class MapsAppearance {
    private MapsAppearance() {}
    private static boolean installed;

    public static synchronized void install(Context context) {
        if(installed || !(context instanceof Application)) return;
        try {
            ((Application)context).registerActivityLifecycleCallbacks(new Screens());
            installed=true;
        } catch(RuntimeException ignored) {}
    }

    private static final class Screens implements Application.ActivityLifecycleCallbacks {
        private final WeakHashMap<Activity,Pass> active=new WeakHashMap<>();
        @Override public void onActivityResumed(Activity a) {
            if(a.getClass().getName().startsWith("io.github.tro123n.blitzer.")) return;
            try {
                detach(a);
                View root=a.getWindow().getDecorView();
                Pass pass=new Pass(root);
                active.put(a,pass);
                root.getViewTreeObserver().addOnGlobalLayoutListener(pass);
                pass.onGlobalLayout();
            } catch(RuntimeException ignored) {}
        }
        private void detach(Activity a) {
            Pass p=active.remove(a);
            if(p!=null) p.stop();
        }
        @Override public void onActivityPaused(Activity a) { detach(a); }
        @Override public void onActivityDestroyed(Activity a) { detach(a); }
        @Override public void onActivityStarted(Activity a) {}
        @Override public void onActivityCreated(Activity a, Bundle b) {}
        @Override public void onActivityStopped(Activity a) { detach(a); }
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    }

    /** Coalesce list changes. Visit at most 96 views or ~1.5 ms per frame, only after layout.
     * Each observer is scoped to one resumed screen and is stopped on pause. */
    private static final class Pass implements Runnable, ViewTreeObserver.OnGlobalLayoutListener {
        private final WeakReference<View> root;
        private final ArrayDeque<View> work=new ArrayDeque<>();
        private final SparseArray<String> ids=new SparseArray<>();
        private final WeakHashMap<View,Integer> styled=new WeakHashMap<>();
        private long last;
        private boolean queued,again,stopped;
        Pass(View decor) { root=new WeakReference<>(decor); }

        @Override public void onGlobalLayout() {
            if(stopped) return;
            if(queued) { again=true; return; }
            View v=root.get();
            if(v==null) return;
            queued=true;
            v.postOnAnimationDelayed(this,Math.max(0,last+180-SystemClock.uptimeMillis()));
        }

        @Override public void run() {
            View v=root.get();
            if(stopped || v==null) return;
            if(work.isEmpty()) { work.add(v); again=false; }
            long start=System.nanoTime();
            for(int i=0;i<96 && !work.isEmpty();i++) {
                View item=work.removeFirst();
                if(item.getVisibility()!=View.VISIBLE || !item.isAttachedToWindow()
                        || item instanceof SurfaceView || item instanceof TextureView) continue;
                try {
                    String type=item.getClass().getName();
                    if(type.startsWith("io.github.tro123n.blitzer.") || type.startsWith("android.webkit.")) continue;
                    String key=key(item,type);
                    if(!skip(key)) {
                        int stamp=stamp(item);
                        Integer old=styled.get(item);
                        if(old==null || old!=stamp) {
                            decorate(item,key);
                            styled.put(item,stamp(item));
                        }
                    }
                    if(item instanceof ViewGroup) {
                        ViewGroup group=(ViewGroup)item;
                        for(int j=0;j<group.getChildCount();j++) work.addLast(group.getChildAt(j));
                    }
                } catch(RuntimeException ignored) { /* Foreign views may constrain backgrounds or fonts. */ }
                if(System.nanoTime()-start>1_500_000L) break;
            }
            if(!work.isEmpty()) { v.postOnAnimation(this); return; }
            last=SystemClock.uptimeMillis();
            queued=false;
            if(again) onGlobalLayout();
        }

        private String key(View v,String type) {
            int id=v.getId();
            if(id>0) {
                String name=ids.get(id);
                if(name==null) {
                    try { name=v.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT); }
                    catch(RuntimeException absent) { name=""; }
                    if(ids.size()<4096) ids.put(id,name);
                }
                if(!name.isEmpty()) return name;
            }
            if(type.endsWith("Toolbar")) return "toolbar";
            if(type.endsWith("CardView")) return "card";
            if(type.endsWith("SearchView")) return "search_bar";
            if(type.endsWith("Chip")) return "chip";
            return "";
        }

        private int stamp(View item) {
            Drawable d=item.getBackground();
            int s=31*item.getId()+System.identityHashCode(d);
            if(d instanceof ColorDrawable) s=s*31+((ColorDrawable)d).getColor();
            if(item instanceof TextView) {
                TextView text=(TextView)item;
                s=31*s+System.identityHashCode(text.getTextColors());
                s=31*s+System.identityHashCode(text.getTypeface());
            }
            return s;
        }

        void stop() {
            stopped=true;
            work.clear();
            View v=root.get();
            if(v==null) return;
            v.removeCallbacks(this);
            ViewTreeObserver observer=v.getViewTreeObserver();
            if(observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
        }
    }

    static boolean skip(String key) {
        return key.contains("traffic") || key.contains("map_surface") || key.contains("maneuver")
                || key.contains("speed") || key.contains("marker") || key.contains("compass")
                || key.contains("alert") || key.contains("lane_") || key.contains("transit")
                || key.contains("avatar") || key.contains("logo") || key.contains("rating")
                || key.contains("image") || key.contains("photo") || key.contains("map_tile");
    }

    static int corners(String key) {
        if(key.contains("sheet") || key.contains("placepage") || key.contains("place_page")) return 30;
        if(key.contains("search_box") || key.contains("searchbox") || key.contains("search_bar")
                || key.contains("toolbar") || key.contains("top_app_bar") || key.contains("chip")
                || key.contains("pill") || key.contains("button") || key.endsWith("_fab")) return 28;
        if(key.contains("dialog") || key.contains("account_menu") || key.contains("bottom_bar")) return 26;
        if(key.contains("card") || key.contains("snackbar") || key.contains("panel")
                || key.contains("route_preview") || key.contains("directions_header")
                || key.contains("route_options") || key.contains("route_summary")) return 20;
        return 0;
    }

    static void decorate(View view,String key) {
        if(view instanceof CompoundButton || view instanceof EditText || skip(key)) return;
        Context c=view.getContext();
        if(view instanceof TextView) {
            TextView label=(TextView)view;
            ColorStateList colors=label.getTextColors();
            int ink=colors.getDefaultColor();
            if(!colors.isStateful() && MapsTone.color(ink)!=ink) label.setTextColor(MapsTone.color(ink));
            // An icon font and the navigation manoeuvre glyphs must keep their own typeface.
            if(key.contains("icon") || key.contains("glyph") || key.contains("symbol")) return;
            if(key.contains("title") || key.contains("heading") || key.equals("header") ||
                    key.endsWith("_label") || key.contains("subtitle")) {
                float sp=label.getTextSize()/c.getResources().getDisplayMetrics().scaledDensity;
                if(sp>=10 && sp<=42) {
                    float ls=sp>=28?-.014f:sp>=20?-.011f:sp>=16?.003f:.021f;
                    if(Math.abs(label.getLetterSpacing()-ls)>.001) label.setLetterSpacing(ls);
                    if(sp>=20 && !key.contains("subtitle")) {
                        Typeface face=Typeface.create(Look.medium(c),Typeface.BOLD);
                        if(!face.equals(label.getTypeface())) label.setTypeface(face);
                    }
                }
            }
        }
        Drawable d=view.getBackground();
        if(d==null || d.isStateful() || view.getBackgroundTintList()!=null) return;
        int color;
        if(d instanceof ColorDrawable) color=((ColorDrawable)d).getColor();
        else if(d instanceof GradientDrawable) {
            GradientDrawable g=(GradientDrawable)d;
            if(g.getShape()!=GradientDrawable.RECTANGLE || g.getColor()==null || g.getColor().isStateful()) return;
            color=g.getColor().getDefaultColor();
        } else return;
        if((color>>>24)<224 || !MapsTone.neutral(color)) return;
        int radius=corners(key);
        if(radius==0 || view.getWidth()<=0 || view.getHeight()<Glass.dp(c,32)) {
            if(color!=MapsTone.color(color)) {
                if(d instanceof ColorDrawable) ((ColorDrawable)d.mutate()).setColor(MapsTone.color(color));
                else ((GradientDrawable)d.mutate()).setColor(MapsTone.color(color));
            }
            return;
        }
        // Derive the surface from the element itself. Maps can navigate in night mode
        // while its home screen uses light mode, independently of the system setting.
        int brightness=color&255;
        if(brightness>82 && brightness<206) return;
        Look.Palette p=Look.of(brightness<128);
        int alpha=color>>>24;
        GradientDrawable background=Glass.surface(c,p,0,Math.min(250,alpha),radius);
        if(radius==30) {
            float r=Glass.dp(c,30);
            background.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        }
        int l=view.getPaddingLeft(),t=view.getPaddingTop(),r=view.getPaddingRight(),b=view.getPaddingBottom();
        view.setBackground(view.isClickable()?new RippleDrawable(
                ColorStateList.valueOf(Look.alpha(p.onSurface,.10f)),background,null):background);
        view.setPadding(l,t,r,b);
    }

    private static boolean dark(View v) {
        boolean night=(v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                ==Configuration.UI_MODE_NIGHT_YES;
        try {
            String mode=v.getContext().getSharedPreferences("settings_preference",Context.MODE_PRIVATE)
                    .getString("dark_mode","FOLLOW_SYSTEM");
            return "ON".equals(mode) || (night && !"OFF".equals(mode));
        } catch(RuntimeException ignored) { return night; }
    }

    public static void homeTabs(View strip) {
        if (strip == null) return;
        try {
            strip.post(() -> {
                try {
                    if (strip.getVisibility() == View.GONE) return; // honour "Hide navigation tabs"
                    int w = strip.getWidth(), h = strip.getHeight();
                    if (w == 0 || h == 0) {
                        strip.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                                v.removeOnLayoutChangeListener(this);
                                if (r > l && b > t) homeTabs(v);
                            }
                        });
                        return;
                    }
                    if (w < Glass.dp(strip.getContext(), 270) || h > Glass.dp(strip.getContext(), 145)
                            || h < Glass.dp(strip.getContext(), 44)) return;
                    if (strip.getBackground() instanceof MapsTabs) return;
                    Look.Palette p = Look.of(dark(strip));
                    int left = strip.getPaddingLeft(), right = strip.getPaddingRight();
                    int top = strip.getPaddingTop(), bottom = strip.getPaddingBottom();
                    int gutter = Glass.dp(strip.getContext(), 19);
                    int lift = Glass.dp(strip.getContext(), 6);
                    // Insets rather than a translation: tap coordinates, animations and reserved map height
                    // remain Maps' own. Keep a minimum content width on split screens and large font sizes.
                    boolean inset = w >= Glass.dp(strip.getContext(), 350)
                            && strip.getResources().getConfiguration().fontScale <= 1.3f;
                    int x = inset ? gutter : Glass.dp(strip.getContext(), 4);
                    int y = Math.max(0, Math.min(lift, (h - bottom - Glass.dp(strip.getContext(), 52)) / 2));
                    MapsTabs.install(strip, p, x, y, bottom);
                    strip.setPadding(Math.max(left, x), top, Math.max(right, x), bottom);
                    styleTabs(strip, p, 0);
                } catch (RuntimeException ignored) {
                    // A differently built home screen still has all its own controls.
                }
            });
        } catch (RuntimeException ignored) {
        }
    }

    private static void styleTabs(View view, Look.Palette p, int depth) {
        if (view instanceof TextView) {
            TextView label = (TextView) view;
            if (label.getTextSize() <= Glass.dp(view.getContext(), 18)) {
                label.setTypeface(Look.textMedium(view.getContext()));
                label.setLetterSpacing(0.025f);
                if (view.getResources().getConfiguration().fontScale <= 1.15f) label.setTextSize(11);
                if (!label.getTextColors().isStateful()) label.setTextColor(new ColorStateList(
                        new int[][]{{android.R.attr.state_selected},{android.R.attr.state_activated},{}},
                        new int[]{p.onSurface,p.onSurface,p.onSurfaceVariant}));
            }
        } else if (view instanceof ViewGroup && depth < 5) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) styleTabs(group.getChildAt(i), p, depth + 1);
        }
    }
}
