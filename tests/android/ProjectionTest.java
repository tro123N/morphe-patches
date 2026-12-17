package io.github.tro123n.blitzer;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import static io.github.tro123n.blitzer.ServiceTest.put;
import static org.junit.Assert.*;

/** Supply a single already-projected test point. Verify overlay layout, drawing and touch
 * handling up to the moment the native label callback returns. No Google API or map tiles. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,qualifiers="de-rDE-w412dp-h892dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ProjectionTest {
    private static Object get(Class<?> type,String key) throws Exception {
        Field f=type.getDeclaredField(key);
        f.setAccessible(true);
        return f.get(null);
    }

    private static int painted(Bitmap b) {
        int count=0;
        for(int y=0;y<b.getHeight();y+=4) for(int x=0;x<b.getWidth();x+=4)
            if((b.getPixel(x,y)>>>24)>0) count++;
        return count;
    }

    @Test public void visibleAndTappableOnlyUntilNativeLabel() throws Exception {
        put(App.class,"started",true);
        put(App.class,"app",RuntimeEnvironment.getApplication());
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout host=new FrameLayout(a);
        a.setContentView(host);
        host.layout(0,0,500,700);
        put(NavPins.class,"host",new WeakReference<>(host));
        Object camera=new Object();
        put(NavPins.class,"camera",new WeakReference<>(camera));
        put(NavPins.class,"density",2f);
        put(Gps.class,"resumed",1);
        put(Gps.class,"navigating",false);
        BlitzerDe.ON=BlitzerDe.MAP=true;
        BlitzerDe.PIN_ZOOM=0;
        long now=SystemClock.uptimeMillis();
        put(BlitzerDe.class,"view",new BlitzerDe.View(51.5,6.7,16,0,0,.002,.003,now));
        put(NavPins.class,"okAt",now);
        put(NavPins.class,"drawing",true);
        PinRecovery wait=(PinRecovery)get(Pins.class,"recovery");
        wait.offered(1,true,0,now-PinRecovery.GRACE_MS);
        assertTrue(Pins.fallback());
        assertTrue(NavPins.wantPins());
        assertFalse("native labels still accepted",NavPins.exclusive());
        BlitzerDe.Cam row=AppData.camera(33,51.5,6.7,1,"50","Testweg",1,false);
        Class<?> c=Class.forName(NavPins.class.getName()+"$Cand");
        Constructor<?> candidate=c.getDeclaredConstructors()[0];
        candidate.setAccessible(true);
        Object point=candidate.newInstance(51.5,6.7,"50",0xfffa7847,4,row,Icons.CAMERA_MOBILE,0xfffa7847,50);
        ((float[])get(NavPins.class,"px"))[0]=248;
        ((float[])get(NavPins.class,"py"))[0]=350;
        ((int[])get(NavPins.class,"pi"))[0]=0;
        Method publish=NavPins.class.getDeclaredMethod("publish",List.class,int.class,float.class,int.class,
                float.class,float[].class,int.class,Object.class,float.class,int.class,float.class,float.class,double.class);
        publish.setAccessible(true);
        publish.invoke(null,Collections.singletonList(point),1,0f,700,2f,new float[0],0,null,0f,500,1f,1f,16d);
        Drawable layer=(Drawable)get(NavPins.class,"LAYER");
        layer.setBounds(new Rect(0,0,500,700));
        Bitmap bitmap=Bitmap.createBitmap(500,700,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        layer.draw(canvas);
        assertTrue("camera symbol was painted",painted(bitmap)>45);
        int[] origin=new int[2];
        host.getLocationInWindow(origin);
        assertSame(row,NavPins.pinAt(origin[0]+248,origin[1]+312));
        assertNull(NavPins.pinAt(origin[0]+10,origin[1]+50));
        put(BlitzerDe.class,"labelled",1);
        bitmap.eraseColor(0);
        layer.draw(canvas);
        assertEquals("no second icon",0,painted(bitmap));
        assertNull(NavPins.pinAt(origin[0]+248,origin[1]+312));
        a.finish();
    }
}
