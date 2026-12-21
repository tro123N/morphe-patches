package io.github.tro123n.blitzer;

import java.io.*;
import java.util.*;
import java.time.*;
import static io.github.tro123n.blitzer.DownloadTest.check;

/** Deterministic generated observations only. Never packaged or published. */
public final class RadarTest {
    static final double Y=51.45, X=6.75;
    static final LocalDate DATE=LocalDate.of(2024,1,1);
    static long at(int d,int h){return DATE.plusDays(d).atTime(h,15).atZone(RadarModel.ZONE).toInstant().toEpochMilli();}
    static RadarModel.Hit hit(long id,double shift,int road,int angle){
        return new RadarModel.Hit(Y+shift/111195,X,id,road,angle,true);
    }
    static void scan(RadarModel m,int day,int hour,boolean yes){
        m.ingest(at(day,hour),Y,X,yes?Collections.singletonList(hit(day+1,0,1,90)):Collections.emptyList(),true);
    }
    static RadarModel.Site first(RadarModel m){return m.cells.get(RadarModel.cell(Y,X)).get(0);}
    static void reject(byte[] data,long now,String label) {
        try {RadarFeed.parse(new ByteArrayInputStream(data),now);check(label,false);}
        catch(IOException expected){check(label,true);}
    }
    private static void expired(byte[] data,long now,long issue) throws IOException {
        try {
            RadarFeed.parse(new ByteArrayInputStream(data),now);
            check("out-of-date forecast accepted",false);
        } catch(RadarFeed.Expired e) {
            check("expiry keeps the actual issue time",e.at==issue);
        }
    }

    private static void range() throws IOException {
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        for(int d:new int[]{89,299}) { // Saturdays before Berlin's March and October clock changes.
            RadarModel m=new RadarModel();
            for(int i=d-13;i<=d;i++) scan(m,i,0,true);
            scan(m,d,23,true);
            long midnight=DATE.plusDays(d+1).atStartOfDay(RadarModel.ZONE).toInstant().toEpochMilli();
            long until=DATE.plusDays(d+2).atStartOfDay(RadarModel.ZONE).toInstant().toEpochMilli();
            long issue=midnight-60000L, sample=at(d,23);
            data.reset();
            RadarFeed.exportRange(m,issue,sample,data);
            byte[] raw=data.toByteArray();
            RadarFeed.Batch b=RadarFeed.parse(new ByteArrayInputStream(raw),issue);
            check("two Berlin dates with the original sample, including the clock change",
                    b.multiDay() && b.evidence && b.at==issue && b.sampledAt==sample && b.sites==1 &&
                    b.expiresAt()==until && b.covers(until-1) && !b.covers(until));
            RadarFeed.Point point=b.current(midnight).get(0);
            check("offline rollover selects tomorrow's own evidence",b.current(midnight-1).isEmpty()
                    && point.current(midnight) && point.events==14 && point.windows==13 && point.lastDeployment()==RadarModel.day(issue));
            check("the first slot ends at local 04:00 even on DST days",b.current(at(d+1,3)).get(0)==point
                    && b.current(at(d+1,4)).isEmpty());
            RadarFeed.Batch reread=RadarFeed.parse(new ByteArrayInputStream(raw),midnight);
            check("next-day cache restore keeps the right audit and slot",
                    reread.verification.day==point.day && reread.current(midnight).get(0).deployments==point.deployments);
            expired(raw,until,issue);
            reject(raw,issue-1,"future multi-day forecast rejected");
            reject(Arrays.copyOf(raw,raw.length-1),issue,"truncated second date rejected");
        }
        // A successful collection can yield no eligible dots. Expiry is tied to
        // the sample, even if it falls in the middle of a four-hour period.
        long sample=at(30,1),issue=at(30,9),end=sample+36*3600000L;
        data.reset();
        RadarFeed.exportRange(new RadarModel(),issue,sample,data);
        byte[] empty=data.toByteArray();
        RadarFeed.Batch b=RadarFeed.parse(new ByteArrayInputStream(empty),end-1);
        check("empty v3 succeeds until exactly 36 hours after sampling",b.covers(end-1)
                && b.current(end-1).isEmpty() && b.expiresAt()==end && !b.covers(end));
        expired(empty,end,issue);
        reject(Arrays.copyOf(empty,RadarFeed.MAX_RANGE_BYTES+1),issue,"extra compressed input rejected");
        byte[] raw=new java.util.zip.GZIPInputStream(new ByteArrayInputStream(empty)).readAllBytes();
        // Corrupt the sample time, inventory size, first or second target date in isolation.
        for(int pos:new int[]{12,20,24,24+4+18*9+1}) {
            byte[] damaged=raw.clone();
            damaged[pos]=(byte)0xff;
            data.reset();
            try(OutputStream gzip=new java.util.zip.GZIPOutputStream(data)){gzip.write(damaged);}
            reject(data.toByteArray(),issue,"corrupt multi-day forecast field rejected at "+pos);
        }
    }

