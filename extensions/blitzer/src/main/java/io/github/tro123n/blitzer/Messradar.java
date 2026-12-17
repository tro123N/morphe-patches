package io.github.tro123n.blitzer;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static io.github.tro123n.blitzer.BlitzerDe.t;

/** Read-only map overlay. No forecast is inserted into the live camera list or the warning queue. */
final class Messradar {
    private Messradar() {}
    static final String ENABLE="mr_enabled", MAP="mr_map", NAV="mr_nav", NUMBERS="mr_numbers",
            SHARE="mr_download", LEVEL="mr_level", DIRECTION="mr_direction";
    private static final String BASE="https://raw.githubusercontent.com/tro123N/morphe-patches/messradar-data/";
    static final String HISTORY=BASE+"history.csv.gz", DAYS=BASE+"days.csv";
    static boolean hasMonthlyFile() {
        RadarFeed.Batch b=shared;
        return download && b!=null && b.evidence;
    }
    private static final int CAP=4*1024*1024, LOCAL_SITES=4096;
    private static final ScheduledExecutorService WORK=Executors.newSingleThreadScheduledExecutor(r->{
        Thread th=new Thread(r,"messradar");th.setDaemon(true);return th;
    });
    private static final ExecutorService NET=Executors.newSingleThreadExecutor(r->{
        Thread th=new Thread(r,"messradar-feed");th.setDaemon(true);return th;
    });
    private static final AtomicInteger pending=new AtomicInteger(), dropped=new AtomicInteger();
    private static final AtomicBoolean fetching=new AtomicBoolean();
    private static volatile boolean enabled,map,nav,download,direction;
    static volatile boolean numbers;
    private static volatile int min,epoch;
    private static volatile File root;
    private static volatile long nextPoll, nextRefresh, currentBucket, validFrom, validUntil;
    private static volatile int pollDay=-1, fetchFailures;
    private static volatile List<RadarFeed.Point> dots=Collections.emptyList();
    private static volatile RadarFeed.Batch shared;
    private static volatile RadarModel.Verification localChecks;
    private static volatile long pausedUntil;
    private static volatile RadarRoute.Hint next;
    private static volatile RadarRoute.Track track;
    private static final AtomicBoolean scanning=new AtomicBoolean();
    private static final AtomicInteger revision=new AtomicInteger();
    static int revision() { return revision.get(); }
    private static void invalidate() {
        track=null; next=null; dots=Collections.emptyList(); visible=suppressed=0;
        localChecks=null;exportDays=exportSites=false;
        revision.incrementAndGet();
    }
    private static RadarModel model;
    private static volatile RadarDays[] regional;
    private static volatile RadarDays local;
    private static volatile boolean exportDays,exportSites;
    private static final AtomicBoolean exporting=new AtomicBoolean();
    static boolean canSave(boolean monthly) {
        return enabled && (monthly?exportSites:exportDays);
    }

