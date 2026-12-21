"""Offline regression for the private ZIP -> state -> forecast path. No network or permanent fixtures."""
from datetime import datetime, timedelta
from email.utils import formatdate
import os
from unittest.mock import patch
from zoneinfo import ZoneInfo
import gzip
import io
import csv
import json
from pathlib import Path
import sqlite3
import struct
import subprocess
import sys
import tempfile
import zipfile


def run(folder, success=True):
    p = subprocess.run([sys.executable, "tools/messradar/collect.py", str(folder),
                        "--archive", str(folder/"in.zip")], capture_output=True, text=True)
    assert (p.returncode == 0) == success, p.stdout + p.stderr
    return p.stdout if success else p.stderr


def fixture(folder, now):
    index = []
    with zipfile.ZipFile(folder/"in.zip", "w", zipfile.ZIP_DEFLATED) as z:
        for i in range(13):
            at = now-timedelta(days=i)
            if i:
                at = at.replace(hour=13,minute=0)
            path = folder/f"{i}.db"
            db = sqlite3.connect(path)
            with db:
                db.execute("CREATE TABLE blitzermob(id, lat, long, type, street, count, traffic_heading)")
                db.executemany("INSERT INTO blitzermob VALUES (?, ?, ?, ?, ?, ?, ?)",
                               [(1000+i,51.45,6.75,1,"Teststr.",2,90), (2000+i,51.48,6.72,4,"Police",2,30)])
            db.close()
            z.write(path,path.name)
            index.append(dict(at=int(at.timestamp()*1000), lat=51.5, lon=6.7, reach_m=18000,
                              complete=True,file=path.name))
        z.writestr("index.json",json.dumps(index))


