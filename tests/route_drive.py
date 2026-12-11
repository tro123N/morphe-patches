#!/usr/bin/env python3
"""Drives the emulator along a picked route (tests/route_pick.py) at a set speed, as a GPS receiver would report it:
an NMEA fix every second through the emulator console (GGA and RMC: position, speed, course), so the app sees a
measured speed and heading. On the way: a screenshot at each distance to the camera asked for (taken beside the
drive, which never waits for it), a UI dump at some of them, and a screen recording from [rec_from] metres before
the camera until the drive ends. Every step goes to the device log too (tag BlitzerTest), to line up with the card's
own lines and the recording.

    tests/route_drive.py <route.json> <km/h> <out dir> <name> [rec_from metres]
"""
import datetime
import json
import math
import os
import subprocess
import sys
import threading
import time

R = 6371000.0


def dist(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * R * math.asin(math.sqrt(h))


def bearing(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    y = math.sin(lo2 - lo1) * math.cos(la2)
    x = math.cos(la1) * math.sin(la2) - math.sin(la1) * math.cos(la2) * math.cos(lo2 - lo1)
    return (math.degrees(math.atan2(y, x)) + 360) % 360


def nmea(body):
    cs = 0
    for ch in body:
        cs ^= ord(ch)
    return "$%s*%02X" % (body, cs)


def coord(v, pos, neg, width):
    hemi = pos if v >= 0 else neg
    v = abs(v)
    deg = int(v)
    minutes = (v - deg) * 60
    return ("%0" + str(width) + "d%07.4f") % (deg, minutes), hemi


def adb(*args, timeout=20):
    try:
        return subprocess.run(["adb", *args], capture_output=True, timeout=timeout).stdout
    except Exception:  # noqa: BLE001 -- a step lost, never the drive
        return b""


def note(msg, log):
    line = "[%s] %s" % (datetime.datetime.now().strftime("%H:%M:%S.%f")[:-3], msg)
    print(line, flush=True)
    log.write(line + "\n")
    log.flush()
    adb("shell", "log", "-t", "BlitzerTest", "'STEP %s'" % msg.replace("'", ""), timeout=5)


def fix(lat, lng, mps, course):
    # As the emulator's GNSS takes them (goldfish's parser: whole seconds, the variation and its side given).
    now = datetime.datetime.now(datetime.timezone.utc)
    hms = now.strftime("%H%M%S")
    la, ns = coord(lat, "N", "S", 2)
    lo, ew = coord(lng, "E", "W", 3)
    gga = nmea("GPGGA,%s,%s,%s,%s,%s,1,10,0.8,40.0,M,47.0,M,," % (hms, la, ns, lo, ew))
    rmc = nmea("GPRMC,%s,A,%s,%s,%s,%s,%.1f,%.1f,%s,0.0,E" % (hms, la, ns, lo, ew, mps * 1.943844, course, now.strftime("%d%m%y")))
    adb("emu", "geo", "nmea", gga, timeout=5)
    adb("emu", "geo", "nmea", rmc, timeout=5)


def shot(out, name, with_dump):
    try:
        with open(os.path.join(out, name + ".png"), "wb") as f:
            f.write(adb("exec-out", "screencap", "-p", timeout=25))
        if with_dump:
            adb("shell", "uiautomator", "dump", "/sdcard/route-ui.xml", timeout=40)
            with open(os.path.join(out, name + ".xml"), "wb") as f:
                f.write(adb("exec-out", "cat", "/sdcard/route-ui.xml", timeout=15))
    except Exception:  # noqa: BLE001
        pass


WELCOME = ("Willkommen bei der Google Maps-Navigation", "Welcome to Google Maps navigation", "Welcome to Google Maps Navigation")


def tap_node(xml, pattern):
    import re
    for node in re.findall(r"<node [^>]*>", xml):
        if re.search(pattern, node):
            m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
            if m:
                x1, y1, x2, y2 = map(int, m.groups())
                adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2), timeout=10)
                return True
    return False


def watch(stop, log):
    """What covers the map while driving, out of the way: the system's "isn't responding" notice of a slow emulator
    (waited out), and Maps' own first-navigation notice (the drive mode starts a navigation; accepted, once)."""
    welcomed = False
    i = 0
    while not stop.wait(4.0):
        i += 1
        focus = adb("shell", "dumpsys window | grep mCurrentFocus", timeout=15).decode("utf-8", "replace")
        anr = "Not Responding" in focus
        if not anr and (welcomed or i % 3):
            continue   # the notice of Maps checked every 12 s only (a UI dump is heavy on the emulator)
        adb("shell", "uiautomator", "dump", "/sdcard/route-watch.xml", timeout=30)
        xml = adb("exec-out", "cat", "/sdcard/route-watch.xml", timeout=15).decode("utf-8", "replace")
        xml = xml.replace("\xa0", " ").replace("&#160;", " ")   # "Google Maps" with a no-break space
        if anr or "aerr_wait" in xml:
            if tap_node(xml, r'resource-id="android:id/aerr_wait"|text="(Warten|Wait)"'):
                note("a not-responding notice waited out", log)
            continue
        if (any(w in xml for w in WELCOME) or "navigation_welcome_title_text" in xml) \
                and tap_node(xml, r'resource-id="android:id/button1"|text="(OK|Ok|Okay|Weiter|Got it|Verstanden)"'):
            note("Maps' navigation notice accepted", log)
            welcomed = True


