# Ladeverhalten der Blitzer.de-Erweiterung

Die nachstehenden Vergleichsmessungen stammen aus der Entwicklung auf Grundlage von v2.45.0. Der aktuelle Stand ergänzt eine Prüfung der mobilen App-Antwort auf Karte und Route sowie im Hintergrund. Die älteren Vergleichswerte sind keine Messung der jetzigen Version.

## Was sich in Maps ändert

- **Beim Öffnen** erscheinen vorhandene lokale Daten frühzeitig. Ohne Standort und ohne Kartenausschnitt wartet die Anzeige auf ein Ziel.
- **Bei unvollständigen Antworten** bleiben vorhandene Meldungen sichtbar. Der Planer versucht es frühestens nach 60 Sekunden erneut. Der Zeitpunkt hängt auch vom nächsten Kartenereignis, dem verfügbaren Anfragebudget und dem Server ab.
- **Beim manuellen Aktualisieren** zählt das beim Antippen sichtbare Gebiet. Weiter entfernte Cache-Einträge bleiben nutzbar. Eine Serverpause bleibt auch beim erneuten Antippen oder Wechsel der Quelle bestehen.
- **Während der Routenwahl** zählen nur vollständig geladene Blöcke als abgedeckt. Die Prüfung berücksichtigt zusätzlich fehlende Live-Daten entlang der Route. Die Anzeige beschreibt die verfügbaren Meldungen und kann keine freie Strecke garantieren.
- **In den Einstellungen unter Diagnose → Ladevorgänge** stehen Quelle, Datenalter, aktive und wartende Aufträge, Pausen und die Auslastung des App-Budgets. Die Diagnose aktualisiert Zustand, Ladevorgänge und Bildrate alle zwei Sekunden gemeinsam. Nur geänderte Texte werden neu gesetzt. Die Cachequote bezieht sich auf Antworten der ergänzenden Kartenabfrage. Das Alter der neuesten Mobilzelle bezieht sich auf den Speicher insgesamt. Für den aktuellen Ausschnitt ist der Kartenstatus maßgeblich.
- Der geteilte Downloadbericht enthält ausgewählte Ereignisse und Zähler. Die Stichproben aus SQLite-Tabellen wurden entfernt. Die optionale Aufnahme beschränkt freie Ereignistexte und enthält weiterhin Zeitangaben, Einstellungen und technische Zustände. Vor dem Teilen prüfen.

## Technische Ursache und Korrektur

Die bisherige Logik datierte einen Teilerfolg anhand des langen Aktualisierungsintervalls zurück. Für den kürzeren Live-Zyklus war er damit oft schon wieder abgelaufen. Hinzu kamen vorzeitig freigegebene Reservierungen beim Einlesen der lokalen Daten. Ein weiteres Karten- oder GPS-Ereignis konnte sofort dieselbe Arbeit anfordern. Das sah nach einem einzigen, nie endenden Ladevorgang aus.

Die Planung trennt jetzt ausstehende Aufträge, Anzeigestand, abgeschlossene Abdeckung und Wartefristen. Die Entfernung einer alten Gebietssperre macht aus einer unvollständigen Antwort keinen Erfolg. Die Anzeige verwendet das Alter der zugrunde liegenden Daten. Ein alter Fehler überschreibt eine spätere vollständige Antwort aus einem noch gültigen Cache nicht.

| Bereich | Zuständigkeit |
| --- | --- |
| `BlitzerDe`, `DownloadQueue` | Kartenereignisse, Prioritäten, aktive und zurückgestellte Arbeit, Abbruch beim Verlassen des Gebiets |
| `AppData`, `AreaCache` | SQLite-Daten, Vorschau, räumlich begrenzte Aktualisierung, begrenzte Caches und fortsetzbare Gruppen |
| `RequestBudget` | Gleitendes Fenster, gemeinsame Reservierungen und Mindestabstand der HTTP-Versuche |
| `RetryPolicy` | Wartezeiten aus Sekunden oder HTTP-Datum, monotone Zeitbasis, Sperre für beide Quellen |
| `FreshnessTracker`, `RouteCoverage` | Unveränderlich veröffentlichte Zellzustände, altersbezogene Bereinigung, Routenprüfung in höchstens 400 m Abstand |
| `BlitzerBanner`, `BlitzerSettings`, `LoadDiagnostics`, `Trace` | Kartenstatus, Diagnose, Auswahl der teilbaren Informationen |

