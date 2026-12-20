# Maps-Patches bauen und prüfen

## In Morphe ausprobieren

Das Paket enthält die Kotlin-Patches und beide Android-Erweiterungen. In Morphe das lokale `.mpp` als Patchquelle importieren und für Maps nur diese Quelle aktivieren. Dann die eigene kompatible Maps-APKM auswählen und **BitChord for Maps** sowie **Blitzer.de Morphe patch** anhaken. Wer die Google-Version parallel behalten möchte, lässt **Change package name** aktiv. Erst im Stand testen und für spätere Updates dieselbe Signatur verwenden.

Die öffentliche Morphe-Quelle folgt den veröffentlichten Versionen. Für den Entwicklungszweig gibt es zwei Wege an das Paket.

* In [GitHub Actions](https://github.com/tro123N/morphe-patches/actions/workflows/test.yml) den Testlauf des gewünschten Commits öffnen, das Artefakt **bundle** herunterladen und entpacken.
* Den Stand selbst bauen. Der lokale Build kennzeichnet die Vorabversion als `2.52.1-bitchord.2`. Die Versionsnummer gilt für das Patchpaket.

## Gradle

Verwendet werden JDK 21, das Android SDK und der Gradle-Wrapper des Projekts. Das Plugin `app.morphe.patches` 2.0.0 kommt aus GitHub Packages. `settings.gradle.kts` liest `gpr.user` und `gpr.key` aus den persönlichen Gradle-Einstellungen oder `GITHUB_ACTOR` und `GITHUB_TOKEN` aus der Umgebung. Die Zugangsdaten brauchen Leserechte für die Pakete. Keine Schlüssel in das Projekt eintragen.

```bash
./gradlew :patches:buildAndroid --no-daemon
ls patches/build/libs/*.mpp
```

## Lokaler Build ohne Zugriff auf GitHub Packages

Nach der einmaligen Bereitstellung aller Werkzeuge arbeitet das Skript offline. Es kompiliert die beiden Java-Erweiterungen, die Hilfsklassen für die Kompilierung und die Kotlin-Patches aus dem aktuellen Quellbaum. Es prüft die Java-Bindungen, den JVM-Zielstand 11, die DEX-Signaturen und die Archivdaten. Die drei zusätzlichen JARs werden vor der Ausführung per SHA-256 gegen die Werte in `tools/build_local_blitzer.py` geprüft.

* JDK 21, Python 3.10 oder neuer, Bash und Android SDK Platform 36
* [Gradle 9.7.1](https://services.gradle.org/distributions/gradle-9.7.1-bin.zip) entpackt, einschließlich des Kotlin-Compilers 2.4.0
* [Morphe Desktop 1.19.0](https://github.com/MorpheApp/morphe-desktop/releases/tag/v1.19.0), `morphe-desktop-1.19.0-all.jar` mit Patcher 2.0.0
* [Gson 2.14.0](https://repo.maven.apache.org/maven2/com/google/code/gson/gson/2.14.0/gson-2.14.0.jar) und [R8 9.6.3](https://dl.google.com/dl/android/maven2/com/android/tools/r8/9.6.3/r8-9.6.3.jar)

```bash
export ANDROID_JAR="$ANDROID_HOME/platforms/android-36/android.jar"
export TOOLS="$HOME/maps-tools"
export CLI_JAR="$TOOLS/morphe-desktop-1.19.0-all.jar"
SOURCE_DATE_EPOCH=$(git log -1 --format=%ct) python3 tools/build_local_blitzer.py \
  --sdk "$ANDROID_JAR" --gradle "$TOOLS/gradle-9.7.1" --cli "$CLI_JAR" \
  --gson "$TOOLS/gson-2.14.0.jar" --r8 "$TOOLS/r8-9.6.3.jar"
(cd build/local && sha256sum -c patches-2.52.1-bitchord.2.mpp.sha256)
```

Mit `--version` lässt sich eine andere Vorabversion setzen. Bei jedem Build wird der Manifest-Zeitstempel aus `SOURCE_DATE_EPOCH` oder der aktuellen Uhrzeit erzeugt.

## Tests

```bash
bash tests/run.sh
python3 tests/check_stubs.py build/tests/main
bash tests/android/run.sh
export OURS_MPP="$PWD/build/local/patches-2.52.1-bitchord.2.mpp"
export PATH="$ANDROID_HOME/build-tools/36.0.0:$PATH"
bash tests/theme.sh
```

Die Java-Tests verwenden Testdaten und nachgebildete Serverantworten. `tests/android/run.sh` benötigt Maven 3 und unzip für die Robolectric-Abhängigkeiten. Mit vorbelegtem `ROBO_LIB` können bereits aufgelöste JARs einschließlich der aus den AARs extrahierten `classes.jar` verwendet werden. Die Android-Tests laufen mit API 35. `tests/theme.sh` patcht eine lokal erzeugte kleine APK und prüft das Verhalten der Auswahl, Tag- und Nachtressourcen und den Bytecode. Für die Prüfung auf einer echten Maps-Version gibt es die separaten Aufgaben **Patch Maps** und **Emulator** im GitHub-Testlauf.

Zum Prüfen der 3D-Modelle auf dem Desktop rendert das folgende Programm eine Übersicht mit der in Maps verwendeten Geometrie.

```bash
javac -d build/gallery tools/ModelGallery.java extensions/blitzer/src/main/java/io/github/tro123n/blitzer/{Icons,StreetModels}.java
java -cp build/gallery io.github.tro123n.blitzer.ModelGallery build/gallery/modelle.png
```
