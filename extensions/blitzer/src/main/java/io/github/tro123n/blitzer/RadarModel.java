package io.github.tro123n.blitzer;

import java.io.*;
import java.time.*;
import java.util.*;
import java.util.zip.*;

/** Same chronological estimator on device and in the publisher. No Android or network dependency.
 * Target: mobile report in the first accepted snapshot of a four-hour period, given coverage.
 * A missing snapshot is never a negative. Discovery day is excluded from fitting and validation. */
final class RadarModel {
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    static final int RETAIN = 730, RADIUS = 20, MAX = 250000, STATE = 0x4d523102, FEED = 0x4d524601;
    // Private publisher checkpoint with a bounded long-term prior. Device
    // checkpoints and the two public feed formats remain backwards compatible.
    private static final int ARCHIVED_STATE = 0x4d523103;
    static final long DAY = 86400000L;
    static final double MAX_ADVANTAGE = 30;
    static int day(long at) { return (int)Instant.ofEpochMilli(at).atZone(ZONE).toLocalDate().toEpochDay(); }
    static int slot(long at) { return Instant.ofEpochMilli(at).atZone(ZONE).getHour()/4; }
    static int weekday(int day) { return Math.floorMod(day+3,7); }
    static int zone(double x) { return (int)Math.floor(x*5 + 1e-8); }
    static long cell(double lat,double lon) { return ((long)zone(lat)<<32) ^ (zone(lon)&0xffffffffL); }
    static boolean valid(double lat,double lon) { return Math.abs(lat)<85 && Math.abs(lon)<=180 && (lat!=0 || lon!=0); }
    static double distance2(double lat,double lon,double y,double x) {
        double dy=(lat-y)*111195, dx=(lon-x)*111195*Math.cos(Math.toRadians(lat));
        return dx*dx+dy*dy;
    }
    private static final java.util.regex.Pattern HOUSE=java.util.regex.Pattern.compile(
            "(str|weg|allee|platz|ring|gasse|damm)\\s+[0-9]{1,4}[a-z]?$");
    static int street(String name) {
        if (name==null || name.isEmpty()) return 0;
        String street=name.toLowerCase(Locale.ROOT).replace("ß","ss").replace("strasse","str")
                .replace(".","").trim();
        if(street.equals("-") || street.equals("?") || street.equals("unbekannt") || street.equals("unknown")) return 0;
        // A house number can change when a marker is placed on the next plot.
        // Never strip route numbers such as B 1 or A 40.
        return HOUSE.matcher(street).replaceFirst("$1").replace(" ","").hashCode();
    }
    static final class Hit {
        final double lat,lon;
        final long id;
        final int road,heading;
        final boolean confirmed;
        Hit(double lat,double lon,long id,int road,int heading,boolean confirmed) {
            this.lat=lat;this.lon=lon;this.id=id;this.road=road;this.heading=heading;this.confirmed=confirmed;
        }
    }

    /** Chronological, sparse, six bytes per observed day, including gaps without polling.
     * Each site is updated in ascending order. Avoid a map entry and boxed numbers per day. */
    static final class History {
        private int[] days=new int[4];
        private short[] masks=new short[4];
        private int size;
        int size(){return size;}
        int day(int i){return days[i];}
        int bits(int i){return masks[i];}
        int lastBits(int day){return size>0 && days[size-1]==day ? masks[size-1] : 0;}
        void put(int day,int value) {
            if(value<0 || value>16383 || size>0 && day<days[size-1]) throw new IllegalArgumentException("day order");
            if(size==0 || day!=days[size-1]) {
                if(size==days.length) {
                    days=Arrays.copyOf(days,size*2);
                    masks=Arrays.copyOf(masks,size*2);
                }
                days[size++]=day;
            }
            masks[size-1]=(short)value;
        }
        History copy() {
            History h=new History();
            h.days=Arrays.copyOf(days,size);
            h.masks=Arrays.copyOf(masks,size);
            h.size=size;
            return h;
        }
        void prune(int cutoff) {
            int n=0;
            while(n<size && days[n]<cutoff)n++;
            if(n==0)return;
            size-=n;
            System.arraycopy(days,n,days,0,size);
            System.arraycopy(masks,n,masks,0,size);
        }
    }

