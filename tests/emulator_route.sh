#!/bin/bash
# A drive past a fixed camera, as a driver sees it -- movement on (animations at 1x), German: this bundle's Maps as
# the phones have it; the setup skipped (the preset: the standard settings); a fixed camera of Blitzer.de's on a
# fairly straight road (tests/route_pick.py);
# a drive from about 2.5 km before it to just after it, by NMEA fixes with speed and heading
# (tests/route_drive.py; the drive mode: Google gives the emulator no routes) -- once at the camera's limit, once a
# good deal faster -- with screenshots, UI dumps, a
# screen recording of the last stretch and the card's log lines in OUT.
#
#   tests/emulator_route.sh <patched apk> <route.json> <out dir>
set -uo pipefail
APK=$1
ROUTE=$2
OUT=$3
mkdir -p "$OUT"
# The package the APK installs as (this bundle's own name for Maps, as the phones have it).
AAPT2=$(ls -d "${ANDROID_HOME:-/usr/local/lib/android/sdk}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)
PKG=$("$AAPT2" dump packagename "$APK" 2>/dev/null | tr -d '\r' | tail -1)
[ -n "$PKG" ] || PKG=com.google.android.apps.maps
echo "package: $PKG" | tee "$OUT/package-name.txt"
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
# The system's own "isn't responding" notices (a slow emulator at its start) waited out, until none came for 15 s, at
# most $1 s.
calm() {
    local until=$(( $(date +%s) + ${1:-120} )) clean=0
    while [ "$(date +%s)" -lt "$until" ] && [ "$clean" -lt 3 ]; do
        if adb shell "dumpsys window | grep mCurrentFocus" 2>/dev/null | grep -q "Not Responding"; then
            clean=0
            unblock
        else
            clean=$((clean + 1))
        fi
        sleep 5
    done
}
# Maps in front (not Blitzer.de's settings left open by a step a notice got in the way of).
front_maps() {
    local f
    for _ in 1 2 3; do
        calm 40
        f=$(adb shell "dumpsys window | grep mCurrentFocus" 2>/dev/null)
        case "$f" in
            *BlitzerSettings*|*LicenseActivity*) echo "still in the settings: back"; adb shell input keyevent KEYCODE_BACK; sleep 3 ;;
            *) return 0 ;;
        esac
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
    for label in ('Got it', 'Verstanden', 'OK', 'Continue', 'Weiter', 'Accept', 'Akzeptieren',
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
# German, as the phone this is for: the framework started again with it.
adb root > /dev/null 2>&1
sleep 3
adb wait-for-device
adb shell setprop persist.sys.locale de-DE
adb shell stop
sleep 2
adb shell start
sleep 10
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
sleep 15
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard 2>/dev/null
echo "locale: $(adb shell getprop persist.sys.locale | tr -d '\r')"
adb uninstall "$PKG" > /dev/null 2>&1
adb install -r -g "$APK" > "$OUT/install.txt" 2>&1
cat "$OUT/install.txt"
adb shell appops set "$PKG" android:mock_location allow 2>/dev/null
adb shell dumpsys package "$PKG" | grep -E "versionName|tro123n" > "$OUT/package.txt"

adb logcat -c
adb logcat -v threadtime > "$OUT/logcat.txt" 2>&1 &
LOGCAT=$!

# Blitzer.de's settings at page $1: our activity where the manifest declares it, else in the licences screen's place.
settings() {
    local extra=()
    [ -n "${1:-}" ] && extra=(--es io.github.tro123n.blitzer.page "$1")
    adb shell am start -W -n "$PKG/io.github.tro123n.blitzer.BlitzerSettings" "${extra[@]}" > "$OUT/settings-start.txt" 2>&1
    if grep -q "does not exist" "$OUT/settings-start.txt"; then
        adb shell am start -W -a io.github.tro123n.blitzer.SETTINGS \
            -n "$PKG/com.google.android.libraries.social.licenses.LicenseActivity" "${extra[@]}" >> "$OUT/settings-start.txt" 2>&1
    fi
}
# The setup skipped, as a new user who wants the standard: its page opened (if Maps did not yet), "Überspringen".
skip_setup() {
    for _ in 1 2 3; do
        calm 60
        dump setup
        if ! grep -qE "Willkommen bei Blitzer|Schritt [0-9]+ von" "$OUT/setup.xml" 2>/dev/null; then
            settings blitzer_setup
            sleep 6
        fi
        tap_text "Überspringen" && sleep 4
        grep -q "setup skipped" "$OUT/logcat.txt" 2>/dev/null && { echo "setup skipped (the preset)"; return 0; }
    done
    echo "setup: not skipped"
}
# The app's own recording (Diagnose), its lines into the system log (tag BlitzerTrace): the card's moves with times.
trace_on() {
    local before
    for _ in 1 2; do
        calm 60
        before=$(grep -c "BlitzerTrace" "$OUT/logcat.txt" 2>/dev/null)
        settings blitzer_diag
        sleep 5
        tap_text "Aufnahme starten" && sleep 6   # it closes the settings by itself: back in Maps
        [ "$(grep -c "BlitzerTrace" "$OUT/logcat.txt" 2>/dev/null)" -gt "${before:-0}" ] && { echo "recording on"; break; }
        echo "recording: not started"
    done
    front_maps
}

calm 150
step "map"
fix "$SLAT" "$SLNG"
adb shell am start -W -a android.intent.action.VIEW -d "geo:$SLAT,$SLNG?z=15" -n "$MAPS" > "$OUT/start.txt" 2>&1
sleep 45
shot r01-map-start
dump r01-map-start
# Past Maps' first-run screens.
for label in "Ich stimme zu" "Akzeptieren" "Accept" "Verstanden" "Got it" "Nicht jetzt" "Not now" "Zustimmen" "Agree"; do
    tap_text "$label" && sleep 3
done
skip_setup
adb shell am start -W -a android.intent.action.VIEW -d "geo:$SLAT,$SLNG?z=15" -n "$MAPS" > /dev/null 2>&1
for i in $(seq 1 10); do
    fix "$(python3 -c "print($SLAT + $i * 0.00002)")" "$(python3 -c "print($SLNG + $i * 0.00002)")"
    sleep 2
done
fix "$SLAT" "$SLNG"
trace_on
# Blitzer.de's answers come with a limit per minutes: the first look round uses it up. Standing here until the way
# ahead is loaded, as a phone would have it from earlier drives.
sleep 200
shot r02-map
dump r02-map
python3 tests/ui_facts.py "$OUT/r02-map.xml" "r02-map (route)"
adb shell cat "/data/data/$PKG/shared_prefs/blitzer_de.xml" > "$OUT/prefs-start.xml" 2>&1

# One drive past the camera at $2 km/h, $1 its name. Without navigation: Google's servers give the emulator no map
# and no routes (Google's own Maps neither) -- the drive mode does it, by itself from 20 km/h as a navigation (the
# preset's), with the road ahead of its own.
drive() {
    local name=$1 kmh=$2
    front_maps
    step "$name: drive at $kmh km/h"
    python3 tests/route_drive.py "$ROUTE" "$kmh" "$OUT" "$name" 99999
    adb shell cat "/data/data/$PKG/shared_prefs/blitzer_de.xml" > "$OUT/$name-prefs.xml" 2>&1
}

drive d1 "$VMAX"
adb shell am force-stop "$PKG"
sleep 3
fix "$SLAT" "$SLNG"
adb shell am start -W -a android.intent.action.VIEW -d "geo:$SLAT,$SLNG?z=15" -n "$MAPS" > /dev/null 2>&1
sleep 30
dump d2-start
grep -qE "Willkommen bei Blitzer|Schritt [0-9]+ von" "$OUT/d2-start.xml" 2>/dev/null && tap_text "Überspringen" && sleep 4
trace_on
sleep 20
shot d2-start
drive d2 "$((VMAX + 30))"

step "end"
adb shell am force-stop "$PKG"
sleep 2
# The roads the drive mode had (Overpass' squares as the app keeps them): to work out offline what it matched.
adb shell "cd /data/data/$PKG/files && tar -cf /sdcard/roads.tar blitzer_roads" > /dev/null 2>&1 \
    && adb pull /sdcard/roads.tar "$OUT/roads.tar" > /dev/null 2>&1 && echo "roads: $(tar -tf "$OUT/roads.tar" | wc -l) files"
kill "$LOGCAT" 2>/dev/null
adb logcat -d -b crash > "$OUT/crash.txt" 2>&1
echo "---- card lines (route) ----"
grep -E "blitzer\.de: card|BlitzerTest|BlitzerTrace: (card|Kästchen)" "$OUT/logcat.txt" 2>/dev/null | cut -c1-230 | tail -200
echo "---- crashes ----"
grep -E "FATAL EXCEPTION|E AndroidRuntime" -A8 "$OUT/crash.txt" "$OUT/logcat.txt" 2>/dev/null | cut -c1-220 | head -60
echo "---- Blitzer.de's lines while driving (route) ----"
grep -E "blitzer\.de: " "$OUT/logcat.txt" 2>/dev/null | grep -vE "pins: |loaded: |app: mobile |pausing for" | cut -c1-230 | tail -120
echo "done: $(ls "$OUT" | wc -l) files"