### Grenzen der Planung

Das App-Budget beträgt 60 Versuche in fünf Minuten. Bei konkurrierendem Bedarf sind 30 für die Umgebung, 15 für die Route, 9 für Flächen und 6 für Zusatzdetails vorgesehen. Höhere Prioritäten können freie Kapazität nutzen. Ohne aktive Route oder wartende Flächen werden deren Reserven für nachgeordnete Arbeit freigegeben. Die Website behält ihr eigenes Budget. Bei HTTP 429 und 503 wird ein Quellenwechsel als automatische Fehlerreaktion ausgeschlossen. Die Wartefrist liegt zwischen einer Minute und 24 Stunden. Ohne auswertbaren Header gelten 120 Sekunden bei 429 und 60 Sekunden bei 503.

Die App-Karte bearbeitet pro Durchgang höchstens acht Teilgebiete in der Nähe und fünf in der Fläche. Offene Gebiete bleiben im Arbeitsspeicher, solange sie zum selben Gebiet, Abfragetyp, Datenstand und zur aktuellen Quelle passen. Maximal 24 Zwischenstände und 512 vollständige Kartenantworten bleiben im Cache. Ein Prozessneustart verwirft offene Zwischenstände. Bei ungültigen Gruppen, Überschreiten der Tiefengrenze oder ausbleibenden Daten bleibt der Stand unvollständig. Ein über längere Zeit extrem dichtes Gebiet kann diese Grenzen dauerhaft erreichen.

## Lokale Prüfung

Die Tests verwenden simulierte Netzwerkantworten. Es werden keine echten Anfragen an Blitzer.de gesendet. Die Datenbank im Integrationstest ist ein leerer Ersatz mit den benötigten Spalten. Die mobilen Informationen liegen bereits in neun synthetischen Zellen vor. Das Verfahren prüft den Planer, die Warteschlange, JSON-Auswertung und Zustandsübergänge. Es misst keine echte Serverlast, Akkulaufzeit oder Android-Oberfläche.

```bash
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
bash tests/run.sh
python3 tests/check_stubs.py build/tests/main
bash tests/compare_loading.sh
```

Der Zeitvergleich benötigt den Basiscommit im lokalen Git-Verlauf. Er kompiliert ihn in ein temporäres Verzeichnis und startet für jeden Fall getrennte JVMs. Einzelne Fälle lassen sich mit `bash tests/compare_loading.sh 404 recover` ausführen. Die Tests setzen Java 21, Bash, GNU timeout und Python 3 voraus.

Die langen Durchläufe verwenden einen ruhenden Kartenausschnitt bei Zoom 15 und simulieren alle zehn Sekunden ein Kartenereignis. Der Mindestabstand beträgt 1,5 Sekunden. Nur die beiden Gruppen-Stresstests verwenden 20 Millisekunden. Die Anzahl kann an der Zeitgrenze um eine Anfrage schwanken.

| Simulierter Fall | Dauer | Anfragen v2.45.0 | Anfragen lokal | Ergebnis lokal |
| --- | ---: | ---: | ---: | --- |
| Gültige leere Liste | 75 s | 2 | 2 | Aktuell |
| Durchgängig HTTP 404 | 75 s | 50 | 4 | Teilstand, Warteschlange leer |
| 404 bis Sekunde 55, dann 200 | 75 s | 39 | 4 | Wieder aktuell |
| HTTP 200 ohne Feld `pois` | 75 s | 2 | 4 | Teilstand statt falscher Erfolgsmeldung |
| Verschachtelte Gruppen in allen Teilgebieten | 5 s | 60 | 13 | Teilstand, kein ausgeschöpftes Budget |
| Gruppe ohne Koordinaten | 5 s | 60 | 2 | Teilstand ohne weitere Unterteilung |
| HTTP 429 | 5 s | 1 | 1 | Anfragelimit, Wiederaufnahme vorgemerkt |
| HTTP 503 | 5 s | 1 | 1 | Serverpause, Wiederaufnahme vorgemerkt |

Beim durchgängigen 404 meldete der Kartenstatus im Ausgangsstand in 535 von 746 Stichproben „lädt“. Im lokalen Stand waren es 5 von 746. Die Stichproben wurden etwa alle 100 ms genommen. Der Test betrachtet den internen Kartenstatus. Die Darstellung auf einem Telefon wurde hier nicht gemessen.