    static final class Site {
        // Anchor never moves: chained 19-metre offsets cannot migrate a site down a road.
        final double lat,lon;
        final int first;
        int road,heading;
        long last, lastId;
        // Completed observations older than the rolling history. Counts by
        // four-hour period, then positive counts. Never sufficient to unlock a dot.
        int[] earlier;
        void retire(int cutoff) {
            for(int i=0;i<history.size() && history.day(i)<cutoff;i++) {
                int bits=history.bits(i);
                if(history.day(i)==first || (bits&63)==0) continue;
                if(earlier==null) earlier=new int[12];
                for(int slot=0;slot<6;slot++) if((bits&(1<<slot))!=0) {
                    earlier[slot]++;
                    if((bits&(64<<slot))!=0) earlier[slot+6]++;
                }
            }
        }
        // Low six bits: observed periods. Next six: reports. 12: new deployment, 13: confirmed.
        final History history = new History();
        Site(double lat,double lon,int first,int road,int heading) {
            this.lat=lat;this.lon=lon;this.first=first;this.road=road;this.heading=heading;
        }
        boolean matches(Hit h) {
            if (road!=0 && h.road!=0 && road!=h.road) return false;
            return heading<0 || h.heading<0 || Math.abs(Math.IEEEremainder(h.heading-heading,360))<=60;
        }
        void record(int day,int slot,long at,Hit h,boolean covered) {
            int bits=history.lastBits(day), flag=1<<slot;
            if (covered && (bits&flag)==0) bits|=flag | (h!=null ? flag<<6 : 0);
            if (h!=null && at>=last) {
                if (last==0 || (at-last>=8*3600000L && (lastId!=h.id || h.id==0 || at-last>7*DAY)))
                    bits|=4096;
                if (h.confirmed) bits|=8192;
                if (road==0) road=h.road;
                if (heading<0) heading=h.heading;
                last=at; lastId=h.id;
            }
            history.put(day,bits);
        }
    }
    final Map<Long,List<Site>> cells=new HashMap<>();
    private final Map<Long,List<Site>> grid=new HashMap<>();
    final Map<Long,Long> clocks=new HashMap<>();
    private final int limit;
    RadarModel(){this(MAX);}
    RadarModel(int limit){this.limit=limit;}
    int sites;
    // Two series (all sampled cells, Duisburg 20 km). Unique sites reported, observed
    // site-windows, checks, squared loss and reference loss, per Berlin day.
    final TreeMap<Integer,double[]> days=new TreeMap<>();
    private void daily(Site s,int date,boolean hit,boolean window,Score score) {
        if(!hit && !window) return;
        double[] a=days.computeIfAbsent(date,k->new double[10]);
        int end=distance2(51.4344,6.7623,s.lat,s.lon)<=400000000 ? 10 : 5;
        for(int i=0;i<end;i+=5) {
            if(hit && (s.last==0 || day(s.last)!=date)) a[i]++;
            if(window) a[i+1]++;
            if(score!=null && score.days>=8 && score.windows>=4) {
                a[i+2]++;
                a[i+3]+=sq(score.chance-(hit?1:0));
                a[i+4]+=sq(score.base-(hit?1:0));
            }
        }
    }
    long samples, reports, evaluations, positives, overflow, updates;
    double baseLoss, contextLoss, actualLoss, advantage;
    final long[] predicted=new long[10], observed=new long[10];
    final double[] probability=new double[10];
    private static long key(int y,int x) { return ((long)y<<32)^(x&0xffffffffL); }
    private static int tile(double v) { return (int)Math.floor(v*500); }
    private void index(Site s) {
        grid.computeIfAbsent(key(tile(s.lat),tile(s.lon)),k->new ArrayList<>()).add(s);
        cells.computeIfAbsent(cell(s.lat,s.lon),k->new ArrayList<>()).add(s);
        sites++;
    }
    // Nearby setups on the same straight street can move between visits.
    // Never let these widen the original anchor, cross a cell or bridge two known sites.
    private static boolean sameSegment(Site s,Hit h,int today) {
        if(s.road==0 || s.road!=h.road || s.last==0
                || cell(h.lat,h.lon)!=cell(s.lat,s.lon)
                || s.heading>=0 && h.heading>=0 && Math.abs(Math.IEEEremainder(h.heading-s.heading,360))>20
                || (day(s.last)>=today && (h.id==0 || s.lastId!=h.id))) return false;
        double north=(h.lat-s.lat)*111195;
        double east=(h.lon-s.lon)*111195*Math.cos(Math.toRadians(s.lat));
        // The source often has a street but no bearing. Permit a shorter
        // displacement on different days, still requiring a unique anchor.
        if((s.heading<0 || h.heading<0) && north*north+east*east>40*40) return false;
        for(int angle:new int[]{s.heading,h.heading}) {
            if(angle<0) continue;
            double axis=Math.toRadians(angle);
            if(Math.abs(east*Math.cos(axis)-north*Math.sin(axis))>9) return false;
        }
        return true;
    }

