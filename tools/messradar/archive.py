"""Private monthly SQLite ledger. Never included in the public forecast.

A row is one day's observation of a source report at one location. A collector
retry, a neighbouring query or a longer lived trailer cannot increase the row
count. The time mask records *sightings*, not independent deployments.
"""
import contextlib
import gzip
from datetime import datetime
import math
from pathlib import Path
import shutil
import sqlite3
import sys
import tempfile
from zoneinfo import ZoneInfo

ZONE = ZoneInfo("Europe/Berlin")
SCHEMA = """
CREATE TABLE IF NOT EXISTS reports (
    day TEXT NOT NULL, report_id INTEGER NOT NULL,
    lat_e6 INTEGER NOT NULL, lon_e6 INTEGER NOT NULL,
    kind INTEGER NOT NULL, trailer INTEGER NOT NULL, heading INTEGER NOT NULL,
    confirmed INTEGER NOT NULL, reported_ms INTEGER NOT NULL,
    first_seen_ms INTEGER NOT NULL, last_seen_ms INTEGER NOT NULL, slots INTEGER NOT NULL,
    PRIMARY KEY (day,report_id,lat_e6,lon_e6)
) WITHOUT ROWID
"""
UPSERT = """
INSERT INTO reports VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
ON CONFLICT(day,report_id,lat_e6,lon_e6) DO UPDATE SET
    first_seen_ms=min(first_seen_ms,excluded.first_seen_ms),
    last_seen_ms=max(last_seen_ms,excluded.last_seen_ms),
    slots=slots|excluded.slots,
    confirmed=max(confirmed,excluded.confirmed),
    trailer=max(trailer,excluded.trailer),
    reported_ms=max(reported_ms,excluded.reported_ms),
    heading=CASE WHEN heading=-1 OR (excluded.heading!=-1 AND excluded.last_seen_ms>last_seen_ms)
                 THEN excluded.heading ELSE heading END
"""


def connect(path):
    db=sqlite3.connect(path)
    try:
        db.execute("PRAGMA trusted_schema=OFF")
        if db.execute("PRAGMA user_version").fetchone()[0] not in (0,1):
            raise ValueError("unrecognized report ledger")
        db.execute(SCHEMA)
        db.execute("PRAGMA user_version=1")
        return db
    except Exception:
        db.close()
        raise


def check(db, month):
    if (db.execute("PRAGMA quick_check(1)").fetchone()!=("ok",) or
        db.execute("SELECT 1 FROM reports WHERE substr(day,1,7)<>? OR slots NOT BETWEEN 1 AND 63 "
                   "OR last_seen_ms<first_seen_ms LIMIT 1",(month,)).fetchone()):
        raise ValueError("invalid private report ledger")


class Archive:
    """Collect only validated mobile camera rows. Store no street text or user data."""
    def __init__(self, path, national):
        self.path=path
        self.cells=None
        if national:
            from germany import blocks
            self.cells={(int(y*5),int(x*5)) for cells in blocks().values() for y,x in cells}
        self.databases={}

    def add(self, at, ident, y, x, signature, confirmed, reported):
        if self.cells is not None and (math.floor(y*5+1e-8),math.floor(x*5+1e-8)) not in self.cells:
            return
        stamp=datetime.fromtimestamp(at/1000,ZONE)
        date=stamp.date().isoformat()
        month=date[:7]
        if month not in self.databases:
            self.databases[month]=connect(self.path/f"reports-{month}.sqlite")
        kind,trailer,angle,_=signature
        self.databases[month].execute(UPSERT,(
            date,ident,round(y*1e6),round(x*1e6),kind,trailer,angle,
            confirmed,reported,at,at,1<<(stamp.hour//4)))

    def __enter__(self):
        return self

    def __exit__(self, exc, *_):
        try:
            if exc is None:
                for month,db in self.databases.items():
                    check(db,month)
                    db.commit()
        finally:
            for db in self.databases.values():
                db.close()


def merge(delta, previous, target):
    """Merge a job's delta into a validated copy. Never replace the previous upload."""
    month=delta.stem.removeprefix("reports-")
    with tempfile.TemporaryDirectory(dir=target.parent) as tmp:
        path=Path(tmp)/"month.sqlite"
        if previous is not None:
            with gzip.open(previous,"rb") as src, path.open("wb") as out:
                shutil.copyfileobj(src,out)
            with contextlib.closing(sqlite3.connect(path)) as old:
                old.execute("PRAGMA trusted_schema=OFF")
                if old.execute("PRAGMA user_version").fetchone()!=(1,):
                    raise ValueError("missing or unsupported prior ledger")
                check(old,month)
        with contextlib.closing(connect(path)) as db, contextlib.closing(sqlite3.connect(delta)) as part:
            check(part,month)
            with db:
                db.executemany(UPSERT,part.execute("SELECT * FROM reports"))
            check(db,month)
            print("Private archive",month,"daily report locations",db.execute("SELECT count(*) FROM reports").fetchone()[0])
        with path.open("rb") as src, gzip.open(target,"wb",compresslevel=5) as dst:
            shutil.copyfileobj(src,dst)


if __name__=="__main__":
    merge(Path(sys.argv[1]),None if sys.argv[2]=="-" else Path(sys.argv[2]),Path(sys.argv[3]))
