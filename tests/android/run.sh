#!/bin/bash
# JDK 21, Maven 3, Android SDK 36. Point ROBO_LIB at an existing collection for offline use.
set -euo pipefail
cd "$(dirname "$0")/../.."
out="$PWD/build/android-tests"
lib="${ROBO_LIB:-$out/lib}"
mkdir -p "$out" "$lib"
if [ -z "${ROBO_LIB:-}" ]; then
    mvn -B -f tests/android/pom.xml org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies -DoutputDirectory="$lib"
    for file in "$lib"/*.aar; do unzip -p "$file" classes.jar > "${file%.aar}.jar"; done
fi
main="${BLITZER_CLASSES:-$out/main}"
if [ -z "${BLITZER_CLASSES:-}" ]; then
    rm -rf "$out/main"
    mkdir -p "$out/main"
    javac -encoding UTF-8 --release 11 -cp "${ANDROID_JAR:-${ANDROID_HOME:?}/platforms/android-36/android.jar}" -d "$main" \
        $(find extensions/blitzer/src/main/java -name '*.java')
fi
rm -rf "$out/suite"
mkdir -p "$out/suite"
javac -encoding UTF-8 -cp "$lib/*:$main" -d "$out/suite" tests/android/*.java
tests=()
for file in tests/android/*Test.java; do tests+=("io.github.tro123n.blitzer.$(basename "$file" .java)"); done
java -Djava.awt.headless=true -Drobolectric.usePreinstrumentedJars=false -Drobolectric.dependency.dir="$lib" \
    -Doutput="$out" -Xmx2100m -cp "$out/suite:$lib/*:$main" org.junit.runner.JUnitCore "${tests[@]}"
