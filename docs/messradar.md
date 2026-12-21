# Messradar

Messradar beantwortet eine konkrete Frage. Wie häufig taucht an dieser Stelle zu ähnlichen Zeiten eine mobile Meldung in der App-Quelle auf? Die Schätzung hängt davon ab, was dort gemeldet wird und wann Daten vorliegen. Eine Kontrolle kann ungemeldet bleiben. Auch eine bereits beendete Kontrolle kann noch in der Quelle stehen.

## Erste Schritte

1. **Blitzer.de → Messradar** öffnen. **Messradar** und **Gemeinsame Prognosedatei laden** sind standardmäßig eingeschaltet. Der zentrale Sammler läuft unabhängig davon, ob jemand Maps öffnet. Auch bei einer Neuinstallation lässt sich die gemeinsame Prognose sofort nutzen.
2. **Prognose jetzt aktualisieren** ruft den neuesten veröffentlichten Stand von GitHub ab, ohne Maps neu zu patchen. Die Angaben darunter zeigen, wie viele Punkte es im aktuellen Zeitfenster insgesamt gibt, wann die Datei erstellt wurde und wann die letzte Stichprobe einging. Auch **0 Punkte** kann ein erfolgreicher Abruf sein. **Geprüft um** zeigt den Zeitpunkt der erfolgreichen Prüfung. **Nächste Prognose steht aus** bedeutet, dass die verfügbare Datei abgelaufen ist. Eine Aktualisierung startet keinen zusätzlichen Sammellauf. Laufende Downloads und vom Server vorgegebene Wartezeiten haben Vorrang.
3. **Punkte auf der Karte** und **Punkte beim Navigieren** getrennt einstellen. Über **Mindeststufe** lassen sich nur orange und rote oder nur rote Punkte einblenden. Bei bekannter Messrichtung kann der Patch die Gegenrichtung ausblenden. Er vergleicht die Richtung mit dem Routenverlauf am Punkt. Ohne erkannte Route hilft die Fahrtrichtung höchstens im Umkreis von 150 Metern.
4. Mit der **App-Quelle** lernt der Patch zusätzlich auf dem Gerät aus frischen mobilen Daten. Dafür erfolgen keine weiteren Blitzer.de-Abfragen. Unter **Standorte und Abdeckung** stehen die lokalen Abrufe und Standorte. Beim Wechsel zur Website pausiert das lokale Lernen.
5. **Messradar zurücksetzen** löscht den Lernstand und die zwischengespeicherte Prognose auf dem Gerät. Bei aktivem Messradar beginnt das lokale Lernen mit dem nächsten geeigneten Abruf erneut. Die zentrale Sammlung bleibt erhalten.

