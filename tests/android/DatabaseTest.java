package io.github.tro123n.blitzer;

import android.database.sqlite.SQLiteDatabase;
import android.location.Location;
import android.location.LocationManager;
import android.os.SystemClock;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.SQLiteMode;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

import static org.junit.Assert.*;

/** Real Android cursors and native SQLite. All fixtures are local and contain invented reports. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
public class DatabaseTest {
    private final boolean[] intact = {true};
    private File path;

    @Before public void setup() throws Exception {
        ServiceTest.put(App.class, "started", true);
        ServiceTest.put(App.class, "app", RuntimeEnvironment.getApplication());
        path = new File(RuntimeEnvironment.getApplication().getCacheDir(), "synthetic-mobile.sqlite");
    }

    private void data(String columns, String... values) {
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(path, null)) {
            db.execSQL("CREATE TABLE blitzermob (" + columns + ")");
            for (String row : values) db.execSQL("INSERT INTO blitzermob VALUES (" + row + ")");
        }
    }

    private boolean valid() throws Exception {
        Method m = AppData.class.getDeclaredMethod("isValidDb", File.class);
        m.setAccessible(true);
        return (boolean) m.invoke(null, path);
    }

    @SuppressWarnings("unchecked")
    private List<BlitzerDe.Cam> parse() throws Exception {
        Method m = AppData.class.getDeclaredMethod("parseMobile", File.class, boolean[].class);
        m.setAccessible(true);
        return (List<BlitzerDe.Cam>) m.invoke(null, path, intact);
    }

    @Test public void liveRows() throws Exception {
        data("id, lat, long, type, spd, street, count, traffic_heading, description, reported_at, confirmed_at",
                "41,51.42,6.73,1,'50 km/h','Teilst. - Testweg',4,350,'Nord',1765276982,1765276992",
                "42,51.42,6.73,20,NULL,NULL,NULL,NULL,NULL,NULL,NULL",
                "43,'51.45','6.7','4',NULL,'Ring',1,420,NULL,NULL,NULL");
        assertTrue(valid());
        List<BlitzerDe.Cam> result = parse();
        assertTrue(intact[0]);
        assertEquals(3,result.size());
        BlitzerDe.Cam trailer = result.get(0);
        assertEquals("ts",trailer.code);
        assertEquals("Testweg",trailer.where);
        assertEquals("Nord",trailer.desc);
        assertEquals(50,trailer.vmax);
        assertEquals(350,trailer.trafficHeading);
        assertEquals(4,trailer.confirmations);
        assertEquals(1765276982000L,trailer.reported);
        assertEquals(1765276992000L,trailer.confirmedAt);
        assertTrue(result.get(1).hazard());
        assertEquals(BlitzerDe.G_POLICE,result.get(2).group);
        assertEquals(-1,result.get(2).trafficHeading);
    }

    @Test public void emptyIsAuthoritative() throws Exception {
        data("id, lat, long, type");
        assertTrue(valid());
        assertTrue(parse().isEmpty());
        assertTrue(intact[0]);
    }

    @Test public void missingColumnAndTruncation() throws Exception {
        data("id, lat, long");
        assertTrue(valid());
        InvocationTargetException failure = assertThrows(InvocationTargetException.class,this::parse);
        assertTrue(failure.getCause() instanceof IOException);
        try (RandomAccessFile file = new RandomAccessFile(path,"rw")) { file.setLength(1024); }
        assertFalse(valid());
    }

    @Test public void missingOrMalformedIsNotZero() throws Exception {
        data("id, lat, long, type",
                "11,51.0,0,1", "12,51.2,NULL,1", "13,'not-a-number',6.7,1", "14,91,6.7,1",
                "15,'NaN',6.7,1", "16,51,6.7,17", "17,51,6.7,1.5", "18,51,6.7,NULL",
                "NULL,51,6.7,1", "1099511627787,51.0,0,1", "'invalid',51,6.7,1");
        List<BlitzerDe.Cam> rows = parse();
        assertFalse(intact[0]);
        assertEquals(1,rows.size());
        assertEquals(0,rows.get(0).lng,0);
        assertEquals(51,rows.get(0).lat,0);
    }

    @Test public void malformedCountsCannotConfirmAReport() throws Exception {
        data("id, lat, long, type, count",
                "1,51.1,6.7,1,'2x'","2,51.2,6.7,1,1.5","3,51.3,6.7,1,X'33'",
                "4,51.4,6.7,1,1000001","5,51.5,6.7,1,'2'","6,51.6,6.7,1,NULL");
        List<BlitzerDe.Cam> rows=parse();
        assertTrue(intact[0]);
        assertEquals(6,rows.size());
        for(BlitzerDe.Cam row:rows) {
            assertEquals(row.lat==51.5,row.confirmed);
            assertEquals(row.lat==51.5?2:0,row.confirmations);
        }
    }

    @Test public void duplicateIdentity() throws Exception {
        data("id, lat, long, type, reported, count",
                "1,51.1,6.7,1,1765276982,5","1,51.2,6.7,1,1765276992,2",
                "2,51.4,6.7,1,1765276992,2","2,51.3,6.7,1,1765276982,5",
                "3,51.5,6.7,1,NULL,1","3,51.5,6.7,1,NULL,4",
                "4,51.6,6.7,1,NULL,1","4,51.7,6.7,1,NULL,1","4,51.6,6.7,1,NULL,1");
        List<BlitzerDe.Cam> rows = parse();
        assertFalse(intact[0]);
        assertEquals(3,rows.size());
        assertEquals(51.2,rows.get(0).lat,.000001);
        assertEquals(51.4,rows.get(1).lat,.000001);
        assertEquals(4,rows.get(2).confirmations);
    }

    @Test public void androidFixQuality() {
        Location gps = new Location(LocationManager.GPS_PROVIDER);
        long now = SystemClock.elapsedRealtimeNanos() + 30_000_000_000L;
        gps.setElapsedRealtimeNanos(now - 1_000_000_000L);
        gps.setAccuracy(8);
        gps.setLatitude(51.45);
        gps.setLongitude(6.7);
        gps.setSpeed(17);
        assertTrue(FixPolicy.accept(gps, now, 0));
        assertFalse(FixPolicy.accept(gps, now, gps.getElapsedRealtimeNanos()));
        assertFalse(FixPolicy.live(gps, now + 15_000_000_000L));
        Location network = new Location(gps);
        network.setProvider(LocationManager.NETWORK_PROVIDER);
        network.setElapsedRealtimeNanos(now);
        assertFalse(FixPolicy.accept(network, now, 0));
        assertFalse(FixPolicy.rough(network, gps, now));
        assertTrue(FixPolicy.rough(network, gps, now+16_000_000_000L));
        gps.setSpeed(Float.NaN);
        assertFalse(FixPolicy.live(gps, now));
        gps.removeSpeed();
        gps.setAccuracy(110);
        assertFalse(FixPolicy.live(gps, now));
        gps.setAccuracy(5);
        gps.setLongitude(Double.NaN);
        assertFalse(FixPolicy.usable(gps, now));
    }
}
