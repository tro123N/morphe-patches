package io.github.tro123n.blitzer;

import android.app.Application;
import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.location.LocationManager;
import android.os.Looper;
import android.os.PowerManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.lang.reflect.Field;
import java.time.Duration;

import static android.Manifest.permission.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Android lifecycle with the real service class. No live location or network responses. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,qualifiers="de-rDE-w412dp-h892dp-xxhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class ServiceTest {
    private Application app;

    static void put(Class<?> type, String field, Object value) throws Exception {
        Field f = type.getDeclaredField(field);
        f.setAccessible(true);
        f.set(null,value);
    }

    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication();
        put(App.class, "started", true);
        put(App.class, "app", app);
        put(Gps.class, "resumed", 1);
        put(Gps.class, "displayOff", false);
        put(Gps.class, "navigating", false);
        shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, POST_NOTIFICATIONS);
        BlitzerDe.ON = BlitzerDe.ALERT = BlitzerDe.BACKGROUND = true;
        BlitzerDe.POCKET = BlitzerDe.SERVICE = BlitzerDe.FOLLOW = false;
        BlitzerService.stopped = false;
    }

    @Test public void visibleStartLockMuteAndEnd() throws Exception {
        Pocket.mapsInFront(app);
        assertNull(shadowOf(app).getNextStartedService());
        put(Gps.class, "navigating", true);
        Pocket.navigationChanged();
        Pocket.navigationChanged();
        Intent start = shadowOf(app).getNextStartedService();
        assertNotNull(start);
        assertEquals(BlitzerService.class.getName(), start.getComponent().getClassName());
        assertNull("only one start while pending", shadowOf(app).getNextStartedService());
        BlitzerService service = Robolectric.buildService(BlitzerService.class).create().get();
        assertEquals(Service.START_NOT_STICKY,service.onStartCommand(start,0,1));
        assertTrue(BlitzerService.running);
        Notification n = shadowOf(service).getLastForegroundNotification();
        assertNotNull(n);
        assertEquals(BlitzerVoice.CHANNEL_BACKGROUND,n.getChannelId());
        assertEquals(2,n.actions.length);
        assertTrue(Gps.visible());
        Gps.screen(false);
        assertFalse("screen off stops visible-map work",Gps.visible());
        assertTrue("guidance continues",Gps.foreground());
        assertTrue(BlitzerDe.canDownload());
        Gps.screen(true);
        assertTrue("screen on resumes map work",Gps.visible());
        put(Gps.class,"resumed",0);
        shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(false);
        assertTrue("guidance with display off", BackgroundMode.allowWarnings());
        long now = System.currentTimeMillis();
        service.onStartCommand(shadowOf(n.actions[0].actionIntent).getSavedIntent(),0,2);
        assertTrue("mute action",BlitzerDe.MUTED_UNTIL > now + 14 * 60_000L);
        service.onStartCommand(shadowOf(n.actions[1].actionIntent).getSavedIntent(),0,3);
        assertTrue(shadowOf(service).isStoppedBySelf());
        assertFalse(BackgroundMode.allowWarnings());
        service.onDestroy();
        assertFalse(BlitzerService.running);
        assertTrue(shadowOf(service).isForegroundStopped());
        put(Gps.class, "resumed", 1);
        BlitzerService.visibleAgain();
        Pocket.mapsInFront(app);
        assertNull("no resurrection after Stop",shadowOf(app).getNextStartedService());
    }

    @Test public void foregroundOnlyAndRevocation() throws Exception {
        put(Gps.class, "resumed", 0);
        put(Gps.class, "navigating", true);
        Pocket.navigationChanged();
        assertNull("never start the FGS from background",shadowOf(app).getNextStartedService());
        put(Gps.class, "resumed", 1);
        Gps.listen();
        LocationManager lm = app.getSystemService(LocationManager.class);
        assertFalse(shadowOf(lm).getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty());
        shadowOf(app).denyPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
        assertTrue(shadowOf(lm).getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty());
        Pocket.mapsInFront(app);
        assertNull("no FGS without precise location",shadowOf(app).getNextStartedService());
        shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION);
        Pocket.mapsInFront(app);
        Intent start = shadowOf(app).getNextStartedService();
        assertNotNull(start);
        put(Gps.class, "navigating", false);
        BlitzerService service = Robolectric.buildService(BlitzerService.class).create().get();
        service.onStartCommand(start,0,1);
        assertTrue("queued start after guidance ended",shadowOf(service).isStoppedBySelf());
        assertFalse(BlitzerService.running);
        service.onDestroy();
    }

    @Test public void mapsTaskRemovalEndsTrip() throws Exception {
        BlitzerDe.SERVICE = true;
        Pocket.mapsInFront(app);
        BlitzerService service = Robolectric.buildService(BlitzerService.class).create().get();
        service.onStartCommand(shadowOf(app).getNextStartedService(),0,1);
        assertTrue(BlitzerService.running);
        put(Gps.class, "resumed", 0);
        service.onTaskRemoved(new Intent());
        assertFalse(BackgroundMode.allowWarnings());
        assertTrue(shadowOf(service).isStoppedBySelf());
        service.onDestroy();
        assertFalse(BlitzerService.running);
        put(Gps.class, "resumed", 1);
        BlitzerService.visibleAgain();
        Pocket.mapsInFront(app);
        assertNotNull("explicit reopening restores the requested service mode", shadowOf(app).getNextStartedService());
        BlitzerService.stop(app);
    }
}