def main():
    route = json.load(open(sys.argv[1]))
    kmh = float(sys.argv[2])
    out = sys.argv[3]
    name = sys.argv[4]
    rec_from = float(sys.argv[5]) if len(sys.argv) > 5 else 1300.0
    os.makedirs(out, exist_ok=True)
    log = open(os.path.join(out, name + "-drive.txt"), "w")
    pts = route["points"]
    cum = [0.0]
    for a, b in zip(pts, pts[1:]):
        cum.append(cum[-1] + dist(a, b))
    cam_at, length = route["at"], cum[-1]
    mps = kmh / 3.6
    # Screenshots at these metres before the camera (negative: past it), a UI dump with the starred ones.
    marks = [2300, 1800, 1300, 1000, 800, 650, 500, 400, 300, 200, 120, 60, 20, -15, -60, -150, -300]
    dumps = {1300, 650, 300, 60, -60}
    shots_done = set()
    threads = []
    note("%s: drive %.0f m at %.0f km/h, camera at %.0f m (%s)" % (name, length, kmh, cam_at, json.dumps(route.get("info"), ensure_ascii=False)), log)
    rec = None
    rec_at = 0.0
    part = ""
    parts = []
    t0 = time.time()
    stop = threading.Event()
    watcher = threading.Thread(target=watch, args=(stop, log), daemon=True)
    watcher.start()
    s = 0.0
    k = 1
    while True:
        s = min(length, (time.time() - t0) * mps)
        while k < len(cum) - 1 and cum[k] < s:
            k += 1
        seg = max(cum[k] - cum[k - 1], 1e-6)
        f = max(0.0, min(1.0, (s - cum[k - 1]) / seg))
        lat = pts[k - 1][0] + (pts[k][0] - pts[k - 1][0]) * f
        lng = pts[k - 1][1] + (pts[k][1] - pts[k - 1][1]) * f
        course = bearing(pts[k - 1], pts[k])
        fix(lat, lng, mps if s < length else 0.0, course)
        to_cam = cam_at - s
        if to_cam <= rec_from and (rec is None or time.time() - rec_at > 170):
            # The screen in parts of under three minutes (screenrecord's limit), one after the other.
            if rec is not None:
                adb("shell", "pkill", "-INT", "screenrecord", timeout=10)
                try:
                    rec.wait(timeout=10)
                except Exception:  # noqa: BLE001
                    rec.kill()
                parts.append(part)
            part = "%s-%d" % (name, len(parts) + 1)
            adb("shell", "rm", "-f", "/sdcard/%s.mp4" % part)
            rec = subprocess.Popen(["adb", "shell", "screenrecord", "--size", "540x1200", "--bit-rate", "1500000",
                                    "--time-limit", "175", "/sdcard/%s.mp4" % part])
            rec_at = time.time()
            note("%s: recording %s from %.0f m before the camera" % (name, part, to_cam), log)
        for m in marks:
            if m not in shots_done and to_cam <= m:
                shots_done.add(m)
                tag = "%s-%s%dm" % (name, "minus" if m < 0 else "", abs(m))
                note("%s: %.0f m to the camera (shot %s)" % (name, to_cam, tag), log)
                t = threading.Thread(target=shot, args=(out, tag, m in dumps), daemon=True)
                t.start()
                threads.append(t)
        if s >= length:
            break
        time.sleep(max(0.0, 1.0 - ((time.time() - t0) % 1.0)))
    note("%s: arrived (%.0f m)" % (name, length), log)
    # Standing at the end: what the card does once the warning is over (small again after a few seconds).
    for i in range(20):
        fix(pts[-1][0], pts[-1][1], 0.0, bearing(pts[-2], pts[-1]))
        if i in (5, 12, 19):
            tag = "%s-end%ds" % (name, i)
            note("%s: %d s after arriving (shot %s)" % (name, i, tag), log)
            t = threading.Thread(target=shot, args=(out, tag, i == 12), daemon=True)
            t.start()
            threads.append(t)
        time.sleep(1.0)
    stop.set()
    for t in threads:
        t.join(timeout=60)
    if rec is not None:
        # Ends the recording cleanly (its file closed), then fetches every part.
        adb("shell", "pkill", "-INT", "screenrecord", timeout=10)
        try:
            rec.wait(timeout=20)
        except Exception:  # noqa: BLE001
            rec.kill()
        parts.append(part)
        time.sleep(2)
        for p in parts:
            adb("pull", "/sdcard/%s.mp4" % p, os.path.join(out, p + ".mp4"), timeout=120)
    note("%s: done" % name, log)


if __name__ == "__main__":
    main()
