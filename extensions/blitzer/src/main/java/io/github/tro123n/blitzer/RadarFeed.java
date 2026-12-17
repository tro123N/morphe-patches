package io.github.tro123n.blitzer;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** A daily forecast, not a historical dump. All six periods are scored before today's outcomes. */
final class RadarFeed {
    static final int MAX_POINTS=30000;
    private static final int EVIDENCE=0x4d524602;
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
        int bin=Math.min(9,(int)(10*f.chance));
        // Numerical estimates need both sufficient local support and prior calibration in this risk band.
        boolean calibrated=m.predicted[bin]>=100 &&
                Math.abs(m.probability[bin]-m.observed[bin])<=.05*m.predicted[bin];
        int percent=f.numeric() && calibrated ? Math.max(5,Math.min(95,5*(int)Math.round(20*f.chance))) : 0;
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
        int day=RadarModel.day(at);
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(raw)))) {
            out.writeInt(EVIDENCE); out.writeLong(at);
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
    }

    static final class Batch {
        final long at;
        final boolean evidence;
        final List<List<Point>> slots=new ArrayList<>(6);
        Batch(long at,boolean evidence){
            this.at=at;
            this.evidence=evidence;
            for(int i=0;i<6;i++) slots.add(new ArrayList<>());
        }
        List<Point> current(long now) {
            return RadarModel.day(at)==RadarModel.day(now) && now>=at-300000L ?
                    slots.get(RadarModel.slot(now)) : Collections.emptyList();
        }
        private void add(int day,int slot,double lat,double lon,int heading,int events,
                         int windows,int level,int percent,int hits,long deployments,long coverage) throws IOException {
            List<Point> points=slots.get(slot);
            if(points.size()>=MAX_POINTS || !RadarModel.valid(lat,lon) || heading< -1 || heading>359 ||
                    events<3 || events>RadarModel.RETAIN || windows<4 || windows>RadarModel.RETAIN ||
                    level<1 || level>3 || percent>95 || percent%5!=0 || (percent!=0 && (windows<28 || events<5)) ||
                    hits>windows || deployments>>>60!=0 || coverage>>>60!=0 || Long.bitCount(deployments)>events)
                throw new IOException("invalid forecast");
            points.add(new Point(lat,lon,heading,events,windows,level,percent,
                    day,slot,hits,deployments,coverage,true));
        }
    }
    static Batch parse(InputStream raw,long now) throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
            int schema=in.readInt();
            if(schema!=RadarModel.FEED && schema!=EVIDENCE) throw new IOException("forecast schema");
            long at=in.readLong();
            int day=RadarModel.day(at);
            if(at>now+300000L || day!=RadarModel.day(now)) throw new IOException("forecast date");
            Batch batch=new Batch(at,schema==EVIDENCE);
            if(schema==EVIDENCE) {
                for(int flags;(flags=in.readUnsignedByte())!=0;) {
                    if(flags>63) throw new IOException("forecast slots");
                    double y=in.readInt()/100000.0,x=in.readInt()/100000.0;
                    int h=in.readShort(),e=in.readUnsignedShort();
                    long deployments=in.readLong(),coverage=in.readLong();
                    for(int i=0;i<6;i++) if((flags&(1<<i))!=0) {
                        int w=in.readUnsignedShort(),hits=in.readUnsignedShort();
                        batch.add(day,i,y,x,h,e,w,in.readUnsignedByte(),in.readUnsignedByte(),hits,deployments,coverage);
                    }
                }
            } else {
                for(int i=0;i<6;i++) for(int n=RadarModel.count(in,MAX_POINTS);n>0;n--) {
                    double y=in.readInt()/100000.0,x=in.readInt()/100000.0;
                    batch.add(day,i,y,x,in.readShort(),in.readUnsignedShort(),in.readUnsignedShort(),
                            in.readUnsignedByte(),in.readUnsignedByte(),-1,0,0);
                }
            }
            if(in.read()!=-1) throw new IOException("forecast trailing data");
            for(int i=0;i<6;i++) batch.slots.set(i,Collections.unmodifiableList(batch.slots.get(i)));
            return batch;
        }
    }
}
