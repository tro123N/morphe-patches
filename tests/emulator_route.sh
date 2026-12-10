#!/bin/bash
# A drive past a fixed camera with Maps' navigation, as a driver sees it -- movement on (animations at 1x), German:
# Google's own Maps installed with its signature (Google's servers answer: routes come) and the patched APK, built
# with Google's package name, bind-mounted over it (as Morphe Manager's root "mount" install); the setup skipped (the
# preset: the standard settings); a fixed camera of Blitzer.de's on a fairly straight road (tests/route_pick.py);
# navigation from about 2.5 km before it to just after it, driven by NMEA fixes with speed and heading
# (tests/route_drive.py) -- once at the camera's limit, once a good deal faster -- with screenshots, UI dumps, a
# screen recording of the last stretch and the card's log lines in OUT.
#
#   tests/emulator_route.sh <patched apk (Google's package name)> <stock apkm> <route.json> <out dir>
set -uo pipefail
APK=$1
MOUNT_APKM=$2
ROUTE=$3
OUT=$4
mkdir -p "$OUT"
PKG=com.google.android.apps.maps
MAPS="$PKG/com.google.android.maps.MapsActivity"
step() { echo "[$(date +%T)] $*"; adb shell log -t BlitzerTest "\"STEP $*\"" 2>/dev/null; }
raw_dump() {
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    adb pull /sdcard/ui.xml "$OUT/$1.xml" > /dev/null 2>&1
}
unblock() {
    for _ in 1 2 3; do
        raw_dump unblock
        grep -qE "isn&apos;t responding|isn't responding|reagiert nicht|antwortet nicht" "$OUT/unblock.xml" 2>/dev/null || return 0
        python3 - "$OUT/unblock.xml" <<'EOF2' | { read -r x y && [ -n "$x" ] && adb shell input tap "$x" "$y"; }
import re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='replace').read()
for m in re.finditer(r'<node [^>]*>', xml):
    node = m.group(0)
    if re.search(r' text="(Wait|Warten)"', node):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
EOF2
        sleep 2
    done
}
shot() { unblock; adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; }
dump() { unblock; raw_dump "$1"; }
fix() { adb emu geo fix "$2" "$1" > /dev/null 2>&1; }   # lat lng
tap_text() {
    dump tap
    python3 - "$OUT/tap.xml" "$1" <<'EOF' | { read -r x y && [ -n "$x" ] && adb shell input tap "$x" "$y"; }
import html, re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='replace').read()
nodes = []
for m in re.finditer(r'<node [^>]*>', xml):
    node = m.group(0)
    t = re.search(r' text="([^"]*)"', node)
    d = re.search(r' content-desc="([^"]*)"', node)
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
    if b:
        nodes.append((html.unescape(t.group(1)) if t else '', html.unescape(d.group(1)) if d else '', b))
