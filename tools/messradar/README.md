# Messradar zentral betreiben

Der Sammler baut den Lernstand aus freigegebenen App-Snapshots auf. Er arbeitet ohne Telemetrie von den Handys. Der Zeitplan ist im Originalrepository für Deutschland mit Schwerpunkt Duisburg eingerichtet. Die Variable MESSRADAR_PAUSE=yes pausiert ihn. Die Berechtigung für automatisierten Abruf, Speicherung und Veröffentlichung der abgeleiteten Standortwerte vor der Aktivierung klären. Der Sammler enthält keine Zugangsdaten.

## Ablauf ohne Smartphone

Der Zeitplan läuft auf GitHub unabhängig von der App. Ziel ist eine Sammlung pro Stunde. GitHub kann Starts verzögern oder auslassen. Zur Minute 12, 27, 42 und 57 prüft der Workflow zunächst mit Leserechten den letzten Commit auf dem Datenzweig. Eine Veröffentlichung in der laufenden UTC-Stunde oder vor weniger als 45 Minuten überspringt die Sammlung. Bei einem Fehler der Prüfung stoppt der Lauf. Manuelle Starts und Änderungen an Sammler oder Workflow können sofort eine Sammlung auslösen. Der nächste Gebietsteil folgt im Standardbetrieb dem letzten gespeicherten Stand. Vier erfolgreiche Durchläufe bilden eine Deutschlandrunde. Duisburg ist bei jedem Teil dabei. Der Datenstand in der Prognose trennt den Zeitpunkt der Veröffentlichung vom letzten erfassten Messwert.

Je Meldeort zählt die erste verwertbare Stichprobe pro Berliner Vierstundenfenster. Eine fehlende Stichprobe geht nicht als leere Straße ein. Meldungen in bis zu 20 Metern Abstand können zum selben Ort gehören. Auf einem eindeutig zugeordneten Straßenabschnitt derselben Rasterzelle sind bis zu 60 Meter Versatz in Fahrtrichtung möglich. Bei fehlender Richtung gelten bis zu 40 Meter und ein übereinstimmender Straßenname. Hausnummern hinter gängigen Straßenbezeichnungen sind dabei unerheblich. Ohne Straßenname bleibt es bei 20 Metern. Die Achsen dürfen höchstens 20 Grad abweichen und beide seitlichen Abstände höchstens neun Meter betragen. Gleichzeitige Aufstellungen am alten Ort und weiter entlang der Straße bleiben getrennt.

## Lokal prüfen

Linux mit Python ab 3.11 und JDK 21 verwenden. Im Stammverzeichnis des Projekts prüft `python3 tests/radar_publisher.py` den Import und das Dateiformat ohne Netz. Der Test erzeugt alle Daten in einem temporären Verzeichnis.

Für einen ersten echten Import einen privaten Ordner außerhalb des Git-Verzeichnisses wählen.

```sh
python3 tools/messradar/collect.py /srv/messradar --archive /srv/exports/mobile.zip
```

Der Sammler sperrt den Ordner während der Verarbeitung. **private.gz** enthält den Lernstand und muss privat gesichert werden. Der öffentliche Zweig erhält ausschließlich fünf abgeleitete Dateien. Keine Rohdaten, Tokens oder Testdateien veröffentlichen.

| Datei | Inhalt |
| --- | --- |
| `forecast.mr.gz` | Tagesprognosen im bisherigen Format für ältere Clients |
| `forecast-v2.mr.gz` | Sechs Vierstundenfenster je Standort mit Trefferzahlen, 60-Tage-Verlauf, Zeitpunkt der jüngsten Stichprobe und aggregierten Prüfwerten |
| `forecast-v3.mr.gz` | Getrennte Werte für heute und morgen (Berlin), mit eigenem Verlauf und Prüfwerten für jeden Tag. Gültig für höchstens 36 Stunden ab der letzten Stichprobe und längstens bis zum Ende des Folgetags. |
| `history.csv.gz` | Monatswerte wiederkehrender Standorte über bis zu 730 abgeschlossene Tage |
| `days.csv` | Tagesstatistik für alle Gebiete und Duisburg plus 20 km |

