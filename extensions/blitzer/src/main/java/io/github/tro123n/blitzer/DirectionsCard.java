package io.github.tro123n.blitzer;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Maps builds the directions header without IDs below header_container.
 * Follow the two stop rows and their swap/overflow column, not any label text.
 * The card's own elevation, outline and listeners are untouched. */
final class DirectionsCard extends GradientDrawable {
    private final boolean night;

    private DirectionsCard(Context c,Look.Palette palette) {
        super(Orientation.TL_BR,Glass.tones(palette,0,254));
        night=palette.dark;
        setCornerRadius(Glass.dp(c,18));
        setStroke(Glass.stroke(c),Glass.edge(night));
    }

    static boolean style(View header) {
        Context c=header.getContext();
        if(header.getWidth()<Glass.dp(c,220) || header.getHeight()<Glass.dp(c,84)
                || header.getHeight()>Glass.dp(c,260)) return false;
        return panel(header,c,0);
    }

    /** The full-screen picker has a back button, divider and mode strip next to
     * the route card. The compact one contains invisible placeholders instead.
     * Only descend through short container chains inside header_container. */
    private static boolean panel(View v, Context c, int depth) {
        if(depth>10 || v.getVisibility()!=View.VISIBLE || !(v instanceof ViewGroup)) return false;
        ViewGroup group=(ViewGroup)v;
        if(group.getChildCount()>12) return false;
        if(v instanceof LinearLayout && v.getParent() instanceof FrameLayout && stylePair(group,c)) return true;
        for(int i=0;i<group.getChildCount();i++) {
            View child=group.getChildAt(i);
            if(child instanceof android.widget.HorizontalScrollView) continue;
            if(panel(child,c,depth+1)) return true;
        }
        return false;
    }

    private static View visible(ViewGroup group,int index) {
        for(int i=0;i<group.getChildCount();i++) {
            View child=group.getChildAt(i);
            if(child.getVisibility()==View.VISIBLE && index--==0) return child;
        }
        return null;
    }

    private static boolean stylePair(ViewGroup row,Context c) {
        View first=visible(row,0);
        int startColumn=first instanceof FrameLayout && first.isClickable()?1:0;
        View middle=visible(row,startColumn), right=visible(row,startColumn+1);
        if(!(middle instanceof LinearLayout) || !(right instanceof FrameLayout)
                || visible(row,startColumn+2)!=null) return false;
        ViewGroup stops=(ViewGroup)middle;
        ViewGroup controls=(ViewGroup)right;
        View buttons=visible(controls,0);
        if(stops.getWidth()<Glass.dp(c,155) || visible(stops,3)!=null
                || controls.getWidth()<Glass.dp(c,40) || controls.getWidth()>Glass.dp(c,80)
                || !(buttons instanceof ViewGroup) || visible(controls,1)!=null
                || visible((ViewGroup)buttons,0)==null || visible((ViewGroup)buttons,2)!=null) return false;
        TextView start=endpoint(visible(stops,0)), end=endpoint(visible(stops,2));
        if(start==null || end==null) return false;
        Drawable old=row.getBackground();
        if(old!=null && !(old instanceof DirectionsCard) && !plain(old)) return false;
        // The directions sheet can use a different mode from the system. Take the
        // contrast cue from the existing destination label. Unknown ink is left alone.
        int ink=end.getCurrentTextColor();
        if((ink>>>24)<180 || !MapsTone.neutral(ink) || (ink&255)>105 && (ink&255)<154) return false;
        boolean night=(ink&255)>=154;
        if(!(old instanceof DirectionsCard) || ((DirectionsCard)old).night!=night) {
            int l=row.getPaddingLeft(),t=row.getPaddingTop(),r=row.getPaddingRight(),b=row.getPaddingBottom();
            row.setBackground(new DirectionsCard(c,Look.of(night)));
            row.setPadding(l,t,r,b);
        }
        return true;
    }

    /** Allow the solid neutral canvas of the native picker. Keep coloured
     * controls, custom images and interactive drawables supplied by Maps. */
    static boolean plain(Drawable d) {
        if(!(d instanceof ColorDrawable) || d.isStateful()) return false;
        int color=((ColorDrawable)d).getColor();
        int brightness=color&255;
        return (color>>>24)==0 || (MapsTone.neutral(color) && (brightness<56 || brightness>219));
    }

    private static TextView endpoint(View v) {
        if(!(v instanceof LinearLayout) || !v.isClickable() || v.getVisibility()!=View.VISIBLE) return null;
        ViewGroup group=(ViewGroup)v;
        if(visible(group,2)!=null || !(visible(group,0) instanceof FrameLayout)) return null;
        View label=visible(group,1);
        return label instanceof TextView && !(label instanceof EditText) ? (TextView)label:null;
    }
}
