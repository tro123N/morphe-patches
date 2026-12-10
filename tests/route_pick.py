#!/usr/bin/env python3
"""Picks a drive past a fixed camera of Blitzer.de's for the emulator's route test: a camera near the given point on a
road a car goes straight through, a start about 2.5 km before it and an end about 0.6 km after it (OSRM's public
server), and the road between as points. Runs where the CI runner has the internet (not on the emulator).

    tests/route_pick.py <lat> <lng> <out.json>

Writes {start, camera, end: [lat, lng], points: [[lat, lng], ...], at: metres of the camera along the points,
length: metres in all, info: what the camera is}. Exit 1 when no camera gave a drive.
"""
import json
import math
import sys
import time
import urllib.parse
import urllib.request

BLITZER = "https://www.blitzer.de/karte/api/markers"
FIXED = "101,102,103,104,105,106,107,108,109,110,111,112,113,114,115,117"
AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
OSRM = "https://router.project-osrm.org/route/v1/driving/"


def get(url, headers):
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=40) as r:
        return json.loads(r.read().decode("utf-8", "replace"))


def dist(a, b):
    """Metres between [lat, lng] a and b."""
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * 6371000.0 * math.asin(math.sqrt(h))


def bearing(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    y = math.sin(lo2 - lo1) * math.cos(la2)
    x = math.cos(la1) * math.sin(la2) - math.sin(la1) * math.cos(la2) * math.cos(lo2 - lo1)
    return (math.degrees(math.atan2(y, x)) + 360) % 360


def offset(p, metres, deg):
    """The point [metres] from [p] towards [deg] (from north)."""
    d, b = metres / 6371000.0, math.radians(deg)
    la1, lo1 = math.radians(p[0]), math.radians(p[1])
    la2 = math.asin(math.sin(la1) * math.cos(d) + math.cos(la1) * math.sin(d) * math.cos(b))
    lo2 = lo1 + math.atan2(math.sin(b) * math.sin(d) * math.cos(la1), math.cos(d) - math.sin(la1) * math.sin(la2))
    return [math.degrees(la2), math.degrees(lo2)]


def cameras(centre, km):
    dlat = km / 111.0
    dlng = km / (111.0 * math.cos(math.radians(centre[0])))
    box = "%.6f,%.6f,%.6f,%.6f" % (centre[0] - dlat, centre[1] - dlng, centre[0] + dlat, centre[1] + dlng)
    data = get(BLITZER + "?type=" + FIXED + "&z=18&box=" + box,
               {"User-Agent": AGENT, "Accept": "application/json, text/plain, */*", "Referer": "https://www.blitzer.de/karte/"})
    found = []
    for p in data.get("pois") or []:
        t = str(p.get("type", "")).strip()
        if t not in FIXED.split(","):
            continue
        try:
            at = [float(p["lat"]), float(p["lng"])]
        except (KeyError, TypeError, ValueError):
            continue
        address = p.get("address") if isinstance(p.get("address"), dict) else {}
        found.append({"at": at, "type": t, "vmax": p.get("vmax"), "id": p.get("id"),
                      "street": p.get("street") or address.get("street") or "",
                      "city": p.get("city") or address.get("city") or ""})
    found.sort(key=lambda c: dist(centre, c["at"]))
    print("fixed cameras in the box: %d" % len(found))
    return found


def drive(cam, deg):
    """A drive from 2.5 km towards [deg] of [cam] through it to 0.6 km beyond, if OSRM finds a fairly straight one."""
    start, end = offset(cam["at"], 2500, deg), offset(cam["at"], 600, (deg + 180) % 360)
    coords = ";".join("%.6f,%.6f" % (p[1], p[0]) for p in (start, cam["at"], end))
    r = get(OSRM + coords + "?overview=full&geometries=geojson&continue_straight=true",
            {"User-Agent": "tro123N-morphe-patches-ci (emulator route test)"})
    if r.get("code") != "Ok" or not r.get("routes"):
        return None, "no route"
    route, wps = r["routes"][0], r["waypoints"]
    if wps[1].get("distance", 999) > 20:
        return None, "camera %.0f m off the road" % wps[1].get("distance", 999)
    if wps[0].get("distance", 999) > 250 or wps[2].get("distance", 999) > 250:
        return None, "start or end off the roads"
    points = [[c[1], c[0]] for c in route["geometry"]["coordinates"]]
    cum = [0.0]
    for a, b in zip(points, points[1:]):
        cum.append(cum[-1] + dist(a, b))
    snapped = [wps[1]["location"][1], wps[1]["location"][0]]
    i = min(range(len(points)), key=lambda k: dist(points[k], snapped))
    at = cum[i]
    length = cum[-1]
    straight = dist(points[0], snapped) + dist(snapped, points[-1])
    if length > 1.5 * straight:
        return None, "a detour (%.0f m for %.0f m)" % (length, straight)
    if not 1500 <= at <= 3600 or length - at < 300:
        return None, "camera at %.0f of %.0f m" % (at, length)

    def heading_at(m):
        k = max(1, min(len(points) - 1, next((j for j, c in enumerate(cum) if c >= m), len(points) - 1)))
        return bearing(points[k - 1], points[k])
    turn = abs((heading_at(at + 60) - heading_at(at - 60) + 540) % 360 - 180)
    if turn > 60:
        return None, "turns %.0f degrees at the camera" % turn
    return {"start": points[0], "camera": snapped, "end": points[-1], "points": points, "at": round(at, 1),
            "length": round(length, 1), "info": cam}, "ok"


def main():
    centre = [float(sys.argv[1]), float(sys.argv[2])]
    out = sys.argv[3]
    try:
        cams = cameras(centre, 7.0)
    except Exception as e:  # noqa: BLE001 -- any failure: no drive
        print("Blitzer.de's cameras: %s" % e)
        sys.exit(1)
    tried = 0
    for cam in cams[:25]:
        for deg in (0, 90, 180, 270, 45, 135, 225, 315):
            if tried >= 60:
                break
            tried += 1
            try:
                got, why = drive(cam, deg)
            except Exception as e:  # noqa: BLE001
                got, why = None, str(e)
            time.sleep(1.1)   # OSRM's demo server: about a request a second
            print("camera %s (%s %s, %s km/h) from %d deg: %s" % (cam["id"], cam["street"], cam["city"], cam["vmax"], deg, why))
            if got:
                with open(out, "w") as f:
                    json.dump(got, f)
                print("picked: camera at %.0f m of %.0f m, %s" % (got["at"], got["length"], json.dumps(cam, ensure_ascii=False)))
                return
    sys.exit(1)


if __name__ == "__main__":
    main()
