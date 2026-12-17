package io.github.tro123n.blitzer;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import java.time.LocalDate;
import java.time.YearMonth;
import java.nio.charset.StandardCharsets;

/** Private, single-writer job. Input is a stream of validated SQLite slices from collect.py. */
public final class RadarPublisher {
    public static void main(String[] args) throws Exception {
        Path dir=Paths.get(args[0]), file=dir.resolve("private.gz"), next=dir.resolve("next.gz");
        long now=System.currentTimeMillis();
        RadarModel m;
        if(Files.exists(file)) try(InputStream in=Files.newInputStream(file)) {m=RadarModel.load(in);}
        else m=new RadarModel();
        int added=0;
        long newest=0;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(System.in))) {
            while(true) {
                long at=in.readLong();
                if(at==0) break;
                double lat=in.readDouble(),lon=in.readDouble(),range=in.readDouble();
                if(!RadarModel.valid(lat,lon) || at>now+300000 || at<now-RadarModel.DAY*RadarModel.RETAIN
                        || !(range>0 && range<=50000)) throw new IOException("invalid coverage");
                int n=RadarModel.count(in,50000);
                List<RadarModel.Hit> hits=new ArrayList<>(n);
                for(int i=0;i<n;i++) {
                    double y=in.readDouble(),x=in.readDouble();
                    long id=in.readLong();
                    int heading=in.readShort();
                    boolean confirmed=in.readBoolean();
                    byte[] street=new byte[in.readUnsignedShort()];
                    in.readFully(street);
                    if(!RadarModel.valid(y,x) || heading< -1 || heading>359) throw new IOException("bad row");
                    int road=RadarModel.street(new String(street,java.nio.charset.StandardCharsets.UTF_8));
                    hits.add(new RadarModel.Hit(y,x,id,road,heading,confirmed));
                }
                if(m.ingest(at,lat,lon,hits,range)) added++;
                newest=Math.max(newest,at);
            }
            if(in.read()!=-1) throw new IOException("unexpected input");
        }
        if(newest==0) throw new IOException("missing source");
        m.prune(now);
        if(m.overflow>0) throw new IOException("increase and review capacity before publishing");
        try(OutputStream out=Files.newOutputStream(next)){m.save(out);}
        Files.move(next,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        if(now-newest>RadarModel.DAY) throw new IOException("stale source; state saved but forecast not published");
        // Older installed clients still need v1. Round-trip both formats before publishing.
        RadarFeed.Batch result=null;
        for(boolean withHistory:new boolean[]{false,true}) {
            Path forecast=dir.resolve(withHistory?"forecast-v2.mr.gz":"forecast.mr.gz");
            try(OutputStream out=Files.newOutputStream(next)) {
                if(withHistory) RadarFeed.exportEvidence(m,now,newest,out);
                else RadarFeed.export(m,now,out);
            }
            if(Files.size(next)>4*1024*1024) throw new IOException("forecast exceeds client limit");
            try(InputStream in=Files.newInputStream(next)){result=RadarFeed.parse(in,now);}
            Files.move(next,forecast,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }
        history(m, RadarModel.day(now), next);
        if(Files.size(next)>80*1024*1024) throw new IOException("monthly history exceeds publication limit");
        Files.move(next,dir.resolve("history.csv.gz"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        try(BufferedWriter stats=Files.newBufferedWriter(dir.resolve("days.csv"))) {
            stats.write("day,sites,windows,checks,loss,base,du_sites,du_windows,du_checks,du_loss,du_base\n");
            for(Map.Entry<Integer,double[]> row:m.days.entrySet()){
                stats.write(Integer.toString(row.getKey()));
                for(double x:row.getValue()) stats.write(","+x);
                stats.newLine();
            }
        }
        System.out.printf(Locale.ROOT,"snapshots_added=%d sites=%d dots_now=%d checks=%d brier=%s calibration=%s%n",
                added,m.sites,result.current(now).size(),m.evaluations,m.evaluations==0?"n/a":m.actualLoss/m.evaluations,
                m.evaluations==0?"n/a":m.calibrationError());
    }

    /** Public research table. No source IDs, text, device data, current day or one-off reports. */
    private static void history(RadarModel m,int today,Path path) throws IOException {
        try(BufferedWriter out=new BufferedWriter(new OutputStreamWriter(
                new GZIPOutputStream(Files.newOutputStream(path)), StandardCharsets.UTF_8))) {
            out.write("lat,lon,traffic_heading,month,covered_days,observed_windows,positive_windows,deployment_days,last_deployment");
            for(int i=0;i<24;i+=4) out.write(",samples_"+i+",reports_"+i);
            out.newLine();
            List<RadarModel.Site> recurring=new ArrayList<>();
            for(List<RadarModel.Site> list:m.cells.values()) for(RadarModel.Site site:list) {
                if(site.history.size()<9) continue;
                RadarModel.Score f=RadarModel.score(site,today,0,0);
                if(f.days>=8 && f.hitDays>=2 && f.events>=3 && (f.confirmed>0 || f.events>=5)) recurring.add(site);
            }
            recurring.sort(Comparator.comparingDouble((RadarModel.Site s)->s.lat)
                    .thenComparingDouble(s->s.lon).thenComparingInt(s->s.heading));
            for(RadarModel.Site site:recurring) {
                String prefix=String.format(Locale.ROOT,"%.5f,%.5f,%d,",site.lat,site.lon,site.heading);
                RadarModel.History h=site.history;
                for(int i=0;i<h.size() && h.day(i)<today;) {
                    YearMonth month=YearMonth.from(LocalDate.ofEpochDay(h.day(i)));
                    long end=Math.min(today,month.plusMonths(1).atDay(1).toEpochDay());
                    int observed=0, windows=0, positives=0, deployments=0;
                    int[] counts=new int[12];
                    String last="";
                    while(i<h.size() && h.day(i)<end) {
                        int mask=h.bits(i);
                        if((mask&4096)!=0) {
                            deployments++;
                            last=LocalDate.ofEpochDay(h.day(i)).toString();
                        }
                        if((mask&63)!=0) observed++;
                        for(int j=0;j<6;j++) {
                            if((mask&(1<<j))!=0) { counts[2*j]++; windows++; }
                            if((mask&(64<<j))!=0) { counts[2*j+1]++; positives++; }
                        }
                        i++;
                    }
                    if(observed==0 && deployments==0) continue;
                    out.write(prefix+month+","+observed+","+windows+","+positives+","+deployments+","+last);
                    for(int n:counts) out.write(","+n);
                    out.newLine();
                }
            }
        }
    }
}
