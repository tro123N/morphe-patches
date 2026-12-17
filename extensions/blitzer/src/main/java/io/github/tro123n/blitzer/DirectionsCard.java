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
        View row=header;
        for(int i=0;i<9 && row instanceof ViewGroup;i++) {
            ViewGroup group=(ViewGroup)row;
            if(group.getChildCount()!=1) break;
            row=group.getChildAt(0);
        }
        if(!(row instanceof LinearLayout) || !(row.getParent() instanceof FrameLayout)) return false;
        ViewGroup pair=(ViewGroup)row;
        if(pair.getChildCount()!=2 || !(pair.getChildAt(0) instanceof LinearLayout)
                || !(pair.getChildAt(1) instanceof FrameLayout)) return false;
        ViewGroup stops=(ViewGroup)pair.getChildAt(0);
        ViewGroup controls=(ViewGroup)pair.getChildAt(1);
        if(stops.getChildCount()!=3 || stops.getWidth()<Glass.dp(c,155)
                || controls.getWidth()<Glass.dp(c,40) || controls.getWidth()>Glass.dp(c,80)
                || controls.getChildCount()!=1 || !(controls.getChildAt(0) instanceof ViewGroup)
                || ((ViewGroup)controls.getChildAt(0)).getChildCount()!=2) return false;
        TextView start=endpoint(stops.getChildAt(0)), end=endpoint(stops.getChildAt(2));
        if(start==null || end==null) return false;
        Drawable old=row.getBackground();
        if(old!=null && !(old instanceof DirectionsCard) &&
                (!(old instanceof ColorDrawable) || ((ColorDrawable)old).getColor()!=0)) return false;
        // The directions sheet can use a different mode from the system. Take the
        // contrast cue from the existing destination label. Unknown ink is left alone.
        int ink=end.getCurrentTextColor();
        if((ink>>>24)<180 || !MapsTone.neutral(ink) || (ink&255)>105 && (ink&255)<165) return false;
        boolean night=(ink&255)>=165;
        if(!(old instanceof DirectionsCard) || ((DirectionsCard)old).night!=night) {
            int l=row.getPaddingLeft(),t=row.getPaddingTop(),r=row.getPaddingRight(),b=row.getPaddingBottom();
            row.setBackground(new DirectionsCard(c,Look.of(night)));
            row.setPadding(l,t,r,b);
        }
        return true;
    }

    private static TextView endpoint(View v) {
        if(!(v instanceof LinearLayout) || !v.isClickable() || v.getVisibility()!=View.VISIBLE) return null;
        ViewGroup group=(ViewGroup)v;
        if(group.getChildCount()!=2 || !(group.getChildAt(0) instanceof FrameLayout)) return null;
        View label=group.getChildAt(1);
        return label instanceof TextView && !(label instanceof EditText) ? (TextView)label:null;
    }
}