    /** The picker grants access to a single destination. Take a consistent snapshot on WORK,
     * then leave both the GPS/learner queue and the feed downloader free during document I/O.
     * Completion is on a worker and never holds an Activity. No URI or coordinates in logs. */
    static void export(android.content.ContentResolver resolver,android.net.Uri uri,boolean monthly,
                       java.util.function.IntConsumer done) {
        int gen=epoch;
        if(!canSave(monthly) || uri==null || !"content".equals(uri.getScheme()) || uri.getAuthority()==null
                || !exporting.compareAndSet(false,true)) { done.accept(-1); return; }
        WORK.execute(()->{
            boolean launched=false;
            try {
                if(gen!=epoch || !enabled || model==null) return;
                RadarHistory data=RadarHistory.snapshot(model,RadarModel.day(System.currentTimeMillis()),monthly);
                if(data.size()==0 || gen!=epoch) return;
                Thread writer=new Thread(()->{
                    int result=-1;
                    try {
                        if(gen!=epoch) return;
                        try(OutputStream out=resolver.openOutputStream(uri,"wt")) {
                            if(out==null || gen!=epoch) return;
                            data.write(out);
                        }
                        result=data.size();
                    } catch(IOException | RuntimeException ignored) {
                        // A revoked grant, a write failure or a failed close must not be reported as a save.
                    } finally {
                        exporting.set(false);
                        done.accept(result);
                    }
                },"messradar-export");
                writer.setDaemon(true);
                writer.start();
                launched=true;
            } catch(RuntimeException ignored) {
                // Leave the active model untouched on failure.
            } finally {
                if(!launched) { exporting.set(false); done.accept(-1); }
            }
        });
    }
    static RadarDays daily(int area) {
        RadarDays[] snap=regional;
        if(!enabled) return null;
        return area==2 ? local : download && snap!=null ? snap[area] : null;
    }
    /** This host has its own cooldown. It must not block live data from the App source. */
    private static boolean paused() {
        return pausedUntil!=0 && android.os.SystemClock.elapsedRealtime()<pausedUntil;
    }
    private static boolean pause(HttpURLConnection conn,int status) {
        if(status!=403 && status!=429 && status!=503) return false;
        long delay=RetryPolicy.delay(conn.getHeaderField("Retry-After"),status,System.currentTimeMillis());
        pausedUntil=android.os.SystemClock.elapsedRealtime()+Math.max(status==403?3600000L:300000L,delay);
        return true;
    }
    private static void dailyDownload(int gen) {
        HttpURLConnection conn=null;
        try {
            if(!enabled || !download || gen!=epoch) return;
            if(paused()) return;
            conn=(HttpURLConnection)new URL(DAYS).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(6000);conn.setReadTimeout(10000);
            int status=conn.getResponseCode();
            if(pause(conn,status) || status!=200) return;
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            try(InputStream in=conn.getInputStream()){
                byte[] buf=new byte[4096];
                for(int n;(n=in.read(buf))!=-1;){
                    if(data.size()+n>262144) return;
                    data.write(buf,0,n);
                }
            }
            RadarDays[] parsed=RadarDays.read(data.toByteArray(),System.currentTimeMillis());
            synchronized(Messradar.class) { if(enabled && download && gen==epoch) regional=parsed; }
        } catch(IOException | RuntimeException ignored) {
            // The forecast stays usable if the independent statistics are temporarily unavailable.
        } finally {if(conn!=null) conn.disconnect();}
    }
    private static boolean dirty, scheduled;
    private static int pruned;
    private static volatile int sites,eligible,sourceState;
    private static volatile boolean diskError;
    private static volatile long updates,samples,events,checked,latest,overflow;
    private static volatile double brier,reference,calibration,mix;
    static volatile int visible,suppressed;
    private static volatile String table="";

    static synchronized void read(Context c) {
        try {
            boolean on=BlitzerDe.ON && BlitzerDe.pref(c,ENABLE);
            boolean share=BlitzerDe.pref(c,SHARE);
            boolean changed=on!=enabled || download!=share || root==null;
            boolean priorMap=map, priorNav=nav, priorDirection=direction, priorNumbers=numbers;
            int priorMin=min;
            map=BlitzerDe.pref(c,MAP); nav=BlitzerDe.pref(c,NAV);
            numbers=BlitzerDe.pref(c,NUMBERS);direction=BlitzerDe.pref(c,DIRECTION);
            min=1+BlitzerDe.choice(c,LEVEL,3,0);
            enabled=on;
            download=share;
            if(!changed) {
                if(priorMap!=map || priorNav!=nav || priorDirection!=direction || priorMin!=min || priorNumbers!=numbers) {
                    revision.incrementAndGet(); track=null; next=null; NavPins.kick();
                }
                return;
            }
            int gen=++epoch;
            invalidate();
            if(!on) progress=new int[5];
            if(!on || !share) { shared=null; regional=null; sourceState=0; }
            nextPoll=nextRefresh=0;
            pollDay=-1; fetchFailures=0;
            root=c.getNoBackupFilesDir();
            if(!on || root==null) return;
            WORK.execute(()->{
                if(gen!=epoch || !enabled) return;
                if(download) try(InputStream in=new FileInputStream(file("feed"))) {
                    RadarFeed.Batch cached=RadarFeed.parse(in,System.currentTimeMillis());
                    synchronized(Messradar.class) {
                        if(gen!=epoch || !enabled || !download) return;
                        shared=cached;sourceState=1;
                    }
                } catch(IOException ignored) { /* Fresh download follows the next pulse. */ }
                refresh();
            });
        } catch(Throwable e) { enabled=false;diskError=true; }
    }
    private static File file(String name){return new File(root,"messradar-"+name+".gz");}
    private static long bucket(long at){return (long)RadarModel.day(at)*6+RadarModel.slot(at);}

