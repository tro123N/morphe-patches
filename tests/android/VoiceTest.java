package io.github.tro123n.blitzer;

import android.app.Application;
import android.location.Location;
import android.location.LocationManager;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowTextToSpeech;

import java.time.Duration;

import static io.github.tro123n.blitzer.ServiceTest.put;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Drive the engine callback independently of the chime and model changes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class VoiceTest {
    private Application app;
    private BlitzerDe.Cam cam;

    @Before public void setup() throws Exception {
        app=RuntimeEnvironment.getApplication();
        put(App.class,"started",true);
        put(App.class,"app",app);
        // Production statics persist for the lifetime of the app, while Robolectric
        // clears its registry of engine instances between individual test methods.
        BlitzerVoice.quiet();
        java.lang.reflect.Method reset=BlitzerVoice.class.getDeclaredMethod("resetEngine");
        reset.setAccessible(true);
        reset.invoke(null);
        app.getSharedPreferences("settings_preference",0).edit().clear().commit();
        put(Gps.class,"resumed",1);
        put(Gps.class,"navigating",true);
        BlitzerService.running=true;
        BlitzerService.stopped=false;
        BlitzerDe.ON=BlitzerDe.ALERT=BlitzerDe.VOICE=BlitzerDe.BACKGROUND=true;
        BlitzerDe.MUTED_UNTIL=0;
        BlitzerDe.APP=false;
        BlitzerDe.SPEEDING=0;
        BlitzerDe.WARN_KINDS=BlitzerDe.CARD_KINDS=BlitzerDe.SHOW_ALL;
        Gps.notices=true;
        cam=new BlitzerDe.Cam(333,51.25,6.7,"1",50,0,true,"",BlitzerDe.G_MOBILE,"");
        put(BlitzerWarn.class,"lastCam",cam);
        put(BlitzerWarn.class,"alertFor",cam.id);
        fix();
        assertFalse(Mute.muted());
        assertTrue(BackgroundMode.allowWarnings());
        assertTrue(BlitzerWarn.audible(cam));
    }

    private void fix() throws Exception {
        Location gps=new Location(LocationManager.GPS_PROVIDER);
        gps.setAccuracy(8);
        gps.setLatitude(51.25);
        gps.setLongitude(6.7);
        gps.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        put(Gps.class,"last",gps);
    }

    private static ShadowTextToSpeech latest() {
        TextToSpeech t=ShadowTextToSpeech.getLastTextToSpeechInstance();
        assertNotNull(t);
        return shadowOf(t);
    }

    private static void initialized(ShadowTextToSpeech engine) {
        engine.getOnInitListener().onInit(TextToSpeech.SUCCESS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void withdrawalMuteAndExpiredCueDuringStartup() throws Exception {
        BlitzerVoice.warning(cam,"withdrawn",0);
        ShadowTextToSpeech engine=latest();
        put(BlitzerWarn.class,"alertFor",Long.MIN_VALUE);
        initialized(engine);
        assertNull(engine.getLastSpokenText());
        put(BlitzerWarn.class,"alertFor",cam.id);
        BlitzerVoice.warning(cam,"withheld",560);
        BlitzerDe.MUTED_UNTIL=System.currentTimeMillis()+900000;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
        assertNull(engine.getLastSpokenText());
        BlitzerDe.MUTED_UNTIL=0;
        BlitzerVoice.warning(cam,"withheld",560);
        BlitzerDe.VOICE=false;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
        assertNull(engine.getLastSpokenText());
        BlitzerDe.VOICE=true;
        BlitzerVoice.warning(cam,"withheld",560);
        BlitzerDe.SPEEDING=1;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
        assertNull(engine.getLastSpokenText());
        BlitzerDe.SPEEDING=0;
        BlitzerVoice.warning(cam,"current",560);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
        assertEquals("current",engine.getLastSpokenText());
        assertEquals(1,engine.getSpokenTextList().size());
    }

    @Test public void staleFixOrSlowEngineCannotSpeakAnObsoleteDistance() throws Exception {
        BlitzerVoice.warning(cam,"old",0);
        ShadowTextToSpeech engine=latest();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5100));
        initialized(engine);
        assertNull(engine.getLastSpokenText());
        BlitzerVoice.warning(cam,"lost",560);
        put(Gps.class,"last",null);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
        assertNull(engine.getLastSpokenText());
        fix();
        BlitzerVoice.warning(cam,"off",560);
        app.getSharedPreferences("settings_preference",0).edit().putBoolean("binary_mute_level",true).commit();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
        assertNull(engine.getLastSpokenText());
    }

    @Test public void unavailableEngineExpiresAndItsLateCallbackCannotTakeOver() {
        BlitzerVoice.warning(cam,"stuck",0);
        ShadowTextToSpeech first=latest();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8100));
        assertTrue(first.isShutdown());
        BlitzerVoice.warning(cam,"retry",0);
        ShadowTextToSpeech next=latest();
        assertNotSame(first,next);
        initialized(first);
        assertNull(next.getLastSpokenText());
        initialized(next);
        assertEquals("retry",next.getLastSpokenText());
    }

    @Test public void gpsNoticesNeverInterruptRealWarningsOrAnnounceRestoredSignalAsLost() throws Exception {
        BlitzerVoice.warning(cam,"priority",0);
        BlitzerVoice.position(false);
        ShadowTextToSpeech engine=latest();
        initialized(engine);
        assertEquals("priority",engine.getLastSpokenText());
        BlitzerVoice.quiet();
        put(BlitzerWarn.class,"alertFor",Long.MIN_VALUE);
        BlitzerVoice.position(false);
        assertEquals(1,engine.getSpokenTextList().size());
        put(Gps.class,"last",null);
        BlitzerVoice.position(false);
        assertEquals(2,engine.getSpokenTextList().size());
        BlitzerVoice.quiet();
        fix();
        Gps.notices=false;
        BlitzerVoice.position(true);
        assertEquals(2,engine.getSpokenTextList().size());
        Gps.notices=true;
        BlitzerVoice.position(true);
        assertEquals(3,engine.getSpokenTextList().size());
        BlitzerVoice.quiet();
        BlitzerService.stopped=true;
        put(Gps.class,"last",null);
        BlitzerVoice.position(false);
        assertEquals(3,engine.getSpokenTextList().size());
    }
}
