"""One private job. Read an authorized export, keep aggregate state, write only the public forecast."""
import argparse
from email.utils import parsedate_to_datetime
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


def rows(dbfile):
    db = sqlite3.connect(dbfile.resolve().as_uri() + "?mode=ro&immutable=1", uri=True)
    try:
        db.execute("PRAGMA trusted_schema=OFF")
        db.execute("PRAGMA query_only=ON")
        db.setlimit(sqlite3.SQLITE_LIMIT_LENGTH, 1024*1024)
        if db.execute("SELECT type FROM sqlite_master WHERE name='blitzermob'").fetchone() != ("table",):
            raise ValueError("missing blitzermob table")
        cols = {r[1] for r in db.execute("PRAGMA table_info(blitzermob)")}
        if not {"id", "lat", "long", "type"} <= cols:
            raise ValueError("unexpected schema")
        extra = ",".join('"' + c + '"' if c in cols else "NULL" for c in ("street","count","traffic_heading"))
        query = 'SELECT lat,"long",id,type,' + extra + ' FROM blitzermob ORDER BY id LIMIT 50001'
        for i,(y,x,ident,kind,street,count,heading) in enumerate(db.execute(query)):
            if i>=50000:
                raise ValueError("truncated source")
            if int(kind) in (-2,-1,0,4,5,20,21,22,23,24,25,26,99):
                continue  # police and alcohol checks are not camera forecasts
            if int(kind) not in (1,2,3,6,7,8,9,10,11,12,13,14,15):
                raise ValueError("unknown mobile category")
            street = re.sub(r"^\s*[A-Za-zÄÖÜäöüß]{2,12}\.\s*[-–—]\s+", "", street or "")
            road = street.strip().encode("utf-8")[:512]
            yield struct.pack(">ddqh?H", float(y), float(x), int(ident),
                              traffic_heading(heading), int(count or 0)>0, len(road)) + road
    finally:
        db.close()


def traffic_heading(value):
    """Match the phone's bounded, clockwise traffic bearing. Keep unknown directions unknown."""
    text = str(value).strip()
    if not re.fullmatch(r"[0-9]{1,3}(?:\.[0-9]+)?", text):
        return -1
    angle = float(text)
    return int(angle + 0.5) % 360 if angle <= 360 else -1


def convert(archive, temporary, output, national=False):
    with zipfile.ZipFile(archive) as z:
        if (len(set(z.namelist()))!=len(z.namelist()) or sum(f.file_size for f in z.infolist())>LIMIT
                or z.getinfo("index.json").file_size>2000000):
            raise ValueError("archive limit")
        entries = json.loads(z.read("index.json"))
        if not isinstance(entries,list) or not 1<=len(entries)<=5000:
            raise ValueError("snapshot count")
        seen=set()
        for entry in sorted(entries,key=lambda r:r["at"]):
            if entry.get("complete") is not True:
                continue
            lat,lon = float(entry["lat"]),float(entry["lon"])
            # One complete 0.2 degree home cell per timestamp. Never infer absence outside the supplied radius.
            if not national and any(not math.isclose((x*5)%1, .5, abs_tol=1e-6) for x in (lat,lon)):
                raise ValueError("specify cell centre")
            if entry["file"] in seen or int(entry["at"])<=0:
                raise ValueError("invalid or reused snapshot")
            seen.add(entry["file"])
            if z.getinfo(entry["file"]).file_size>8*1024*1024:
                raise ValueError("database limit")
            temporary.write_bytes(z.read(entry["file"]))
            data = list(rows(temporary))
            for y,x in (entry["cells"] if national else [(lat,lon)]):
                reach=float(entry["reach_m"])
                selected=data
                if national:
                    # Only use a radius entirely within the estimated footprint of the parent query.
                    reach=max(1,reach-111195*math.hypot(y-lat,(x-lon)*math.cos(math.radians(lat)))-100)
                    selected=[]
                    for row in data:
                        a,b=struct.unpack_from(">dd",row)
                        if math.floor(a*5+1e-8)==int(y*5) and math.floor(b*5+1e-8)==int(x*5):
                            selected.append(row)
                output.write(struct.pack(">qdddi",int(entry["at"]),y,x,reach,len(selected)))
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
        with (root/"in").open("w+b") as inputs:
            convert(archive,root/"slice.db",inputs,national)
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