want = sys.argv[2]
hit = next((n for n in nodes if want in (n[0], n[1])), None) or next((n for n in nodes if want in n[0] or want in n[1]), None)
if hit:
    x1, y1, x2, y2 = map(int, hit[2].groups())
    print((x1 + x2) // 2, (y1 + y2) // 2)
EOF
}
route_state() {
    python3 - "$OUT/$1.xml" "${2:-}" <<'EOF'
import html, re, sys
try:
    xml = open(sys.argv[1], encoding='utf-8', errors='replace').read()
except OSError:
    xml = ''
texts = [html.unescape(t) for t in re.findall(r' (?:text|content-desc)="([^"]+)"', xml)]
joined = '\n'.join(texts)
timed = re.search(r'\b\d+\s*(min|Min\.?|hr|Std\.?)(\b|$)', joined)
guiding = re.search(r'(Close|Exit|End) navigation|Navigation beenden|^(Exit|Beenden|Re-center|Zentrieren)$', joined, re.M)
preview = any(t in ('Start', 'Starten', 'Preview', 'Vorschau', 'Steps', 'Schritte') for t in texts)
if timed and guiding:
    print('guidance')
elif timed and preview:
    print('tap Start' if sys.argv[2] == 'guide' and 'Start' in texts else
          ('tap Starten' if sys.argv[2] == 'guide' and 'Starten' in texts else 'route'))
elif any(t in ('Choose start location', 'Startpunkt wählen', 'Startort auswählen') for t in texts):
    print('no-location')
elif any(re.match(r'(Driving|Transit|Walking|Bicycling) mode:\s*$', t) for t in texts):
    print('no-route')
elif re.search(r"connect to Maps|keine Verbindung|No route|Keine Route|find a route|calculate", joined, re.I):
    print('cannot')
else:
    for label in ('Dismiss', 'Schließen', 'Got it', 'Verstanden', 'OK', 'Continue', 'Weiter', 'Accept', 'Akzeptieren',
                  'Not now', 'Nicht jetzt', 'Skip', 'Überspringen', 'No thanks', 'Nein danke', 'Ich stimme zu'):
        if label in texts:
            print('tap ' + label)
            break
    else:
        print('unknown')
EOF
}
settle() {
    local name=$1 until=$(( $(date +%s) + ${2:-150} )) mode=${3:-} state=unknown taps=0
    while [ "$(date +%s)" -lt "$until" ]; do
        dump "$name"
        state=$(route_state "$name" "$mode")
        case "$state" in
            "tap "*)
                [ $taps -lt 8 ] || { state=unknown; sleep 5; continue; }
                taps=$((taps + 1))
                echo "$name: tap ${state#tap }"
                tap_text "${state#tap }"
                state=unknown
                sleep 5 ;;
            guidance|cannot) break ;;
            route|no-location) [ "$mode" = guide ] && { sleep 5; continue; }; break ;;
            *) sleep 5 ;;
        esac
    done
    echo "$name: $state"
    { echo "$state"; python3 -c "import html,re,sys; print(' | '.join(html.unescape(t) for t in re.findall(r' (?:text|content-desc)=\"([^\"]+)\"', open(sys.argv[1], errors='replace').read())[:40]))" "$OUT/$name.xml" 2>/dev/null; } > "$OUT/$name.txt"
    shot "$name"
    STATE=$state
}
# The route's start, end (lat lng) from the picked drive.
read -r SLAT SLNG ELAT ELNG < <(python3 -c "import json,sys; r=json.load(open(sys.argv[1])); print(r['start'][0], r['start'][1], r['end'][0], r['end'][1])" "$ROUTE")
VMAX=$(python3 -c "import json,sys; v=json.load(open(sys.argv[1]))['info'].get('vmax'); print(int(v) if str(v).isdigit() and 30 <= int(v) <= 130 else 50)" "$ROUTE")
echo "route: from $SLAT,$SLNG to $ELAT,$ELNG, limit $VMAX"

step "setup"
# Movement as on a phone: the system's animations at 1x (the runner turned them off).
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1
adb shell settings put secure location_mode 3
adb shell cmd location set-location-enabled true 2>/dev/null
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard 2>/dev/null
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher > /dev/null 2>&1

step "install"
rm -rf /tmp/apkm && mkdir -p /tmp/apkm && unzip -q -o "$MOUNT_APKM" -d /tmp/apkm
splits=(/tmp/apkm/base.apk /tmp/apkm/split_config.arm64_v8a.apk)
for s in xxhdpi en de; do [ -f "/tmp/apkm/split_config.$s.apk" ] && splits+=("/tmp/apkm/split_config.$s.apk"); done
boot() {
    adb wait-for-device
    until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
    adb root > /dev/null 2>&1
    sleep 3
    adb wait-for-device
    until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
}
boot
# German, as the phone this is for (from the next start on).
adb shell setprop persist.sys.locale de-DE
if adb shell pm list packages -s | tr -d '\r' | grep -qx "package:$PKG"; then
    sys=$(adb shell pm path "$PKG" | tr -d '\r' | head -1 | sed 's/package://')
    echo "system Maps: $sys" | tee "$OUT/remount.txt"
    adb shell avbctl disable-verification >> "$OUT/remount.txt" 2>&1
    adb remount >> "$OUT/remount.txt" 2>&1
    if grep -qiE "reboot|verity" "$OUT/remount.txt"; then
        adb reboot
        boot
        adb remount >> "$OUT/remount.txt" 2>&1
    fi
    adb shell rm -rf "$(dirname "$sys")" >> "$OUT/remount.txt" 2>&1
fi
adb reboot
boot
adb shell pm path "$PKG" >> "$OUT/remount.txt" 2>&1
cat "$OUT/remount.txt"
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard 2>/dev/null
echo "locale: $(adb shell getprop persist.sys.locale | tr -d '\r')"
adb install-multiple -r -g "${splits[@]}" > "$OUT/install.txt" 2>&1
stock=$(adb shell pm path "$PKG" | tr -d '\r' | grep '/base.apk' | head -1 | sed 's/package://')
echo "stock base: $stock" | tee -a "$OUT/install.txt"
if [ -z "$stock" ]; then
    echo "setup failed: Google's Maps could not be installed" | tee "$OUT/setup-failed.txt"
    cat "$OUT/install.txt"
    exit 0