Der lokale Lauf bestand alle 634 Einzelprüfungen in 20 Testprogrammen. Der Abgleich von 94 Bindungen und Aufrufen meldete keine Probleme. Morphe Desktop 2.7.0 listete für das Original und den lokalen Build dieselben 35 Einträge für Google Maps auf. Die beiden lokalen D8-Builds hatten dieselbe SHA-256-Prüfsumme `ddc1507feefbddd8a71e3fb58255fc5a53c5ede593688204ce8e111015073920`.

## Morphe-Paket 2.45.1

Für Morphe das Archiv `bundle` aus dem [GitHub-Actions-Lauf des Pull Requests](https://github.com/tro123N/morphe-patches/pull/2/checks) entpacken und `patches-2.45.1.mpp` als lokale Patchquelle importieren. Für Google Maps nur diese Quelle auswählen. Die Versionsnummer gilt für das Patchpaket. Gradle übernimmt sie auch für die Versionsprüfung in Maps.

## Lokaler Vergleichsbuild auf Basis von 2.45.0

Der vollständige Gradle-Aufruf benötigt das Plugin `app.morphe.patches` in Version 2.0.0. Wenn es in der lokalen Umgebung nicht verfügbar ist, kann der reine Java-Teil gegen das [offizielle Paket](https://github.com/tro123N/morphe-patches/releases/download/v2.45.0/patches-2.45.0.mpp) gebaut werden.

```bash
python3 tools/build_local_blitzer.py patches-2.45.0.mpp "$ANDROID_JAR" "$ANDROID_HOME/build-tools/35.0.0"
(cd build/local && sha256sum -c patches-2.45.0-blitzer-local.mpp.sha256)
```

Das Skript akzeptiert ausschließlich die geprüfte Originaldatei mit SHA-256 `0437a3aacf94edb9c26accbe9c9c339048540d546a5393ded4abe09b9f07aed6`. Es kompiliert die Java-Quellen für Android ab API 26, prüft die Bindungen zum Patcher und erzeugt mit D8 eine DEX-Datei. Geändert werden der Eintrag `extensions/tro123n-blitzer.mpe` und der angezeigte Paketname im Manifest. Die 276 übrigen ZIP-Einträge bleiben inhaltlich identisch. Dieser Vergleichsbuild übernimmt die Kotlin-Hooks aus 2.45.0 und behält deshalb deren Versionsnummer. Für 2.45.1 ist der vollständige Gradle-Build erforderlich. Zum Unterscheiden dienen die Kennzeichnung „local build“ und die Prüfsumme.

Das Ergebnis ist ein lokales Morphe-Patchpaket. Zum Einsatz wird eine kompatible Maps-APK separat mit Morphe gepatcht. Für einen Gerätetest nur das lokale Paket als Quelle auswählen, damit die enthaltenen Maps-Patches nicht doppelt vorliegen. Das offizielle Paket für die Rückkehr zum Ausgangsstand aufbewahren. Die lokale Änderung kann bei einem Quellenupdate durch den offiziellen Stand ersetzt werden.

## Noch auf Android zu prüfen

1. Im Stand die Karte einmal mit und einmal ohne Standort öffnen. Ohne Ziel sollte die Erweiterung warten. Mit vorhandenen Daten sollten gespeicherte Pins während der Aktualisierung sichtbar bleiben.
2. In einem dichten Gebiet mindestens zwei Minuten beobachten. Die Diagnose sollte zwischen aktiver Arbeit, Teilstand und Pause unterscheiden. Beim Verschieben der Karte soll der neue Ausschnitt Vorrang bekommen.
3. Im Flugmodus die App erneut öffnen, danach die Verbindung wiederherstellen. Einen fehlenden Download darf die Anzeige nicht als erfolgreiche Aktualisierung bestätigen.
4. Eine Routenvorschau mit Alternativen öffnen, anschließend schließen. Die Kartenansicht und die Navigation getrennt prüfen. Hintergrundwarnungen nur bei aktivierter Funktion testen.
5. Die Diagnoseaufnahme lokal ansehen. Überprüfen, ob die relevanten Zähler und Zeitangaben enthalten sind und keine Ortsangaben aus den simulierten Fehlern auftauchen.