    static void pulse() {
        if(!enabled || root==null) return;
        long now=System.currentTimeMillis();
        if(now>=nextRefresh || now+60000<nextRefresh) {
            nextRefresh=now+60000;
            if(bucket(now)!=currentBucket) WORK.execute(Messradar::refresh);
            if(pollDay!=RadarModel.day(now)) nextPoll=0;
        }
        if(download && !paused() && (now>=nextPoll || now+6*3600000L<nextPoll) && BlitzerDe.canDownload() && fetching.compareAndSet(false,true)) {
            int gen=epoch;
            nextPoll=now+3600000;
            pollDay=RadarModel.day(now);
            NET.execute(()->{
                try {
                    fetch(gen);
                    dailyDownload(gen);
                }
                finally { fetching.set(false); }
            });
        }
    }

    /** Called only after a successful fresh mobile SQLite download. No GPS positions, no uploads. */
    static void observe(long at,double lat,double lon,List<BlitzerDe.Cam> rows, boolean intact) {
        if(!enabled || root==null || !BlitzerDe.appSource() || rows.isEmpty()) return;
        if(pending.incrementAndGet()>12) {pending.decrementAndGet();dropped.incrementAndGet();return;}
        int gen=epoch;
        WORK.execute(()->{
            try {
                if(gen!=epoch || !enabled || !load()) return;
                List<RadarModel.Hit> hits=new ArrayList<>();
                double far=0;
                boolean complete=intact;
                int usable=0;
                for(BlitzerDe.Cam c:rows) {
                    if(!BlitzerDe.fromApp(c) || (c.id&(1L<<42))==0 || c.hazard()) continue;
                    if(!RadarModel.valid(c.lat,c.lng) || c.reported>at+300000 ||
                            (c.reported>0 && at-c.reported>12*3600000L && c.group!=BlitzerDe.G_TRAILER)) {
                        complete=false;
                        continue;
                    }
                    usable++;
                    far=Math.max(far,RadarModel.distance2(lat,lon,c.lat,c.lng));
                    // Controls establish the extent of the same mobile response only.
                    // Never store them as camera sites or use them as camera hits.
                    if(c.group==BlitzerDe.G_POLICE) continue;
                    double angle=NavigationModels.reported(c);
                    hits.add(new RadarModel.Hit(c.lat,c.lng,c.id,RadarModel.street(c.where),
                            Double.isNaN(angle)?-1:((int)Math.round(angle))%360,c.confirmed));
                }
                // Outside the conservative reach keep recurrences, never count a missing row as an absence.
                double reach=complete && usable>=2 ? Math.min(50000,.9*Math.sqrt(far)) : 0;
                if(model.ingest(at,lat,lon,hits,reach)) {
                    dirty=true;latest=at;
                    if(!scheduled) {
                        scheduled=true;
                        WORK.schedule(()->{scheduled=false;refresh();},model.sites>1000?60:4,TimeUnit.SECONDS);
                    }
                }
            } catch(RuntimeException e) {dropped.incrementAndGet();}
            finally {pending.decrementAndGet();}
        });
    }