    private Site find(Hit h,int today,boolean allowSection) {
        int y=tile(h.lat),x=tile(h.lon);
        Site pick=null,segment=null;
        boolean ambiguous=false;
        double best=RADIUS*RADIUS;
        for(int i=y-1;i<=y+1;i++) for(int j=x-2;j<=x+2;j++) {
            List<Site> list=grid.get(key(i,j));
            if(list==null) continue;
            for(Site s:list) {
                double d=distance2(h.lat,h.lon,s.lat,s.lon);
                if(d<=best && s.matches(h)) { best=d;pick=s; }
                else if(allowSection && pick==null && d>RADIUS*RADIUS && d<=60*60
                        && sameSegment(s,h,today)) {
                    if(segment!=null) ambiguous=true;
                    segment=s;
                }
            }
        }
        return pick!=null || ambiguous ? pick : segment;
    }

    private void include(Map<Site,Hit> present,Site s,Hit h,int today) {
        if(s==null) {
            if(sites>=limit) { overflow++;return; }
            s=new Site(h.lat,h.lon,today,h.road,h.heading);
            index(s);
        }
        Hit old=present.get(s);
        if(old==null || (!old.confirmed && h.confirmed)) present.put(s,h);
    }

    /** Source time must advance per home cell. Only that cell may establish an absence.
     * Accept neighboring positive hits at a border, never borrow their coverage. */
    boolean ingest(long at,double lat,double lon,List<Hit> hits,boolean complete) {
        return ingest(at,lat,lon,hits,complete ? Double.POSITIVE_INFINITY : 0);
    }
    boolean ingest(long at,double lat,double lon,List<Hit> hits,double reach) {
        long area=cell(lat,lon);
        if (!valid(lat,lon) || at<=clocks.getOrDefault(area,0L)) return false;
        int today=day(at), period=slot(at);
        Map<Site,Hit> present=new LinkedHashMap<>();
        // Resolve direct matches before considering moved setups. A later row at the
        // original pole must win regardless of the database's unspecified row order.
        Map<Site,List<Hit>> shifted=null;
        for(Hit h:hits) {
            if(!valid(h.lat,h.lon)) continue;
            Site s=find(h,today,true);
            // An observation just outside this cell can still belong to an anchor inside it.
            if(cell(h.lat,h.lon)!=area && (s==null || cell(s.lat,s.lon)!=area)) continue;
            if(s!=null && distance2(h.lat,h.lon,s.lat,s.lon)>RADIUS*RADIUS) {
                if(shifted==null) shifted=new LinkedHashMap<>();
                shifted.computeIfAbsent(s,key->new ArrayList<>()).add(h);
            } else include(present,s,h,today);
        }
        if(shifted!=null) for(Map.Entry<Site,List<Hit>> group:shifted.entrySet()) {
            Site candidate=group.getKey();
            boolean unique=group.getValue().size()==1 && !present.containsKey(candidate);
            for(Hit h:group.getValue()) {
                Site direct=find(h,today,false);
                include(present,direct!=null || !unique ? direct : candidate,h,today);
            }
        }
        if(present.isEmpty() && (reach<=0 || !cells.containsKey(area))) return false;
        clocks.put(area,at);
        updates++;
        List<Site> local=cells.get(area);
        if(reach>0 && local!=null) for(Site s:local)
            if(distance2(lat,lon,s.lat,s.lon)<=reach*reach) present.putIfAbsent(s,null);
        // Freeze the mixture until all sites in this snapshot have been evaluated.
        double blend=blend(), delta=0;
        for(Map.Entry<Site,Hit> pair:present.entrySet()) {
            Site s=pair.getKey();
            if(s.last>at || (s.history.size()>0 && today<s.history.day(s.history.size()-1))) continue;
            Hit h=pair.getValue();
            int mask=s.history.lastBits(today);
            boolean covered=reach>0 && distance2(lat,lon,s.lat,s.lon)<=reach*reach && cell(s.lat,s.lon)==area
                    && (h==null || distance2(lat,lon,h.lat,h.lon)<=reach*reach);
            boolean window=covered && (mask&(1<<period))==0;
            Score before=null;
            if(window && s.first<today) {
                samples++;
                if(h!=null) reports++;
                before=score(s,today,period,blend);
                if(before.days>=8 && before.windows>=4) delta+=validate(before,h!=null);
                // Only forecasts eligible to be shown as numbers go into the display audit.
                // This is the first independent sample in this slot, before recording it.
                if(before.numeric() && before.level()!=0 && today-day(s.last)<=90)
                    audit(today,before.rounded(),h!=null);
            }
            daily(s,today,h!=null,window,before);
            s.record(today,period,at,h,covered);
        }
        // Keep evidence for switching models bounded. Otherwise a past year of predictable
        // deployments can outweigh months of change. Full diagnostic losses stay uncapped.
        advantage=Math.max(-MAX_ADVANTAGE,Math.min(MAX_ADVANTAGE,advantage+delta));
        return true;
    }

