"""One private job. Read an authorized export, keep aggregate state, write only the public forecast."""
import argparse
from datetime import datetime, timedelta
from email.utils import parsedate_to_datetime
from zoneinfo import ZoneInfo
import time
import fcntl
import json
import math
import os
from pathlib import Path
import re
import sqlite3
import struct
import subprocess
import tempfile
import urllib.request
import urllib.error
import zipfile

HERE = Path(__file__).resolve().parent
MODEL = HERE.parents[1] / "extensions/blitzer/src/main/java/io/github/tro123n/blitzer"
LIMIT = 128 * 1024 * 1024


class Direct(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def transfer(name, dest, upload=False, url=None, limit=LIMIT):
    """Endpoints and scoped bearer tokens are deployment secrets. Never follow a redirect with credentials."""
    if url is None:
        url = os.environ["MESSRADAR_" + name]
    if not url.startswith("https://"):
        raise ValueError("HTTPS required")
    token = os.environ.get("MESSRADAR_" + name + "_TOKEN")
    req = urllib.request.Request(url, data=dest.read_bytes() if upload else None,
                                 method="PUT" if upload else "GET")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    if upload:
        req.add_header("Content-Type", "application/octet-stream")
    try:
        with urllib.request.build_opener(Direct()).open(req, timeout=60) as response:
            if not upload:
                if response.status != 200:
                    raise ValueError("partial response")
                data = response.read(limit+1)
                if not data or len(data)>limit:
                    raise ValueError("unexpected file size")
                dest.write_bytes(data)
                return response.headers.get("Last-Modified")
    except urllib.error.HTTPError as ex:
        # Bootstrap once, explicitly. Never silently replace a lost checkpoint.
        if (ex.code == 404 and name == "STATE" and not upload and not dest.exists()
                and os.environ.get("MESSRADAR_BOOTSTRAP") == "1"):
            return
        raise RuntimeError(f"{name}: HTTP {ex.code}") from None
    except OSError:
        raise RuntimeError(f"{name}: network failure") from None


def fresh_export(archive, temporary, areas):
    """Only for licensed endpoints guaranteeing complete coverage for these configured areas."""
    template = os.environ["MESSRADAR_SOURCE"]
    if not isinstance(areas, list) or not 1<=len(areas)<=24:
        raise ValueError("expected 1 to 24 areas")
    if "{lat}" not in template or "{lon}" not in template:
        raise ValueError("source requires both coordinate placeholders")
    seen=set()
    index=[]
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as z:
        for i,area in enumerate(areas):
            lat,lon,reach = (float(area[k]) for k in ("lat","lon","reach_m"))
            if (not abs(lat)<85 or not abs(lon)<180 or not 0<reach<=50000 or (lat,lon) in seen
                    or any(not math.isclose((x*5)%1, .5, abs_tol=1e-6) for x in (lat,lon))):
                raise ValueError("invalid or duplicate area")
            seen.add((lat,lon))
            url = template.replace("{lat}", f"{lat:.6f}").replace("{lon}", f"{lon:.6f}")
            if i:
                time.sleep(3)
            modified = transfer("SOURCE", temporary, url=url, limit=8*1024*1024)
            if not modified:
                raise ValueError("source must date its SQLite snapshot")
            at = int(parsedate_to_datetime(modified).timestamp()*1000)
            if abs(time.time()*1000-at)>15*60000:
                raise ValueError("snapshot outside freshness window")
            name = f"db-{i}.sqlite"
            z.write(temporary,name)
            index.append(dict(at=at, lat=lat, lon=lon, reach_m=reach, complete=True, file=name))
        z.writestr("index.json",json.dumps(index))


ZONE = ZoneInfo("Europe/Berlin")
TRAILER = re.compile(r"^\s*(?:teilst\.|teilstation(?:ä|ae)r\w*)\s*(?:[-–—:]\s*)?", re.IGNORECASE)
NUMERIC = re.compile(r"[+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]+)?")
IGNORED = {-2,-1,0,20,21,22,23,24,25,26}
CONTROLS = {4,5,99}
CAMERAS = {1,2,3,6,7,8,9,10,11,12,13,14,15}


def number(value):
    """SQLite will happily cast a blob, '1x' or a null to a plausible number."""
    if type(value) not in (int,float) and not (isinstance(value,str) and NUMERIC.fullmatch(value.strip())):
        raise ValueError("invalid numeric field")
    n = float(value)
    if not math.isfinite(n):
        raise ValueError("nonfinite numeric field")
    return n


def integer(value, low, high):
    n = number(value)
    if not n.is_integer() or not low<=n<=high:
        raise ValueError("invalid integer")
    return int(n)


def reported_at(value, at):
    """Same Berlin-local interpretation as on the phone, relative to the snapshot."""
    text = str(value).strip()
    if not text or text.startswith("0000"):
        return 0
    try:
        if re.fullmatch(r"[0-9]{10,13}", text):
            n=int(text)
            return n*1000 if n<100_000_000_000 else n
        if re.fullmatch(r"[0-9]{1,2}:[0-9]{2}", text):
            h,m=map(int,text.split(":"))
            d=datetime.fromtimestamp(at/1000,ZONE).replace(hour=h, minute=m, second=0, microsecond=0)
            if d.timestamp()*1000 > at+12*3600_000:
                d-=timedelta(days=1)
        elif re.fullmatch(r"[0-9]{1,2}\.[0-9]{1,2}\.[0-9]{4}(?: [0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)?",text):
            fmt=["%d.%m.%Y","%d.%m.%Y %H:%M","%d.%m.%Y %H:%M:%S"][text.count(":")]
            d=datetime.strptime(text,fmt)
        elif re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}(?:[ T].*)?", text):
            d=datetime.fromisoformat(text.replace("Z","+00:00"))
        else:
            return 0
        if d.tzinfo is None or d.tzinfo==ZONE:
            local=d.replace(tzinfo=ZONE,fold=1)
            if datetime.fromtimestamp(local.timestamp(),ZONE).replace(tzinfo=None)!=d.replace(tzinfo=None):
                return 0  # No such local time on the spring DST transition.
            d=local
        return int(d.timestamp()*1000)
    except (ValueError, OverflowError, OSError):
        return 0


