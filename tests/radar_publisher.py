"""Offline regression for the private ZIP -> state -> forecast path. No network or permanent fixtures."""
from datetime import datetime, timedelta
from email.utils import formatdate
import os
from unittest.mock import patch
from zoneinfo import ZoneInfo
import gzip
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


def direct(root):
    sys.path.insert(0,str(Path("tools/messradar").resolve()))
    sys.dont_write_bytecode=True
    import collect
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


def main():
    with tempfile.TemporaryDirectory() as work:
        root = Path(work)
        fixture(root,datetime.now(ZoneInfo("Europe/Berlin")))
        direct(root)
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
        public=(root/"forecast.mr.gz").read_bytes()
        private.write_bytes(b"damaged")
        assert "ZipException" in run(root,False)
        assert private.read_bytes()==b"damaged" and public==(root/"forecast.mr.gz").read_bytes()
        print("PASS private SQLite import, public binary, replay protection, corrupt checkpoint")


if __name__=="__main__":
    main()