    // Exponential weighting of two competing forecasts by their prior squared errors.
    double blend() {
        return 1/(1+Math.exp(Math.max(-5,Math.min(5,-0.5*advantage))));
    }
    private double validate(Score f,boolean yes) {
        int target=yes?1:0;
        evaluations++; positives+=target;
        double base=sq(f.base-target),time=sq(f.context-target);
        baseLoss+=base; contextLoss+=time; actualLoss+=sq(f.chance-target);
        int bin=Math.min(9,(int)(f.chance*10));
        predicted[bin]++; observed[bin]+=target; probability[bin]+=f.chance;
        return base-time;
    }
    double calibrationError() {
        double n=0;
        for(int i=0;i<10;i++) n+=Math.abs(observed[i]-probability[i]);
        return n/Math.max(1,evaluations);
    }
    /** Display validation is separate from the lifetime diagnostic bins above. Compare
     * the actual rounded percentages with the first sampled outcome, ignoring today's
     * observations. A single busy day and years of obsolete data cannot qualify a band. */
    static final int VALIDATION_DAYS=180;
    static final class Verification {
        final int day;
        final int[] checked=new int[20], found=new int[20], dates=new int[20];
        Verification(int day) {this.day=day;}
        boolean allows(int percent) {
            if(percent<10 || percent>95 || percent%5!=0) return false;
            int i=percent/5;
            return checked[i]>=100 && dates[i]>=14 &&
                    Math.abs(100L*found[i]-(long)percent*checked[i])<=5L*checked[i];
        }
        void write(DataOutputStream out) throws IOException {
            for(int i=2;i<20;i++) {
                out.writeInt(checked[i]);out.writeInt(found[i]);out.writeByte(dates[i]);
            }
        }
        static Verification read(DataInputStream in,int day) throws IOException {
            Verification v=new Verification(day);
            for(int i=2;i<20;i++) {
                int n=count(in,MAX*6*VALIDATION_DAYS);
                v.checked[i]=n;
                v.found[i]=count(in,n);
                int dates=in.readUnsignedByte();
                if(dates>VALIDATION_DAYS || dates>n || (dates==0)!=(n==0) || n>dates*MAX*6)
                    throw new IOException("radar verification");
                v.dates[i]=dates;
            }
            return v;
        }
    }

