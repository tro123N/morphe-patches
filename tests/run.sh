#!/bin/bash
# Runs the extension's tests on the JVM: the extension's sources and the tests are compiled against android.jar, and
# run with small fakes of the Android classes they use (tests/fakes) ahead of it on the class path -- android.jar's
# own classes only throw. Blitzer.de's server is faked too (DownloadTest.Conn): nothing goes online.
#
#   tests/run.sh                 all tests
#   tests/run.sh RouteTest ...   some
#
# ANDROID_JAR points at an android.jar (default: the newest platform under $ANDROID_HOME).

# The BFF data source needs external jars (io.grpc, protobuf, guava -- same versions as in
# extensions/blitzer/build.gradle.kts). They are fetched from Maven Central on first use and cached in
# build/testlibs. This download is the script's only network access; the tests themselves stay offline.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -z "${ANDROID_JAR:-}" ]; then
    ANDROID_JAR=$(ls -d "${ANDROID_HOME:-/usr/local/lib/android/sdk}"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1)
fi
[ -f "$ANDROID_JAR" ] || { echo "no android.jar (set ANDROID_JAR)"; exit 2; }

LIB_DIR=build/testlibs
mkdir -p "$LIB_DIR"
LIBS="
io/grpc/grpc-api/1.62.2/grpc-api-1.62.2.jar
io/grpc/grpc-okhttp/1.62.2/grpc-okhttp-1.62.2.jar
io/grpc/grpc-protobuf/1.62.2/grpc-protobuf-1.62.2.jar
io/grpc/grpc-stub/1.62.2/grpc-stub-1.62.2.jar
com/google/protobuf/protobuf-java/3.25.1/protobuf-java-3.25.1.jar
com/google/api/grpc/proto-google-common-protos/2.29.0/proto-google-common-protos-2.29.0.jar
com/google/guava/guava/32.1.3-android/guava-32.1.3-android.jar
com/google/guava/failureaccess/1.0.1/failureaccess-1.0.1.jar
com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar
com/google/errorprone/error_prone_annotations/2.23.0/error_prone_annotations-2.23.0.jar
org/checkerframework/checker-qual/3.37.0/checker-qual-3.37.0.jar
com/google/j2objc/j2objc-annotations/2.8/j2objc-annotations-2.8.jar
javax/annotation/javax.annotation-api/1.3.2/javax.annotation-api-1.3.2.jar
"
GRPC_CP=""
for a in $LIBS; do
    f="$LIB_DIR/$(basename "$a")"
    if [ ! -f "$f" ]; then
        curl -fSL --retry 3 -o "$f.part" "https://repo1.maven.org/maven2/$a"
        mv "$f.part" "$f"
    fi
    GRPC_CP="$GRPC_CP:$f"
done

OUT=build/tests
rm -rf "$OUT" && mkdir -p "$OUT/main" "$OUT/fakes" "$OUT/tests"
JAVAC="javac -nowarn -encoding UTF-8 -source 11 -target 11 -Xlint:-options"
$JAVAC -cp "$ANDROID_JAR$GRPC_CP" -d "$OUT/main" $(find extensions/blitzer/src/main/java -name '*.java')
$JAVAC -cp "$ANDROID_JAR" -d "$OUT/fakes" $(find tests/fakes -name '*.java')
$JAVAC -cp "$OUT/fakes:$OUT/main:$ANDROID_JAR$GRPC_CP" -d "$OUT/tests" $(find tests/java -name '*.java')
TESTS=("$@")
[ ${#TESTS[@]} -eq 0 ] && TESTS=(DownloadTest RouteTest BudgetTest Step2Test WazeTest TimesTest TextTest ReportTest CardTest HorizonTest LevelTest SpeedTest LookTest AppDataTest)
failed=()
for t in "${TESTS[@]}"; do
    echo "== $t"
    set +e
    # In a zone other than Germany's by default: Blitzer.de's days and times must not depend on the phone's zone.
    timeout 600 java -Duser.timezone="${TEST_TZ:-America/New_York}" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$OUT/fakes:$OUT/tests:$OUT/main:$ANDROID_JAR$GRPC_CP" \
        "io.github.tro123n.blitzer.$t" > "$OUT/$t.log" 2>&1
    rc=$?
    set -e
    grep -v "^Picked up" "$OUT/$t.log" || true
    [ $rc -eq 0 ] || failed+=("$t")
done
if [ ${#failed[@]} -gt 0 ]; then
    echo "FAILED: ${failed[*]}"
    exit 1
fi
echo "All tests passed: ${TESTS[*]}"
