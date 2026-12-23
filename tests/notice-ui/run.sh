#!/bin/bash
# Build a separate, local test app. Nothing from this fixture enters the published patch.
set -euo pipefail
out=$(mktemp -d)
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
api=$(find "$ANDROID_HOME/platforms" -name android.jar | sort -V | tail -1)
mkdir -p "$out/classes" "$out/java" "$out/dex"
"$tools/aapt2" compile --dir tests/notice-ui/res -o "$out/res.zip"
"$tools/aapt2" link -I "$api" --manifest tests/notice-ui/AndroidManifest.xml \
    --java "$out/java" -o "$out/fixture.apk" "$out/res.zip"
javac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -cp "$api" -d "$out/classes" \
    $(find "$out/java" extensions/blitzer/src/main/java -name '*.java') tests/notice-ui/NoticeFixture.java
jar cf "$out/ui.jar" -C "$out/classes" .
"$tools/d8" --min-api 26 --lib "$api" --output "$out/dex" "$out/ui.jar"
(cd "$out/dex" && zip -q "$out/fixture.apk" classes*.dex)
keytool -genkeypair -keystore "$out/test.jks" -alias local -storepass android -keypass android \
    -keyalg RSA -keysize 2048 -validity 1 -dname CN=NoticeFixture
"$tools/apksigner" sign --ks "$out/test.jks" --ks-pass pass:android "$out/fixture.apk"
"$tools/apksigner" verify "$out/fixture.apk"
if [[ "${1:-}" == --build-only ]]; then exit 0; fi
adb install "$out/fixture.apk"
adb logcat -c
adb shell am start -W -n io.github.tro123n.blitzer/.NoticeFixture
for attempt in {1..15}; do
    result=$(adb logcat -d -s NoticeFixture:I)
    if [[ "$result" == *PASS* ]]; then echo "$result"; exit 0; fi
    if [[ "$result" == *FAIL* ]]; then break; fi
    sleep 1
done
echo "Notice fixture did not pass: $result"
exit 1