def rows(dbfile, at, extent=None, ledger=None):
    """Return unique, current reports plus whether absences may be inferred.
    Malformed or ambiguous rows invalidate coverage, never unaffected positive evidence.
    An unknown schema, a truncated table or a corrupt database aborts the import.
    """
    db = sqlite3.connect(dbfile.resolve().as_uri() + "?mode=ro&immutable=1", uri=True)
    by_id, conflicts, intact = {}, set(), True
    try:
        db.execute("PRAGMA trusted_schema=OFF")
        db.execute("PRAGMA query_only=ON")
        db.setlimit(sqlite3.SQLITE_LIMIT_LENGTH, 1024*1024)
        if db.execute("PRAGMA quick_check(1)").fetchone() != ("ok",):
            raise ValueError("database integrity")
        if db.execute("SELECT type FROM sqlite_master WHERE name='blitzermob'").fetchone() != ("table",):
            raise ValueError("missing blitzermob table")
        cols = {r[1] for r in db.execute("PRAGMA table_info(blitzermob)")}
        if not {"id", "lat", "long", "type"} <= cols:
            raise ValueError("unexpected schema")
        extra = ",".join('"' + c + '"' if c in cols else "NULL" for c in
                         ("street","count","traffic_heading","spd","reported","reported_at","created"))
        query = 'SELECT lat,"long",id,type,' + extra + ' FROM blitzermob ORDER BY id LIMIT 50001'
        for i,(y,x,ident,kind,street,count,heading,speed,*dates) in enumerate(db.execute(query)):
            if i>=50000:
                raise ValueError("truncated source")
            try:
                kind=integer(kind,-2,255)
                if kind in IGNORED:
                    continue
                if kind not in CAMERAS and kind not in CONTROLS:
                    raise ValueError("unknown category")
                ident=integer(ident,0,(1<<40)-1)
                if ident in conflicts:
                    continue
                y,x=number(y),number(x)
                if not abs(y)<85 or abs(x)>180 or (y==0 and x==0):
                    raise ValueError("bad coordinates")
                if street is not None and not isinstance(street,str):
                    raise ValueError("bad street")
            except (ValueError,OverflowError):
                intact=False
                continue
            try:
                confirmed=integer(count,0,1_000_000)>0
            except (ValueError,OverflowError):
                confirmed=False
            when=next((t for v in dates if v is not None and (t:=reported_at(v,at))>0),0)
            trailer=bool(kind in (1,7) and TRAILER.match(street or ""))
            road=TRAILER.sub("",street or "").strip().encode("utf-8")[:512]
            angle=traffic_heading(heading)
            match=re.search(r"[0-9]{1,4}",str(speed))
            limit=int(match[0]) if match and int(match[0])<=300 else 0
            signature=({7:1,8:3,10:2,11:2}.get(kind,kind),trailer,angle,limit)
            old=by_id.get(ident)
            if old:
                previous,lat,lon,other,was_confirmed,_=old
                if previous and when and previous!=when:
                    if previous>when:
                        continue
                elif signature!=other or abs(lat-y)>=.00001 or abs(lon-x)>=.00001:
                    intact=False
                    conflicts.add(ident)
                    del by_id[ident]
                    continue
                elif was_confirmed or not confirmed:
                    continue
            packed=struct.pack(">ddqh?H",y,x,ident,angle,confirmed,len(road))+road
            by_id[ident]=(when,y,x,signature,confirmed,packed)
    finally:
        db.close()
    selected=[]
    for ident,(when,y,x,signature,confirmed,packed) in by_id.items():
        if when>at+300_000 or (when and at-when>12*3600_000 and not signature[1]):
            intact=False
            continue
        # Temporary input to the radius estimate only. No controls enter the model.
        if extent is not None:
            extent.append((y,x))
        if signature[0] not in CONTROLS:
            if ledger is not None:
                ledger.add(at,ident,y,x,signature,confirmed,when)
            selected.append(packed)
    return selected,intact