fi
adb push "$APK" /data/local/tmp/patched.apk > /dev/null
adb shell "mkdir -p /data/adb/morphe && mv /data/local/tmp/patched.apk /data/adb/morphe/$PKG.apk && \
    chmod 644 /data/adb/morphe/$PKG.apk && chown system:system /data/adb/morphe/$PKG.apk && \
    chcon u:object_r:apk_data_file:s0 /data/adb/morphe/$PKG.apk && \
    mount -o bind /data/adb/morphe/$PKG.apk $stock && \
    for z in \$(pidof zygote zygote64); do nsenter -t \$z -m -- mount -o bind /data/adb/morphe/$PKG.apk $stock; done; \
    pm compile --reset $PKG > /dev/null 2>&1; am force-stop $PKG; echo mounted" >> "$OUT/install.txt" 2>&1
cat "$OUT/install.txt"
adb shell dumpsys package "$PKG" | grep -E "versionName" > "$OUT/package.txt"

adb logcat -c
adb logcat -v threadtime > "$OUT/logcat.txt" 2>&1 &
LOGCAT=$!

step "map"
fix "$SLAT" "$SLNG"
adb shell am start -W -a android.intent.action.VIEW -d "geo:$SLAT,$SLNG?z=15" -n "$MAPS" > "$OUT/start.txt" 2>&1
sleep 45
shot r01-map-start
dump r01-map-start
# Past Maps' first-run screens and Blitzer.de's setup (skipped: the preset, the standard settings).
for label in "Überspringen" "Skip" "Ich stimme zu" "Akzeptieren" "Accept" "Verstanden" "Got it" "OK" "Nicht jetzt" "Not now" "Zustimmen" "Agree"; do
    tap_text "$label" && sleep 3
done
for i in $(seq 1 10); do
    fix "$(python3 -c "print($SLAT + $i * 0.00002)")" "$(python3 -c "print($SLNG + $i * 0.00002)")"
    sleep 2
done
fix "$SLAT" "$SLNG"
sleep 15
shot r02-map
dump r02-map
python3 tests/ui_facts.py "$OUT/r02-map.xml" "r02-map (route)"
adb shell cat "/data/data/$PKG/shared_prefs/blitzer_de.xml" > "$OUT/prefs-start.xml" 2>&1

# One drive: navigation from the start to the end, then the drive at $2 km/h; $1 its name.
drive() {
    local name=$1 kmh=$2
    step "$name: navigation"
    fix "$SLAT" "$SLNG"
    sleep 3
    adb shell am start -W -a android.intent.action.VIEW -d "google.navigation:q=$ELAT,$ELNG\&mode=d" -n "$MAPS" > "$OUT/$name-nav-start.txt" 2>&1
    sleep 12
    settle "$name-nav" 180 guide
    python3 tests/ui_facts.py "$OUT/$name-nav.xml" "$name-nav (route)"
    if [ "$STATE" != guidance ]; then
        echo "$name: no guidance ($STATE) -- driven all the same (the drive mode, without a route)"
    fi
    step "$name: drive at $kmh km/h"
    python3 tests/route_drive.py "$ROUTE" "$kmh" "$OUT" "$name" 1300
    adb shell cat "/data/data/$PKG/shared_prefs/blitzer_de.xml" > "$OUT/$name-prefs.xml" 2>&1
}

drive d1 "$VMAX"
adb shell am force-stop "$PKG"
sleep 3
adb shell am start -W -a android.intent.action.VIEW -d "geo:$SLAT,$SLNG?z=15" -n "$MAPS" > /dev/null 2>&1
sleep 25
drive d2 "$((VMAX + 30))"

step "end"
adb shell am force-stop "$PKG"
sleep 2
kill "$LOGCAT" 2>/dev/null
adb logcat -d -b crash > "$OUT/crash.txt" 2>&1
echo "---- card lines (route) ----"
grep -E "blitzer\.de: card|BlitzerTest" "$OUT/logcat.txt" 2>/dev/null | cut -c1-230 | tail -150
echo "---- crashes ----"
grep -E "FATAL EXCEPTION|AndroidRuntime" -A8 "$OUT/crash.txt" "$OUT/logcat.txt" 2>/dev/null | cut -c1-220 | head -60
echo "done: $(ls "$OUT" | wc -l) files"
