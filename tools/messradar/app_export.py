"""One scheduled sample per configured cell. Never copy a phone session or persist raw responses."""
import json
import math
import re
import time
import urllib.request
import uuid
import zipfile
from email.utils import parsedate_to_datetime


def snapshot_time(headers, received_ms):
    """Age and server time are separate bounds, not two delays to add together."""
    stamp = headers.get("Last-Modified") or headers.get("Date")
    if not stamp:
        raise ValueError("undated snapshot")
    parsed = parsedate_to_datetime(stamp)
    age = headers.get("Age", "0").strip()
    if parsed.tzinfo is None or not re.fullmatch(r"[0-9]{1,10}", age):
        raise ValueError("invalid server clock")
    at = int(parsed.timestamp()*1000)
    if at > received_ms + 300_000:
        raise ValueError("future snapshot")
    at = min(at, received_ms - int(age)*1000)
    if received_ms - at > 900_000:
        raise ValueError("outdated snapshot")
    return at


def sample(model, direct, rows, archive, temporary, areas):
    source=(model/"AppData.java").read_text()
    def field(name):
        return re.search(r'String '+name+' = "([^"]+)"',source)[1]
    version=field("APP_VERSION")
    # Some releases already pin v4 on the base endpoint. Normalize only that
    # exact suffix before URL validation so a second query is never appended.
    base=field("MOBILE_URL").removesuffix("?v=4")
    if not base.startswith("https://data-ssl.atudo.net/") or "?" in base or "#" in base:
        raise ValueError("review app host")
    session=uuid.uuid4().hex
    headers={"User-Agent":"Blitzer.de/"+version+" (Android)", "Accept-Encoding":"identity",
             "Referer":"https://www.blitzer.de/karte/","Cookie":"vl_einsatz=app"}
    index=[]
    nationwide=isinstance(areas,dict)
    if not 1<=len(areas)<=(100 if nationwide else 24):
        raise ValueError("area count")
    with zipfile.ZipFile(archive,"w",zipfile.ZIP_DEFLATED) as z:
        for i,(lat,lon) in enumerate(areas):
            if i:
                time.sleep(5.2)
            url=(base+f"?v=4&lat={lat:.6f}&lon={lon:.6f}&session={session}&ver={version}"
                 +"&cspeed=0&direction=0&key="+field("APP_KEY"))
            try:
                req=urllib.request.Request(url,headers=headers)
                with urllib.request.build_opener(direct()).open(req,timeout=20) as response:
                    if response.status!=200:
                        raise ValueError("partial response")
                    at=snapshot_time(response.headers, int(time.time()*1000))
                    data=response.read(8388609)
            except Exception as error:
                if nationwide and getattr(error,"code",None) not in (401,403,429,503) and i-len(index)<6:
                    print(f"Skipped unavailable area {i}")
                    continue
                raise RuntimeError(f"App source unavailable in cell {i}: {type(error).__name__}") from None
            if len(data)>8388608 or not data.startswith(b"SQLite format 3"):
                raise ValueError("invalid mobile data")
            temporary.write_bytes(data)
            distances=[]
            extent=[]
            _,intact=rows(temporary,at,extent)
            for y,x in extent:
                distances.append(111195*math.hypot(y-lat,(x-lon)*math.cos(math.radians(lat))))
            if not distances:
                continue
            reach=min(50000,.9*max(distances)) if len(distances)>=2 else 1
            if reach<=0:
                continue
            name=f"{i}.db"
            z.writestr(name,data)
            index.append(dict(at=at,lat=lat,lon=lon,reach_m=reach,complete=True,file=name,
                              presence_only=not intact or len(distances)<2))
            if nationwide:
                index[-1]["cells"]=areas[lat,lon]
        print(f"requests={len(areas)} usable={len(index)}")
        z.writestr("index.json",json.dumps(index))
