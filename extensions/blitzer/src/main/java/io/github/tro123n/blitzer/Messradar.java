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
    static final String DAYS=BASE+"days.csv", HISTORY=BASE+"history.csv.gz";
    private static final String V3="forecast-v3.mr.gz";
    private static final String API="https://api.github.com/repos/tro123N/morphe-patches/contents/"+V3+"?ref=messradar-data";
    private static final int LOCAL_SITES=4096;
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
    private static volatile long nextPoll, nextRefresh, currentBucket, validFrom, validUntil, lastCheck, pausedUntil;
    private static volatile int pollDay=-1, fetchFailures;
    private static final AtomicInteger revision=new AtomicInteger();
    // A public sample can expire partway through a four-hour slot. The local prefix remains valid.
    private static volatile long sharedUntil=Long.MAX_VALUE;
    private static int localCount;
    static int revision() {
        if(sharedUntil!=Long.MAX_VALUE) expireShared(System.currentTimeMillis());
        return revision.get();
    }
    private static void expireShared(long now) {
        if(now<sharedUntil) return;
        synchronized(Messradar.class) {
            if(now<sharedUntil) return;
            dots=dots.subList(0,localCount);
            visible=suppressed=0;
            revision.incrementAndGet();
            sharedUntil=Long.MAX_VALUE;
        }
    }
    private static void invalidate() {
        dots=Collections.emptyList();
        visible=suppressed=0;
        sharedUntil=Long.MAX_VALUE;
        localCount=0;
        lastCheck=lastExpired=0;
        sourceState=Source.IDLE;
        revision.incrementAndGet();
    }
    private static volatile List<RadarFeed.Point> dots=Collections.emptyList();
    private static volatile RadarFeed.Batch shared;
    private static RadarModel model;
    private static volatile RadarDays[] regional;
    private static volatile RadarDays local;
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
    private enum Source { IDLE, MISSING, PENDING, NETWORK, HTTP, INVALID, ROLLBACK, STORAGE }
    private static volatile Source sourceState=Source.IDLE;
    private static volatile long lastExpired;
    private static volatile int sites,eligible,httpStatus;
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
                    revision.incrementAndGet(); NavPins.kick();
                }
                return;
            }
            int gen=++epoch;
            invalidate();
            if(!on) progress=new int[5];
            if(!on || !share) { shared=null; regional=null; }
            nextPoll=nextRefresh=0;
            pollDay=-1; fetchFailures=0;
            root=c.getNoBackupFilesDir();
            if(!on || root==null) return;
            WORK.execute(()->{
                if(gen!=epoch || !enabled) return;
                if(download && file("feed").exists()) {
                    try(InputStream in=new FileInputStream(file("feed"))) {
                        if(file("feed").length()>RadarFeed.MAX_RANGE_BYTES) throw new IOException("forecast size");
                        RadarFeed.Batch cached=RadarFeed.parse(in,System.currentTimeMillis());
                        synchronized(Messradar.class) {
                            if(!active(gen)) return;
                            shared=cached;
                        }
                    } catch(RadarFeed.Expired expired) {
                        synchronized(Messradar.class) {
                            if(!active(gen)) return;
                            lastExpired=expired.at;
                        }
                    } catch(IOException | RuntimeException invalid) {
                        synchronized(Messradar.class) {
                            if(!active(gen)) return;
                            sourceState=invalid instanceof FileNotFoundException ? Source.STORAGE : Source.INVALID;
                        }
                    }
                }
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
            else nextRefresh=Math.min(nextRefresh,validUntil);
        }
        if(download && BlitzerDe.canDownload()) request(false);
    }

    /** User-initiated fetch bypasses the hourly timer, never an explicit opt-out,
     * an HTTP Retry-After or another in-flight download. No location required. */
    static synchronized boolean request(boolean manual) {
        if(!enabled || !download || !BlitzerDe.ON || root==null || paused()) return false;
        long now=System.currentTimeMillis();
        int day=RadarModel.day(now);
        if(!manual && day==pollDay && now<nextPoll && nextPoll<=now+6*3600000L) return false;
        if(!fetching.compareAndSet(false,true)) return false;
        int gen=epoch;
        nextPoll=now+3600000;
        pollDay=day;
        NET.execute(()->{
            try {
                fetch(gen);
                dailyDownload(gen);
            } finally {
                // fetch enqueues its disk commit here. Completion must come after it.
                WORK.execute(()->fetching.set(false));
            }
        });
        return true;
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
                    if(c.group==BlitzerDe.G_POLICE) continue;
                    double angle=NavigationModels.reportedCourse(c.desc);
                    if(Double.isNaN(angle)) angle=NavigationModels.reportedCourse(c.where);
                    hits.add(new RadarModel.Hit(c.lat,c.lng,c.id,RadarModel.street(c.where),
                            Double.isNaN(angle)?-1:(int)angle,c.confirmed));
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
        if(root==null) return;
        long now=System.currentTimeMillis();
        // Even a damaged local file must not hide a verified public forecast.
        if(!load()) {
            publish(gen,now,new ArrayList<>());
            return;
        }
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
        int[] counts=new int[5];
        counts[0]=model.sites;
        for(List<RadarModel.Site> list:model.cells.values()) for(RadarModel.Site site:list) {
            for(int i=0;i<site.history.size();i++) if((site.history.bits(i)&4096)!=0) n++;
            if(day-RadarModel.day(site.last)<=90) {
                RadarModel.Score score=RadarModel.score(site,day,slot,model.blend());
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
        publish(gen,now,all);
    }

    private static void publish(int gen,long now,List<RadarFeed.Point> all) {
        RadarFeed.Batch other=shared;
        int privateSize=all.size();
        if(download && other!=null) all.addAll(other.current(now));
        java.time.LocalDateTime start=java.time.LocalDate.ofEpochDay(RadarModel.day(now)).atTime(4*RadarModel.slot(now),0);
        synchronized(Messradar.class) {
            if(gen!=epoch || !enabled) return;
            validFrom=start.atZone(RadarModel.ZONE).toInstant().toEpochMilli();
            validUntil=start.plusHours(4).atZone(RadarModel.ZONE).toInstant().toEpochMilli();
            localCount=privateSize;
            dots=Collections.unmodifiableList(all);
            sharedUntil=privateSize==all.size()?Long.MAX_VALUE:other.expiresAt();
            currentBucket=bucket(now);
            nextRefresh=Math.min(now+60000,validUntil);
            revision.incrementAndGet();
        }
        if(!all.isEmpty() || visible>0) NavPins.kick();
    }

    static synchronized void clear() {
        epoch++; invalidate(); regional=null; local=null; shared=null;
        nextPoll=System.currentTimeMillis()+3600000;
        pollDay=RadarModel.day(System.currentTimeMillis());
        NavPins.kick();
        WORK.execute(()->{
            model=new RadarModel(LOCAL_SITES);dirty=false;latest=0;dropped.set(0);diskError=false;
            progress=new int[5];table="";sites=eligible=visible=suppressed=0;updates=events=samples=checked=overflow=0;
            if(root!=null) for(String f:new String[]{"state","writing","feed","fetch"}) {
                File x=file(f);if(x.exists() && !x.delete()) diskError=true;
            }
            refresh();
        });
    }

    private static boolean active(int gen) {
        return gen==epoch && enabled && download && BlitzerDe.ON;
    }

    private static final class FeedError extends IOException {
        private static final long serialVersionUID=1L;
        final Source source;
        final int status;
        final long expiredAt;

        FeedError(Source source) { this(source,0,0); }
        FeedError(Source source,int status,long expiredAt) {
            this.source=source;
            this.status=status;
            this.expiredAt=expiredAt;
        }
    }

    /** Public files only. No account data, location, cache-busting query or cross-host redirects. */
    private static void attempt(int gen,String url) throws FeedError {
        if(!active(gen) || paused()) return;
        HttpURLConnection conn=null;
        byte[] bytes;
        try {
            conn=(HttpURLConnection)new URL(url).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(6000);conn.setReadTimeout(10000);
            conn.setRequestProperty("Accept-Encoding","identity");
            if(url.equals(API)) {
                conn.setRequestProperty("User-Agent","Morphe-Messradar");
                conn.setRequestProperty("Accept","application/vnd.github.raw+json");
            }
            int status=conn.getResponseCode();
            if(status!=200) {
                pause(conn,status);
                throw new FeedError(status==404?Source.MISSING:Source.HTTP,status,0);
            }
            int cap=url.equals(API) || url.endsWith(V3)?RadarFeed.MAX_RANGE_BYTES:4*1024*1024;
            if(conn.getContentLength()>cap) throw new FeedError(Source.INVALID);
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            try(InputStream in=conn.getInputStream()) {
                byte[] buf=new byte[16384];
                for(int n;(n=in.read(buf))!=-1;) {
                    if(!active(gen)) return;
                    if(data.size()+n>cap) throw new FeedError(Source.INVALID);
                    data.write(buf,0,n);
                }
            }
            bytes=data.toByteArray();
        } catch(FeedError error) { throw error; }
        catch(IOException | RuntimeException network) { throw new FeedError(Source.NETWORK); }
        finally { if(conn!=null) conn.disconnect(); }

        RadarFeed.Batch result;
        try {
            result=RadarFeed.parse(new ByteArrayInputStream(bytes),System.currentTimeMillis());
        } catch(RadarFeed.Expired expired) {
            throw new FeedError(Source.PENDING,0,expired.at);
        } catch(IOException | RuntimeException malformed) {
            throw new FeedError(Source.INVALID);
        }
        WORK.execute(()->install(gen,result,bytes));
    }

    private static void fetch(int gen) {
        for(String file:new String[]{V3,"forecast-v2.mr.gz","forecast.mr.gz"}) {
            try {
                attempt(gen,BASE+file);
                return;
            } catch(FeedError first) {
                if(first.source==Source.MISSING && !file.equals("forecast.mr.gz")) continue;
                // Raw and the Contents API can see different CDN generations near Berlin midnight.
                // Never retry invalid data, authorization failures or an explicit server pause.
                if(first.source==Source.PENDING || first.source==Source.NETWORK) {
                    try {
                        attempt(gen,API);
                        return;
                    } catch(FeedError retry) {
                        if(first.source==Source.PENDING && (retry.source==Source.MISSING || retry.source==Source.NETWORK))
                            report(gen,first);
                        else if(first.source==Source.NETWORK && retry.source==Source.MISSING) report(gen,first);
                        else report(gen,retry);
                        return;
                    }
                }
                report(gen,first);
                return;
            }
        }
    }

    private static synchronized void report(int gen,FeedError error) {
        if(!active(gen)) return;
        httpStatus=error.status;
        if(error.expiredAt>0) lastExpired=Math.max(lastExpired,error.expiredAt);
        sourceState=error.source;
        long delay=error.source==Source.PENDING || error.source==Source.MISSING ? 300_000L :
                Math.min(3_600_000L,300_000L<<Math.min(4,fetchFailures));
        fetchFailures=Math.min(fetchFailures+1,4);
        nextPoll=System.currentTimeMillis()+delay;
    }

    /** Serialized with cache loading, local model updates and reset. Recheck validity before committing. */
    private static void install(int gen,RadarFeed.Batch result,byte[] bytes) {
        if(!active(gen)) return;
        long now=System.currentTimeMillis();
        RadarFeed.Batch old=shared;
        if(!result.covers(now)) {
            report(gen,new FeedError(Source.PENDING,0,result.at));
            return;
        }
        if(old!=null && old.covers(now)) {
            if(old.at>result.at || old.sampledAt>result.sampledAt ||
                    old.at==result.at && (old.multiDay() && !result.multiDay() || old.evidence && !result.evidence)) {
                report(gen,new FeedError(Source.ROLLBACK));
                return;
            }
            if(old.at==result.at && old.multiDay()==result.multiDay() && old.evidence==result.evidence &&
                    old.sampledAt==result.sampledAt) {
                checked(gen,now);
                if(currentBucket!=bucket(now)) refresh();
                return;
            }
        }
        File tmp=file("fetch");
        try {
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);}
            synchronized(Messradar.class) {
                if(!active(gen)) return;
                now=System.currentTimeMillis();
                if(!result.covers(now)) {
                    report(gen,new FeedError(Source.PENDING,0,result.at));
                    return;
                }
                commit(tmp,file("feed"));
                shared=result;
                checked(gen,now);
            }
        } catch(IOException | RuntimeException failure) {
            report(gen,new FeedError(Source.STORAGE));
            return;
        } finally { tmp.delete(); }
        refresh();
    }
    private static synchronized void checked(int gen,long at) {
        if(!active(gen)) return;
        lastCheck=at;
        lastExpired=0;
        sourceState=Source.IDLE;
        fetchFailures=0;
    }

    private static boolean current() {
        if(!enabled || dots.isEmpty() || !BlitzerDe.ON || BlitzerWarn.countryMuted()) return false;
        long at=System.currentTimeMillis();
        expireShared(at);
        return !dots.isEmpty() && at>=validFrom && at<validUntil;
    }
    static boolean wanted() {
        return BlitzerDe.MAP && current() && (Gps.navigatingNow()?nav:map);
    }
    /** Recheck a held tap after a possible time-window or data change. */
    static boolean displayed(RadarFeed.Point point) {
        return wanted() && dots.contains(point);
    }
    /** Worker, at most once a second. Keep individual reports out of the UI, including real pins beside the dot. */
    static List<RadarFeed.Point> nearby(double[] centre) {
        int gen=revision();
        if(centre==null || centre[2]<13 || !wanted() || currentBucket!=bucket(System.currentTimeMillis()))
            return Collections.emptyList();
        double radius=centre[2]>=16?3000:10000;
        List<RadarFeed.Point> candidates=new ArrayList<>();
        for(RadarFeed.Point p:dots) if(p.level>=min && Math.abs(centre[0]-p.lat)<.1 &&
                RadarModel.distance2(centre[0],centre[1],p.lat,p.lon)<radius*radius) candidates.add(p);
        candidates.sort(Comparator.comparingDouble(p->RadarModel.distance2(centre[0],centre[1],p.lat,p.lon)));
        List<RadarFeed.Point> result=new ArrayList<>();
        int blocked=0;
        boolean checkHeading=direction && Gps.navigatingNow();
        BlitzerDe.Route route=checkHeading?BlitzerWarn.currentRoute():null;
        double[] gps=checkHeading?BlitzerDe.gpsPosition():null;
        Map<Long,List<BlitzerDe.Cam>> live=new HashMap<>();
        outer: for(int i=0;i<Math.min(96,candidates.size()) && result.size()<48;i++){
            RadarFeed.Point p=candidates.get(i);
            if(checkHeading && p.heading>=0) {
                double travel=Double.NaN;
                double ahead=BlitzerWarn.aheadOnRoute(p.lat,p.lon);
                if(route!=null && route==BlitzerWarn.currentRoute() && ahead>=0 && BlitzerWarn.progressOn(route)>=0)
                    travel=BlitzerWarn.bearingAt(route,BlitzerWarn.progressOn(route)+ahead);
                else if(Double.isNaN(ahead) && gps!=null &&
                        RadarModel.distance2(gps[0],gps[1],p.lat,p.lon)<150*150)
                    travel=NavigationModels.travel();
                if(!Double.isNaN(travel) && Roads.turn(travel,p.heading)>110) continue;
            }
            for(BlitzerDe.Cam c:live.computeIfAbsent(BlitzerDe.tile(p.lat,p.lon),
                    ignored->BlitzerDe.near(p.lat,p.lon)))
                if(!c.hazard() && c.group!=BlitzerDe.G_POLICE &&
                        RadarModel.distance2(p.lat,p.lon,c.lat,c.lng)<=3600 &&
                        BlitzerDe.young(c) && AppData.currentMobile(c)) {blocked++;continue outer;}
            for(int j=0;j<result.size();j++) {
                RadarFeed.Point other=result.get(j);
                if(RadarModel.distance2(p.lat,p.lon,other.lat,other.lon)>=400) continue;
                // Both forecasts can reflect the same event. Select by evidence, not by severity.
                if(p.history()!=other.history()?p.history():p.windows>other.windows) result.set(j,p);
                continue outer;
            }
            result.add(p);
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
    private static String berlin(long at) {
        return java.time.Instant.ofEpochMilli(at).atZone(RadarModel.ZONE)
                .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM. HH:mm",Locale.ROOT));
    }

    private static String warning() {
        if(paused()) return t("Abruf pausiert · Serverlimit","Download paused · server limit");
        switch(sourceState) {
            case MISSING: return t("Prognosedatei auf GitHub nicht gefunden","Forecast file not found on GitHub");
            case NETWORK: return t("Keine Verbindung zu GitHub","Could not connect to GitHub");
            case HTTP: return BlitzerDe.f("GitHub antwortet mit HTTP %d","GitHub returned HTTP %d",httpStatus);
            case INVALID: return t("Prognosedatei ungültig","Invalid forecast file");
            case ROLLBACK: return t("Ältere Prognose verworfen","Ignored an older forecast");
            case STORAGE: return t("Speicherfehler bei der Prognosedatei","Forecast file storage error");
            default: return "";
        }
    }

    static String source() {
        if(!enabled) return t("Messradar aus","Messradar off");
        if(!download) return t("Nur lokale Beobachtungen","Local observations only");
        if(root==null) return t("Speicherfehler bei der Prognosedatei","Forecast file storage error");
        if(fetching.get()) return t("Prognose wird aktualisiert …","Updating forecast …");
        RadarFeed.Batch batch=shared;
        String warning=warning();
        long now=System.currentTimeMillis();
        if(batch!=null && batch.covers(now)) {
            if(sourceState==Source.PENDING && warning.isEmpty())
                warning=t("GitHub liefert eine abgelaufene Prognose","GitHub returned an expired forecast");
            int count=batch.current(now).size();
            String summary=BlitzerDe.f("%d Punkte · Stand %s Uhr (Berlin)","%d dots · updated %s (Berlin)",
                    count,berlin(batch.at));
            if(lastCheck>0) summary=BlitzerDe.f("Geprüft um %s Uhr (Berlin)","Checked at %s (Berlin)",berlin(lastCheck))+"\n"+summary;
            if(batch.sampledAt>0) {
                summary+="\n"+BlitzerDe.f("Letzte Stichprobe %s Uhr (Berlin) · %d Standorte im Bestand",
                        "Latest sample %s (Berlin) · %d sites in history",berlin(batch.sampledAt),batch.sites);
                if(now-batch.sampledAt>=4*3600000L)
                    summary+="\n"+t("Seit mindestens vier Stunden keine neue Stichprobe.",
                            "No new sample for at least four hours.");
            }
            RadarDays days=daily(1);
            if(days!=null) summary+="\n"+BlitzerDe.f("Kalendertage mit Daten im Gesamtgebiet · %d",
                    "Calendar days with data across all areas · %d",days.count);
            if(count==0) summary+="\n"+t("Für das aktuelle Zeitfenster fehlen ausreichend belegte Standorte.",
                    "No sites have enough evidence for the current time window.");
            return warning.isEmpty()?summary:warning+"\n"+summary;
        }
        long expired=Math.max(lastExpired,batch!=null && batch.at<now?batch.at:0);
        if(expired==0) return warning.isEmpty()?t("Keine aktuelle zentrale Prognose","No current central forecast"):warning;
        String pending=BlitzerDe.f("Nächste Prognose steht aus · letzter Stand %s Uhr (Berlin)",
                "Next forecast pending · last update %s (Berlin)",berlin(expired));
        return warning.isEmpty()?pending:warning+"\n"+pending;
    }
}
