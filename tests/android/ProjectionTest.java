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
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.io.File;
import java.io.FileOutputStream;

import static io.github.tro123n.blitzer.ServiceTest.put;
import static org.junit.Assert.*;

/** Controlled map projection. The production overlay groups, draws and hit-tests
 * every point, including pending models and late native labels. No Google API or tiles. */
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

    private static Object value(Object owner,String name) throws Exception {
        Field field=owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static Object model(BlitzerDe.Cam row,int kind,int priority,double course) throws Exception {
        Class<?> c=Class.forName(NavPins.class.getName()+"$Cand");
        Constructor<?> ctor=c.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        Object result=ctor.newInstance(row.lat,row.lng,"50",0xfffa7847,priority,row,kind,0xfffa7847,row.vmax);
        Field id=c.getDeclaredField("model"), direction=c.getDeclaredField("course");
        id.setAccessible(true);
        direction.setAccessible(true);
        id.setInt(result,kind);
        direction.setDouble(result,course);
        return result;
    }

    private static final double COS=Math.cos(Math.toRadians(51.5));
    private static NavPins.Projection tilted(double degrees) {
        double angle=Math.toRadians(degrees), sin=Math.sin(angle), cos=Math.cos(angle);
        return (lat,lon,out)->{
            double east=(lon-6.7)*COS*100000, north=(lat-51.5)*100000;
            out[0]=(float)(450+east*cos-north*sin);
            out[1]=(float)(550-(east*sin+north*cos)*Math.cos(Math.toRadians(52)));
            return true;
        };
    }

    @Test public void tiltedModelsAndHistoricalEvidence() throws Exception {
        put(App.class,"started",true);
        put(App.class,"app",RuntimeEnvironment.getApplication());
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout host=new FrameLayout(a);
        a.setContentView(host);
        host.layout(0,0,900,1000);
        NavPins.Area area=new NavPins.Area(0,0,900,1000);
        put(NavPins.class,"host",new WeakReference<>(host));
        put(NavPins.class,"area",area);
        put(NavPins.class,"hostShown",true);
        put(NavPins.class,"lastModels",true);
        put(NavPins.class,"density",2f);
        put(NavPins.class,"drawing",true);
        put(Gps.class,"resumed",1);
        put(Gps.class,"navigating",true);
        BlitzerDe.ON=BlitzerDe.MAP=BlitzerDe.NAV_PINS=NavPins.MODELS=true;
        put(BlitzerDe.class,"view",new BlitzerDe.View(51.5,6.7,17,0,0,.009,.009,SystemClock.uptimeMillis()));
        BlitzerDe.Cam camera=AppData.camera(33,51.5,6.7,1,"50","Testweg",1,false);
        BlitzerDe.Cam hidden=AppData.camera(34,51.50001,6.7,4,"","Testweg",1,false);
        BlitzerDe.Cam trailer=AppData.camera(35,51.4968,6.7+.0027/COS,1,"80","Testweg",1,false);
        BlitzerDe.Cam fixed=AppData.camera(36,51.5028,6.7-.0025/COS,1,"30","Testweg",1,true);
        put(NavPins.class,"candidates",Arrays.asList(model(hidden,Icons.POLICE,3,180),
                model(camera,Icons.CAMERA_MOBILE,4,0),model(fixed,Icons.CAMERA_FIXED,3,315),
                model(trailer,Icons.TRAILER,3,45)));
        long now=System.currentTimeMillis();
        int day=RadarModel.day(now),slot=RadarModel.slot(now);
        RadarFeed.Point clock=new RadarFeed.Point(51.505,6.7+.0017/COS,0,18,45,2,25,
                day,slot,11,0x55555L,(1L<<60)-1,true);
        RadarFeed.Point covered=new RadarFeed.Point(51.5,6.7,0,18,45,2,25,
                day,slot,11,0x55555L,(1L<<60)-1,true);
        List<RadarFeed.Point> hints=Arrays.asList(covered,clock);
        put(Messradar.class,"enabled",true);
        put(Messradar.class,"nav",true);
        put(Messradar.class,"validFrom",now-10000);
        put(Messradar.class,"validUntil",now+3600000);
        put(Messradar.class,"dots",hints);
        Messradar.numbers=true;
        put(NavPins.class,"radarRevision",Messradar.revision());
        put(NavPins.class,"forecasts",hints);
        assertTrue(Messradar.wanted());
        NavigationModels renderer=(NavigationModels)get(NavPins.class,"models");
        Drawable layer=(Drawable)get(NavPins.class,"LAYER");
        layer.setBounds(new Rect(0,0,900,1000));
        int[] origin=new int[2];
        host.getLocationInWindow(origin);
        Bitmap previous=null;
        for(int angle:new int[]{0,90,180}) {
            NavPins.Projection proj=tilted(angle);
            assertEquals(1,NavPins.projectFrame(true,false,false,area,900,1000,proj));
            ((ExecutorService)value(renderer,"renderThread")).submit(()->{}).get(25,TimeUnit.SECONDS);
            assertTrue("new viewpoints rendered off the UI thread",renderer.pending);
            assertEquals(1,NavPins.projectFrame(true,false,false,area,900,1000,proj));
            assertEquals("overlap removed",3,renderer.count);
            assertEquals(52,value(renderer,"tilt"));
            assertEquals(0,Roads.turn(angle,(double)value(renderer,"bearing")),.2);
            Bitmap pixels=Bitmap.createBitmap(900,1000,Bitmap.Config.ARGB_8888);
            layer.draw(new Canvas(pixels));
            assertTrue("rendered layer",painted(pixels)>550);
            assertSame(camera,NavPins.pinAt(origin[0]+450,origin[1]+529));
            float[] out=new float[2];
            proj.screen(trailer.lat,trailer.lng,out);
            assertSame(trailer,NavPins.pinAt(origin[0]+out[0],origin[1]+out[1]-20));
            if(angle==0) {
                assertEquals("forecast below a live pin excluded",1,Messradar.visible);
                assertSame(clock,NavPins.pinAt(origin[0]+620,origin[1]+242));
                assertSame("label opens the same history",clock,NavPins.pinAt(origin[0]+510,origin[1]+242));
                android.graphics.Bitmap clean=Bitmap.createBitmap(900,1000,Bitmap.Config.ARGB_8888);
                put(Messradar.class,"validUntil",now-1);
                layer.draw(new Canvas(clean));
                assertNull(NavPins.pinAt(origin[0]+620,origin[1]+242));
                assertTrue("expired marker removed without a camera move",painted(clean)<painted(pixels));
                put(Messradar.class,"validUntil",now+3600000);
            }
            Bitmap centre=Bitmap.createBitmap(pixels,390,470,120,128);
            if(previous!=null) assertFalse("model turns with the map",previous.sameAs(centre));
            previous=centre;
            try(FileOutputStream file=new FileOutputStream(new File(System.getProperty("output"),"navigation-"+angle+".png"))) {
                assertTrue(pixels.compress(Bitmap.CompressFormat.PNG,100,file));
            }
        }
        // Native labels reserve room on the ordinary, unrotated map even
        // though this layer intentionally paints no duplicate live pins.
        put(Gps.class,"navigating",false);
        put(Messradar.class,"map",true);
        put(NavPins.class,"drawing",false);
        put(NavPins.class,"lastModels",false);
        put(NavPins.class,"nativeLabels",Arrays.asList(camera));
        assertEquals(1,NavPins.projectFrame(false,false,true,area,900,1000,tilted(0)));
        assertEquals(1,Messradar.visible);
        assertNull(NavPins.pinAt(origin[0]+450,origin[1]+550));
        assertSame(clock,NavPins.pinAt(origin[0]+620,origin[1]+242));
        assertTrue(Messradar.displayed(clock));
        put(Messradar.class,"dots",Arrays.asList(covered));
        assertFalse(Messradar.displayed(clock));
        renderer.clear();
        a.finish();
    }

    @Test @SuppressWarnings("unchecked")
    public void panReachesMapsBeforeWorkerFinishes() throws Exception {
        put(App.class,"started",true);
        put(App.class,"app",RuntimeEnvironment.getApplication());
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        Class<?> callback=android.view.Window.Callback.class;
        List<Integer> events=new java.util.ArrayList<>();
        Object target=java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{callback},
                (proxy,method,args)->{
                    if ("dispatchTouchEvent".equals(method.getName())) {
                        events.add(((android.view.MotionEvent)args[0]).getActionMasked());
                        return true;
                    }
                    throw new AssertionError(method.getName());
                });
        Constructor<?> ctor=PinTaps.class.getDeclaredConstructor(Activity.class,callback);
        ctor.setAccessible(true);
        Object taps=ctor.newInstance(a,target);
        java.lang.reflect.Method touch=PinTaps.class.getDeclaredMethod("touch",android.view.MotionEvent.class);
        touch.setAccessible(true);
        Field checking=PinTaps.class.getDeclaredField("checking");
        checking.setAccessible(true);
        List<android.view.MotionEvent> kept=(List<android.view.MotionEvent>)value(taps,"kept");
        for (int action:new int[]{android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_CANCEL,
                android.view.MotionEvent.ACTION_POINTER_DOWN}) {
            events.clear();
            checking.setBoolean(taps,true);
            kept.add(android.view.MotionEvent.obtain(0,0,android.view.MotionEvent.ACTION_DOWN,0,0,0));
            android.view.MotionEvent move=android.view.MotionEvent.obtain(0,1,action,200,0,0);
            assertEquals(Boolean.TRUE,touch.invoke(taps,move));
            assertEquals(Arrays.asList(0,action),events);
            assertTrue(kept.isEmpty());
            assertFalse(checking.getBoolean(taps));
            assertNull(touch.invoke(taps,move));
            assertEquals(2,events.size());
            move.recycle();
        }
        a.finish();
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
        // A rapid pan leaves the earlier centre's candidate at the front for one refresh.
        Object far=candidate.newInstance(52.5,6.7,"50",0xfffa7847,4,row,Icons.CAMERA_MOBILE,0xfffa7847,50);
        put(NavPins.class,"candidates",Arrays.asList(far,point));
        put(NavPins.class,"hostShown",true);
        NavPins.Area area=new NavPins.Area(0,0,500,700);
        put(NavPins.class,"area",area);
        NavPins.Projection flat=(lat,lon,out)->{
            out[0]=(float)(124+(lon-6.7)*50_000);
            out[1]=(float)(175-(lat-51.5)*50_000);
            return true;
        };
        assertEquals(1,NavPins.projectFrame(true,false,true,area,350,250,flat));
        assertEquals(0,NavPins.projectFrame(true,false,false,area,350,250,flat));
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
        NavPins.Area moved=new NavPins.Area(0,100,500,700);
        put(NavPins.class,"area",moved);
        bitmap.eraseColor(0);
        layer.draw(canvas);
        assertEquals("hide old positions as soon as the surface moves",0,painted(bitmap));
        assertNull(NavPins.pinAt(origin[0]+248,origin[1]+312));
        assertEquals(1,NavPins.projectFrame(true,false,false,moved,350,250,flat));
        assertSame(row,NavPins.pinAt(origin[0]+248,origin[1]+412));
        assertNull(NavPins.pinAt(origin[0]+248,origin[1]+312));
        put(NavPins.class,"okAt",now-500);
        bitmap.eraseColor(0);
        layer.draw(canvas);
        assertEquals("no detached overlay while waiting on Maps",0,painted(bitmap));
        assertNull(NavPins.pinAt(origin[0]+248,origin[1]+412));
        assertEquals(1,NavPins.projectFrame(true,false,true,moved,350,250,flat));
        put(BlitzerDe.class,"labelled",1);
        bitmap.eraseColor(0);
        layer.draw(canvas);
        assertEquals("no second icon",0,painted(bitmap));
        assertNull(NavPins.pinAt(origin[0]+248,origin[1]+412));
        a.finish();
    }
}
