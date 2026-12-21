package io.github.tro123n.blitzer;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Private, single-writer job. Input is a stream of validated SQLite slices from collect.py. */
public final class RadarPublisher {
    public static void main(String[] args) throws Exception {
        Path dir=Paths.get(args[0]), file=dir.resolve("private.gz"), next=dir.resolve("next.gz");
        long now=System.currentTimeMillis();
        RadarModel m;
        if(Files.exists(file)) try(InputStream in=Files.newInputStream(file)) {m=RadarModel.load(in);}
        else m=new RadarModel();
        // Reclaim expired anchors before checking capacity on the first
        // new snapshot. A full checkpoint must still be able to advance.
        m.prune(now,true);
        int added=0;
        long newest=0;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(System.in))) {
            while(true) {
                long at=in.readLong();
                if(at==0) break;
                double lat=in.readDouble(),lon=in.readDouble(),range=in.readDouble();
                if(!RadarModel.valid(lat,lon) || at>now || at<now-RadarModel.DAY*RadarModel.RETAIN
                        || !(range>=0 && range<=50000)) throw new IOException("invalid coverage");
                int n=RadarModel.count(in,50000);
                if(n==0 && range==0) throw new IOException("missing observations");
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
        m.prune(now,true);
        if(m.overflow>0) throw new IOException("increase and review capacity before publishing");
        try(OutputStream out=Files.newOutputStream(next)){m.save(out);}
        Files.move(next,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        if(now-newest>RadarModel.DAY) throw new IOException("stale source; state saved but forecast not published");
        // Keep both single-day formats for installed clients. Verify every
        // file with the same reader as the app before allowing publication.
        int[] counts=new int[6];
        for(int version=1;version<=3;version++) {
            Path forecast=dir.resolve(version==1?"forecast.mr.gz":"forecast-v"+version+".mr.gz");
            try(OutputStream out=Files.newOutputStream(next)) {
                if(version==3) RadarFeed.exportRange(m,now,newest,out);
                else if(version==2) RadarFeed.exportEvidence(m,now,newest,out);
                else RadarFeed.export(m,now,out);
            }
            long limit=version==3?RadarFeed.MAX_RANGE_BYTES:4*1024*1024;
            if(Files.size(next)>limit) throw new IOException("forecast exceeds client limit");
            try(InputStream in=Files.newInputStream(next)){
                RadarFeed.Batch result=RadarFeed.parse(in,now);
                if(result.at!=now || result.multiDay()!=(version==3) ||
                        version>1 && (result.sampledAt!=newest || result.sites!=m.sites))
                    throw new IOException("inconsistent forecast");
                for(int slot=0;slot<6;slot++) {
                    int count=result.slots.get(slot).size();
                    if(version==1) counts[slot]=count;
                    else if(count!=counts[slot]) throw new IOException("inconsistent forecast slot");
                }
            }
            Files.move(next,forecast,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }
        try(OutputStream out=Files.newOutputStream(next)) {
            RadarHistory.publish(m,RadarModel.day(now),out);
        }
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
                added,m.sites,counts[RadarModel.slot(now)],m.evaluations,m.evaluations==0?"n/a":m.actualLoss/m.evaluations,
                m.evaluations==0?"n/a":m.calibrationError());
    }
}