def validation(root, collect):
    """Syntactically valid SQLite with broken or contradictory observations."""
    source=root/"bad-values.db"
    stamp=int(datetime(2024,4,5,0,15,tzinfo=ZoneInfo("Europe/Berlin")).timestamp()*1000)
    assert collect.reported_at("23:55",stamp)==stamp-20*60_000
    for value in ("2024-04-04T22:15:00Z","2024-04-05 00:15:00","05.04.2024 00:15",stamp,stamp//1000):
        assert collect.reported_at(value,stamp)==stamp
    for value in ("2024-03-31 02:15","25:90","2024-04-31","0000-00-00",None):
        assert collect.reported_at(value,stamp)==0
    db=sqlite3.connect(source)
    with db:
        db.execute("CREATE TABLE blitzermob(id, lat, long, type, street, count, traffic_heading, reported)")
        values=[
            (5,51.42,6.7,1,"B",1,5,stamp-50_000),
            (5,51.47,6.7,1,"A",0,6,stamp-10_000),
            (6,51.44,6.8,1,"B",1,5,None),
            (6,51.47,6.7,1,"A",0,5,None),
            (6,51.44,6.8,1,"B",1,5,None),
            (7,51.45,6.7,1,"Teilst. - Ring",3,350,stamp-15*3600_000),
            (8,51.46,6.7,1,"Ring",3,350,stamp-15*3600_000),
            (9,51.47,6.7,2,"Nord",1,75,stamp+300001),
            ("10","51.48",6.7,2,"Süd","1 junk","22.5",None),
            (11,51.47,6.7,1,"West",0,0,None),
            (11,51.47,6.7,1,"West",2,0,None),
            (12,51.47,6.7,5,"ignored",7,0,None),
        ]
        for k,bad in [(0,13.2),(0,None),(0,1<<40),(0,b"13"),(1,None),(1,"NaN"),(1,"Infinity"),
                      (1,9_999),(2,None),(2,"7junk"),(3,1.9),(3,17),(3,b"1"),(3,None)]:
            row=[14,51.48,6.8,1,"Bad",1,None,None]
            row[k]=bad
            values.append(row)
        db.executemany("INSERT INTO blitzermob VALUES(?,?,?,?,?,?,?,?)",values)
    db.close()
    extent=[]
    packed,intact=collect.rows(source,stamp,extent)
    assert not intact and len(extent)==5 and len(packed)==4
    # Valid controls can establish the footprint of a database, never camera hits.
    area=[]
    hits,complete=collect.rows(root/"1.db",stamp,area)
    assert complete and len(hits)==1 and area==[(51.45,6.75),(51.48,6.72)]
    decoded={struct.unpack_from(">q",v,16)[0]:(*struct.unpack_from(">ddqh?H",v),v[29:]) for v in packed}
    assert sorted(decoded)==[5,7,10,11],decoded
    assert decoded[5]==(51.47,6.7,5,6,False,1,b"A")
    assert decoded[7][-1]==b"Ring" and decoded[7][4]
    assert decoded[10][3:5]==(23,False)
    assert decoded[11][4]
    with zipfile.ZipFile(root/"edge.zip","w") as z:
        z.write(source,"sample")
        z.writestr("index.json",json.dumps([dict(at=stamp,lat=51.5,lon=6.7,reach_m=18000,
                                                complete=True,file="sample")]))
    output=io.BytesIO()
    collect.convert(root/"edge.zip",root/"scratch.db",output)
    # A partial answer contains positive evidence but can never count as a negative.
    assert struct.unpack_from(">qdddi",output.getvalue())==(stamp,51.5,6.7,0.0,4)
    for value in [float("nan"),float("inf"),b"1",None,"2x",False]:
        try:
            collect.number(value)
        except ValueError:
            continue
        raise AssertionError("invalid number accepted")


def app_snapshot(root):
    import app_export
    from urllib.parse import urlsplit, parse_qs

    clock=1_800_000_000
    now=clock*1000
    date=formatdate(clock, usegmt=True)
    assert app_export.snapshot_time({"Date":date,"Age":"62"},now)==now-62_000
    assert app_export.snapshot_time({"Date":formatdate(clock-5, usegmt=True),"Age":"3"},now)==now-5000
    assert app_export.snapshot_time({"Date":formatdate(clock+1, usegmt=True)},now)==now
    for invalid in [{"Age":"-1"},{"Age":"901"},{"Age":"+11"},{"Age":"test"},
                    {"Last-Modified":formatdate(clock-910, usegmt=True)},
                    {"Date":formatdate(clock+310, usegmt=True)}, {"Date":""}]:
        try:
            app_export.snapshot_time({"Date":date, **invalid},now)
        except ValueError:
            continue
        raise AssertionError("accepted invalid snapshot timestamp")

    # The test never opens a connection. Override all fields, including the credential.
    class Reply(io.BytesIO):
        status=200
        headers={"Date":formatdate(usegmt=True)}
    class Local:
        def open(self, request, timeout):
            query=urlsplit(request.full_url).query
            fields=parse_qs(query)
            assert "?" not in query and fields["v"]==["4"]
            assert fields["lat"]==["51.500000"] and fields["lon"]==["6.700000"]
            return Reply((root/"1.db").read_bytes())
    model=root/"example"
    model.mkdir()
    (model/"AppData.java").write_text('String MOBILE_URL = "https://data-ssl.atudo.net/example";\n'
                                      'String APP_KEY = "fixture";\nString APP_VERSION = "test";')
    def reader(path, stamp, extent):
        extent.extend([(51.50,6.70),(51.51,6.71)])
        return [],True
    with patch.object(app_export.urllib.request, "build_opener", return_value=Local()):
        fixture=model/"AppData.java"
        plain=fixture.read_text()
        for ending in ("", "?v=4", "?v=4?v=4", "?v=5", "#fragment"):
            fixture.write_text(plain.replace("/example", "/example"+ending))
            try:
                app_export.sample(model,object,reader,root/"mock.zip",root/"db",[(51.5,6.7)])
            except ValueError as error:
                assert ending not in ("", "?v=4") and str(error)=="review app host"
                continue
            assert ending in ("", "?v=4")
            with zipfile.ZipFile(root/"mock.zip") as zipped:
                assert len(json.loads(zipped.read("index.json")))==1


def direct(root):
    sys.path.insert(0,str(Path("tools/messradar").resolve()))
    sys.dont_write_bytecode=True
    import collect
    validation(root,collect)
    app_snapshot(root)
    assert [collect.traffic_heading(v) for v in (None, -1, 0, 360, 359.6, " 22.5 ", 361, "90;180")] == [-1,-1,0,0,0,23,-1,-1]
    def provide(name, dest, url, limit):
        assert name=="SOURCE" and url=="https://example.invalid/51.500000/6.700000"
        dest.write_bytes((root/"1.db").read_bytes())
        return formatdate(usegmt=True)
    areas=[dict(lat=51.5,lon=6.7,reach_m=18000)]
    with patch.dict(os.environ, MESSRADAR_SOURCE="https://example.invalid/{lat}/{lon}"):
        with patch.object(collect,"transfer",side_effect=provide):
            collect.fresh_export(root/"direct.zip",root/"db",areas)
            with (root/"bytes").open("wb") as stream:
                collect.convert(root/"direct.zip",root/"slice.db",stream)
            assert struct.unpack_from(">i",(root/"bytes").read_bytes(),32)==(1,)
        with patch.object(collect,"transfer",return_value=formatdate(1,usegmt=True)):
            try:
                collect.fresh_export(root/"old.zip",root/"db",areas)
            except ValueError as ex:
                assert "freshness" in str(ex)
            else:
                raise AssertionError("accepted stale source")


def ledger_test(root):
    import collect
    from archive import Archive, merge
    from contextlib import closing
    target=root/"journal"
    target.mkdir()
    t=int(datetime(2024,2,29,10,0,tzinfo=ZoneInfo("Europe/Berlin")).timestamp()*1000)
    with Archive(target, True) as ledger:
        for i in [0,0,4,19]:
            collect.rows(root/"1.db",t+i*3600000,ledger=ledger)
    feb=target/"reports-2024-02.sqlite"
    mar=target/"reports-2024-03.sqlite"
    with closing(sqlite3.connect(feb)) as db:
        # A second query in the same slot adds no evidence. Controls never enter the database.
        assert db.execute("SELECT report_id,first_seen_ms,last_seen_ms,slots FROM reports").fetchall()==[(1001,t,t+14400000,12)]
    with closing(sqlite3.connect(mar)) as db:
        assert db.execute("SELECT day,slots FROM reports").fetchall()==[("2024-03-01",2)]
    merge(feb,None,target/"first.gz")
    merge(feb,target/"first.gz",target/"again.gz")
    with sqlite3.connect(":memory:") as db:
        db.deserialize(gzip.decompress((target/"again.gz").read_bytes()))
        assert db.execute("SELECT count(*) FROM reports").fetchone()==(1,)
    try:
        merge(mar,target/"first.gz",target/"wrong.gz")
        raise AssertionError("merged another month")
    except ValueError:
        pass
    assert not (target/"wrong.gz").exists()
    # The source of a neighbouring region may already contain a camera in
    # another group. Retain the positive with zero coverage in its home cell.
    with zipfile.ZipFile(root/"edge-de.zip","w") as archive:
        archive.write(root/"1.db","sample.db")
        archive.writestr("index.json",json.dumps([dict(at=t,lat=51.5,lon=6.9,cells=[[51.5,6.9]],
                             reach_m=18000,complete=True,file="sample.db")]))
    output=io.BytesIO()
    collect.convert(root/"edge-de.zip",root/"scratch.db",output,True)
    assert struct.unpack_from(">qdddi",output.getvalue())==(t,51.5,6.7,0.,1)
    print("PASS monthly ledger, positive outside assigned area, repeated reports and month rollover")


def main():
    with tempfile.TemporaryDirectory() as work:
        root = Path(work)
        fixture(root,datetime.now(ZoneInfo("Europe/Berlin")))
        direct(root)
        ledger_test(root)
        result=run(root)
        assert "snapshots_added=13 sites=1 " in result, result
        data = gzip.decompress((root/"forecast.mr.gz").read_bytes())
        assert struct.unpack_from(">I",data)[0]==0x4d524601
        pos=12
        for slot in range(6):
            n, = struct.unpack_from(">i",data,pos)
            pos+=4
            assert n == (slot==3)
            if n:
                assert struct.unpack_from(">iihhhbb",data,pos)==(5145000,675000,90,12,11,3,0)
                pos+=16
        assert pos==len(data)
        enriched=gzip.decompress((root/"forecast-v2.mr.gz").read_bytes())
        assert struct.unpack_from(">I",enriched)==(0x4d524602,)
        assert struct.unpack_from(">BiihhQQhhBBB",enriched,12)==(
            8,5145000,675000,90,12,4095,4095,11,11,3,0,0)
        marker, last_sample, sites = struct.unpack_from(">Iqi", enriched, 12+struct.calcsize(">BiihhQQhhBBB"))
        assert marker==0x4d525332 and last_sample>0 and sites==1
        assert enriched[-18*9:]==bytes(18*9), "short history cannot validate a percentage"
        joint=gzip.decompress((root/"forecast-v3.mr.gz").read_bytes())
        version,issue,sampled,sites,day=struct.unpack_from(">Iqqii",joint)
        local=datetime.fromtimestamp(issue/1000,ZoneInfo("Europe/Berlin"))
        assert version==0x4d524603 and sampled==last_sample<=issue and sites==1
        assert day==(local.date()-datetime(1970,1,1).date()).days
        # The first day must be identical to v2, including its validation table.
        row=struct.Struct(">BiihhQQhhBBB")
        audit=enriched[-18*9:]
        assert joint[28:28+len(audit)+row.size]==audit+enriched[12:12+row.size]
        pos=28+len(audit)+row.size
        assert struct.unpack_from(">i",joint,pos)==(day+1,)
        assert joint[pos+4:pos+4+len(audit)]==audit
        windows=11+(datetime.fromtimestamp(sampled/1000,ZoneInfo("Europe/Berlin")).hour//4==3)
        assert row.unpack(joint[pos+4+len(audit):])==(
            8,5145000,675000,90,13,8191,8191,windows,windows,3,0,0)
        history=gzip.decompress((root/"history.csv.gz").read_bytes()).decode()
        assert "Teststr." not in history and "Police" not in history
        monthly=list(csv.DictReader(history.splitlines()))
        assert all((row["lat"],row["lon"],row["traffic_heading"])==("51.45000","6.75000","90")
                   for row in monthly)
        for key in ["covered_days","deployment_days","observed_windows","positive_windows","samples_12","reports_12"]:
            assert sum(int(row[key]) for row in monthly)==12, history
        yesterday=datetime.now(ZoneInfo("Europe/Berlin")).date()-timedelta(days=1)
        assert monthly[-1]["last_deployment"]==str(yesterday)
        expected=[str(yesterday-timedelta(days=i)) for i in reversed(range(12))]
        for key in ["covered_dates","positive_dates","deployment_dates"]:
            assert [date for row in monthly for date in row[key].split("|")]==expected
        assert all(row["month"]==date[:7] for row in monthly for date in row["covered_dates"].split("|"))
        assert all(int(row["deployment_days"])==len(row["deployment_dates"].split("|")) for row in monthly)
        assert all(int(row["samples_0"])==0 for row in monthly)
        private=root/"private.gz"
        saved=gzip.decompress(private.read_bytes())
        assert "snapshots_added=0 " in run(root)
        assert saved==gzip.decompress(private.read_bytes())
        public={file:file.read_bytes() for file in root.glob("forecast*.mr.gz")}
        private.write_bytes(b"damaged")
        assert "ZipException" in run(root,False)
        assert private.read_bytes()==b"damaged" and all(p.read_bytes()==b for p,b in public.items())
        print("PASS row integrity, historical times, private SQLite import, public binary, replay protection, corrupt checkpoint")


if __name__=="__main__":
    main()