    private final TreeMap<Integer,int[]> audits=new TreeMap<>();
    private Verification previous;
    void audit(int date,int percent,boolean found) {
        int i=percent/5;
        int[] row=audits.computeIfAbsent(date,d->new int[40]);
        row[i]++;
        if(found) row[20+i]++;
        if(previous!=null && date<previous.day) previous=null;
    }
    Verification verification(int day) {
        if(previous!=null && previous.day==day) return previous;
        Verification v=new Verification(day);
        for(int[] row:audits.subMap(day-VALIDATION_DAYS,true,day,false).values()) {
            for(int i=2;i<20;i++) if(row[i]>0) {
                v.checked[i]+=row[i];v.found[i]+=row[20+i];v.dates[i]++;
            }
        }
        return previous=v;
    }

    private static double sq(double x) { return x*x; }
    static final class Score {
        int days, windows, events, confirmed, hitDays, slotHits;
        // Bit 0 = yesterday in Berlin. A recurrence outside a complete sample is still evidence
        // of a deployment, but does not expand measured coverage or train a probability.
        long deployments, coverage;
        double base,context,chance,weight;
        boolean recurring() { return days>=8 && events>=3 && (confirmed>=1 || events>=5) && hitDays>=2; }
        boolean ready() { return recurring() && windows>=4 && weight>=3; }
        boolean numeric() { return ready() && windows>=28 && events>=5 && weight>=14; }
        int rounded() { return Math.max(10,Math.min(95,5*(int)Math.round(20*chance))); }
        int level() { return !ready() || chance<0.08 ? 0 : chance<0.20 ? 1 : chance<0.40 ? 2 : 3; }
    }
    static final double[] DECAY=new double[RETAIN+1];
    static { for(int i=0;i<=RETAIN;i++) DECAY[i]=Math.pow(.5,i/120.0); }
    static Score score(Site s,int day,int slot,double mix) {
        Score f=new Score();
        double total=0,yes=0,inSlot=0,similar=0,similarYes=0;
        int wd=weekday(day);
        for(int i=0;i<s.history.size();i++) {
            int d=s.history.day(i), age=day-d, mask=s.history.bits(i);
            if(age<1 || age>RETAIN) continue;
            if(age<=60) {
                if((mask&4096)!=0) f.deployments|=1L<<(age-1);
                if((mask&63)!=0) f.coverage|=1L<<(age-1);
            }
            if((mask&4096)!=0) f.events++;
            if((mask&8192)!=0) f.confirmed++;
            if(d==s.first) continue;
            double w=DECAY[age];
            int n=Integer.bitCount(mask&63), k=Integer.bitCount((mask>>6)&63);
            if(n==0) continue;
            f.days++;
            // Each calendar day contributes at most one unit regardless of polling frequency.
            total+=w;yes+=w*k/n;
            if(k>0) f.hitDays++;
            if((mask&(1<<slot))==0) continue;
            f.windows++;f.weight+=w;
            boolean found=(mask&(64<<slot))!=0;
            if(found) { inSlot+=w; f.slotHits++; }
            int past=weekday(d);
            double cw=w*(wd==past?1:(wd<5)==(past<5)?.35:.08);
            similar+=cw;
            if(found) similarYes+=cw;
        }
        // Regularise rare events with a weak prior, then partially pool time and weekday estimates.
        f.base=(yes+0.5)/(total+5);
        // At a still active site, older years add at most four equivalent
        // observations in the same slot. Current coverage and calibration
        // thresholds are intentionally based on recent observations alone.
        double prior=0,oldYes=0;
        if(s.earlier!=null && s.earlier[slot]>0) {
            int old=s.earlier[slot];
            prior=Math.min(4,old/30.0);
            oldYes=prior*s.earlier[slot+6]/old;
        }
        double byTime=(inSlot+6*f.base+oldYes)/(f.weight+6+prior);
        f.context=(similarYes+5*byTime)/(similar+5);
        f.chance=f.base+mix*(f.context-f.base);
        return f;
    }
    void prune(long now) { prune(now,false); }
    private boolean longTerm;
    void prune(long now,boolean preserveEarlier) {
        longTerm|=preserveEarlier;
        int cutoff=day(now)-RETAIN;
        days.headMap(cutoff).clear();
        audits.headMap(day(now)-VALIDATION_DAYS).clear();
        previous=null;
        List<Site> keep=new ArrayList<>();
        for(List<Site> list:cells.values()) for(Site s:list) {
            if(longTerm) s.retire(cutoff);
            s.history.prune(cutoff);
            if(s.last>=now-RETAIN*DAY && s.history.size()>0) keep.add(s);
        }
        cells.clear();grid.clear();sites=0;
        for(Site s:keep) index(s);
        clocks.values().removeIf(t->t<now-RETAIN*DAY);
    }

