#!/usr/bin/env bash
# Local draft-release stand-in. Real SQLite import, GPG and publisher, no network.
set -euo pipefail
export TESTROOT=$(mktemp -d)
trap 'rm -rf "$TESTROOT"' EXIT
export GITHUB_REPOSITORY=example/test GITHUB_RUN_ATTEMPT=1 MESSRADAR_KEY=local-fixture
export REAL_PYTHON=$(command -v python3)
mkdir "$TESTROOT/assets" "$TESTROOT/names"
echo 10 > "$TESTROOT/id"
python3 -B - <<'PY'
import os,sys
sys.path.insert(0,"tests")
from radar_publisher import fixture,datetime,ZoneInfo,Path
fixture(Path(os.environ["TESTROOT"]),datetime.now(ZoneInfo("Europe/Berlin")))
PY
cat > "$TESTROOT/gh" <<'STUB'
#!/usr/bin/env bash
set -eu
case "$1 $2" in
  'release upload')
    n=$(( $(cat "$TESTROOT/id")+1 ))
    echo "$n" > "$TESTROOT/id"
    cp "$4" "$TESTROOT/assets/$n"
    basename "$4" > "$TESTROOT/names/$n";;
  'api --method')
    n=$4
    rm "$TESTROOT/assets/${n##*/}" "$TESTROOT/names/${n##*/}";;
  *'/releases?per_page=100') printf '9\ttrue\n';;
  *'/assets?per_page=100')
    for f in "$TESTROOT"/names/*; do
        [[ -s "$f" ]] || continue
        name=$(cat "$f")
        if [[ "$*" == *"test("* ]]; then
            if [[ "$name" == state-* ]]; then basename "$f"; fi
        else
            printf '%s\t%s\n' "$(basename "$f")" "$name"
        fi
    done;;
  *'/assets/'*)
    n=$2
    if [[ "$*" == *"--jq .name"* ]]; then cat "$TESTROOT/names/${n##*/}"
    else cat "$TESTROOT/assets/${n##*/}"; fi;;
  *) exit 5;;
esac
STUB
cat > "$TESTROOT/python3" <<'STUB'
#!/bin/sh
case "$1" in
  *collect.py) exec "$REAL_PYTHON" "$@" --archive "$TESTROOT/in.zip";;
  *) exec "$REAL_PYTHON" "$@";;
esac
STUB
chmod +x "$TESTROOT/gh" "$TESTROOT/python3"
export PATH="$TESTROOT:$PATH"
for i in 1 2 3; do
    export GITHUB_RUN_ID=$i MESSRADAR_BOOTSTRAP=$((i==1))
    bash tools/messradar/github-state.sh "$TESTROOT/r$i" > "$TESTROOT/log"
    if ((i>1)); then grep -q 'snapshots_added=0 sites=1' "$TESTROOT/log"; fi
done
[[ $(grep -hl '^state-' "$TESTROOT"/names/* | wc -l) == 2 ]]
months=$(find "$TESTROOT/r3" -name 'reports-*.sqlite' | wc -l)
[[ $(grep -hl '^reports-' "$TESTROOT"/names/* | wc -l) == $((2*months)) ]]
[[ $(grep -hl '^reports-.*-3-1.gpg' "$TESTROOT"/names/* | wc -l) == "$months" ]]
[[ $(awk '/Private archive/{n+=$NF}END{print n}' "$TESTROOT/log") == 13 ]]
if MESSRADAR_KEY=wrong bash tools/messradar/github-state.sh "$TESTROOT/wrong" 2>/dev/null; then exit 1; fi
echo 'PASS monthly ledgers, encrypted checkpoint rotation, cross-run replay, wrong-key rejection'
