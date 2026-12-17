package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.location.Location;
import android.location.LocationManager;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static io.github.tro123n.blitzer.ServiceTest.put;
import static org.junit.Assert.*;

/** Exercise the production card and history sheet with a fictional route and historical evidence.
 * No map projection, map network request, geocoder, location service or camera feed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,qualifiers="de-rDE-w412dp-h892dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ForecastTest {
    private Location fix;
    private BlitzerDe.Route north;
    private RadarFeed.Point point;
    private RadarRoute.Track track;

    @Before public void setup() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        put(App.class,"started",true);
        put(App.class,"app",app);
        put(Gps.class,"resumed",1);
        put(Gps.class,"navigating",true);
        BlitzerDe.ON=BlitzerDe.ALERT=BlitzerDe.CHIP=BlitzerDe.CARD=true;
        BlitzerDe.MAP=BlitzerDe.CARD_MINI=BlitzerDe.CARD_QUIET=false;
        north=BlitzerDe.lineRoute(new double[]{51.5,6.7,51.505,6.7,51.52,6.7});
        BlitzerDe.ROUTES=Collections.singletonList(north);
        put(BlitzerDe.class,"routeAt",System.currentTimeMillis());
        put(BlitzerWarn.class,"current",north);
        put(BlitzerWarn.class,"progressOn",north);
        put(BlitzerWarn.class,"progress",100d);
        fix=new Location(LocationManager.GPS_PROVIDER);
        fix.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        fix.setLatitude(51.5+100.0/110540);
        fix.setLongitude(6.7);
        fix.setAccuracy(8);
        fix.setBearing(0);
        fix.setSpeed(16);
        put(Gps.class,"last",fix);
        long reports=0;
        for(int i=1;i<60;i+=6) reports|=1L<<i;
        point=new RadarFeed.Point(51.5+650.0/110540,6.7,0,18,45,2,25,
                (int)LocalDate.of(2026,6,1).toEpochDay(),2,11,reports,0x0ff7ff7bfefeff75L,true);
        put(Messradar.class,"enabled",true);
        put(Messradar.class,"nav",true);
        put(Messradar.class,"direction",true);
        put(Messradar.class,"min",1);
        put(Messradar.class,"validFrom",System.currentTimeMillis()-10000);
        put(Messradar.class,"validUntil",System.currentTimeMillis()+3600000);
        put(Messradar.class,"dots",Collections.singletonList(point));
        RadarFeed.Batch summary=new RadarFeed.Batch(System.currentTimeMillis(),true);
        summary.sampledAt=summary.at-5*3600_000L;
        summary.sites=86;
        summary.verification=new RadarModel.Verification(point.day);
        summary.verification.checked[5]=400;
        summary.verification.found[5]=101;
        summary.verification.dates[5]=69;
        put(Messradar.class,"shared",summary);
        put(Messradar.class,"download",true);
        Messradar.numbers=true;
        track=new RadarRoute.Track(north,100);
    }

    private static void follow(RadarRoute.Track track) throws Exception {
        Messradar.follow(track);
        Field field=Messradar.class.getDeclaredField("WORK");
        field.setAccessible(true);
        ((ExecutorService)field.get(null)).submit(()->{}).get(5,TimeUnit.SECONDS);
    }

    private static Object lastCamera() throws Exception {
        Field last=BlitzerWarn.class.getDeclaredField("lastCam");
        last.setAccessible(true);
        return last.get(null);
    }

    /** Exercise the entire decision, including the straight-ahead fallback after route selection. */
    @Test @SuppressWarnings("unchecked")
    public void liveWarningFollowsChosenTurn() throws Exception {
        boolean oldApp=BlitzerDe.APP, oldBadge=BlitzerDe.BADGE;
        int oldWarn=BlitzerDe.WARN;
        long oldMute=BlitzerDe.MUTED_UNTIL;
        BlitzerDe.Cam row=new BlitzerDe.Cam(87,51.5034,6.7,"1",50,
                0,true,"Testweg",BlitzerDe.G_MOBILE,"");
        Field tiles=BlitzerDe.class.getDeclaredField("TILES");
        tiles.setAccessible(true);
        java.util.Map<Long,java.util.List<BlitzerDe.Cam>> data=
                (java.util.Map<Long,java.util.List<BlitzerDe.Cam>>)tiles.get(null);
        try {
            BlitzerDe.APP=false;
            BlitzerDe.WARN=3;
            BlitzerDe.MUTED_UNTIL=System.currentTimeMillis()+60000;
            BlitzerDe.BADGE=true;
            data.put(BlitzerDe.tile(row.lat,row.lng),Collections.singletonList(row));
            BlitzerDe.Route turn=BlitzerDe.lineRoute(new double[]{51.5,6.7,51.502,6.7,51.502,6.712});
            BlitzerDe.Route straight=BlitzerDe.lineRoute(new double[]{51.5,6.7,51.51,6.7});
            assertFalse(turn.cams.containsKey(row.id));
            assertTrue(straight.cams.containsKey(row.id));
            assertTrue(BlitzerDe.carded(row));
            BlitzerDe.ROUTES=Collections.singletonList(turn);
            BlitzerWarn.gps(fix);
            assertSame(turn,BlitzerWarn.currentRoute());
            assertNull("straight ahead is beyond the turn",lastCamera());
            BlitzerDe.ROUTES=java.util.Arrays.asList(turn,straight);
            BlitzerWarn.gps(fix);
            assertNull("the report belongs to only one possible branch",lastCamera());
            BlitzerDe.ROUTES=Collections.singletonList(straight);
            BlitzerWarn.gps(fix);
            assertSame("current route ahead",row,lastCamera());
            BlitzerDe.ROUTES=Collections.singletonList(turn);
            BlitzerWarn.gps(fix);
            assertNull("an actual reroute drops a warning without waiting for GPS wobble grace",lastCamera());
            BlitzerWarn.lostFix();
            BlitzerDe.ROUTES=Collections.emptyList();
            BlitzerWarn.gps(fix);
            assertSame("without a route, the heading still works",row,lastCamera());
        } finally {
            data.remove(BlitzerDe.tile(row.lat,row.lng));
            BlitzerDe.APP=oldApp;
            BlitzerDe.BADGE=oldBadge;
            BlitzerDe.WARN=oldWarn;
            BlitzerDe.MUTED_UNTIL=oldMute;
            BlitzerWarn.lostFix();
            follow(null);
        }
    }

    @Test public void navigationWithoutMapPins() throws Exception {
        String state=Messradar.source();
        assertTrue(state,state.contains("86") && state.contains("vier Stunden"));
        assertTrue(Messradar.verification(point).allows(25));
        assertFalse(Messradar.wanted());
        assertTrue(Messradar.cardRequested());
        follow(track);
        RadarRoute.Hint hint=Messradar.ahead();
        assertNotNull(hint);
        assertEquals(550,Messradar.distance(hint),1);
        fix.setAccuracy(60);
        assertNull("position too rough",Messradar.ahead());
        fix.setAccuracy(8);
        fix.setBearing(180);
        follow(track);
        assertNull("driving in reverse",Messradar.ahead());
        fix.setBearing(0);
        follow(track);
        assertNotNull(Messradar.ahead());
        BlitzerDe.ROUTES=Collections.emptyList();
        assertNull("route ended before repaint",Messradar.ahead());
        BlitzerDe.ROUTES=Collections.singletonList(north);
        follow(null);
        assertNull("GPS lost",Messradar.ahead());
        put(Gps.class,"last",null);
        assertEquals(BlitzerDe.FRESH_GPS,BlitzerDe.cardFreshness(false,true)[0]);
        assertFalse(BlitzerDe.green(BlitzerDe.cardFreshness(false,true),System.currentTimeMillis()));
        put(Gps.class,"last",fix);
        assertNotEquals(BlitzerDe.FRESH_GPS,BlitzerDe.cardFreshness(false,true)[0]);
        put(Messradar.class,"nav",false);
        follow(track);
        assertNull("opt out",Messradar.ahead());
        put(Messradar.class,"nav",true);
        put(Messradar.class,"validUntil",System.currentTimeMillis()-1);
        follow(track);
        assertNull("expired time window",Messradar.ahead());
    }

    private static void png(View view,int width,String file) throws Exception {
        view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        int height=view.getMeasuredHeight();
        assertTrue("non-empty "+file,height>80);
        view.layout(0,0,width,height);
        Bitmap pixels=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(pixels));
        try(FileOutputStream s = new FileOutputStream(new File(System.getProperty("output"),file+".png"))) {
            assertTrue(pixels.compress(Bitmap.CompressFormat.PNG,100,s));
        }
    }

    private static void render(BlitzerBanner.CardView card) throws Exception {
        Method draw=BlitzerBanner.class.getDeclaredMethod("renderNow");
        draw.setAccessible(true);
        draw.invoke(null);
        Method line=BlitzerBanner.class.getDeclaredMethod("line",BlitzerBanner.CardView.class);
        line.setAccessible(true);
        line.invoke(null,card);
    }

    private static void waitMs(long ms) {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(java.time.Duration.ofMillis(ms));
    }

    private void update(BlitzerBanner.CardView card, float mps) throws Exception {
        fix.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        fix.setSpeed(mps);
        BlitzerBanner.show(101,"",Icons.CAMERA_MOBILE,"Mobiler Blitzer","Teststraße","44 km/h",
                false,210,0xfffa7847,true);
        render(card);
    }

    @Test public void estimateBoundToOneSample() throws Exception {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        BlitzerBanner.CardView card=new BlitzerBanner.CardView(a,1f);
        a.setContentView(card);
        put(BlitzerBanner.class,"host",new WeakReference<>(a));
        put(BlitzerBanner.class,"box",new WeakReference<>(card));
        android.animation.ValueAnimator.setDurationScale(1f);
        try {
            update(card,20);
            waitMs(1000);
            assertFalse(card.distance.getText().toString().contains("≈"));
            update(card,20); // exactly the same distance, newer fix
            waitMs(1250);
            assertFalse("a second sample cancels pending extrapolation",card.distance.getText().toString().contains("≈"));
            waitMs(1460);
            String estimated=card.distance.getText().toString();
            assertTrue(estimated,estimated.contains("≈") && estimated.contains("190"));
            render(card);
            assertEquals("a layout pass preserves the estimate",estimated,card.distance.getText().toString());
            waitMs(5000);
            String held=card.distance.getText().toString();
            assertTrue(held,held.contains("≈") && held.contains("120"));
            render(card);
            waitMs(2700);
            assertEquals("no second countdown on a stale sample",held,card.distance.getText().toString());
            update(card,0);
            String actual=card.distance.getText().toString();
            assertTrue(actual,actual.contains("210") && !actual.contains("≈"));
            waitMs(2500);
            assertEquals("stationary",actual,card.distance.getText().toString());
            fix.setSpeedAccuracyMetersPerSecond(12);
            update(card,30);
            waitMs(2700);
            assertEquals("uncertain speed",actual,card.distance.getText().toString());
            fix.setSpeedAccuracyMetersPerSecond(1);
            android.animation.ValueAnimator.setDurationScale(0);
            update(card,30);
            waitMs(2700);
            assertEquals("reduced motion",actual,card.distance.getText().toString());
        } finally {
            android.animation.ValueAnimator.setDurationScale(1f);
            BlitzerBanner.hide();
            put(BlitzerBanner.class,"box",new WeakReference<>(null));
            put(BlitzerBanner.class,"host",new WeakReference<>(null));
            a.finish();
        }
    }

    @Test public void syntheticCardAndCalendar() throws Exception {
        follow(track);
        assertNotNull(Messradar.ahead());
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(a);
        a.setContentView(root);
        put(BlitzerBanner.class,"host",new WeakReference<>(a));
        for(boolean dark:new boolean[]{false,true}) {
            android.animation.ValueAnimator.setDurationScale(dark?0:1f);
            String name=dark?"dark":"light";
            BlitzerDe.CARD_LOOK=dark?1:2;
            BlitzerBanner.CardView card=new BlitzerBanner.CardView(a,1f);
            root.addView(card,new FrameLayout.LayoutParams(630,-2));
            put(BlitzerBanner.class,"box",new WeakReference<>(card));
            render(card);
            String text=card.main.getText().toString().replace('\u00a0',' ');
            assertTrue(text,text.contains("Messradar") && text.contains("25 %") && text.contains("10/60"));
            png(card,630,"radar-card-"+name);
            assertEquals("compact distance and evidence",2,card.main.getLineCount());
            Messradar.numbers=false;
            render(card);
            assertFalse(card.main.getText().toString().contains("%"));
            Messradar.numbers=true;
            Look.Palette pal=Look.of(dark);
            LinearLayout body=RadarDetails.content(a,pal,point,()->{});
            body.setBackgroundColor(pal.card);
            png(body,1080,"radar-history-"+name);
            assertTrue(((TextView)body.getChildAt(1)).getText().toString().contains("25 %"));
            BlitzerBanner.show(101,"",Icons.CAMERA_MOBILE,"Mobiler Blitzer","Teststraße","44 km/h",
                    false,210,0xfffa7847,true);
            render(card);
            assertFalse("a live warning takes priority",card.main.getText().toString().contains("Messradar"));
            if(!dark) org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(java.time.Duration.ofMillis(750));
            png(card,735,"live-card-"+name);
            assertTrue("warning visible",card.alert.getHeight()>80 && card.alert.getAlpha()>.95f);
            assertTrue("distance visible",card.distance.getText().toString().contains("210"));
            BlitzerBanner.hide();
            root.removeView(card);
        }
        android.animation.ValueAnimator.setDurationScale(1f);
        follow(null);
        put(BlitzerBanner.class,"box",new WeakReference<>(null));
        put(BlitzerBanner.class,"host",new WeakReference<>(null));
        a.finish();
    }
}
