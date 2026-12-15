#!/usr/bin/env bash
# Local draft-release stand-in. Real SQLite import, GPG and publisher, no network.
set -euo pipefail
export TESTROOT=$(mktemp -d)
trap 'rm -rf "$TESTROOT"' EXIT
export GITHUB_REPOSITORY=example/test GITHUB_RUN_ATTEMPT=1 MESSRADAR_KEY=local-fixture
export REAL_PYTHON=$(command -v python3)
mkdir "$TESTROOT/assets"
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
  'release upload') cp "$4" "$TESTROOT/assets/$GITHUB_RUN_ID";;
  'api --method') rm "$TESTROOT/assets/${4##*/}";;
  *'/releases?per_page=100') printf '9\ttrue\n';;
  *'/assets?per_page=100') ls "$TESTROOT/assets";;
  *'/assets/'*) cat "$TESTROOT/assets/${2##*/}";;
  *) exit 5;;
esac
STUB
cat > "$TESTROOT/python3" <<'STUB'
#!/bin/sh
exec "$REAL_PYTHON" "$@" --archive "$TESTROOT/in.zip"
STUB
chmod +x "$TESTROOT/gh" "$TESTROOT/python3"
export PATH="$TESTROOT:$PATH"
for i in 1 2 3; do
    export GITHUB_RUN_ID=$i MESSRADAR_BOOTSTRAP=$((i==1))
    bash tools/messradar/github-state.sh "$TESTROOT/r$i" > "$TESTROOT/log"
    if ((i>1)); then grep -q 'snapshots_added=0 sites=1' "$TESTROOT/log"; fi
done
[[ ! -e "$TESTROOT/assets/1" && -s "$TESTROOT/assets/2" && -s "$TESTROOT/assets/3" ]]
if MESSRADAR_KEY=wrong bash tools/messradar/github-state.sh "$TESTROOT/wrong" 2>/dev/null; then exit 1; fi
echo 'PASS encrypted checkpoint rotation, cross-run replay, wrong-key rejection'
