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
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * App-wide finishing pass for native Maps screens created in code. The resource and palette
 * patches handle XML and colour tokens, this handles dynamic sheets, search and controls.
 * Only MapGlass samples the narrow strip of the app's map behind the controls.
 * No screenshots, user text or locations are stored by the theme.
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
                if("org.ungoogled.ui.CustomizationActivity".equals(a.getClass().getName())) {
                    customize(a);
                    return;
                }
                // Dialog-themed activities and secure windows own their backdrop.
                if (a.getWindow().isFloating() || (a.getWindow().getAttributes().flags
                        & android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0) return;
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

    /** The optional customization activity lives in a separate extension. Follow its semantic
     * header/scroll/body structure without a dependency or replacing any listeners or row views. */
    static void customize(Activity a) {
        ViewGroup content=a.findViewById(android.R.id.content);
        if(content==null || content.getChildCount()!=1 || !(content.getChildAt(0) instanceof LinearLayout)) return;
        LinearLayout body=(LinearLayout)content.getChildAt(0);
        if(body.getChildCount()!=2 || !(body.getChildAt(0) instanceof FrameLayout)
                || !(body.getChildAt(1) instanceof ScrollView)) return;
        ScrollView scroll=(ScrollView)body.getChildAt(1);
        FrameLayout head=(FrameLayout)body.getChildAt(0);
        if(head.getChildCount()!=2 || !(head.getChildAt(0) instanceof TextView)
                || !(head.getChildAt(1) instanceof ImageView) || !(scroll.getChildAt(0) instanceof LinearLayout)) return;
        TextView title=(TextView)head.getChildAt(0);
        ImageView close=(ImageView)head.getChildAt(1);
        if(close.getBackground() instanceof RippleDrawable) return;
        boolean night=body.getBackground() instanceof ColorDrawable ?
                (((ColorDrawable)body.getBackground()).getColor()&255)<128 : dark(body);
        Look.Palette p=Look.of(night);
        body.setBackgroundColor(night?0xFF000000:p.card);
        head.setPadding(Glass.dp(a,20),Glass.dp(a,12),Glass.dp(a,16),Glass.dp(a,8));
        Glass.typography(title,30,true);
        title.setPaddingRelative(0,0,Glass.dp(a,54),0);
        title.setTextColor(p.onSurface);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(android.os.Build.VERSION.SDK_INT>=28) title.setAccessibilityHeading(true);
        close.setColorFilter(p.onSurface);
        close.setBackground(new RippleDrawable(ColorStateList.valueOf(Look.alpha(p.onSurface,.10f)),
                Glass.surface(a,p,0,255,24),null));
        close.setLayoutParams(new FrameLayout.LayoutParams(Glass.dp(a,48),Glass.dp(a,48),
                android.view.Gravity.END|android.view.Gravity.CENTER_VERTICAL));
        int pad=Glass.dp(a,12);
        close.setPadding(pad,pad,pad,pad);
        LinearLayout rows=(LinearLayout)scroll.getChildAt(0);
        for(int i=0;i<rows.getChildCount();i++) {
            View element=rows.getChildAt(i);
            if(!(element instanceof LinearLayout)) continue;
            LinearLayout row=(LinearLayout)element;
            if(!(row.getChildAt(0) instanceof LinearLayout)) continue;
            LinearLayout col=(LinearLayout)row.getChildAt(0);
            Glass.tile(row,p);
            row.setPadding(Glass.dp(a,16),pad,Glass.dp(a,16),pad);
            for(int j=0;j<col.getChildCount();j++) {
                if(!(col.getChildAt(j) instanceof TextView)) continue;
                TextView text=(TextView)col.getChildAt(j);
                Glass.typography(text,j==0?16:14,j==0);
                text.setTextColor(j==0?p.onSurface:p.onSurfaceVariant);
                if(j>0) text.setPadding(0,Glass.dp(a,3),0,0);
            }
            if(row.getChildAt(1) instanceof Switch) Glass.toggle((Switch)row.getChildAt(1),p);
        }
    }

    /** Coalesce list changes. Visit at most 96 views or ~1.5 ms per frame, only after layout.
     * Each observer is scoped to one resumed screen and is stopped on pause. */
    private static final class Pass implements Runnable, ViewTreeObserver.OnGlobalLayoutListener {
        private final WeakReference<View> root;
        private final ArrayDeque<View> work=new ArrayDeque<>();
        private final SparseArray<String> ids=new SparseArray<>();
        private final WeakHashMap<View,Integer> styled=new WeakHashMap<>();
        private final StatusShade shade=new StatusShade();
        private WeakReference<View> footer;
        private int footerId;
        private long last;
        private boolean queued,again,stopped;
        Pass(View decor) { root=new WeakReference<>(decor); }

        private boolean home(View nav) {
            if (!HomeDock.bind(nav,Look.of(dark(nav)))) return false;
            if (footer==null || footer.get()!=nav) footer=new WeakReference<>(nav);
            footerId=nav.getId();
            return true;
        }

        @Override public void onGlobalLayout() {
            if(stopped) return;
            View v=root.get();
            if(v==null) return;
            // An entire new footer has no previous dock to carry the transition.
            // Look it up once, on detachment only, ahead of the throttled tree walk.
            if (footer!=null) {
                View old=footer.get();
                if (old==null || !old.isAttachedToWindow()) {
                    footer=null;
                    try {
                        View next=v.findViewById(footerId);
                        if (next!=null && next.isAttachedToWindow()) home(next);
                    } catch (RuntimeException ignored) { /* the normal pass will retry */ }
                }
            }
            if(queued) { again=true; return; }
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
                    // Maps may inflate or replace the entire footer after the binder runs.
                    if("bottom_nav".equals(key) && home(item)) continue;
                    if("search_omnibox_container".equals(key)) shade.update(item,dark(item));
                    // Child trees are populated asynchronously and change even if the outer
                    // container and its own background are reused.
                    if("directions_mode_tabs".equals(key)) MapsTabs.modes(item,Look.of(dark(item)));
                    if("header_container".equals(key) && DirectionsCard.style(item)) shade.update(item,dark(item));
                    if(!skip(key)) {
                        int stamp=stamp(item,key);
                        Integer old=styled.get(item);
                        if(old==null || old!=stamp) {
                            decorate(item,key);
                            styled.put(item,stamp(item,key));
                        }
                    }
                    // Tab typography, selection and hit positions belong to MapsTabs.
                    // A second pass can change letter spacing and reflow a live drag.
                    if(item instanceof ViewGroup && !(item.getBackground() instanceof MapsTabs)) {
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

        private int stamp(View item,String key) {
            Drawable d=item.getBackground();
            int s=31*item.getId()+System.identityHashCode(d);
            // Maps can switch the theme without replacing the views or changing the
            // Android configuration. Track the host setting for our own surfaces only.
            if (d instanceof MapsTabs || "mod_search_omnibox_layout".equals(key)
                    || "search_omnibox_container".equals(key))
                s=31*s+(dark(item)?1:0);
            if(d instanceof ColorDrawable) s=s*31+((ColorDrawable)d).getColor();
            if(d instanceof GradientDrawable) s=31*s+System.identityHashCode(((GradientDrawable)d).getColor());
            if(item.getWidth()>0 && item.getHeight()>0) {
                s=31*s+1;
                if("mod_search_omnibox_layout".equals(key) || "search_omnibox_container".equals(key)
                        || corners(key)>0) {
                    s=31*s+item.getWidth();
                    s=31*s+item.getHeight();
                }
            }
            s=31*s+System.identityHashCode(item.getBackgroundTintList());
            if(item instanceof TextView) {
                TextView text=(TextView)item;
                s=31*s+System.identityHashCode(text.getTextColors());
                s=31*s+System.identityHashCode(text.getTypeface());
                s=31*s+Float.floatToIntBits(text.getTextSize());
            }
            return s;
        }

        void stop() {
            stopped=true;
            work.clear();
            shade.clear();
            View v=root.get();
            if(v==null) return;
            v.removeCallbacks(this);
            ViewTreeObserver observer=v.getViewTreeObserver();
            if(observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
        }
    }

    /** The home map reaches under the transparent system bar. Its tiles (or the
     * unloaded-map placeholder) can be bright even in dark mode. Shade the inset
     * behind the clock only. The strip takes no input and doesn't modify Window flags. */
    static final class StatusShade {
        private WeakReference<View> target=new WeakReference<>(null);
        private final int[] xy=new int[2];
        private GradientDrawable shade;
        private boolean night;

        void clear() {
            View v=target.get();
            if(v!=null && shade!=null) v.getOverlay().remove(shade);
            target.clear();
            shade=null;
        }

        void update(View v,boolean dark) {
            Context c=v.getContext();
            v.getLocationInWindow(xy);
            int w=v.getWidth(),h=v.getHeight();
            if(xy[1]>Glass.dp(c,8) || w<Glass.dp(c,220) || h<Glass.dp(c,64)) {
                if(target.get()==v) clear();
                return;
            }
            android.view.WindowInsets in=v.getRootWindowInsets();
            int top=in==null?0:in.getSystemWindowInsetTop();
            if(top==0) top=Glass.dp(c,32);
            int edge=Math.min(h-Glass.dp(c,42),top+Glass.dp(c,12)-xy[1]);
            if(edge<=0) {clear();return;}
            if(target.get()!=v || shade==null || night!=dark) {
                clear();
                night=dark;
                shade=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        dark?new int[]{0xc0000000,0xb0000000,0x99000000,0x00000000}
                                :new int[]{0xc0ffffff,0xb0ffffff,0x99ffffff,0x00ffffff});
                target=new WeakReference<>(v);
                v.getOverlay().add(shade);
            }
            shade.setBounds(0,0,w,edge);
        }

        android.graphics.Rect bounds() {
            return shade==null?new android.graphics.Rect():new android.graphics.Rect(shade.getBounds());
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
        if(key.contains("sheet") || key.contains("placepage") || key.contains("place_page")
                || key.equals("card_stack_peeking_header_container")) return 30;
        if(key.contains("search_box") || key.contains("searchbox") || key.contains("search_bar")
                || key.contains("omnibox_layout") || key.contains("toolbar") || key.contains("top_app_bar") || key.contains("chip")
                || key.contains("pill") || key.contains("button") || key.endsWith("_fab")) return 28;
        if(key.contains("dialog") || key.contains("account_menu") || key.contains("bottom_bar")) return 26;
        if(key.contains("card") || key.contains("snackbar") || key.contains("panel")
                || key.contains("route_preview") || key.contains("directions_header")
                || key.contains("route_options") || key.contains("route_summary")) return 20;
        return 0;
    }

    /** Identify only a background installed by this patch. A new search state supplied by
     * Maps (e.g. active editing) may have a custom drawable and must keep it. */
    private static final class SearchSurface extends GradientDrawable {
        final boolean night;
        private final View host;
        private final MapGlass glass;
        private final GradientDrawable veil;
        SearchSurface(View view,Look.Palette palette) {
            super(Orientation.TL_BR,Glass.tones(palette,0,252));
            night=palette.dark;
            host=view;
            glass=new MapGlass(view);
            Context context=view.getContext();
            veil=Glass.surface(context,palette,0,255,32);
            setCornerRadius(Glass.dp(context,32));
            setStroke(Glass.stroke(context),Glass.edge(night));
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            glass.update(host.hasFocus(),night,0,0);
            android.graphics.Rect r=getBounds();
            if(glass.draw(canvas,r.left,r.top,r.right,r.bottom)) {
                veil.setBounds(r);
                veil.setAlpha(Math.max(158,glass.tint()));
                veil.draw(canvas);
            } else super.draw(canvas);
        }
    }

    static void decorate(View view,String key) {
        if (view.getBackground() instanceof MapsTabs) {
            ((MapsTabs)view.getBackground()).theme(Look.of(dark(view)));
            return;
        }
        if(view instanceof CompoundButton || view instanceof EditText || skip(key)) return;
        if("search_omnibox_container".equals(key)) {
            TopFade.install(view,dark(view));
            return;
        }
        // The omnibox is a transparent layout inside a shadow/click host, not a SearchView.
        // Match it by stable resource name and dimensions, never by its query or screen position.
        if("mod_search_omnibox_layout".equals(key) && view instanceof LinearLayout
                && view.getWidth()>=Glass.dp(view.getContext(),220)
                && view.getHeight()>=Glass.dp(view.getContext(),40)
                && view.getHeight()<=Glass.dp(view.getContext(),88)
                && (view.getBackground()==null || view.getBackground() instanceof SearchSurface)) {
            boolean night=dark(view);
            SearchSurface surface=(SearchSurface)view.getBackground();
            if (surface==null || surface.night!=night) {
                int left=view.getPaddingLeft(),top=view.getPaddingTop(),right=view.getPaddingRight(),bottom=view.getPaddingBottom();
                view.setBackground(new SearchSurface(view,Look.of(night)));
                view.setPadding(left,top,right,bottom);
            }
            return;
        }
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
                    if((sp>=20 || sp>=14 && key.equals("title")) && !key.contains("subtitle")) {
                        Typeface face=sp>=20 ? Typeface.create(Look.medium(c),Typeface.BOLD) : Look.medium(c);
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

    private static final View.OnLayoutChangeListener TABS_READY = new View.OnLayoutChangeListener() {
        @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob) {
            if(r<=l || b<=t) return;
            v.removeOnLayoutChangeListener(this);
            homeTabs(v);
        }
    };

    static void waitForTabs(View strip) {
        strip.removeOnLayoutChangeListener(TABS_READY);
        strip.addOnLayoutChangeListener(TABS_READY);
    }

    public static void homeTabs(View strip) {
        homeTabs(strip, true);
    }

    private static void homeTabs(View strip, boolean checkBinder) {
        if(strip==null) return;
        try {
            // Posting unconditionally can paint a square, full-width Maps bar for
            // a frame when Explore replaces Saved. Install before the first draw.
            if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()) {
                strip.post(() -> homeTabs(strip));
                return;
            }
            if(strip.getVisibility()==View.GONE) return; // honour Hide navigation tabs
            int w=strip.getWidth(),h=strip.getHeight();
            if(w==0 || h==0) {
                // The binder can run once per item before the first layout.
                waitForTabs(strip);
                return;
            }
            if (w < Glass.dp(strip.getContext(), 270) || h > Glass.dp(strip.getContext(), 145)
                    || h < Glass.dp(strip.getContext(), 44)) return;
            Look.Palette p = Look.of(dark(strip));
            if (HomeDock.bind(strip,p)) return;
            if (strip instanceof FrameLayout && ((FrameLayout)strip).getChildCount()==0) {
                waitForTabs(strip);
                return;
            }
            if (strip.getBackground() instanceof MapsTabs) {
                ((MapsTabs)strip.getBackground()).theme(p);
                return;
            }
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
            installTabs(strip,p,x,y,bottom,left,top,right);
            // The binder may still apply its native background after the hook.
            // Reconcile once after it completes, without resetting a live spring.
            if (checkBinder) strip.post(() -> {
                if(strip.isShown() && strip.isAttachedToWindow() && !(strip.getBackground() instanceof MapsTabs))
                    homeTabs(strip, false); // Read current dimensions and insets again.
            });
        } catch(RuntimeException ignored) {
            // A differently built home screen still has all its own controls.
        }
    }

    private static void installTabs(View strip, Look.Palette p, int x, int y, int bottom, int left, int top, int right) {
        try {
            MapsTabs.install(strip,p,x,y,bottom);
            strip.setPadding(Math.max(left,x),top,Math.max(right,x),bottom);
        } catch(RuntimeException ignored) {
            // The host may have disposed the strip during a tab change.
        }
    }
}