    // Private state only. Published data contains only derived aggregates and no report IDs.
    void save(OutputStream raw) throws IOException {
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(raw)))) {
            // Stay readable by the previous publisher until the first
            // observation actually ages out of the rolling history.
            boolean older=longTerm && cells.values().stream().anyMatch(
                    group->group.stream().anyMatch(s->s.earlier!=null));
            out.writeInt(older?ARCHIVED_STATE:STATE);
            for(long x:new long[]{samples,reports,evaluations,positives,overflow,updates}) out.writeLong(x);
            for(double x:new double[]{baseLoss,contextLoss,actualLoss,advantage}) out.writeDouble(x);
            for(int i=0;i<10;i++){out.writeLong(predicted[i]);out.writeLong(observed[i]);out.writeDouble(probability[i]);}
            out.writeInt(clocks.size());
            for(Map.Entry<Long,Long> e:clocks.entrySet()){out.writeLong(e.getKey());out.writeLong(e.getValue());}
            out.writeInt(sites);
            for(List<Site> list:cells.values()) for(Site s:list) {
                out.writeDouble(s.lat);out.writeDouble(s.lon);out.writeInt(s.first);
                out.writeInt(s.road);out.writeInt(s.heading);out.writeLong(s.last);out.writeLong(s.lastId);
                if(older) {
                    out.writeBoolean(s.earlier!=null);
                    if(s.earlier!=null) for(int n:s.earlier) out.writeInt(n);
                }
                out.writeInt(s.history.size());
                for(int i=0;i<s.history.size();i++){out.writeInt(s.history.day(i));out.writeShort(s.history.bits(i));}
            }
            out.writeByte(2);
            out.writeInt(days.size());
            for(Map.Entry<Integer,double[]> entry:days.entrySet()){
                out.writeInt(entry.getKey());
                for(double n:entry.getValue()) out.writeDouble(n);
            }
            out.writeInt(audits.size());
            for(Map.Entry<Integer,int[]> entry:audits.entrySet()) {
                out.writeInt(entry.getKey());
                for(int n:entry.getValue()) out.writeInt(n);
            }
        }
    }
    /** Both the checkpoint and the public CSV use nested regional totals. A checked
     * prediction needs a window, and a squared error contributes at most one. A site
     * at the edge can be reported outside coverage, so sites may exceed windows. */
    static void validateDay(double[] values) throws IOException {
        for(int i=0;i<10;i++) {
            double x=values[i];
            int column=i%5, start=i-column;
            double bound=column==0?MAX:column==1?6*MAX:column==2?values[start+1]:values[start+2];
            if(!(x>=0 && x<=bound) || column<3 && x!=Math.rint(x) ||
                    i>=5 && x>values[i-5]+(column>=3?1e-8:0))
                throw new IOException("inconsistent radar daily value");
        }
    }

    static RadarModel load(InputStream raw) throws IOException {
        return load(raw,MAX);
    }
    static RadarModel load(InputStream raw,int limit) throws IOException {
        RadarModel m=new RadarModel(limit);
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
            int version=in.readInt();
            m.longTerm=version==ARCHIVED_STATE;
            if(!m.longTerm && version!=STATE) throw new IOException("radar schema");
            m.samples=in.readLong();m.reports=in.readLong();m.evaluations=in.readLong();m.positives=in.readLong();
            m.overflow=in.readLong();m.updates=in.readLong();
            m.baseLoss=in.readDouble();m.contextLoss=in.readDouble();m.actualLoss=in.readDouble();m.advantage=in.readDouble();
            if(!(Math.abs(m.advantage)<=MAX_ADVANTAGE)) throw new IOException("radar weights");
            for(int i=0;i<10;i++){m.predicted[i]=in.readLong();m.observed[i]=in.readLong();m.probability[i]=in.readDouble();}
            for(int n=count(in,200000);n>0;n--) m.clocks.put(in.readLong(),in.readLong());
            for(int n=count(in,limit);n>0;n--) {
                Site s=new Site(in.readDouble(),in.readDouble(),in.readInt(),in.readInt(),in.readInt());
                if(!valid(s.lat,s.lon)) throw new IOException("radar coordinate");
                s.last=in.readLong();s.lastId=in.readLong();
                if(m.longTerm && in.readBoolean()) {
                    s.earlier=new int[12];
                    for(int i=0;i<12;i++) s.earlier[i]=count(in,i<6?Integer.MAX_VALUE:s.earlier[i-6]);
                }
                for(int j=count(in,RETAIN+2);j>0;j--) {
                    int d=in.readInt(),bits=in.readUnsignedShort();
                    if(bits>16383 || d<s.first || (s.history.size()>0 && d<=s.history.day(s.history.size()-1)))
                        throw new IOException("radar history");
                    s.history.put(d,bits);
                }
                m.index(s);
            }
            int schema=in.read();
            if(schema==1 || schema==2) {
                for(int n=count(in,RETAIN+2);n>0;n--){
                    int date=in.readInt();
                    double[] a=new double[10];
                    for(int i=0;i<10;i++) a[i]=in.readDouble();
                    validateDay(a);
                    if(m.days.put(date,a)!=null) throw new IOException("duplicate day");
                }
                // V1 checkpoints intentionally start with an empty audit. The original
                // aggregate bins cannot reconstruct eligible predictions after the fact.
                if(schema==2) for(int n=count(in,RETAIN+2);n>0;n--) {
                    int date=in.readInt();
                    int[] row=new int[40];
                    for(int i=0;i<40;i++) row[i]=count(in,i<20?MAX*6:row[i-20]);
                    if(m.audits.put(date,row)!=null) throw new IOException("duplicate audit date");
                }
                if(in.read()!=-1) throw new IOException("radar trailing bytes");
            } else if(schema==-1) {
                // Older checkpoints only record one result per window.
                for(List<Site> list:m.cells.values()) for(Site site:list) {
                    long last=site.last;
                    site.last=0;
                    for(int i=0;i<site.history.size();i++){
                        int mask=site.history.bits(i),date=site.history.day(i);
                        if((mask&16320)!=0) m.daily(site,date,true,false,null);
                        for(int j=Integer.bitCount(mask&63);j>0;j--) m.daily(site,date,false,true,null);
                    }
                    site.last=last;
                }
            } else throw new IOException("radar trailing bytes");
        }
        return m;
    }
    static int count(DataInputStream in,int max) throws IOException {
        int n=in.readInt();
        if(n<0 || n>max) throw new IOException("radar length");
        return n;
    }
}