    private static String table(RadarHistory h) throws IOException {
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        h.write(data);
        try(InputStream in=new java.util.zip.GZIPInputStream(new ByteArrayInputStream(data.toByteArray()))) {
            return new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static void export() throws IOException {
        RadarModel m=new RadarModel();
        for(int i=0;i<8;i++) scan(m,i,8,true);
        int start=RadarModel.day(at(0,8));
        check("too few completed days for a site export",RadarHistory.snapshot(m,start+8,true).size()==0);
        for(int i=8;i<61;i++) {
            scan(m,i,8,i%2==0);
            if(i%4==0) scan(m,i,13,true);
        }
        RadarHistory snap=RadarHistory.snapshot(m,start+60,true);
        String feb=table(snap);
        check("monthly rows only include completed days, including leap day",snap.size()==1 &&
                feb.contains("2024-02-29") && !feb.contains("2024-03-01") && feb.contains(",2024-02,29,36,21,14,2024-02-28,"));
        check("two samples of one deployment do not double count the day",
                feb.contains("2024-02-02|2024-02-04|2024-02-06"));
        m.prune(at(850,9));
        check("in-progress export is independent of model mutation",table(snap).equals(feb));
        check("pruned data cannot enter a fresh export",RadarHistory.snapshot(m,start+850,true).size()==0);
        m=new RadarModel();
        for(int i=0;i<40;i++) m.ingest(at(i,8),Y,X,Collections.singletonList(hit(4000,0,1,90)),true);
        check("one continuous report cannot expose a site",RadarHistory.snapshot(m,start+40,true).size()==0);
    }

    /** The publisher has to learn with no running app. Restart on every date,
     * re-read a single report three times and occasionally shift along the street. */
    private static void longHistory() throws IOException {
        final int days=800;
        double lat=51.455,lon=6.755;
        RadarModel m=new RadarModel();
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        for(int i=0;i<days;i++) {
            List<RadarModel.Hit> hits=new ArrayList<>();
            if(i%6==0) {
                double offset=(i/6)%3*17.;
                hits.add(new RadarModel.Hit(lat+offset/111195.,lon,1000+i,1,0,true));
            }
            if(i==40) hits.add(new RadarModel.Hit(lat,lon+.003,678,2,180,true));
            for(int hour=8;hour<=10;hour++) m.ingest(at(i,hour),lat,lon,hits,true);
            m.ingest(at(i,16),lat,lon,Collections.emptyList(),true);
            m.prune(at(i+1,0));
            data.reset();
            m.save(data);
            m=RadarModel.load(new ByteArrayInputStream(data.toByteArray()));
        }
        long now=at(days,8);
        data.reset();
        RadarFeed.exportEvidence(m,now,data);
        RadarFeed.Batch result=RadarFeed.parse(new ByteArrayInputStream(data.toByteArray()),now);
        check("800 daily restarts preserve one morning site and no afternoon warning",
                result.current(now).size()==1 && result.current(at(days,16)).isEmpty());
        RadarFeed.Point p=result.current(now).get(0);
        check("the downloaded forecast shows 10 of 60 days despite three reads per report",
                p.recent()==10 && p.observed()==60 && p.windows==730 && p.percent>0);
        int covered=0,events=0;
        String history=table(RadarHistory.snapshot(m,RadarModel.day(now),true));
        for(String row:history.split("\n")) {
            if(row.startsWith("lat,")) continue;
            String[] fields=row.split(",");
            covered+=Integer.parseInt(fields[4]);
            events+=Integer.parseInt(fields[7]);
        }
        check("monthly archive retains two years and counts each deployment once",covered==730 && events==122);
    }

    private static void pastYears() throws IOException {
        RadarModel m=new RadarModel();
        int a=RadarModel.street("Kastanienstraße 11"), b=RadarModel.street("Kastanienstr. 15a");
        check("house numbers can move, highway numbers cannot",a==b && a!=0 &&
                RadarModel.street("B 1")!=RadarModel.street("B 10"));
        for(int d=0;d<920;d++) {
            boolean found=d<190 || d%6==0;
            m.ingest(at(d,8),Y,X,found?Collections.singletonList(hit(d+1,d%4==0?0:36,d%4==0?a:b,-1))
                    :Collections.emptyList(),true);
            m.ingest(at(d,17),Y,X,Collections.emptyList(),true);
            m.prune(at(d,18),true);
        }
        m.prune(at(920,8),true);
        ByteArrayOutputStream state=new ByteArrayOutputStream();
        m.save(state);
        m=RadarModel.load(new ByteArrayInputStream(state.toByteArray()));
        RadarModel.Site s=first(m);
        int day=RadarModel.day(at(920,8));
        check("single recurring street despite 36 m scatter and missing direction",m.sites==1 && s.history.size()==730);
        check("archive counts older observations in the correct time period once",
                s.earlier[2]==189 && s.earlier[8]==189 && s.earlier[4]==189 && s.earlier[10]==0);
        RadarModel.Score with=RadarModel.score(s,day,2,1);
        check("morning recurrence has one dot without a current report",
                RadarFeed.point(m,s,day,2)!=null && RadarFeed.point(m,s,day,4)==null);
        s.earlier=null;
        RadarModel.Score recent=RadarModel.score(s,day,2,1);
        check("past years influence time prior without inventing recent visits",
                with.chance>recent.chance && with.chance-recent.chance<.05 &&
                with.windows==recent.windows && with.deployments==recent.deployments && with.events==recent.events);
        m.ingest(at(920,8),Y,X,Collections.singletonList(hit(8000,27,RadarModel.street("Mühlengasse"),-1)),true);
        check("adjacent lane stays independent",m.sites==2);
    }

    private static void dailyPaging() {
        int today=RadarModel.day(at(367,8)); // 2 January 2025 in Berlin
        TreeMap<Integer,double[]> rows=new TreeMap<>();
        rows.put(today-17,new double[]{150,200,0,0,0});
        rows.put(today-2,new double[]{31,833,0,0,0});
        rows.put(today,new double[]{22,365,0,0,0});
        RadarPeriod page=new RadarPeriod(Locale.GERMANY);
        page.update(null,today,false);
        check("empty chart cannot page",!page.present() && !page.earlier() && !page.later());
        page.update(new RadarDays(rows,0,today),today,false);
        check("first load shows the partial day and scales only this week, excluding today from checks",
                page.selected()==today && page.first()==today-6 && page.peak()==31 &&
                page.lastComplete()==today-1 && page.earlier() && !page.later());
        String range=page.range(page.last());
        check("week labels show both years at New Year",range.startsWith("27.") &&
                range.contains("2024") && range.endsWith("2025"));
        page.move(false);
        check("a missing week stays on the calendar",page.last()==today-7 && page.peak()==0 &&
                page.lastComplete()==today-7 && page.earlier() && page.later());
        page.move(false);
        page.move(false);
        check("paging stops on the earliest week with data",page.selected()==today-17 &&
                page.peak()==150 && !page.earlier() && page.later());
        page.move(true);
        page.move(true);
        page.move(true);
        check("cannot advance past today",page.selected()==today && !page.later());
        page.select(today-2);
        rows.put(today+1,new double[]{51,400,0,0,0});
        RadarDays next=new RadarDays(rows,0,today+1);
        page.update(next,today+1,false);
        check("a selected date survives midnight and a new snapshot",page.selected()==today-2 &&
                page.lastComplete()==today && page.peak()==51);
        page.update(next,today+1,true);
        check("changing area follows its newest day",page.selected()==today+1);
        page.update(next,today+2,false);
        page.select(today+2);
        page.update(new RadarDays(rows,0,today+2),today+2,false);
        check("a selected missing day stays selected when the chart refreshes",
                page.selected()==today+2 && page.last()==today+2);
    }

    private static void dailyChart(String header) throws IOException {
        int day=RadarModel.day(at(365,8)); // 31 December in Berlin
        String csv=header+
                day+",571,1796,100,35,25,22,365,0,0,0\n"+
                (day-1)+",873,4923,80,8,16,21,1054,0,0,0\n"+
                (day-2)+",0,14,0,0,0,0,10,0,0,0\n"+
                (day-4)+",0,0,0,0,0,0,0,0,0,0\n"+
                (day-7)+",44,100,20,10,14,0,0,0,0,0\n"+
                (day-8)+",40,200,79,15.8,15.8,0,0,0,0,0\n"+
                (day-14)+",31,82,21,4.2,4.2,0,0,0,0,0\n"+
                (day-15)+",88,200,150,30,30,0,0,0,0,0\n";
        RadarDays[] reports=RadarDays.read(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8),at(365,8));
        RadarDays du=reports[0], de=reports[1];
        check("Duisburg reports each measure independently of national totals",
                du.count==3 && du.latestDay==day && du.earliestDay==day-2 &&
                du.day(day).sites==22 && du.day(day).windows==365 &&
                du.day(day-1).sites==21 && du.day(day-1).windows==1054 &&
                de.count==7 && de.day(day).sites==571 && de.day(day).windows==1796);
        check("missing dates, empty rows and zero reports with coverage remain distinct",
                du.day(day-2).sites==0 && du.day(day-2).windows==10 && du.day(day-3)==null &&
                de.day(day-4)==null && du.day(day-7)==null && de.day(day-7).sites==44);
        RadarDays.Week recent=de.week(day-1), prior=de.week(day-8), learning=de.week(day-2);
        check("weekly errors weight each check, exclude today and leave gaps in place",
                recent.ready() && recent.checks==100 && recent.brier==.18 && recent.base==.30 &&
                prior.ready() && prior.checks==100 && prior.brier==.20 && prior.base==.20);
        check("99 checks are below the threshold and a week without checks stays finite",
                learning.checks==99 && !learning.ready() && !du.week(day-1).ready() &&
                du.week(day-1).checks==0 && Double.isFinite(du.week(day-1).brier) &&
                Double.isFinite(du.week(day-1).base));
        int tomorrow=RadarModel.day(at(366,0));
        check("a cached report can advance at Berlin midnight over New Year",
                de.day(tomorrow)==null && de.week(tomorrow-1).checks==180 && de.week(tomorrow-1).brier==43.0/180);

        TreeMap<Integer,double[]> rows=new TreeMap<>();
        int first=day-RadarModel.RETAIN;
        for(int d:new int[]{first-1,first,day-3,day+1}) rows.put(d,new double[]{2,3,1,.5,.5,0,0,0,0,0});
        RadarDays device=new RadarDays(rows,0,day);
        rows.get(day-3)[0]=100;
        rows.clear();
        check("device chart snapshots mutable counters and enforces both date bounds",
                device.count==2 && device.earliestDay==first && device.latestDay==day-3 &&
                device.day(first-1)==null && device.day(first).sites==2 && device.day(day-3).sites==2 &&
                device.day(day+1)==null && device.week(day).checks==1);
        RadarDays empty=new RadarDays(rows,0,day);
        check("empty device history has no placeholder dates",
                empty.count==0 && empty.earliestDay==-1 && empty.latestDay==-1 && empty.day(day)==null);
        for(String invalid:new String[]{header+(day+1)+",1,1,0,0,0,0,0,0,0,0\n",
                csv+day+",1,1,0,0,0,0,0,0,0,0\n"}) {
            try {
                RadarDays.read(invalid.getBytes(java.nio.charset.StandardCharsets.UTF_8),at(365,8));
                check("future or duplicate calendar date accepted",false);
            } catch(IOException expected) {check("future or duplicate calendar date rejected",true);}
        }
    }

    public static void main(String[] args) throws Exception {
        range();
        pastYears();
        export();
        longHistory();
        for(boolean reverse:new boolean[]{false,true}) {
            RadarModel parallel=new RadarModel();
            parallel.ingest(at(0,8),Y,X,Collections.singletonList(hit(90,0,19,0)),true);
            List<RadarModel.Hit> pair=Arrays.asList(hit(91,52,19,0),hit(92,0,19,0));
            if(reverse) Collections.reverse(pair);
            parallel.ingest(at(1,8),Y,X,pair,true);
            check("simultaneous cameras along one road stay separate in either order",
                    parallel.sites==2 && first(parallel).lastId==92);
        }
        RadarModel segment=new RadarModel();
        for(int d=0;d<12;d++) segment.ingest(at(d,8),Y,X,
                Collections.singletonList(hit(90+d,d%2==0?0:52,19,0)),true);
        check("moved setups along one named section remain one history",
                segment.sites==1 && first(segment).history.size()==12);
        segment.ingest(at(12,8),Y,X,Collections.singletonList(hit(104,88,19,0)),true);
        check("segment anchor never drifts down a long road",segment.sites==2);
        segment.ingest(at(13,8),Y,X,Collections.singletonList(hit(105,44,19,0)),true);
        check("ambiguous halfway point never bridges anchors",segment.sites==3);
        for(int[] pair:new int[][]{{19,90},{19,180},{0,0},{21,0},{19,-1}}) {
            RadarModel side=new RadarModel();
            side.ingest(at(0,8),Y,X,Collections.singletonList(hit(1,0,19,0)),true);
            side.ingest(at(1,8),Y,X,Collections.singletonList(hit(2,52,pair[0],pair[1])),true);
            check("no segment merge with incomplete or conflicting data "+Arrays.toString(pair),side.sites==2);
        }
        RadarModel m=new RadarModel();
        scan(m,0,8,true);
        m.ingest(at(0,9),Y,X,Arrays.asList(hit(2,19,1,90),hit(3,34,1,90)),true);
        check("19 m joins, 34 m stays separate even through a chain",m.sites==2);
        m.ingest(at(0,10),Y,X,Arrays.asList(hit(4,4,2,90),hit(5,3,1,270)),true);
        check("parallel street and opposite directions separate",m.sites==4);
        check("street normalisation",RadarModel.street("Hauptstraße")==RadarModel.street("Hauptstr."));
        check("unknown street does not cause a network query",RadarModel.street(null)==0);
        check("out-of-order and duplicates rejected",!m.ingest(at(0,8),Y,X,Collections.emptyList(),true));
        check("no discovery leakage",m.samples==0 && m.evaluations==0);
        m=new RadarModel();
        for(int d=0;d<32;d++) for(int h=8;h<12;h++)
            m.ingest(at(d,h),Y,X,Collections.singletonList(hit(99,0,1,90)),true);
        int now=RadarModel.day(at(32,8));
        check("128 polls of one trailer are not independent deployments",
                m.samples==31 && RadarModel.score(first(m),now,2,m.blend()).events==1 &&
                RadarFeed.point(m,first(m),now,2)==null);
        check("failed or incomplete coverage is not negative evidence",
                !m.ingest(at(32,8),Y,X,Collections.emptyList(),false) && m.samples==31);
        m.ingest(at(32,9),Y+.01,X,Collections.emptyList(),20.0);
        check("outside observed radius skipped",m.samples==31);
        check("spring and fall changes stay in local four hour slot",
                RadarModel.slot(at(90,8))==2 && RadarModel.slot(at(300,8))==2);
        RadarModel border=new RadarModel(1);
        for(int i=0;i<3;i++) {
            RadarModel.Hit across=new RadarModel.Hit(51.5,6.8+(i-1)*.00005,90+i,1,90,true);
            border.ingest(at(i,8),51.5,6.7,Collections.singletonList(across),true);
        }
        check("cell boundary does not create false absences",border.sites==1 && border.samples==2 && border.reports==2);
        scan(border,4,8,true);
        check("device cap drops only new locations",border.overflow==1 && border.sites==1);
        RadarModel training=new RadarModel();
        for(int d=0;d<365;d++){
            scan(training,d,8,d%7<5);
            scan(training,d,16,false);
        }
        int day=RadarModel.day(at(365,8));
        RadarModel.Site s=first(training);
        RadarModel.Score morning=RadarModel.score(s,day,2,training.blend());
        RadarModel.Score evening=RadarModel.score(s,day,4,training.blend());
        check("weekdays and time influence the model",morning.chance>evening.chance+.35
                && morning.chance>RadarModel.score(s,day+4,2,training.blend()).chance);
        check("no data at night stays hidden",RadarFeed.point(training,s,day,0)==null);
        check("out-of-sample improvement on synthetic recurring hour",training.contextLoss<training.baseLoss
                && training.actualLoss<training.baseLoss && training.blend()>.9);
        System.out.printf(Locale.ROOT,"Synthetic periodic fixture: n=%d Brier=%.4f baseline=%.4f ECE=%.4f%n",
                training.evaluations,training.actualLoss/training.evaluations,training.baseLoss/training.evaluations,training.calibrationError());
        check("scores freeze before first reading",morning.chance==RadarModel.score(s,day,2,training.blend()).chance);
        double previous=training.actualLoss;
        scan(training,365,8,false);
        check("negative outcome evaluated before update",Math.abs(training.actualLoss-previous-morning.chance*morning.chance)<1e-8);
        check("same period cannot overwrite first reading",training.samples==729);
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        training.save(data);
        RadarModel restored=RadarModel.load(new ByteArrayInputStream(data.toByteArray()));
        check("learned state survives restart",restored.samples==training.samples && restored.actualLoss==training.actualLoss &&
                restored.blend()==training.blend() && first(restored).history.size()==s.history.size() &&
                RadarModel.score(first(restored),day,2,restored.blend()).chance==RadarModel.score(s,day,2,training.blend()).chance);
        data.reset();
        RadarFeed.export(restored,at(365,8),data);
        byte[] bytes=data.toByteArray();
        RadarFeed.Batch result=RadarFeed.parse(new ByteArrayInputStream(bytes),at(365,9));
        check("central feed is usable on device",result.current(at(365,9)).size()==1 && result.current(at(365,9)).get(0).level==3);
        check("legacy feeds never invent coverage or zero counts",
                !result.evidence && !result.current(at(365,9)).get(0).history() && result.current(at(365,9)).get(0).shared);
        data.reset();
        RadarFeed.exportEvidence(restored,at(365,8),data);
        byte[] detailed=data.toByteArray();
        RadarFeed.Batch decoded=RadarFeed.parse(new ByteArrayInputStream(detailed),at(365,10));
        RadarFeed.Point history=decoded.current(at(365,10)).get(0);
        check("v2 dates the data and verifies rounded forecast cohorts",
                decoded.sites==restored.sites && decoded.sampledAt==at(365,8) &&
                decoded.verification.day==day && Arrays.equals(decoded.verification.checked,restored.verification(day).checked)
                && Arrays.stream(decoded.verification.checked).sum()>0);
        check("v2 only counts the previous 60 Berlin dates and excludes today",
                decoded.evidence && history.history() && history.recent()==42 && history.observed()==60 &&
                history.slotHits==260 && history.windows==364 && history.lastDeployment()==day-1);
        check("published and local evidence agree",
                history.deployments==morning.deployments && history.coverage==morning.coverage &&
                history.shared && history.current(at(365,11)) && !history.current(at(365,12)));
        check("no evening forecasts added by v2",decoded.current(at(365,17)).isEmpty());
        reject(Arrays.copyOf(detailed,detailed.length-4),at(365,8),"truncated v2 rejected");
        expired(detailed,at(366,8),at(365,8));
        for(int pos:new int[]{12,25,33,43}) {
            byte[] raw=new java.util.zip.GZIPInputStream(new ByteArrayInputStream(detailed)).readAllBytes();
            raw[pos]=(byte)0xff;
            data.reset();
            try(OutputStream gzip=new java.util.zip.GZIPOutputStream(data)){gzip.write(raw);}
            reject(data.toByteArray(),at(365,9),"invalid v2 slot mask, date or hit count rejected at "+pos);
        }
        check("day rollover drops old points",result.current(at(366,0)).isEmpty());
        reject(bytes,at(366,9),"stale forecast rejected");
        reject(bytes,at(364,9),"future forecast rejected");
        reject(Arrays.copyOf(bytes,bytes.length-4),at(365,9),"truncated gzip rejected");
        check("old sites fade",RadarFeed.point(training,s,day+92,2)==null);
        restored.prune(at(1100,8));
        check("retention removes old coordinates", restored.sites==0 && restored.clocks.isEmpty());
        RadarModel cold=new RadarModel();
        for(int d=0;d<9;d++) scan(cold,d,8,true);
        RadarFeed.Point dot=RadarFeed.point(cold,first(cold),RadarModel.day(at(9,8)),2);
        check("levels allowed before calibrated percentage",dot!=null && dot.percent==0);
        RadarModel shift=new RadarModel();
        for(int d=0;d<300;d++) {
            scan(shift,d,8,true);
            scan(shift,d,16,false);
        }
        check("time specialist can build a limited advantage",shift.advantage==RadarModel.MAX_ADVANTAGE && shift.blend()>.99);
        // The schedule disappears: both morning and evening now have the same frequency.
        for(int d=300;d<720;d++) {
            scan(shift,d,8,d%2==0);
            scan(shift,d,16,d%2==0);
        }
        check("disappearing pattern yields to the simpler reference",shift.blend()<.05 && shift.contextLoss<shift.baseLoss);
        RadarModel qualified=new RadarModel();
        for(int d=0;d<60;d++) scan(qualified,d,8,true);
        int target=RadarModel.day(at(60,8));
        RadarModel.Site frequent=first(qualified);
        int bin=(int)(10*RadarModel.score(frequent,target,2,qualified.blend()).chance);
        check("no unvalidated number even with many local reports",RadarFeed.point(qualified,frequent,target,2).percent==0);
        qualified.predicted[bin]=100;qualified.probability[bin]=96;qualified.observed[bin]=73;
        check("large calibration error blocks a percentage",RadarFeed.point(qualified,frequent,target,2).percent==0);
        qualified.observed[bin]=94;
        check("unqualified lifetime bins cannot imply validated numbers",RadarFeed.point(qualified,frequent,target,2).percent==0);
        for(int i=0;i<120;i++) {
            qualified.audit(target,95,false);
            qualified.audit(target-181,95,false);
            qualified.audit(target-1,25,i<30);
            qualified.audit(target-1-i%15,50,i<36);
            qualified.audit(target-1-i%15,95,i<113);
        }
        RadarModel.Verification ver=qualified.verification(target);
        check("many scores from one day or a poor match cannot qualify",!ver.allows(25) && !ver.allows(50));
        check("no current-day or old evidence credited",ver.dates[19]==31 && ver.checked[19]==151 && ver.found[19]==144);
        check("validated percentages are capped",RadarFeed.point(qualified,frequent,target,2).percent==95);
        check("later deterioration suppresses the number",!qualified.verification(target+1).allows(95));
        data.reset();
        qualified.save(data);
        RadarModel stored=RadarModel.load(new ByteArrayInputStream(data.toByteArray()));
        check("audit survives a restart and expires",stored.verification(target).allows(95)
                && !stored.verification(target+181).allows(95));
        data.reset();
        RadarFeed.exportEvidence(stored,at(60,8),data);
        byte[] valid=data.toByteArray();
        RadarFeed.Batch served=RadarFeed.parse(new ByteArrayInputStream(valid),at(60,9));
        check("the client can verify the percentage",served.current(at(60,9)).get(0).percent==95 &&
                served.verification.allows(95));
        byte[] manipulated=new java.util.zip.GZIPInputStream(new ByteArrayInputStream(valid)).readAllBytes();
        Arrays.fill(manipulated,manipulated.length-9,manipulated.length,(byte)0);
        data.reset();
        try(OutputStream gzip=new java.util.zip.GZIPOutputStream(data)){gzip.write(manipulated);}
        reject(data.toByteArray(),at(60,9),"a numerical claim without supporting checks is rejected");
        data.reset();
        RadarFeed.exportRange(stored,at(60,8),at(60,8),data);
        byte[] twoDays=data.toByteArray();
        RadarFeed.Batch range=RadarFeed.parse(new ByteArrayInputStream(twoDays),at(60,9));
        check("a validated percentage cannot carry into an unqualified day",
                range.current(at(60,9)).get(0).percent==95 && range.current(at(61,9)).get(0).percent==0);
        byte[] rows=new java.util.zip.GZIPInputStream(new ByteArrayInputStream(twoDays)).readAllBytes();
        rows[rows.length-2]=95; // last point in tomorrow's rows, followed by the zero terminator
        data.reset();
        try(OutputStream gzip=new java.util.zip.GZIPOutputStream(data)){gzip.write(rows);}
        reject(data.toByteArray(),at(60,9),"both days must be validated before caching the first");
        // Construct an original schema-1 checkpoint, without the newer validation table.
        data.reset();
        cold.save(data);
        byte[] saved=new java.util.zip.GZIPInputStream(new ByteArrayInputStream(data.toByteArray())).readAllBytes();
        saved[saved.length-4-(cold.days.size()*84)-5]=1;
        data.reset();
        try(OutputStream gzip=new java.util.zip.GZIPOutputStream(data)){gzip.write(saved,0,saved.length-4);}
        RadarModel legacy=RadarModel.load(new ByteArrayInputStream(data.toByteArray()));
        check("upgrade keeps learned history without backfilling validation",
                legacy.days.size()==cold.days.size() && legacy.sites==cold.sites &&
                Arrays.stream(legacy.verification(target).checked).sum()==0);
        check("daily history expires with retention",restored.days.size()==0 && training.days.size()==366);
        RadarModel area=new RadarModel();
        scan(area,0,8,true);
        scan(area,0,9,true);
        scan(area,0,16,true);
        area.ingest(at(0,8),52.5,13.3,Collections.singletonList(new RadarModel.Hit(52.5,13.3,7,1,90,true)),true);
        double[] stats=area.days.firstEntry().getValue();
        check("daily unique sites and distinct windows, Berlin outside Duisburg",
                stats[0]==2 && stats[1]==3 && stats[5]==1 && stats[6]==2);
        data.reset();
        area.save(data);
        check("regional statistics survive restart",Arrays.equals(stats,RadarModel.load(
                new ByteArrayInputStream(data.toByteArray())).days.firstEntry().getValue()));
        String header="day,sites,windows,checks,loss,base,du_sites,du_windows,du_checks,du_loss,du_base\n";
        dailyChart(header);
        dailyPaging();
        for(String row:new String[]{
                "1,2,3,1,1,0,0,0,0,0","1,0,0,0,0,2,0,0,0,0","1,1,0,.1,0,0,0,0,0,0",
                "1,2,1,.1,.2,0,2,1,.5,0","1,2,1,0,.2,0,2,1,0,.5","1.5,2,1,.1,.2,0,0,0,0,0",
                "1,1,1,NaN,0,0,0,0,0,0","1,2,1,0,.2,0,2,1,0,0,"}) {
            boolean invalid=false;
            try {RadarDays.read((header+day+","+row).getBytes(java.nio.charset.StandardCharsets.UTF_8),at(365,8));}
            catch(IOException expected){invalid=true;}
            check("malformed regional counts rejected "+row,invalid);
        }
        byte[] edge=(header+day+",8,2,1,.1,.2,1,1,1,.1,.2\n"+(day-731)+",50,0,0,0,0,0,0,0,0,0\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        RadarDays[] validEdge=RadarDays.read(edge,at(365,8));
        check("reported sites can exceed observed windows, old days cannot distort scale",
                validEdge[1].count==1 && validEdge[1].day(day).sites==8 && validEdge[1].day(day).windows==2 &&
                validEdge[1].day(day-731)==null);
        if(DownloadTest.fails>0) System.exit(1);
        System.out.println("ALL PASSED");
    }
}