    private static boolean load() {
        if(model!=null) return true;
        try {
            File f=file("state");
            if(f.exists()) try(FileInputStream in=new FileInputStream(f)){model=RadarModel.load(in,LOCAL_SITES);}
            else model=new RadarModel(LOCAL_SITES);
            for(long at:model.clocks.values()) latest=Math.max(latest,at);
            return true;
        } catch(IOException | RuntimeException e) {diskError=true;return false;}
    }
    private static void commit(File tmp, File dest) throws IOException {
        Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    private static void refresh() {
        int gen=epoch;
        if(root==null || !load()) return;
        long now=System.currentTimeMillis();
        int day=RadarModel.day(now),slot=RadarModel.slot(now);
        if(pruned!=day){model.prune(now);pruned=day;dirty|=file("state").exists();}
        if(dirty) {
            try {
                File tmp=file("writing");
                try(OutputStream out=new FileOutputStream(tmp)){model.save(out);}
                commit(tmp,file("state"));diskError=false;dirty=false;
            } catch(IOException | RuntimeException e){diskError=true;}
        }
        if(!enabled) return;
        List<RadarFeed.Point> all=new ArrayList<>();
        long n=0;
        boolean recurring=false;
        int[] counts=new int[5];
        counts[0]=model.sites;
        for(List<RadarModel.Site> list:model.cells.values()) for(RadarModel.Site site:list) {
            for(int i=0;i<site.history.size();i++) if((site.history.bits(i)&4096)!=0) n++;
            boolean recent=day-RadarModel.day(site.last)<=90;
            if(recent || (!recurring && site.history.size()>=8)) {
                RadarModel.Score score=RadarModel.score(site,day,slot,model.blend());
                recurring|=score.recurring();
                if(!recent) continue;
                if(score.events>=3 && (score.confirmed>0 || score.events>=5)) counts[1]++;
                if(score.days>=8 && score.windows>=4 && score.weight>=3) counts[2]++;
                if(score.ready()) counts[3]++;
            }
            RadarFeed.Point p=RadarFeed.point(model,site,day,slot);
            if(p!=null) all.add(p);
        }
        counts[4]=all.size();
        local=new RadarDays(model.days,0,day);
        progress=counts;
        events=n;sites=model.sites;eligible=all.size();updates=model.updates;overflow=model.overflow;
        checked=model.evaluations;samples=model.samples;
        brier=model.actualLoss/Math.max(1,checked);reference=model.baseLoss/Math.max(1,checked);
        calibration=model.calibrationError();mix=model.blend();
        StringBuilder lines=new StringBuilder();
        for(int i=0;i<10;i++) {
            long nBin=model.predicted[i];
            if(nBin==0) continue;
            lines.append(String.format(Locale.ROOT,"%d–%d %%   %.1f %% → %.1f %%   (%d/%d)\n",
                    10*i,10*i+10,100*model.probability[i]/nBin,100.0*model.observed[i]/nBin,model.observed[i],nBin));
        }
        table=lines.toString();
        RadarFeed.Batch other=shared;
        if(download && other!=null) all.addAll(other.current(now));
        java.time.LocalDateTime start=java.time.LocalDate.ofEpochDay(day).atTime(4*slot,0);
        synchronized(Messradar.class) {
            if(gen!=epoch || !enabled) return;
            validFrom=start.atZone(RadarModel.ZONE).toInstant().toEpochMilli();
            validUntil=start.plusHours(4).atZone(RadarModel.ZONE).toInstant().toEpochMilli();
            exportSites=recurring;
            exportDays=!model.days.subMap(day-RadarModel.RETAIN,true,day,false).isEmpty();
            localChecks=model.verification(day);
            dots=Collections.unmodifiableList(all);
            next=null;
            currentBucket=bucket(now);
            revision.incrementAndGet();
        }
        if(!all.isEmpty() || visible>0) NavPins.kick();
    }

    static synchronized void clear() {
        epoch++;invalidate();regional=null;local=null;shared=null;nextPoll=System.currentTimeMillis()+3600000;
        WORK.execute(()->{
            model=new RadarModel(LOCAL_SITES);dirty=false;latest=0;sourceState=0;dropped.set(0);diskError=false;
            progress=new int[5];table="";sites=eligible=visible=suppressed=0;updates=events=samples=checked=overflow=0;
            if(root!=null) for(String f:new String[]{"state","writing","feed","fetch"}) {
                File x=file(f);if(x.exists() && !x.delete()) diskError=true;
            }
            refresh();
        });
    }
    private static void fetch(int gen) {
        HttpURLConnection conn=null;
        int status=0;
        try {
            if(gen!=epoch || !enabled || !download) return;
            for(String file:new String[]{"forecast-v2.mr.gz","forecast.mr.gz"}) {
                if(gen!=epoch || !enabled || !download) return;
                conn=(HttpURLConnection)new URL(BASE+file).openConnection();
                conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(6000);conn.setReadTimeout(10000);
                conn.setRequestProperty("Accept-Encoding","identity");
                conn.setUseCaches(false);
                status=conn.getResponseCode();
                if(pause(conn,status)) throw new IOException("forecast paused");
                if(status!=404) break;
                conn.disconnect(); conn=null;
            }
            if(status==404) { if(gen==epoch) sourceState=2; return; }
            if(status!=200 || conn.getContentLength()>CAP) throw new IOException("forecast response");
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            try(InputStream in=conn.getInputStream()){
                byte[] buf=new byte[16384];
                for(int n;(n=in.read(buf))!=-1;){
                    if(data.size()+n>CAP) throw new IOException("forecast size");
                    data.write(buf,0,n);
                }
            }
            byte[] bytes=data.toByteArray();
            RadarFeed.Batch result=RadarFeed.parse(new ByteArrayInputStream(bytes),System.currentTimeMillis());
            if(gen==epoch) fetchFailures=0;
            WORK.execute(()->{
                if(gen!=epoch || !enabled || !download) return;
                RadarFeed.Batch old=shared;
                if(old!=null && old.at>=result.at && old.at<=System.currentTimeMillis()+300000L
                        && (old.at>result.at || old.evidence || !result.evidence)) {
                    sourceState=old.at>result.at ? 3 : 1;
                    return;
                }
                try {
                    File tmp=file("fetch");
                    try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);}
                    synchronized(Messradar.class) {
                        if(gen!=epoch || !enabled || !download) { tmp.delete(); return; }
                        commit(tmp,file("feed"));shared=result;sourceState=1;
                    }
                    refresh();
                } catch(IOException e){if(gen==epoch)sourceState=3;}
            });
        } catch(IOException | RuntimeException e) {
            if(gen==epoch) {
                sourceState=3;
                // At the day boundary the publisher may not yet have released today's file.
                // Retry a stale file or connectivity failure with backoff, honour server pauses.
                if(status!=403 && status!=429 && status!=503) {
                    nextPoll=System.currentTimeMillis()+Math.min(3_600_000L,300_000L<<Math.min(4,fetchFailures));
                    fetchFailures=Math.min(fetchFailures+1,4);
                }
            }
        } finally {if(conn!=null)conn.disconnect();}
    }

    private static boolean current() {
        if(!enabled || dots.isEmpty() || !BlitzerDe.ON || BlitzerWarn.countryMuted()) return false;
        long at=System.currentTimeMillis();
        return at>=validFrom && at<validUntil;
    }
    static boolean wanted() {
        return BlitzerDe.MAP && current() && (Gps.navigatingNow() || Drive.active()?nav:map);
    }
    /** Recheck a held tap after a possible time-window or data change. */
    static boolean displayed(RadarFeed.Point point) {
        return wanted() && dots.contains(point);
    }
    static boolean cardRequested() {
        return nav && BlitzerDe.ALERT && BlitzerDe.CHIP && current() && (Gps.navigatingNow() || Drive.active());
    }

    private static BlitzerDe.Route route() {
        if(!Gps.navigatingNow()) return Drive.route();
        BlitzerDe.Route r=BlitzerWarn.currentRoute();
        return r!=null && BlitzerDe.ROUTES.contains(r) && BlitzerDe.routeLive()?r:null;
    }

    private static double progress(BlitzerDe.Route r) {
        if(r==null) return -1;
        return Gps.navigatingNow()?BlitzerWarn.progressOn(r):Drive.hereOn(r);
    }

    static RadarRoute.Hint ahead() {
        RadarRoute.Hint h=next;
        return h!=null && distance(h)>0 ? h : null;
    }

    static int distance(RadarRoute.Hint hint) {
        if(hint==null || hint!=next || !cardRequested()) return -1;
        RadarRoute.Track t=track;
        if(t==null || t.route!=hint.route || route()!=t.route || !goodFix(Gps.lastLocation())) return -1;
        return hint.distance(t.route,t.here,android.os.SystemClock.elapsedRealtime());
    }

    private static boolean reported(RadarFeed.Point p,Map<Long,List<BlitzerDe.Cam>> live) {
        for(BlitzerDe.Cam c:live.computeIfAbsent(BlitzerDe.tile(p.lat,p.lon),
                ignored->BlitzerDe.near(p.lat,p.lon)))
            if(!c.hazard() && AppData.currentMobile(c) && BlitzerDe.young(c) && RadarModel.distance2(p.lat,p.lon,c.lat,c.lng)<3600) return true;
        return false;
    }

    private static boolean goodFix(android.location.Location fix) {
        return FixPolicy.live(fix,android.os.SystemClock.elapsedRealtimeNanos()) && fix.getAccuracy()<=35f;
    }

    /** Location-driven, independent of the map renderer. Coalesce fixes while learning or
     * saving the model. A slow query must never replay positions from a previous route. */
    static void follow(RadarRoute.Track update) {
        track=update;
        RadarRoute.Hint old=next;
        if(old!=null && (update==null || old.route!=update.route)) {
            next=null;
            BlitzerBanner.dataChanged();
        }
        if(update!=null) scan();
    }
    private static void scan() {
        if(!scanning.compareAndSet(false,true)) return;
        WORK.execute(()->{
            RadarRoute.Track t=track;
            int gen=revision();
            try {
                if(t==null || !cardRequested()) return;
                RadarRoute.Hint hint=upcoming(dots,t);
                if(track!=t || gen!=revision() || !cardRequested()) return;
                RadarRoute.Hint old=next;
                next=hint;
                if(old!=null || hint!=null) BlitzerBanner.dataChanged();
            } catch(RuntimeException e) {
                next=null;
                dropped.incrementAndGet();
            } finally {
                scanning.set(false);
                if(track!=null && track!=t) scan();
            }
        });
    }

    private static RadarRoute.Hint upcoming(List<RadarFeed.Point> all,RadarRoute.Track t) {
        android.location.Location fix=Gps.lastLocation();
        if(!goodFix(fix) || t.route!=route()) return null;
        double lat=fix.getLatitude(),lon=fix.getLongitude();
        double bearing=fix.hasBearing() && fix.hasSpeed() && fix.getSpeed()>=5 &&
                (!fix.hasBearingAccuracy() || fix.getBearingAccuracyDegrees()<=25)?fix.getBearing():Double.NaN;
        if(!t.follows(lat,lon,bearing)) return null;
        Map<Long,List<BlitzerDe.Cam>> live=new HashMap<>();
        RadarFeed.Point closest=null;
        double best=Double.MAX_VALUE;
        for(RadarFeed.Point p:all) {
            if(p.level<min || Math.abs(lat-p.lat)>.012 ||
                    RadarModel.distance2(lat,lon,p.lat,p.lon)>1200*1200) continue;
            double along=t.common(p,direction);
            if(along<0) continue;
            boolean same=closest!=null && RadarModel.distance2(closest.lat,closest.lon,p.lat,p.lon)<400;
            if((same ? RadarRoute.prefer(p,closest) : along<best) && !reported(p,live)) {
                best=along; closest=p;
            }
        }
        return closest==null?null:new RadarRoute.Hint(t.route,closest,best,android.os.SystemClock.elapsedRealtime());
    }

    /** Worker, at most once a second. Individual reports take precedence over forecasts. */
    static List<RadarFeed.Point> nearby(double[] centre) {
        int gen=revision();
        if(!wanted()) return Collections.emptyList();
        List<RadarFeed.Point> all=dots;
        Map<Long,List<BlitzerDe.Cam>> live=new HashMap<>();
        boolean driving=Gps.navigatingNow() || Drive.active();
        BlitzerDe.Route route=driving?route():null;
        double here=progress(route);
        if(centre==null || centre[2]<13) return Collections.emptyList();
        double radius=centre[2]>=16?3000:10000;
        List<RadarFeed.Point> candidates=new ArrayList<>();
        for(RadarFeed.Point p:all) if(p.level>=min && Math.abs(centre[0]-p.lat)<.1 &&
                RadarModel.distance2(centre[0],centre[1],p.lat,p.lon)<radius*radius) candidates.add(p);
        candidates.sort(Comparator.comparingDouble(p->RadarModel.distance2(centre[0],centre[1],p.lat,p.lon)));
        List<RadarFeed.Point> result=new ArrayList<>();
        int blocked=0;
        boolean checkHeading=direction && driving;
        double[] gps=checkHeading?BlitzerDe.gpsPosition():null;
        outer: for(int i=0;i<Math.min(96,candidates.size());i++){
            RadarFeed.Point p=candidates.get(i);
            if(checkHeading && p.heading>=0) {
                double travel=Double.NaN;
                double along=RadarRoute.match(route,here,p,false);
                if(along>=0) travel=BlitzerWarn.bearingAt(route,along);
                else if(route==null && gps!=null &&
                        RadarModel.distance2(gps[0],gps[1],p.lat,p.lon)<150*150)
                    travel=NavigationModels.travel();
                if(!Double.isNaN(travel) && Roads.turn(travel,p.heading)>110) continue;
            }
            if(reported(p,live)){blocked++;continue;}
            for(int j=0;j<result.size();j++) {
                RadarFeed.Point other=result.get(j);
                if(RadarModel.distance2(p.lat,p.lon,other.lat,other.lon)<400) {
                    if(RadarRoute.prefer(p,other)) result.set(j,p);
                    continue outer;
                }
            }
            if(result.size()<48) result.add(p);
        }
        suppressed=blocked;
        return gen==revision()?result:Collections.emptyList();
    }

    // Counts for the current time slot. None of these ratios is a predicted probability.
    static volatile int[] progress=new int[5];
    static String stats() {
        String main=BlitzerDe.f("Standorte %d · Einsatztage %d · Punkte %d","Sites %d · deployment days %d · dots %d",sites,events,eligible);
        if(!enabled) main=t("Messradar aus","Messradar off");
        else if(!BlitzerDe.appSource()) main=t("Lokales Lernen pausiert · App-Quelle fehlt","Learning paused · app source unavailable")+"\n"+main;
        return main+"\n"+BlitzerDe.f("Abrufe %d · Beobachtungen %d · geprüft %d","Snapshots %d · samples %d · evaluated %d",updates,samples,checked)
                +"\n"+BlitzerDe.f("Sichtbar %d · durch Meldungen ersetzt %d · ausgelassen %d","Visible %d · replaced by reports %d · skipped %d",visible,suppressed,dropped.get()+overflow)
                +(latest==0?"":"\n"+new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",Locale.ROOT).format(new Date(latest)))
                +(diskError?"\n"+t("Speicherfehler · lokale Daten prüfen","Storage error · check local data"):"");
    }
    static String calibrationTable() {
        return t("Bereich · geschätzt → gemeldet (Treffer/Prüfungen)",
                "Band · predicted → reported (hits/checks)")+"\n\n"+table+"\n"+quality();
    }
    static String quality() {
        if(checked<100) return t("Lernphase · zu wenige unabhängige Prüfungen","Learning · too few test observations");
        return BlitzerDe.f("Brier %.3f · Basis %.3f · Kalibrierfehler %.1f %% · Zeitmodell %.0f %%",
                "Brier %.3f · baseline %.3f · calibration error %.1f %% · time model %.0f %%",brier,reference,100*calibration,100*mix);
    }
    static RadarModel.Verification verification(RadarFeed.Point p) {
        RadarFeed.Batch b=shared;
        RadarModel.Verification v=p.shared?(b==null?null:b.verification):localChecks;
        return v!=null && v.day==p.day && v.allows(p.percent)?v:null;
    }

    private static String berlin(long at) {
        return java.time.Instant.ofEpochMilli(at).atZone(RadarModel.ZONE)
                .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM. HH:mm",Locale.ROOT));
    }

    static String source() {
        if(!enabled) return t("Messradar aus","Messradar off");
        if(!download) return t("Nur lokale Beobachtungen","Local observations only");
        RadarFeed.Batch batch=shared;
        String warning=paused()?t("Abruf pausiert · Serverlimit","Download paused · server limit"):
                sourceState==2?t("Noch keine zentrale Prognosedatei","No central forecast published yet"):
                sourceState==3?t("Abruf fehlgeschlagen","Download failed"):"";
        long now=System.currentTimeMillis();
        if(batch!=null && RadarModel.day(batch.at)==RadarModel.day(now) && batch.at<=now+300000L) {
            int count=batch.current(now).size();
            String summary=BlitzerDe.f("%d Punkte · Stand %s Uhr (Berlin)","%d dots · updated %s (Berlin)",
                    count,berlin(batch.at));
            if(batch.sampledAt>0) {
                summary+="\n"+BlitzerDe.f("Letzte Stichprobe %s Uhr (Berlin) · %d Standorte im Bestand",
                        "Latest sample %s (Berlin) · %d sites in history",berlin(batch.sampledAt),batch.sites);
                if(now-batch.sampledAt>=4*3600000L)
                    summary+="\n"+t("Seit mindestens vier Stunden keine neue Stichprobe.",
                            "No new sample for at least four hours.");
            }
            if(count==0) summary+="\n"+t("Für das aktuelle Zeitfenster fehlen ausreichend belegte Standorte.",
                    "No sites have enough evidence for the current time window.");
            return summary+(warning.isEmpty()?"":"\n"+warning);
        }
        String stale=t("Keine aktuelle zentrale Prognose","No current central forecast");
        if(batch!=null && batch.at<now) stale+=" · "+berlin(batch.at);
        return warning.isEmpty()?stale:batch==null?warning:stale+"\n"+warning;
    }
}
