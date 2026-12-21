package io.github.tro123n.blitzer;

import java.io.*;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.*;

/** All six periods of each Berlin date are scored using only earlier dates. */
final class RadarFeed {
    static final int MAX_POINTS=30000;
    static final int MAX_RANGE_BYTES=8*1024*1024;
    private static final long RANGE_LIFETIME=36*3600000L;
    private static final int EVIDENCE=0x4d524602, RANGE=0x4d524603, SUMMARY=0x4d525332;
    static final class Point {
        final double lat, lon;
        final int heading, events, windows, level, percent;
        final int day, slot, slotHits;
        final long deployments, coverage;
        final boolean shared;

        Point(double lat,double lon,int heading,int events,int windows,int level,int percent,
              int day,int slot,int slotHits,long deployments,long coverage,boolean shared) {
            this.lat=lat;this.lon=lon;this.heading=heading;this.events=events;
            this.windows=windows;this.level=level;this.percent=percent;
            this.day=day;this.slot=slot;this.slotHits=slotHits;
            this.deployments=deployments;this.coverage=coverage;this.shared=shared;
        }
        boolean history() { return slotHits>=0; }
        int recent() { return Long.bitCount(deployments); }
        int observed() { return Long.bitCount(coverage); }
        int lastDeployment() {
            return deployments==0 ? -1 : day-1-Long.numberOfTrailingZeros(deployments);
        }
        boolean current(long now) { return day==RadarModel.day(now) && slot==RadarModel.slot(now); }
    }