Fahrende dürfen in Deutschland die Warnfunktion für Verkehrsüberwachungsmaßnahmen gemäß [§ 23 Absatz 1c StVO](https://www.gesetze-im-internet.de/stvo_2013/__23.html) nicht verwenden. Die jeweiligen örtlichen Regeln beachten.

## Was ein Punkt bedeutet

Ein Punkt bezieht sich auf die erste verwertbare Stichprobe des jeweiligen Vierstundenfensters ab 0, 4, 8, 12, 16 oder 20 Uhr in der Zeitzone Europe/Berlin. Die Zeit bezieht sich auf das aktuelle Fenster auf der Karte. Die Ankunftszeit an einem weit entfernten Ziel kann in ein anderes Fenster fallen.

| Farbe | Geschätzte Meldechance |
| --- | --- |
| Gelb | 8 bis unter 20 Prozent |
| Orange | 20 bis unter 40 Prozent |
| Rot | ab 40 Prozent |

Ab Zoomstufe 13 erscheinen bis zu 18 Punkte. Bei einer aktuellen Blitzermeldung im Umkreis von 60 Metern weicht der Punkt. Symbole und 3D-Modelle haben auf dem Bildschirm Vorrang. Punkte lösen weder Ton noch Vibration aus, erscheinen nicht als echte Kamera im Kästchen und ändern keine Route. Bei ausgeschalteter Blitzerkarte oder stummgeschaltetem Land bleiben sie verborgen.

**Ein Tipp auf einen Punkt** öffnet die Details mit Zeitfenster, Meldechance und Herkunft der Prognose. Bei vorhandenen Verlaufsdaten zeigt der Patch die Einsatztage und die beobachteten Tage der letzten 60 abgeschlossenen Kalendertage, den jüngsten Einsatz in diesem Zeitraum und die Zahl der Treffer in vergleichbaren Zeitfenstern. Ein Einsatz kann auch außerhalb einer vollständigen Stichprobe gemeldet worden sein.

Ab Zoomstufe 15 kann direkt am Punkt **10/60** stehen. Das bedeutet zehn Tage mit einem erkannten neuen Einsatz innerhalb der letzten 60 Tage. Die Angabe sagt weder aus, dass alle 60 Tage beobachtet wurden, noch lässt sich daraus direkt eine Wahrscheinlichkeit berechnen. Bei wenig Platz bleibt nur der Punkt sichtbar.

**Meldechance in Prozent** ist standardmäßig eingeschaltet. Bei ausreichender Datenlage erscheint ab Zoomstufe 15 eine Zahl in Fünferschritten, ab Stufe 16 zusammen mit den Einsatztagen, sofern Platz ist. Dafür braucht ein Standort fünf Einsatztage und mindestens 28 Beobachtungen im passenden Zeitfenster. Deren Gewicht muss nach Berücksichtigung des Alters noch mindestens 14 vollen Beobachtungen entsprechen. Hinzu kommen mindestens 100 Prüfungen desselben gerundeten Prozentwerts, verteilt auf mindestens 14 der letzten 180 abgeschlossenen Tage. Der beobachtete Anteil darf um höchstens fünf Prozentpunkte abweichen. Diese Prüfung über mehrere Standorte kann Unsicherheit an einem einzelnen Standort nicht ausschließen.

## Was gezählt wird

- Mobile Daten kommen aus dem frisch abgerufenen SQLite-Bestand der App-Quelle. Fest installierte Kameras, Polizeikontrollen, Alkoholkontrollen, Baustellen, Website, Waze und wieder eingelesene Cache-Dateien liefern keine Trainingsziele.
- Der Patch bündelt nahe Meldungen um einen festen Bezugspunkt. Bis 20 Meter Abstand müssen bekannte Straßennamen übereinstimmen. Bekannte Richtungen dürfen höchstens 60 Grad voneinander abweichen. Auf demselben eindeutig erkannten Straßenabschnitt in derselben Rasterzelle sind bis zu 60 Meter Versatz möglich. Dazu müssen Straßenname und Richtung passen. Die Richtungen dürfen höchstens 20 Grad voneinander abweichen, der seitliche Versatz höchstens neun Meter betragen. Fehlt eine Richtung, gilt eine Grenze von 40 Metern, ohne Straßennamen bleiben es 20 Meter. Verwechslungen an Kreuzungen oder Parallelstraßen sind möglich.
- Derselbe Einsatz zählt höchstens einmal am Tag. Ein neuer Einsatz erfordert mindestens acht Stunden Abstand zum letzten Fund und in der Regel eine neue Meldungsnummer. Unveränderte Nummern werden erst nach mehr als sieben Tagen ohne Fund erneut gezählt. Lange stehende Anhänger können mehrere Zeitfenster belegen.
- Der Entdeckungstag zählt nur für die Wiederkehr. Für einen Punkt braucht es drei Einsatztage, bei durchgängig fehlenden Bestätigungen fünf. Hinzu kommen mindestens acht beobachtete Tage nach der Entdeckung, darunter zwei Tage mit Meldung, vier Beobachtungen im passenden Fenster und mindestens drei zeitlich gewichtete Beobachtungen dort. Bei mehr als 90 Kalendertagen ohne Fund bleibt der Standort unsichtbar.
- Ohne verwertbare Antwort entsteht kein negatives Beispiel. Lokal schätzt der Patch die Reichweite einer intakten Antwort mit mindestens zwei Zeilen aus 90 Prozent des Abstands zur entferntesten geeigneten Zeile. Nur innerhalb dieser Reichweite und der eigenen Rasterzelle zählt ein fehlender Eintrag. Das ist eine Näherung. Dichte Gebiete, die Meldebereitschaft und die Auswahl der besuchten Gegenden können die Auswertung verzerren. Ein leerer lokaler Abruf belegt keine Abdeckung.
- Die auf Tage verdichtete Historie umfasst bis zu 730 zurückliegende Tage und den laufenden Tag. Beobachtungen verlieren alle 120 Tage die Hälfte ihres Gewichts. Auf dem Gerät sind höchstens 4.096 Standorte möglich, im zentralen Modell 250.000. Der Zähler **ausgelassen** erfasst unter anderem lokale Kapazitätsgrenzen.

## Wie sich das Modell prüft

Die Basis berechnet eine geglättete Meldequote pro Standort, bei der jeder Tag höchstens einmal zählt. Ein zweites Modell bezieht Tageszeit, Wochentag und Werktag oder Wochenende ein. Bei wenigen Beobachtungen nähert sich die Zeitschätzung der Basis an. Das Modell bewertet beide Prognosen vor dem Einlernen der neuen Stichprobe. Sinkt der aufsummierte quadratische Fehler des Zeitmodells im Vergleich zur Basis, wächst sein Einfluss. Der Vorsprung ist auf 30 summierte Fehlerpunkte begrenzt. So kann das Modell auf veränderte Gewohnheiten reagieren. Die Diagnose behält die vollständigen Fehlerwerte. Das Gewicht gilt für alle Standorte desselben Lernbestands.

Unter **Lokale Prognoseprüfung** stehen die lokalen Prüfungen. Die Auswertung enthält auch niedrige Prognosen, die keinen Punkt ergeben. Sie beginnt nach acht beobachteten Tagen mit vier passenden Zeitfenstern. Ab 100 Prüfungen wird ein Vergleich angezeigt.

| Kennzahl | Lesart |
| --- | --- |
| Brier | Mittlere quadratische Abweichung zwischen Schätzung und Meldung. Kleinere Werte sind besser. |
| Basis | Derselbe Fehler für das einfachere Standortmodell. Liegt der Brier-Wert darüber, hat das gemischte Modell bisher schlechter abgeschnitten. |
| Kalibrierfehler | Nach Anzahl gewichtete absolute Differenz zwischen Vorhersage und beobachtetem Anteil in zehn Gruppen. |
| Zeitmodell | Gegenwärtiger Anteil der zeitabhängigen Schätzung. Das ist keine Trefferquote. |

Ein Tipp auf **Lokale Prognoseprüfung** zeigt pro Gruppe die durchschnittliche Schätzung, den beobachteten Anteil und die Fallzahl. Beispielhaft würden 20 Meldungen bei 100 Beobachtungen zu einer durchschnittlichen Schätzung von 20 Prozent passen. Wiederholte Beobachtungen derselben Stelle können voneinander abhängen. Die Zahlen messen die Vorhersage von Meldungen und lassen keine gesicherte Aussage über alle tatsächlich durchgeführten Kontrollen zu.

Methodischer Hintergrund sind [fortlaufende Prüfung vor dem Lernen bei River](https://riverml.xyz/latest/api/evaluate/progressive-val-score/) und [Kalibrierkurven bei scikit-learn](https://scikit-learn.org/stable/modules/calibration.html). Die Implementierung läuft direkt in Java. Die Tests erzeugen dafür kontrollierte Beobachtungsfolgen. Aus diesen Testdaten lässt sich keine Trefferquote für reale Straßen ableiten.

## Lokale und gemeinsame Daten

Die private Datei im App-Verzeichnis ohne Android-Sicherung enthält Standortanker, einen Hash des Straßennamens, bekannte Richtung, letzte Meldungsnummer und Zeit, Tageswerte, Abrufzeitpunkte der Gebiete und zusammengefasste Prüfergebnisse. Aus den Gebieten können Rückschlüsse auf betrachtete Regionen möglich sein. Messradar lädt weder diese Datei noch GPS-Tracks hoch. Die ohnehin aktivierte App-Quelle erhält weiterhin die für ihre Abfragen erforderlichen Gebiete.

Bei aktiviertem Download prüft Messradar die gemeinsame Prognose während der Nutzung normalerweise stündlich. Alle Geräte fragen dieselbe Datei ohne Standortangabe bei GitHub ab. GitHub sieht die IP-Adresse. Bei Verbindungsfehlern oder einer abgelaufenen Datei versucht der Patch es einmal über die GitHub-API. Der Patch akzeptiert bis zu 8 MiB für die komprimierte Prognose und 256 KiB für die Tagesstatistik.

Die gemeinsame Datei enthält getrennte Prognosen für den Tag der Veröffentlichung und den Folgetag. Um Mitternacht wechselt der Patch auch offline auf die Werte des neuen Berliner Tages. Die gemeinsame Prognose endet spätestens 36 Stunden nach der letzten Stichprobe oder am Ende des Folgetags, je nachdem, was früher eintritt. Ältere Dateiformate gelten weiterhin nur für einen Tag. Die lokale Schätzung bleibt unabhängig nutzbar. Liegen zwei Prognosen weniger als 20 Meter auseinander, bevorzugt der Patch die mit Verlaufsdaten und dann die mit mehr passenden Beobachtungen.

## Zentrale Sammlung und Lernphase

Der [zentrale Sammler](../tools/messradar/README.md) strebt auf GitHub einen Lauf pro Stunde an. Vier geplante Starttermine pro Stunde geben GitHub weitere Gelegenheiten, einen ausgefallenen Start nachzuholen. Ist die letzte Veröffentlichung aus der laufenden Stunde oder noch keine 45 Minuten alt, entfällt die geplante Abfrage. Vier erfolgreiche Läufe decken zusammen das bundesweite Raster mit 1.315 Zellen ab. Die vier Abfragegebiete um Duisburg sind in jedem Lauf enthalten. GitHub kann Starts verzögern oder auslassen. Die tatsächliche Abdeckung hängt von der Reichweite der App-Antworten ab. Randzellen können auch Nachbarländer enthalten.

**Warum erscheinen trotz vieler Standorte noch keine Punkte?** Ein einzelner Fund reicht nicht aus. Selbst bei täglicher Beobachtung ist ein Punkt frühestens am zehnten Kalendertag möglich. Häufig dauert es deutlich länger, bis am selben Standort genügend getrennte Einsätze und passende Zeitfenster vorliegen. Die Balken unter **Lernstand** zeigen Wiederkehr, beobachtete Zeit und Eignung im laufenden Zeitfenster für den lokalen Bestand. Die Anzahl zentraler Standorte steht unter **Prognose jetzt aktualisieren**.

Seit Einführung des Archivs speichert der Sammler gültige mobile Meldungen einschließlich Blitzeranhängern aus den erfassten Gebieten in privaten SQLite-Monatsdateien. Bei derselben Meldungsnummer und Position aktualisiert er pro Berliner Tag einen Eintrag. Die Dateien laufen nicht automatisch ab und liegen in einem unveröffentlichten GitHub-Entwurf, den Personen mit Schreibzugriff lesen können. Frühere Einzelmeldungen und kurzlebige Meldungen zwischen zwei Abrufen lassen sich nicht nachträglich rekonstruieren.

Bei weiterhin aktiven Standorten berücksichtigt das zentrale Modell auch ältere Jahre. Je 30 ältere Beobachtungen im selben Zeitfenster erhalten zusammen das Gewicht einer zusätzlichen Beobachtung, insgesamt höchstens vier. Die Anforderungen an aktuelle Daten bleiben bestehen. Nach mehr als 730 Tagen ohne Fund entfällt der Standort im aktiven Modell. Das private Archiv bleibt erhalten.

Unter **Statistik herunterladen** öffnet sich die Auswahl zwischen der Tagesstatistik für Deutschland und Duisburg als CSV und den komprimierten Monatsdaten wiederkehrender Standorte als CSV.gz. Die Monatsdaten enthalten präzise Koordinaten und Beobachtungen aus bis zu 730 abgeschlossenen Tagen. Die Datei kann mit der Zahl der Standorte und Monate wachsen. Der Patch lädt sie beim Aktualisieren der Prognose nicht mit. Die privaten Einzelmeldungen sind in keinem der beiden Downloads enthalten.

## Reproduzierbarer Modellvergleich

`bash tests/run.sh RadarBenchmark` erzeugt vier **künstliche** Verläufe mit je 80 Standorten über 700 Tage und sechs vollständigen Stichproben pro Tag. Der Startwert des Zufallsgenerators ist 91. Die Szenarien dienten auch zur Wahl der Gewichtungsgrenze. Sie sind Funktionstests und keine unabhängige Feldstudie.

| Szenario | Geprüfte Beobachtungen | Brier Messradar | Brier Basis | Kalibrierfehler |
| --- | ---: | ---: | ---: | ---: |
| Seltene Zufallsmeldungen | 328.446 | 0,019339 | 0,019341 | 0,37 Prozentpunkte |
| Feste Rate je Standort | 331.092 | 0,125724 | 0,125723 | 0,30 Prozentpunkte |
| Wiederkehrendes Zeitfenster Montag bis Freitag | 331.098 | 0,038484 | 0,053837 | 1,15 Prozentpunkte |
| Das Zeitmuster endet nach 350 Tagen | 331.278 | 0,078588 | 0,093192 | 0,69 Prozentpunkte |

Bei einer festen Rate je Standort ist die einfache Schätzung knapp besser. Den größten Vorteil zeigt das Zeitmodell beim wiederkehrenden Wochenmuster. Für echte Standorte sind die fortlaufenden Prüfungen im eigenen Datenbestand maßgeblich.


## Tagesverlauf

Wähle **Duisburg**, **Deutschland** oder **Gerät**. Die Balken zeigen für sieben Berliner Kalendertage, an wie vielen unterschiedlichen Standorten mobile Blitzer gemeldet wurden. Der höchste Wert der angezeigten Woche bestimmt die Skala. Die Zahl über dem Balken ist der genaue Tageswert. Ein Strich steht für fehlende Daten, eine Null für Beobachtungen ohne Meldung. Der heutige Wert kann sich noch ändern.

Tippe auf einen Tag, um beide Werte zu sehen. Bei **22 Standorten mit Meldung** und **365 Beobachtungen** gab es an 22 verschiedenen Orten mindestens eine Meldung. Die 365 Beobachtungen enthalten auch Stichproben ohne Meldung. Je Standort und Vierstundenfenster zählt höchstens eine Stichprobe. Die beiden Zahlen ergeben zusammen keine Blitzerwahrscheinlichkeit. Die Zahl der Standorte kann sogar höher liegen als die Zahl der Beobachtungen, wenn Meldungen vom Rand eines erfassten Gebiets eingehen.

Sobald mehr als eine Woche verfügbar ist, blätterst du mit den Pfeilen durch den Verlauf. Ein Tipp auf den Zeitraum öffnet den Kalender. Bei großer Schrift oder sehr wenig Platz erscheinen die sieben Tage als Zeilen.

Der Radius von 20 km liegt um die Stadtmitte von Duisburg (51,4344° N, 6,7623° O). Der deutschlandweite Verlauf schließt Duisburg ein. Vor dem bundesweiten Ausbau stammen auch die überregionalen Werte aus dem damaligen Pilotgebiet. Bei älteren Beständen sind nur noch die gespeicherten Zeitfenster und Einsatztage rekonstruierbar.

Unter **Wie genau ist Messradar?** vergleicht Messradar seine Vorhersagen mit der einfachen Meldequote der jeweiligen Standorte. Der Vergleich nutzt sieben abgeschlossene Tage und lässt den laufenden Tag aus. Ein Tipp öffnet die Prüfzahlen und, sofern vorhanden, die vorangegangene Woche. Erst ab 100 geprüften Vorhersagen pro Zeitraum erscheint eine Bewertung. Der kleinere Brier-Wert zeigt die genauere Schätzung. Die Werte hängen auch davon ab, welche Orte erfasst wurden. Geprüft wird anhand von Meldungen aus der Quelle.