Die CSV ist UTF-8-kodiert und mit Kommas getrennt. Jede Zeile fasst einen Standort und einen Berliner Monat zusammen. `lat` und `lon` sind auf fünf Nachkommastellen gerundet, `traffic_heading` ist die Fahrtrichtung in Grad oder −1 bei fehlenden Angaben. `covered_days` zählt Tage mit erfassten Zeitfenstern. `observed_windows` und `positive_windows` geben Stichproben und Treffer an. `deployment_days` zählt Tage mit erkanntem neuem Einsatz und `last_deployment` ist das letzte solche Datum im Monat. Die Paare `samples_0` und `reports_0` bis `samples_20` und `reports_20` unterteilen die Fenster nach ihrer Anfangsstunde. Die Felder `covered_dates`, `positive_dates` und `deployment_dates` listen die Tage mit mindestens einer Stichprobe, einem Treffer in einer solchen Stichprobe bzw. einem erkannten neuen Einsatz auf. Die Datumsangaben verwenden das Format `JJJJ-MM-TT` und sind mit einem senkrechten Strich getrennt. Ein anhaltender Einsatz kann an mehreren Tagen beobachtet werden. Die Monatsdatei enthält auch die beobachteten Fenster des Entdeckungstages. Das Modell lässt diesen Tag beim Training aus. Fehlende Monate sind keine Nullmeldungen. Die Werte enthalten präzise Standortdaten. Vor dem Veröffentlichen muss die Freigabe der Quelle diese Form der Weitergabe abdecken.

In die Tabelle gelangen Standorte mit acht beobachteten Folgetagen, davon zwei mit Fund, sowie drei erkannten Einsatztagen mit mindestens einer Bestätigung oder fünf ohne. Die Tagesprognose erfordert zusätzlich genügend Evidenz im jeweiligen Zeitfenster. V2 speichert pro Standort zwei 60-Bit-Masken für Einsatztage und Beobachtungen. Bit 0 ist gestern, Bit 59 ist der älteste Tag. Gemeinsame und lokale Prognosen entstehen mit demselben Java-Modell.

## Dauerhaftes privates Meldungsarchiv

Seit Einführung des Archivs schreibt jeder erfolgreiche Import geprüfte mobile Meldungen inklusive Blitzeranhängern in SQLite-Dateien mit dem Namen `reports-JJJJ-MM.sqlite`. Der Berliner Beobachtungstag, die Nummer der Quellmeldung und die Position auf sechs Nachkommastellen identifizieren einen Eintrag. Gespeichert sind Typ, Richtung, Bestätigung, Meldezeit soweit vorhanden, erster und letzter Fund in Unix-Millisekunden und die sechs beobachteten Zeitfenster als Bitmaske. Bei mehreren Abrufen derselben Meldung wird die Zeile aktualisiert. Ein fortbestehender Anhänger kann Zeilen an mehreren Tagen haben. Das Modell zählt Einsätze separat. Straßenfreitexte, Kontrollen, Fahrten und Nutzerkennungen werden nicht archiviert.

In der Deutschlandrotation erfasst das Archiv die gültigen mobilen Meldungen der abgerufenen Antworten innerhalb des Deutschlandrasters, auch in gerade nicht eingeplanten Zellen. Solche zusätzlichen Treffer außerhalb des aktuellen Gebietsteils können einen Einsatztag belegen. Sie liefern keine Stichprobe für eine Abwesenheit. Ungeplante Ausfälle, kurzlebige Meldungen zwischen Abrufen und bereits entfernte Altdaten lassen sich so nicht nacherfassen. Vor der Umstellung erfasste Tageswerte bleiben im Lernstand. Frühere Einzelmeldungen können daraus nicht vollständig rekonstruiert werden.

Die Monatsdateien haben keinen automatischen Zeitablauf. Im GitHub-Betrieb führt der Sammler sie je Monat im privaten Entwurf zusammen und prüft die neu hochgeladene Datei byteweise vor der Rotation. Die zwei jüngsten Stände jedes Monats bleiben erhalten. Die Archive verlassen den Entwurf nicht. Bei eigenem Betrieb mit Fernspeicher für `private.gz` das Arbeitsverzeichnis zusätzlich dauerhaft sichern. Das externe Objekt enthält nur das Modell. Das private Archiv benötigt langfristig ausreichend Speicher und regelmäßige Sicherungen. Für die automatisierte Speicherung sind die entsprechenden Nutzungsrechte erforderlich.

