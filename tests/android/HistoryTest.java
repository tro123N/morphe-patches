package io.github.tro123n.blitzer;

import android.app.AlertDialog;
import android.app.Application;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.*;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Collections;
import java.util.concurrent.*;
import java.util.zip.GZIPInputStream;

import static io.github.tro123n.blitzer.ServiceTest.put;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** No external storage, no network. Use a provider registered for one document. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,qualifiers="de-rDE-w412dp-h892dp-xxhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class HistoryTest {
    private final Uri file=Uri.parse("content://history.test/saved-file");
    private ContentResolver resolver;
    private RadarModel model;
    private final LocalDate today=LocalDate.now(RadarModel.ZONE);

    @Before public void setup() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        put(App.class,"started",true);
        put(App.class,"app",app);
        resolver=app.getContentResolver();
        model=new RadarModel();
        for(int i=12;i>=0;i--) {
            long at=today.minusDays(i).atTime(12,0).atZone(RadarModel.ZONE).toInstant().toEpochMilli();
            RadarModel.Hit hit=new RadarModel.Hit(51.45,6.75,7777777000L+i,12345678,90,true);
            model.ingest(at,51.48,6.71,Collections.singletonList(hit),true);
        }
        put(Messradar.class,"model",model);
        put(Messradar.class,"root",app.getNoBackupFilesDir());
        put(Messradar.class,"enabled",true);
        Method refresh=Messradar.class.getDeclaredMethod("refresh");
        refresh.setAccessible(true);
        refresh.invoke(null);
        assertTrue(Messradar.canSave(true));
        assertTrue(Messradar.canSave(false));
    }

    private CompletableFuture<Integer> save(Uri uri,boolean monthly) {
        CompletableFuture<Integer> result=new CompletableFuture<>();
        Messradar.export(resolver,uri,monthly,result::complete);
        return result;
    }

    @Test public void totalsOmitLocationsAndMonthlyDataMatchPublisher() throws Exception {
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        shadowOf(resolver).registerOutputStream(file,data);
        assertEquals(12,(int)save(file,false).get(10,TimeUnit.SECONDS));
        String daily=data.toString("UTF-8");
        assertTrue(daily.contains(today.minusDays(12)+",1,1,0,,\n"));
        assertFalse(daily.contains(today+","));
        assertFalse(daily.contains("51.45") || daily.contains("6.75") || daily.contains("7777777"));
        data.reset();
        assertEquals(1,(int)save(file,true).get(10,TimeUnit.SECONDS));
        ByteArrayOutputStream published=new ByteArrayOutputStream();
        RadarHistory.publish(model,(int)today.toEpochDay(),published);
        assertArrayEquals(published.toByteArray(),data.toByteArray());
        String table=new String(new GZIPInputStream(new ByteArrayInputStream(data.toByteArray())).readAllBytes(),
                StandardCharsets.UTF_8);
        assertTrue(table.contains("51.45000,6.75000,90,"));
        assertTrue(table.contains(today.minusDays(1).toString()));
        assertFalse(table.contains(today.toString()));
        assertFalse(table.contains("51.48") || table.contains("6.71") || table.contains("7777777") || table.contains("12345678"));
    }

    @Test public void ignoresFilePathsAndSurvivesRevokedGrant() throws Exception {
        assertEquals(-1,(int)save(Uri.parse("file:///data/not-a-document"),true).get());
        shadowOf(resolver).registerOutputStreamSupplier(file,()->{throw new SecurityException();});
        assertEquals(-1,(int)save(file,true).get(10,TimeUnit.SECONDS));
        shadowOf(resolver).registerOutputStream(file,new ByteArrayOutputStream());
        assertEquals(1,(int)save(file,true).get(10,TimeUnit.SECONDS));
        put(Messradar.class,"enabled",false);
        assertEquals(-1,(int)save(file,true).get());
    }

    @Test public void slowProviderCannotRaceWithResetOrOpenTwice() throws Exception {
        CountDownLatch opened=new CountDownLatch(1),proceed=new CountDownLatch(1);
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        shadowOf(resolver).registerOutputStreamSupplier(file,()->{
            assertNotSame(Looper.getMainLooper().getThread(),Thread.currentThread());
            opened.countDown();
            try {assertTrue(proceed.await(10,TimeUnit.SECONDS));}
            catch(InterruptedException e){throw new AssertionError(e);}
            return data;
        });
        CompletableFuture<Integer> first=save(file,true);
        assertTrue(opened.await(10,TimeUnit.SECONDS));
        assertEquals(-1,(int)save(file,false).get());
        Messradar.clear();
        proceed.countDown();
        assertEquals(-1,(int)first.get(10,TimeUnit.SECONDS));
        assertEquals(0,data.size());
    }

    @Test public void pickerRequiresExplicitConsentForMonthlyRecords() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        Intent settings=new Intent(app,BlitzerSettings.class).putExtra(BlitzerSettings.EXTRA_PAGE,BlitzerSettings.PAGE_RADAR);
        BlitzerSettings page=Robolectric.buildActivity(BlitzerSettings.class,settings).create().get();
        Method action=BlitzerSettings.class.getDeclaredMethod("saveHistory",boolean.class);
        action.setAccessible(true);
        action.invoke(page,false);
        Intent plain=shadowOf(page).getNextStartedActivityForResult().intent;
        assertEquals(Intent.ACTION_CREATE_DOCUMENT,plain.getAction());
        assertEquals("text/csv",plain.getType());
        action.invoke(page,true);
        assertNull(shadowOf(page).getNextStartedActivityForResult());
        AlertDialog confirm=ShadowAlertDialog.getLatestAlertDialog();
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        Intent gzip=shadowOf(page).getNextStartedActivityForResult().intent;
        assertEquals("application/gzip",gzip.getType());
        assertTrue(gzip.getStringExtra(Intent.EXTRA_TITLE).endsWith(".csv.gz"));
    }
}