def traffic_heading(value):
    """Match the phone's bounded, clockwise traffic bearing. Keep unknown directions unknown."""
    text = str(value).strip()
    if not re.fullmatch(r"[0-9]{1,3}(?:\.[0-9]+)?", text):
        return -1
    angle = float(text)
    return int(angle + 0.5) % 360 if angle <= 360 else -1


def convert(archive, temporary, output, national=False, ledger=None):
    with zipfile.ZipFile(archive) as z:
        if (len(set(z.namelist()))!=len(z.namelist()) or sum(f.file_size for f in z.infolist())>LIMIT
                or z.getinfo("index.json").file_size>2000000):
            raise ValueError("archive limit")
        entries = json.loads(z.read("index.json"))
        if not isinstance(entries,list) or not 1<=len(entries)<=5000:
            raise ValueError("snapshot count")
        seen=set()
        if national:
            from germany import blocks
            country={(int(y*5),int(x*5)) for cells in blocks().values() for y,x in cells}
            assigned={(int(y*5),int(x*5)) for e in entries if e.get("complete") is True for y,x in e["cells"]}
        for entry in sorted(entries,key=lambda r:r["at"]):
            if entry.get("complete") is not True:
                continue
            lat,lon = number(entry["lat"]),number(entry["lon"])
            at=integer(entry["at"],1,2**53-1)
            radius=number(entry["reach_m"])
            if not (abs(lat)<85 and abs(lon)<=180 and 0<radius<=50000):
                raise ValueError("invalid source geometry")
            # One complete 0.2 degree home cell per timestamp. Never infer absence outside the supplied radius.
            if not national and any(not math.isclose((x*5)%1, .5, abs_tol=1e-6) for x in (lat,lon)):
                raise ValueError("specify cell centre")
            if entry["file"] in seen:
                raise ValueError("invalid or reused snapshot")
            seen.add(entry["file"])
            if z.getinfo(entry["file"]).file_size>8*1024*1024:
                raise ValueError("database limit")
            temporary.write_bytes(z.read(entry["file"]))
            if ledger is not None and at>time.time()*1000+300000:
                raise ValueError("future source")
            data,intact = rows(temporary,at,ledger=ledger)
            if not intact and not data:
                continue
            if national:
                groups={}
                for row in data:
                    a,b=struct.unpack_from(">dd",row)
                    cell=math.floor(a*5+1e-8),math.floor(b*5+1e-8)
                    if cell in country:
                        groups.setdefault(cell,[]).append(row)
                # Reports in areas outside this rotation are genuine sightings.
                # They supply deployment days, never coverage or negative examples.
                for (cy,cx),extra in groups.items():
                    if (cy,cx) not in assigned:
                        output.write(struct.pack(">qdddi",at,(cy+.5)/5,(cx+.5)/5,0,len(extra)))
                        for row in extra:
                            output.write(row)
            for y,x in (entry["cells"] if national else [(lat,lon)]):
                reach=radius if intact and not entry.get("presence_only") else 0
                selected=data
                if national:
                    # Only use a radius entirely within the estimated footprint of the parent query.
                    reach=max(0,reach-111195*math.hypot(y-lat,(x-lon)*math.cos(math.radians(lat)))-100)
                    selected=groups.get((int(y*5),int(x*5)),[])
                if not selected and not reach:
                    continue
                output.write(struct.pack(">qdddi",at,y,x,reach,len(selected)))
                for row in selected:
                    output.write(row)
            if output.tell()>LIMIT:
                raise ValueError("input size")
    output.write(struct.pack(">q",0))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("state",type=Path)
    parser.add_argument("--archive",type=Path,help="local export instead of MESSRADAR_SOURCE")
    parser.add_argument("--remote-state",action="store_true",help="private HTTPS object storage")
    args = parser.parse_args()
    os.umask(0o077)
    args.state.mkdir(parents=True,exist_ok=True)
    with (args.state/"lock").open("a") as lock, tempfile.TemporaryDirectory() as work:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        root = Path(work)
        archive = args.archive or root/"source.zip"
        national=False
        if not args.archive:
            areas = os.environ.get("MESSRADAR_AREAS")
            if not os.environ.get("MESSRADAR_SOURCE") and os.environ.get("MESSRADAR_APP")=="1":
                from app_export import sample
                from germany import region
                national=os.environ.get("MESSRADAR_CELLS")=="DE"
                if national:
                    part=int(os.environ["MESSRADAR_PART"])
                    cells=region(part)
                    print(f"Germany part={part+1}/4 cells={sum(map(len,cells.values()))}")
                else:
                    cells=json.loads(os.environ["MESSRADAR_CELLS"])
                sample(MODEL,Direct,rows,archive,root/"source.db",cells)
            elif areas:
                fresh_export(archive,root/"source.db",json.loads(areas))
            else:
                transfer("SOURCE", archive)
        private = args.state/"private.gz"
        if args.remote_state:
            transfer("STATE", private)
        from archive import Archive
        with (root/"in").open("w+b") as inputs:
            with Archive(args.state,national) as ledger:
                convert(archive,root/"slice.db",inputs,national,ledger)
            # This flag belongs to the current process only. The draft uploader
            # can still archive a validated batch if scoring fails later.
            (args.state/"reports.ready").touch(mode=0o600)
            inputs.seek(0)
            subprocess.run(["javac","-encoding","UTF-8","-d",str(root),str(MODEL/"RadarModel.java"),
                            str(MODEL/"RadarFeed.java"),str(MODEL/"RadarHistory.java"),
                            str(HERE/"RadarPublisher.java")],check=True)
            subprocess.run(["java","-cp",str(root),"io.github.tro123n.blitzer.RadarPublisher",str(args.state)],
                           stdin=inputs,check=True)
        if args.remote_state:
            transfer("STATE",private,upload=True)


if __name__ == "__main__":
    main()