Der zentrale Lernstand behält die letzten 730 Tage im Detail. Zusätzlich sammelt er an weiter aktiven Standorten ältere Beobachtungen und Treffer nach Zeitfenster. Je 30 alte Beobachtungen zählt eine zusätzliche Stichprobe, begrenzt auf vier. Damit ältere Jahre allein keine Warnungen auslösen, bleiben die Anforderungen an Wiederkehr, aktuelle Abdeckung, letzte Meldung und Kalibrierung bestehen. Die Langzeitwerte eines seit über 730 Tagen inaktiven Standorts scheiden aus dem aktiven Lernstand aus. Das Monatsarchiv bleibt erhalten.

## GitHub als Speicher

Ohne externe Quelle verwendet die Action die freigegebene App-Quelle mit eigener Sitzung und prüft das HTTP-Datum. Die Reichweite wird wie auf dem Smartphone näherungsweise aus dem Abstand zur entferntesten geeigneten Meldung abgeleitet. Unbrauchbare Antworten werden ausgelassen. Die Datenbanken werden nur vorübergehend verarbeitet.

Ohne MESSRADAR_STATE liegen die beiden letzten Lernstände als komprimierte Dateien im unveröffentlichten Release-Entwurf messradar-private. Wer Schreibzugriff hat, kann den Entwurf lesen. Diesen Entwurf niemals veröffentlichen. Ein zusätzlicher GPG-Schlüssel über MESSRADAR_KEY ist für neue Bestände möglich. Bestehende Dateien vor einem Wechsel des Speicherformats migrieren. Nach dem Upload wird die Datei erneut geladen und byteweise geprüft. Das öffentliche Repository nutzt Standard-Runner. Zeitplan und Verfügbarkeit unterliegen den GitHub-Limits.

## Quellen

Ohne `--archive` holt der Sammler die Quelle per HTTPS von `MESSRADAR_SOURCE`. Bei Bedarf setzt `MESSRADAR_SOURCE_TOKEN` einen Bearer-Token. Weiterleitungen werden abgelehnt.

### ZIP-Archiv

Ohne `MESSRADAR_AREAS` erwartet der Sammler eine ZIP-Datei mit den vollständigen SQLite-Dateien und einer `index.json`. Das folgende Beispiel zeigt die Struktur eines Eintrags mit fiktiven Metadaten.

```json
[{"file":"region.db","at":1782900000000,"lat":51.5,"lon":6.7,"reach_m":12000,"complete":true}]
```

- `at` ist der tatsächliche Aufnahmezeitpunkt in Unix-Millisekunden. `lat` und `lon` sind die Mitte einer Zelle des 0,2-Grad-Rasters. `reach_m` bezeichnet den vom Lieferanten abgedeckten Radius um den Mittelpunkt.
- Nur vollständige Momentaufnahmen als `complete` kennzeichnen. Eine ausdrücklich vollständige leere Datenbank kann als Beobachtung ohne Meldung zählen. Unvollständige Einträge werden übersprungen.
- Jede Datei muss einen eigenen Namen tragen. Maximal 5.000 Einträge, 8 MiB je Datenbank, insgesamt 128 MiB. Bei historischen Daten mit dem ältesten Archiv anfangen. Ein bereits verarbeiteter Zeitpunkt wird pro Zelle übersprungen.
- Datenbanktabelle `blitzermob` mit `id`, `lat`, `long`, `type`. Optionale Felder sind `street`, `count` für Bestätigungen und `traffic_heading` als Fahrtrichtung in Grad von 0 bis 359. Die Quelle muss veraltete oder zurückgezogene Meldungen bereits entfernt haben. Falls vorhanden, dienen `reported`, `reported_at` oder `created` zur Prüfung gegen den Aufnahmezeitpunkt. Für Meldungen derselben Nummer gilt der eindeutig neuere Stand. Bei widersprüchlichen Orten ohne zeitliche Reihenfolge entfällt diese Nummer. Eine beschädigte Zeile, ein solcher Konflikt oder eine veraltete Meldung verhindert in dieser Antwort die Wertung einer fehlenden Meldung als negative Beobachtung. Gültige positive Hinweise können als Einsatztage erhalten bleiben. Eine beschädigte Datenbank bricht die Verarbeitung ab.

### Direkte SQLite-Antworten

Die HTTPS-Adresse in `MESSRADAR_SOURCE` muss die Platzhalter `{lat}` und `{lon}` enthalten. `MESSRADAR_AREAS` enthält eine JSON-Liste mit bis zu 24 vertraglich abgedeckten Gebieten, beispielsweise `[{"lat":51.5,"lon":6.7,"reach_m":12000}]`. Ein Lauf fragt jedes Gebiet einmal mit mindestens drei Sekunden Abstand ab. Der Betreiber muss die Zahl der Gebiete nach dem erlaubten Abrufbudget wählen.

