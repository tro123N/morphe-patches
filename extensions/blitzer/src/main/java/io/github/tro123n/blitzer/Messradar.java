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
    private static final String URL_FEED="https://raw.githubusercontent.com/tro123N/morphe-patches/messradar-data/forecast.mr.gz";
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
    private static volatile long nextPoll, nextRefresh, currentBucket;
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
    private static void dailyDownload(int gen) {
        HttpURLConnection conn=null;
        try {
            if(!enabled || !download || gen!=epoch) return;
            conn=(HttpURLConnection)new URL(URL_FEED.replace("forecast.mr.gz","days.csv")).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(6000);conn.setReadTimeout(10000);
            if(conn.getResponseCode()!=200) return;
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            try(InputStream in=conn.getInputStream()){
                byte[] buf=new byte[4096];
                for(int n;(n=in.read(buf))!=-1;){
                    if(data.size()+n>262144) return;
                    data.write(buf,0,n);
                }
            }
            RadarDays[] parsed=RadarDays.read(data.toByteArray(),System.currentTimeMillis());
            if(download && gen==epoch) regional=parsed;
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
            map=BlitzerDe.pref(c,MAP); nav=BlitzerDe.pref(c,NAV);
            numbers=BlitzerDe.pref(c,NUMBERS);direction=BlitzerDe.pref(c,DIRECTION);
            min=1+BlitzerDe.choice(c,LEVEL,3,0);
            boolean on=BlitzerDe.ON && BlitzerDe.pref(c,ENABLE);
            boolean changed=on!=enabled || download!=BlitzerDe.pref(c,SHARE);
            enabled=on;
            download=BlitzerDe.pref(c,SHARE);
            if(!on) { progress=new int[5]; dots=Collections.emptyList(); visible=0; }
            if(!download) { shared=null; sourceState=0; }
            if(!changed && root!=null) return;
            epoch++; nextPoll=nextRefresh=0;
            root=c.getNoBackupFilesDir();
            if(!on) return;
            if(root==null) return;
            WORK.execute(()->{
                if(download) try(InputStream in=new FileInputStream(file("feed"))) {
                    shared=RadarFeed.parse(in,System.currentTimeMillis());sourceState=1;
                } catch(IOException ignored) { shared=null; }
                refresh();
            });
        } catch(Throwable e) { enabled=false;diskError=true; }
    }
    private static File file(String name){return new File(root,"messradar-"+name+".gz");}
    private static long bucket(long at){return (long)RadarModel.day(at)*6+RadarModel.slot(at);}

    static void pulse() {
        if(!enabled || root==null) return;
        long now=System.currentTimeMillis();
        if(now>=nextRefresh) {
            nextRefresh=now+60000;
            if(bucket(now)!=currentBucket) WORK.execute(Messradar::refresh);
        }
        if(download && now>=nextPoll && BlitzerDe.canDownload() && fetching.compareAndSet(false,true)) {
            int gen=epoch;
            nextPoll=now+3600000;
            NET.execute(()->{fetch(gen);dailyDownload(gen);});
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
                for(BlitzerDe.Cam c:rows) {
                    if(!BlitzerDe.fromApp(c) || (c.id&(1L<<42))==0 || c.hazard()) continue;
                    far=Math.max(far,RadarModel.distance2(lat,lon,c.lat,c.lng));
                    if(c.group==BlitzerDe.G_POLICE) continue;
                    if(c.reported>at+300000 || (c.reported>0 && at-c.reported>12*3600000L && c.group!=BlitzerDe.G_TRAILER)) continue;
                    double angle=NavigationModels.reportedCourse(c.desc);
                    if(Double.isNaN(angle)) angle=NavigationModels.reportedCourse(c.where);
                    hits.add(new RadarModel.Hit(c.lat,c.lng,c.id,RadarModel.street(c.where),
                            Double.isNaN(angle)?-1:(int)angle,c.confirmed));
                }
                // Outside the conservative reach keep recurrences, never count a missing row as an absence.
                double reach=intact && rows.size()>=2 ? .9*Math.sqrt(far) : 0;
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
        RadarFeed.Batch other=shared;
        if(download && other!=null) all.addAll(other.current(now));
        dots=Collections.unmodifiableList(all);
        currentBucket=bucket(now);
        if(!all.isEmpty()) NavPins.kick();
    }

    static void clear() {
        epoch++;dots=Collections.emptyList();regional=null;local=null;shared=null;nextPoll=System.currentTimeMillis()+3600000;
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
        try {
            if(gen!=epoch || !enabled || !download) return;
            conn=(HttpURLConnection)new URL(URL_FEED).openConnection();
            conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(6000);conn.setReadTimeout(10000);
            conn.setRequestProperty("Accept-Encoding","identity");
            int status=conn.getResponseCode();
            if(status==404) {sourceState=2;nextPoll=System.currentTimeMillis()+6*3600000L;return;}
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
            WORK.execute(()->{
                if(gen!=epoch || !enabled || !download || (shared!=null && result.at<shared.at)) return;
                try {
                    File tmp=file("fetch");
                    try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);}
                    commit(tmp,file("feed"));shared=result;sourceState=1;refresh();
                } catch(IOException e){sourceState=3;}
            });
        } catch(IOException | RuntimeException e) {if(gen==epoch)sourceState=3;}
        finally {if(conn!=null)conn.disconnect();fetching.set(false);}
    }

    static boolean wanted() {
        return enabled && !dots.isEmpty() && BlitzerDe.ON && BlitzerDe.MAP && !BlitzerWarn.countryMuted()
                && (Gps.navigatingNow()?nav:map);
    }

    /** Worker, at most once a second. Keep individual reports out of the UI, including real pins beside the dot. */
    static List<RadarFeed.Point> nearby(double[] centre) {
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
            for(RadarFeed.Point other:result)
                if(RadarModel.distance2(p.lat,p.lon,other.lat,other.lon)<400) continue outer;
            for(BlitzerDe.Cam c:live.computeIfAbsent(BlitzerDe.tile(p.lat,p.lon),
                    ignored->BlitzerDe.near(p.lat,p.lon)))
                if(RadarModel.distance2(p.lat,p.lon,c.lat,c.lng)<3600){blocked++;continue outer;}
            result.add(p);
        }
        suppressed=blocked;
        return result;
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
    static String source() {
        if(!download) return t("Nur lokale Beobachtungen","Local observations only");
        if(sourceState==2) return t("Noch keine zentrale Prognosedatei","No central forecast published yet");
        RadarFeed.Batch batch=shared;
        if(batch!=null && RadarModel.day(batch.at)==RadarModel.day(System.currentTimeMillis()))
            return BlitzerDe.f("Zentrale Punkte %d","Central dots %d",batch.current(System.currentTimeMillis()).size());
        return t("Keine aktuelle zentrale Prognose","No current central forecast");
    }
}
