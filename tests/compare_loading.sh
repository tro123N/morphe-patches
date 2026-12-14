#!/usr/bin/env bash
# Compare the checked-out extension with v2.45.0 using only local HTTP/SQLite fixtures.
# Compile the candidate first with tests/run.sh. No emulator or network is needed.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_JAR:?Set ANDROID_JAR to the Android platform jar}"
out=build/tests
base=a3722300479233d74452355f1a0a60bf53890236
[ -d "$out/loading" ] || { echo "Run bash tests/run.sh first"; exit 2; }
tmp=$(mktemp -d "$out/compare.XXXXXX")
mkdir -p "$tmp/original"
git archive "$base" extensions/blitzer/src/main/java | tar -xf - -C "$tmp"
javac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -cp "$ANDROID_JAR" -d "$tmp/original" \
    $(find "$tmp/extensions" -name '*.java')
scenarios=("$@")
if [ "${#scenarios[@]}" = 0 ]; then scenarios=(ok 404 recover invalid dense broken 429 503); fi
pids=()
for label in original local; do
    classes="$tmp/original"
    if [ "$label" = local ]; then classes="$out/main"; fi
    for scenario in "${scenarios[@]}"; do
        case "$scenario" in ok|404|recover|invalid|dense|broken|429|503) ;; *) echo "Unknown scenario"; exit 2;; esac
        dir="$tmp/$label-$scenario"
        mkdir -p "$dir"
        timeout 105 java -Xmx128m -Dloading.dir="$dir" -cp "$out/loading:$out/fakes:$classes:$ANDROID_JAR" \
            io.github.tro123n.blitzer.AppLoadingTest "$scenario" > "$dir/log" 2>&1 &
        pids+=("$!")
    done
done
failed=0
for pid in "${pids[@]}"; do wait "$pid" || failed=1; done
for scenario in "${scenarios[@]}"; do
    for label in original local; do
        printf '%-9s' "$label"
        grep -vE '^(PASS|ALL PASSED)' "$tmp/$label-$scenario/log" || true
    done
done
exit "$failed"
