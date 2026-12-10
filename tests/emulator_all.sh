#!/bin/bash
# Inside the emulator runner: each patched Maps in emulator-apks/ in turn --
#   renamed  this bundle with only bearinmind's package name change (installs beside the emulator's own Maps)
#   both     both bundles in one run
#   seq      this bundle on bearinmind's finished APK
#   mount    this bundle alone as a root "mount" install over Google's own Maps (Google's signature, stock manifest)
set -u
adb wait-for-device
adb shell getprop ro.build.version.release
adb shell getprop ro.product.cpu.abilist

# ROUTE_ONLY=1: only the drive past a fixed camera with navigation (tests/emulator_route.sh), on this bundle built
# with Google's package name (mountable.apk) mounted over Google's own Maps.
if [ "${ROUTE_ONLY:-}" = 1 ]; then
    apkm=$(ls emulator-apks/*.apkm 2>/dev/null | head -1)
    if [ ! -f emulator-apks/mountable.apk ] || [ -z "$apkm" ]; then
        echo "route test: no mountable.apk or stock APKM"; ls -la emulator-apks; exit 0
    fi
    mkdir -p emulator-results/route
    if ! python3 tests/route_pick.py 51.4296 6.7756 emulator-results/route/route.json | tee emulator-results/route/route-pick.txt; then
        echo "route test: no drive past a camera found"; exit 0
    fi
    echo "===== route ====="
    bash tests/emulator_route.sh emulator-apks/mountable.apk "$apkm" emulator-results/route/route.json emulator-results/route \
        || echo "emulator run route ended with $?"
    exit 0
fi

for v in renamed both seq; do
    apk="emulator-apks/$v.apk"
    [ -f "$apk" ] || { echo "no $apk"; continue; }
    echo "===== $v ====="
    bash tests/emulator.sh "$apk" "emulator-results/$v" || echo "emulator run $v ended with $?"
done

# As a root "mount" install of this bundle alone: Google's own Maps installed with its signature, the patched APK
# mounted over it (the stock manifest: started by the start hook, settings in the host screen). It takes the
# emulator's own Maps out of the system image first.
apkm=$(ls emulator-apks/*.apkm 2>/dev/null | head -1)
AAPT2=$(ls -d "${ANDROID_HOME:-/usr/local/lib/android/sdk}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)
ours_pkg=$([ -f emulator-apks/ours.apk ] && "$AAPT2" dump packagename emulator-apks/ours.apk 2>/dev/null | tr -d '\r' | tail -1)
if [ -f emulator-apks/ours.apk ] && [ -n "$ours_pkg" ] && [ "$ours_pkg" != com.google.android.apps.maps ]; then
    # This bundle renames Maps by itself now (bearinmind's package name change is in it): it installs beside the
    # emulator's own Maps as it is -- mounting it over Google's Maps of another name cannot work.
    echo "===== ours ($ours_pkg) ====="
    bash tests/emulator.sh emulator-apks/ours.apk emulator-results/ours || echo "emulator run ours ended with $?"
elif [ -f emulator-apks/ours.apk ] && [ -n "$apkm" ]; then
    echo "===== mount ====="
    MOUNT_APKM="$apkm" bash tests/emulator.sh emulator-apks/ours.apk emulator-results/mount || echo "emulator run mount ended with $?"
fi

exit 0
