package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.Application;
import android.graphics.Color;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.time.Duration;

import static io.github.tro123n.blitzer.ServiceTest.put;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Real view hierarchy with synthetic map controls. No overlay or accessibility permission. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,qualifiers="de-rDE-w412dp-h892dp-xxhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class OverlayTest {
    private static void layout(FrameLayout v) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1236,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2676,View.MeasureSpec.EXACTLY));
        v.layout(0,0,1236,2676);
    }

    @Test public void visibleControlsAndStableReturn() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        put(App.class,"started",true);
        put(App.class,"app",app);
        put(Gps.class,"resumed",1);
        put(Gps.class,"navigating",true);
        BlitzerDe.ON=BlitzerDe.CHIP=true;
        BlitzerDe.CARD_MINI=false;
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(a);
        a.setContentView(root);
        root.addView(new SurfaceView(a),new FrameLayout.LayoutParams(-1,-1));
        View buttons=new View(a);
        buttons.setClickable(true);
        buttons.setBackgroundColor(Color.BLACK);
        root.addView(buttons,new FrameLayout.LayoutParams(195,-1,Gravity.RIGHT));
        BlitzerBanner.CardView card=new BlitzerBanner.CardView(a,1f);
        put(BlitzerBanner.class,"host",new WeakReference<>(a));
        put(BlitzerBanner.class,"box",new WeakReference<>(card));
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(540,480,Gravity.TOP|Gravity.RIGHT);
        params.rightMargin=30;
        params.topMargin=235;
        root.addView(card,params);
        layout(root);
        Method move=BlitzerBanner.class.getDeclaredMethod("evade",Activity.class,BlitzerBanner.CardView.class);
        move.setAccessible(true);
        move.invoke(null,a,card);
        assertTrue("switches directly to the left edge",card.getX()<=64 && card.getX()>=0);
        assertTrue("full height fits",card.getY()>=0 && card.getY()+card.getHeight()<=root.getHeight());
        assertEquals(30,params.rightMargin);
        buttons.setVisibility(View.GONE);
        move.invoke(null,a,card);
        assertTrue("no bounce on a transient gap",card.getX()<=64);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(720));
        assertEquals("returns after gap stays open",root.getWidth()-540-30,card.getX(),1f);
        buttons.setVisibility(View.VISIBLE);
        move.invoke(null,a,card);
        assertTrue("new obstacle wins immediately",card.getX()<=64);
        put(BlitzerBanner.class,"host",new WeakReference<>(null));
        put(BlitzerBanner.class,"box",new WeakReference<>(null));
        put(Gps.class,"navigating",false);
        a.finish();
    }
}