Die Antwort muss für den angegebenen Radius vollständig sein und den Aufnahmezeitpunkt als HTTP-Header `Last-Modified` enthalten. Der Sammler verwirft veraltete oder undatierte Antworten. Bei abweichenden Metadaten das Archivformat verwenden. Weder Gerätekennungen noch Sitzungen aus Maps auf den Server übertragen.

## Zeitplan und Veröffentlichung

Der GitHub-Actions-Workflow `messradar.yml` gehört in `.github/workflows/`. Er läuft auf dem Hauptzweig, sofern MESSRADAR_PAUSE nicht auf yes steht. Ein manueller Lauf ist ebenfalls möglich. Die Zugangsdaten als Repository-Secrets hinterlegen.

| Name | Bedeutung |
| --- | --- |
| MESSRADAR_SOURCE | HTTPS-Quelle wie oben |
| MESSRADAR_AREAS | Nur für direkte SQLite-Antworten |
| MESSRADAR_SOURCE_TOKEN | Optionales Leserecht |
| MESSRADAR_STATE | Private HTTPS-Objektadresse mit GET und atomarem PUT für den Lernstand |
| MESSRADAR_STATE_TOKEN | Optionales Schreib- und Leserecht für genau dieses Objekt |

Nur einen schreibenden Prozess pro Lernstand betreiben. Für den ersten Lauf mit einem leeren privaten Objektspeicher einmalig die Variable `MESSRADAR_BOOTSTRAP=1` setzen und danach entfernen. Andernfalls führt ein fehlender oder beschädigter Speicher zum Abbruch. Die öffentliche Datei wird erst nach erfolgreicher Prüfung und Speicherung des Lernstands ausgegeben. Ein reiner Altbestand über 24 Stunden kann lokal eingelesen werden, der Prozess meldet dann einen Fehler und stellt keine neue Tagesprognose bereit.

Das Modell prüft und lernt bei jedem Lauf. Der zweite Job übernimmt ausschließlich die vier oben beschriebenen Dateien auf den Zweig `messradar-data`. Während der Lernphase kann die Tagesstatistik schon Beobachtungen zeigen, bevor ein Standort für eine Prognose infrage kommt. Die zweite Version der Prognose enthält die Anzahl der Prüfungen, Erfolge und unterschiedlichen Prüftage je gerundeter Prozentstufe über die 180 abgeschlossenen Berliner Tage. Die App prüft diese Angaben beim Einlesen. Alte private Lernstände behalten ihren Verlauf. Prüfwerte pro Prozentstufe entstehen erst bei den nächsten verwertbaren Beobachtungen. Git bewahrt veröffentlichte Dateiversionen auf. Die Aufbewahrungsfrist von 730 Tagen bezieht sich auf den privaten Tagesverlauf.

Der Lauf meldet Anzahl neuer Stichproben, Standorte, aktuell qualifizierte Punkte, Prüfungen, Brier-Wert und Kalibrierfehler. Bei mehr als 250.000 Standorten, mehr als 30.000 Punkten pro Zeitfenster oder über 4 MiB je Prognose oder über 80 MiB für die komprimierte Monatsdatei bricht die Ausgabe ab. Keine bestehende Datenbank durch eine neu erzeugte leere Datei ersetzen.


## Abfrageplan Deutschland

Das Raster in germany.json basiert auf den [Bundeslandgrenzen](https://github.com/isellsoap/deutschlandGeoJSON/blob/main/2_bundeslaender/4_niedrig.geo.json) von deutschlandGeoJSON, Quelle GIS-DATA / DIVA-GIS. Einbezogen sind Rasterzellen von 0,2 Grad mit Schnitt zur um 0,015 Grad erweiterten Geometrie aller 16 Länder. Bis zu vier Zellen teilen sich eine Abfrage. Für fehlende Meldungen reduziert der Sammler die geschätzte Reichweite um den Versatz des Zellenzentrums und 100 Meter Reserve.

Der jüngste gespeicherte Dateiname legt den nächsten Teil fest. Bei einem Abruffehler können einzelne Abfragen fehlen. Bei Drosselung wird der Lauf abgebrochen. Jeder Sammellauf plant 93 bis 94 Anfragen mit mindestens 5,2 Sekunden Abstand.