    static Point point(RadarModel m,RadarModel.Site s,int day,int slot) {
        if (day-RadarModel.day(s.last)>90 || s.history.size()<9) return null;
        RadarModel.Score f=RadarModel.score(s,day,slot,m.blend());
        if(f.level()==0) return null;
        int percent=f.numeric() && m.verification(day).allows(f.rounded()) ? f.rounded() : 0;
        return new Point(s.lat,s.lon,s.heading,f.events,f.windows,f.level(),percent,
                day,slot,f.slotHits,f.deployments,f.coverage,false);
    }
    static void export(RadarModel m,long at,OutputStream raw) throws IOException {
        int day=RadarModel.day(at);
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(raw)))) {
            out.writeInt(RadarModel.FEED); out.writeLong(at);
            for(int i=0;i<6;i++) {
                ArrayList<Point> points=new ArrayList<>();
                for(List<RadarModel.Site> list:m.cells.values()) for(RadarModel.Site s:list) {
                    Point p=point(m,s,day,i);
                    if(p!=null) points.add(p);
                }
                if(points.size()>MAX_POINTS) throw new IOException("forecast capacity");
                out.writeInt(points.size());
                for(Point p:points) {
                    out.writeInt((int)Math.round(p.lat*100000)); out.writeInt((int)Math.round(p.lon*100000));
                    out.writeShort(p.heading);out.writeShort(p.events);out.writeShort(p.windows);
                    out.writeByte(p.level);out.writeByte(p.percent);
                }
            }
        }
    }
    /** Group slots by anchor so the 60-day evidence is sent only once, even in busy areas. */
    static void exportEvidence(RadarModel m,long at,OutputStream raw) throws IOException {
        long latest=0;
        for(long time:m.clocks.values()) latest=Math.max(latest,time);
        exportEvidence(m,at,latest,raw);
    }
    static void exportEvidence(RadarModel m,long at,long latest,OutputStream raw) throws IOException {
        int day=RadarModel.day(at);
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(raw)))) {
            out.writeInt(EVIDENCE); out.writeLong(at);
            writeRows(m,day,out);
            out.writeInt(SUMMARY);
            out.writeLong(latest);
            out.writeInt(m.sites);
            m.verification(day).write(out);
        }
    }

    /** One issue time and sample watermark. Each target date gets its own
     * audit table, model scores and 60-day evidence relative to that date. */
    static void exportRange(RadarModel m,long at,long latest,OutputStream raw) throws IOException {
        if(latest<=0 || latest>at || at-latest>=RANGE_LIFETIME) throw new IOException("forecast sampling time");
        int today=RadarModel.day(at);
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(raw)))) {
            out.writeInt(RANGE); out.writeLong(at); out.writeLong(latest); out.writeInt(m.sites);
            for(int day=today;day<=today+1;day++) {
                out.writeInt(day);
                m.verification(day).write(out);
                writeRows(m,day,out);
            }
        }
    }

    private static void writeRows(RadarModel m,int day,DataOutputStream out) throws IOException {
        Point[] row=new Point[6];
        int[] counts=new int[6];
        for(List<RadarModel.Site> list:m.cells.values()) for(RadarModel.Site s:list) {
            int flags=0;
            for(int i=0;i<6;i++) {
                row[i]=point(m,s,day,i);
                if(row[i]==null) continue;
                if(++counts[i]>MAX_POINTS) throw new IOException("forecast capacity");
                flags|=1<<i;
            }
            if(flags==0) continue;
            Point p=row[Integer.numberOfTrailingZeros(flags)];
            out.writeByte(flags);
            out.writeInt((int)Math.round(p.lat*100000)); out.writeInt((int)Math.round(p.lon*100000));
            out.writeShort(p.heading);out.writeShort(p.events);
            out.writeLong(p.deployments);out.writeLong(p.coverage);
            for(Point q:row) if(q!=null) {
                out.writeShort(q.windows);out.writeShort(q.slotHits);
                out.writeByte(q.level);out.writeByte(q.percent);
            }
        }
        out.writeByte(0);
    }

    static final class Expired extends IOException {
        private static final long serialVersionUID=1L;
        final long at;
        Expired(long at) { super("forecast expired"); this.at=at; }
    }

    static final class Batch {
        final long at;
        long sampledAt;
        int sites;
        // The audit for the date of parsing. Each slot is validated against its own date.
        RadarModel.Verification verification;
        final boolean evidence;
        private final int firstDay;
        private final long start,end;
        final List<List<Point>> slots;
        Batch(long at,int schema,long sampledAt){
            this.at=at;
            this.sampledAt=sampledAt;
            this.evidence=schema!=RadarModel.FEED;
            int days=schema==RANGE?2:1;
            firstDay=RadarModel.day(at);
            LocalDate first=LocalDate.ofEpochDay(firstDay);
            start=schema==RANGE?at:Math.max(at-300000L,first.atStartOfDay(RadarModel.ZONE).toInstant().toEpochMilli());
            long midnight=first.plusDays(days).atStartOfDay(RadarModel.ZONE).toInstant().toEpochMilli();
            end=schema==RANGE?Math.min(midnight,sampledAt+RANGE_LIFETIME):midnight;
            slots=new ArrayList<>(6*days);
            for(int i=0;i<6*days;i++) slots.add(new ArrayList<>());
        }
        boolean multiDay() { return slots.size()==12; }
        boolean covers(long now) { return now>=start && now<end; }
        long expiresAt() { return end; }
        List<Point> current(long now) {
            if(!covers(now)) return Collections.emptyList();
            return slots.get(6*(RadarModel.day(now)-firstDay)+RadarModel.slot(now));
        }
        private void summary(DataInputStream in,int day) throws IOException {
            if(in.readInt()!=SUMMARY) throw new IOException("forecast summary");
            sampledAt=in.readLong();
            sites=RadarModel.count(in,RadarModel.MAX);
            if(sampledAt<0 || sampledAt>at+300000L || (sites>0 && sampledAt==0))
                throw new IOException("forecast sampling time");
            verification=RadarModel.Verification.read(in,day);
            verify(verification);
        }
        private void verify(RadarModel.Verification audit) throws IOException {
            int offset=6*(audit.day-firstDay);
            for(int i=offset;i<offset+6;i++) {
                List<Point> slot=slots.get(i);
                if(slot.size()>sites) throw new IOException("forecast site count");
                for(Point p:slot) if(p.percent>0 && !audit.allows(p.percent))
                    throw new IOException("unverified forecast percentage");
            }
        }
        private void readRows(DataInputStream in,int day) throws IOException {
            int anchors=0;
            for(int flags;(flags=in.readUnsignedByte())!=0;) {
                if(flags>63) throw new IOException("forecast slots");
                if(multiDay() && ++anchors>sites) throw new IOException("forecast site count");
                double y=in.readInt()/100000.0,x=in.readInt()/100000.0;
                int h=in.readShort(),e=in.readUnsignedShort();
                long deployments=in.readLong(),coverage=in.readLong();
                for(int i=0;i<6;i++) if((flags&(1<<i))!=0) {
                    int w=in.readUnsignedShort(),hits=in.readUnsignedShort();
                    add(day,i,y,x,h,e,w,in.readUnsignedByte(),in.readUnsignedByte(),hits,deployments,coverage);
                }
            }
        }
        private void add(int day,int slot,double lat,double lon,int heading,int events,
                         int windows,int level,int percent,int hits,long deployments,long coverage) throws IOException {
            List<Point> points=slots.get(6*(day-firstDay)+slot);
            if(points.size()>=MAX_POINTS || !RadarModel.valid(lat,lon) || heading< -1 || heading>359 ||
                    events<3 || events>RadarModel.RETAIN || windows<4 || windows>RadarModel.RETAIN ||
                    level<1 || level>3 || percent>95 || percent%5!=0 || (percent!=0 && (windows<28 || events<5)) ||
                    (percent!=0 && (percent<10 || level==1 && percent>20 || level==2 && (percent<20 || percent>40)
                            || level==3 && percent<40)) ||
                    hits>windows || deployments>>>60!=0 || coverage>>>60!=0 || Long.bitCount(deployments)>events)
                throw new IOException("invalid forecast");
            points.add(new Point(lat,lon,heading,events,windows,level,percent,
                    day,slot,hits,deployments,coverage,true));
        }
    }

    /** Also bound compressed input when restoring the on-device cache. The
     * independent point limits protect against highly compressible rows. */
    private static final class Limited extends FilterInputStream {
        private int remaining=MAX_RANGE_BYTES;
        Limited(InputStream raw) { super(raw); }
        @Override public int read() throws IOException {
            int b=super.read();
            if(b!=-1 && --remaining<0) throw new IOException("forecast size");
            return b;
        }
        @Override public int read(byte[] b,int off,int len) throws IOException {
            if(remaining<0) throw new IOException("forecast size");
            int n=super.read(b,off,Math.min(len,remaining+1));
            if(n>0 && (remaining-=n)<0) throw new IOException("forecast size");
            return n;
        }
        void checkEnd() throws IOException {
            // GZIPInputStream may stop at a member boundary and ignore extra bytes.
            if(remaining<0 || read()!=-1) throw new IOException("forecast trailing data");
        }
    }

    static Batch parse(InputStream raw,long now) throws IOException {
        Limited bytes=new Limited(raw);
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(bytes)))) {
            int schema=in.readInt();
            if(schema!=RadarModel.FEED && schema!=EVIDENCE && schema!=RANGE) throw new IOException("forecast schema");
            long at=in.readLong();
            if(at<=0 || at>now+(schema==RANGE?0:300000L)) throw new IOException("forecast date");
            long latest=schema==RANGE?in.readLong():0;
            if(schema==RANGE && (latest<=0 || latest>at || at-latest>=RANGE_LIFETIME))
                throw new IOException("forecast sampling time");
            Batch batch=new Batch(at,schema,latest);
            int day=batch.firstDay;
            if(now<batch.start) throw new IOException("forecast date");
            if(schema==RANGE) {
                batch.sites=RadarModel.count(in,RadarModel.MAX);
                for(int target=day;target<=day+1;target++) {
                    if(in.readInt()!=target) throw new IOException("forecast target date");
                    RadarModel.Verification audit=RadarModel.Verification.read(in,target);
                    batch.readRows(in,target);
                    batch.verify(audit);
                    if(target==RadarModel.day(now)) batch.verification=audit;
                }
            } else if(schema==EVIDENCE) {
                batch.readRows(in,day);
                batch.summary(in,day);
            } else {
                for(int i=0;i<6;i++) for(int n=RadarModel.count(in,MAX_POINTS);n>0;n--) {
                    double y=in.readInt()/100000.0,x=in.readInt()/100000.0;
                    batch.add(day,i,y,x,in.readShort(),in.readUnsignedShort(),in.readUnsignedShort(),
                            in.readUnsignedByte(),in.readUnsignedByte(),-1,0,0);
                }
            }
            if(in.read()!=-1) throw new IOException("forecast trailing data");
            bytes.checkEnd();
            // Only a complete, otherwise valid older forecast can signal a clean expiry.
            if(!batch.covers(now)) throw new Expired(at);
            for(int i=0;i<batch.slots.size();i++) batch.slots.set(i,Collections.unmodifiableList(batch.slots.get(i)));
            return batch;
        }
    }
}
