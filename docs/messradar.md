# Messradar

Messradar beantwortet eine konkrete Frage. Wie häufig taucht an dieser Stelle zu ähnlichen Zeiten eine mobile Meldung in der App-Quelle auf? Die Schätzung hängt davon ab, was dort gemeldet wird und wann Daten vorliegen. Eine Kontrolle kann ungemeldet bleiben. Auch eine bereits beendete Kontrolle kann noch in der Quelle stehen.

## Sammlung bei geschlossener App

Der [GitHub-Sammler](https://github.com/tro123N/morphe-patches/actions/workflows/messradar.yml) arbeitet unabhängig von Maps, GPS und dem Hintergrunddienst des Handys. GitHub plant einen Lauf pro Stunde ein. Tatsächliche Läufe können sich um Stunden verschieben. Vier erfolgreiche Durchläufe decken die vier Gebietsgruppen ab. Duisburg ist in jeder Gruppe enthalten. Eine ausgefallene Abfrage zählt nie als Tag ohne Meldung.

Die App lädt beim nächsten nutzbaren Abruf die gemeinsame Prognose, wenn die Option eingeschaltet ist. Die lokale Statistik kann leer sein, obwohl der zentrale Sammler schon Daten hat. Maßgeblich sind „Gemeinsame Daten“ und der Tagesverlauf. Der öffentliche Datenzweig liefert die Dateiformate des auf main installierten Sammlers.

## Erste Schritte

1. In den Blitzer.de-Einstellungen die App-Quelle wählen. **Messradar** lernt standardmäßig auf dem Gerät, wenn der Patch frische mobile Daten lädt. Der Patch fordert dafür keine zusätzlichen Blitzer.de-Abfragen an.
2. Unter **Blitzer.de → Messradar** nachsehen, ob **Abrufe** und **Standorte** steigen. Die lokale Datenbank startet leer. Ohne neue Antworten, etwa bei einer Umschaltung auf die Website, pausiert das Lernen. Bereits berechnete Punkte können sichtbar bleiben.
3. **Punkte auf der Karte** und **Messradar in der Navigation** getrennt einstellen. Über **Mindeststufe** lassen sich nur orange und rote oder nur rote Punkte einblenden. Bei bekannter Messrichtung kann der Patch die Gegenrichtung ausblenden. Er vergleicht die Richtung mit dem Routenverlauf am Punkt. Ohne erkannte Route hilft die Fahrtrichtung höchstens im Umkreis von 150 Metern.
4. Zum Entfernen der örtlichen Daten **Messradar zurücksetzen** wählen. Um weiteres Lernen zu verhindern, zusätzlich **Messradar** ausschalten.

Fahrende dürfen in Deutschland die Warnfunktion für Verkehrsüberwachungsmaßnahmen gemäß [§ 23 Absatz 1c StVO](https://www.gesetze-im-internet.de/stvo_2013/__23.html) nicht verwenden. Die jeweiligen örtlichen Regeln beachten.

## Was ein Punkt bedeutet

Die folgende Android-Ansicht verwendet **synthetische Beispieldaten**. Die zehn farbigen Felder stehen für zehn Tage mit einem erkannten Einsatzbeginn. Die Schätzung von 25 Prozent bezieht sich auf das Zeitfenster von 8 bis 12 Uhr. Sie ergibt sich aus der längerfristigen Meldehistorie. Die Zahl der Einsatztage allein reicht für diese Schätzung nicht aus.

<img src="vorschau/radar-history-dark.png" width="360" alt="Beispiel mit 60 Kalendertagen, 52 beobachteten Tagen und zehn Einsatzbeginnen">

Ein Punkt bezieht sich auf die erste verwertbare Stichprobe des jeweiligen Vierstundenfensters ab 0, 4, 8, 12, 16 oder 20 Uhr in der Zeitzone Europe/Berlin. Die Zeit bezieht sich auf das aktuelle Fenster auf der Karte. Die Ankunftszeit an einem weit entfernten Ziel kann in ein anderes Fenster fallen.

| Farbe | Geschätzte Meldechance |
| --- | --- |
| Gelb | 8 bis unter 20 Prozent |
| Orange | 20 bis unter 40 Prozent |
| Rot | ab 40 Prozent |

Ab Zoomstufe 13 erscheinen höchstens 18 Uhrsymbole. Ab Zoom 15 zeigt ein Etikett bei ausreichendem Platz die Meldechance oder die Bilanz der jüngsten 60 abgeschlossenen Berliner Kalendertage. Ab Zoom 16 können beide Werte zusammen erscheinen. **10/60** steht für zehn Tage mit einem erkannten neuen Einsatz. Die Zahl allein sagt nichts darüber, wie oft eine Kontrolle tatsächlich stattgefunden hat. Ein Tipp auf die Uhr zeigt das Datum des letzten erkannten Einsatzbeginns, die Zahl der Stichproben im Zeitfenster und den Verlauf. Farbige Felder markieren einen neuen Einsatz, graue einen beobachteten Tag. Bei leeren Feldern fehlen Daten. Die erste Dateiversion liefert nur Gesamtzahlen.

Ein stiller Messradar-Hinweis erscheint im Kästchen bis 1.000 Meter voraus, wenn der Routenverlauf bekannt und die Position aktuell ist. Dieser Hinweis funktioniert auch bei ausgeblendeten Kartenpins. Solange mehrere Routen infrage kommen, muss der Punkt auf allen verbleibenden Wegen liegen und die Entfernungen dürfen sich um höchstens 80 Meter unterscheiden. Der GPS-Fix muss innerhalb von 30 Metern zur zugeordneten Strecke liegen und eine Genauigkeit von höchstens 35 Metern melden. Auch im Fahrmodus kann der berechnete Weg dafür verwendet werden. Die Position auf der Route darf höchstens 18 Meter seitlich vom Standort abweichen. Bei eingeschaltetem Richtungsfilter sind maximal 60 Grad Differenz erlaubt. Bei einem Routenwechsel oder nach dem Passieren entfällt der Hinweis. Er löst weder Ton noch Vibration aus. Ein Tipp auf das Kästchen öffnet die Historie.

Eine geladene Kamera im Umkreis von 60 Metern hat Vorrang. Auf der Route gehen Warnungen und anstehende Meldungen der Prognose vor. Die Uhr weicht den Navigationspins und 3D-Modellen aus. Ohne hinreichende Daten oder in einem stummgeschalteten Land können alle Hinweise entfallen.

**Meldechance in Prozent** ist standardmäßig eingeschaltet. Bei ausreichender Datenlage erscheint eine Zahl in Fünferschritten. Dafür braucht ein Standort mindestens 28 Beobachtungen in diesem Zeitfenster, fünf Einsatztage und ein zeitlich gewichtetes Beobachtungsgewicht von mindestens 14. Für genau diese gerundete Prozentzahl müssen außerdem mindestens 100 vergleichbare Schätzungen an 14 oder mehr verschiedenen Tagen der letzten 180 abgeschlossenen Tage vorliegen. Gezählt wird jeweils die erste verwertbare Stichprobe je Standort und Zeitfenster. Nur zum damaligen Zeitpunkt ausreichend beobachtete Standorte kommen in diesen Vergleich. Die beobachtete Häufigkeit darf höchstens fünf Prozentpunkte vom Anzeigewert abweichen. Nach dem Wechsel von einem alten Lernstand beginnt diese zusätzliche Prüfung neu. Der Tagesverlauf bleibt erhalten. Diese Prüfung über mehrere Standorte kann Unsicherheit an einem einzelnen Standort nicht ausschließen.

## Was gezählt wird

- Mobile Daten kommen aus dem frisch abgerufenen SQLite-Bestand der App-Quelle. Fest installierte Kameras, Polizeikontrollen, Alkoholkontrollen, Baustellen, Website und wieder eingelesene Cache-Dateien liefern keine Trainingsziele.
- Ein fester Bezugspunkt bündelt Meldungen in bis zu 20 Metern Entfernung. Bei eindeutigem Straßennamen und bekannter Fahrtrichtung können versetzte Meldungen an anderen Tagen bis 60 Meter entlang desselben Abschnitts zählen. Dafür müssen beide Richtungen auf höchstens 20 Grad übereinstimmen, beide seitlichen Abstände unter oder bei neun Metern liegen und die Meldungen zur selben Rasterzelle gehören. Ein mehrdeutiger Treffer zwischen zwei Standorten wird separat geführt. So können aufeinanderfolgende kleine Abweichungen den Standort nicht eine Straße entlang verschieben. Verschiedene bekannte Straßennamen oder Fahrtrichtungen mit mehr als 60 Grad Unterschied bleiben getrennt. Bei fehlenden Angaben sind Verwechslungen an Kreuzungen oder Parallelstraßen möglich.
- Derselbe Einsatz zählt höchstens einmal am Tag. Ein neuer Einsatz erfordert mindestens acht Stunden Abstand zum letzten Fund und in der Regel eine neue Meldungsnummer. Unveränderte Nummern werden erst nach mehr als sieben Tagen ohne Fund erneut gezählt. Lange stehende Anhänger können mehrere Zeitfenster belegen.
- Der Entdeckungstag zählt nur für die Wiederkehr. Für einen Punkt braucht es drei Einsatztage, bei durchgängig fehlenden Bestätigungen fünf. Hinzu kommen mindestens acht beobachtete Tage nach der Entdeckung, darunter zwei Tage mit Meldung, vier Beobachtungen im passenden Fenster und mindestens drei zeitlich gewichtete Beobachtungen dort. Bei mehr als 90 Kalendertagen ohne Fund bleibt der Standort unsichtbar.
- Ohne verwertbare Antwort entsteht kein negatives Beispiel. Lokal schätzt der Patch die Reichweite einer intakten Antwort mit mindestens zwei Zeilen aus 90 Prozent des Abstands zur entferntesten geeigneten Zeile. Nur innerhalb dieser Reichweite und der eigenen Rasterzelle zählt ein fehlender Eintrag. Das ist eine Näherung. Dichte Gebiete, die Meldebereitschaft und die Auswahl der besuchten Gegenden können die Auswertung verzerren. Ein leerer lokaler Abruf belegt keine Abdeckung.
- Die auf Tage verdichtete Historie umfasst bis zu 730 zurückliegende Tage und den laufenden Tag. Ältere Befunde verlieren alle 120 Tage die Hälfte ihres Gewichts. Beim nächsten aktiven Tageswechsel oder Start werden veraltete Einträge entfernt. Auf dem Gerät sind höchstens 4.096 Standorte möglich. Der Zähler **ausgelassen** erfasst unter anderem Kapazitätsgrenzen.

## Wie sich das Modell prüft

Die Basis berechnet eine geglättete Meldequote pro Standort, bei der jeder Tag höchstens einmal zählt. Ein zweites Modell bezieht Tageszeit, Wochentag und Werktag oder Wochenende ein. Bei wenigen Beobachtungen nähert sich die Zeitschätzung der Basis an. Das Modell bewertet beide Prognosen vor dem Einlernen der neuen Stichprobe. Sinkt der aufsummierte quadratische Fehler des Zeitmodells im Vergleich zur Basis, wächst sein Einfluss. Der Vorsprung ist auf 30 summierte Fehlerpunkte begrenzt. So kann das Modell auf veränderte Gewohnheiten reagieren. Die Diagnose behält die vollständigen Fehlerwerte. Das Gewicht gilt für alle Standorte desselben Lernbestands.

Unter **Prognoseprüfung** stehen die lokalen Prüfungen. Die Auswertung enthält auch niedrige Prognosen, die keinen Punkt ergeben. Sie beginnt nach acht beobachteten Tagen mit vier passenden Zeitfenstern. Ab 100 Prüfungen wird ein Vergleich angezeigt.

| Kennzahl | Lesart |
| --- | --- |
| Brier | Mittlere quadratische Abweichung zwischen Schätzung und Meldung. Kleinere Werte sind besser. |
| Basis | Derselbe Fehler für das einfachere Standortmodell. Liegt der Brier-Wert darüber, hat das gemischte Modell bisher schlechter abgeschnitten. |
| Kalibrierfehler | Nach Anzahl gewichtete absolute Differenz zwischen Vorhersage und beobachtetem Anteil in zehn Gruppen. |
| Zeitmodell | Gegenwärtiger Anteil der zeitabhängigen Schätzung. Das ist keine Trefferquote. |

Ein Tipp auf **Prognoseprüfung** zeigt pro Gruppe die durchschnittliche Schätzung, den beobachteten Anteil und die Fallzahl. Beispielhaft würden 20 Meldungen bei 100 Beobachtungen zu einer durchschnittlichen Schätzung von 20 Prozent passen. Wiederholte Beobachtungen derselben Stelle können voneinander abhängen. Die Zahlen messen die Vorhersage von Meldungen und lassen keine gesicherte Aussage über alle tatsächlich durchgeführten Kontrollen zu.

Methodischer Hintergrund sind [fortlaufende Prüfung vor dem Lernen bei River](https://riverml.xyz/latest/api/evaluate/progressive-val-score/) und [Kalibrierkurven bei scikit-learn](https://scikit-learn.org/stable/modules/calibration.html). Die Implementierung läuft direkt in Java. Die Tests erzeugen dafür kontrollierte Beobachtungsfolgen. Aus diesen Testdaten lässt sich keine Trefferquote für reale Straßen ableiten.

## Lokale und gemeinsame Daten

Einzelne fehlerhafte Zeilen, widersprüchliche Meldestellen derselben Nummer und veraltete Meldungen machen die Abdeckung einer Antwort unsicher. Aus ihr lassen sich weiterhin neue Einsatztage an gültigen Fundstellen erkennen. Sie zählt dann für die Schätzung weder als beobachtetes Zeitfenster noch als Beleg für das Ausbleiben einer Meldung. Die Tagesstatistik verwirft widersprüchliche Zählwerte und unmögliche Prüfergebnisse.

Die private Datei im App-Verzeichnis ohne Android-Sicherung enthält Standortanker, einen Hash des Straßennamens, bekannte Richtung, letzte Meldungsnummer und Zeit, Tageswerte, Abrufzeitpunkte der Gebiete und zusammengefasste Prüfergebnisse. Aus den Gebieten können Rückschlüsse auf betrachtete Regionen möglich sein. Messradar lädt weder diese Datei noch GPS-Tracks hoch. Die ohnehin aktivierte App-Quelle erhält weiterhin die für ihre Abfragen erforderlichen Gebiete.

**Gemeinsame Prognosedatei laden** ist ab Version 2.51 standardmäßig aktiv und kann ausgeschaltet werden. Der optionale Download ruft für alle Geräte dieselbe Datei von GitHub ab. GitHub sieht die IP-Adresse. Nur eine Datei des aktuellen Berliner Tages wird ausgewertet. Das Gerät trainiert sein Modell nie mit diesen Vorhersagen. Bei übereinstimmenden lokalen und gemeinsamen Standorten bevorzugt der Patch die Quelle mit Verlauf und mehr Stichproben im Zeitfenster. Er addiert die Beobachtungen beider Quellen nicht, da sie sich überschneiden können. Ohne veröffentlichte Datei funktioniert das lokale Lernen weiter.

Der zentrale Lernstand entsteht unabhängig von den Handys. Stündlich ist ein Lauf vorgesehen. GitHub kann Läufe verzögern oder auslassen. **Gemeinsame Daten** zeigt bei der erweiterten Datei den Erstellungszeitpunkt und das Datum der jüngsten Stichprobe. Nach vier Stunden ohne neue Stichprobe erscheint ein Hinweis. Dieser Wert sagt nichts über die letzte Erfassung an einer einzelnen Straße aus. Die aktuelle Live-Quelle hat einen eigenen Datenstand. Das bundesweite Raster umfasst 1.315 Zellen. Vier erfolgreiche Durchläufe bilden einen Zyklus. Die vier Abfragegebiete um Duisburg sind in jedem Lauf enthalten. Ein ausgefallener Lauf verlängert den Zyklus. Die Abdeckung hängt von der Reichweite der App-Antworten ab. Randzellen können auch Nachbarländer enthalten. Der Fortschritt im Menü zeigt den lokalen Bestand. Die drei Balken beziehen sich jeweils auf alle lokalen Standorte und zeigen Wiederkehr, beobachtete Zeit und die vollständige Eignung im laufenden Zeitfenster.

Der [zentrale Sammler](../tools/messradar/README.md) setzt eine freigegebene Datenquelle und privaten Speicher voraus. Das Patch-Release allein liefert keine historischen Daten.

## Eigene Daten speichern

Unter **Messradar → Lokale Statistik speichern** stehen zwei Dateien zur Auswahl. Die gemeinsame Prognose ist darin nicht enthalten. Die App schreibt nur auf ausdrücklichen Wunsch über den Dateidialog von Android. Bei einem Cloud-Speicher als Ziel erhält dieser Anbieter die Datei.

* **Tageszahlen ohne Orte als CSV** enthält für jeden abgeschlossenen Tag mit Daten die Zahl gemeldeter Standorte, erfasster Zeitfenster und Modellprüfungen. Die beiden Brier-Werte bleiben bei fehlenden Prüfungen leer. Die Datei enthält keine Koordinaten.
* **Monatsdaten je Standort als CSV.gz** verwendet dasselbe Format wie die gemeinsame Historie. Die Datei enthält die Koordinaten der Meldestellen und die Kalendertage. Daraus kann jemand auf betrachtete Gebiete schließen. Vor dem Speichern erscheint ein Hinweis. Die Datei enthält weder persönliche Fahrwege noch Meldungsnummern oder Straßennamen. Nur wiederkehrende Standorte mit ausreichenden Beobachtungen werden aufgenommen.

Beide Dateien umfassen bis zu 730 abgeschlossene Berliner Kalendertage. Vor dem ersten geeigneten Eintrag erklärt die App die Lernphase. Beim Zurücksetzen des Lernstands bleiben bereits exportierte Dateien am gewählten Speicherort bestehen.

## Herunterladbare Historie

Über **Öffentliche Statistik herunterladen** lässt sich [days.csv](https://raw.githubusercontent.com/tro123N/morphe-patches/messradar-data/days.csv) mit dem Tagesverlauf für Deutschland und Duisburg abrufen. Die Spalte `day` zählt Tage seit dem 1. Januar 1970. Sobald das Gerät eine Prognose im erweiterten Format geladen hat, steht auch [history.csv.gz](https://raw.githubusercontent.com/tro123N/morphe-patches/messradar-data/history.csv.gz) als zweite Datei zur Auswahl. Der Download ist manuell. Er umfasst zusammengefasste Monatswerte für wiederkehrende Standorte, einschließlich der abgedeckten Zeitfenster und der erkannten Einsatztage. Die Datei enthält weder persönliche Fahrten noch Meldungsnummern. Sie wird unabhängig vom Smartphone erzeugt. Während der Lernphase kann sie nur die Spaltennamen enthalten. [Spalten und Dateiformate](../tools/messradar/README.md)

## Langzeittest ohne geöffnete App

`bash tests/run.sh RadarTest` simuliert unter anderem 800 Tage mit täglichem Speichern und Laden. Alle sechs Tage erscheint morgens eine neue Testmeldung. Sie bleibt über drei Abrufe sichtbar und kann sich gegenüber dem letzten Termin um bis zu 34 Meter entlang der Straße verschieben. Am Nachmittag fehlt sie. Die Prüfung erwartet in der geladenen Prognose zehn Tage mit Einsatzbeginn im letzten 60-Tage-Zeitraum, keinen Hinweis am Nachmittag und 122 Einsatztage in den 730 abgeschlossenen Tagen des Monatsarchivs. Der Test verwendet ausschließlich erfundene Daten.

## Reproduzierbarer Modellvergleich

`bash tests/run.sh RadarBenchmark` erzeugt vier **künstliche** Verläufe mit je 80 Standorten über 700 Tage und sechs vollständigen Stichproben pro Tag. Der Startwert des Zufallsgenerators ist 91. Die Szenarien dienten auch zur Wahl der Gewichtungsgrenze. Sie sind Funktionstests und keine unabhängige Feldstudie.

| Szenario | Geprüfte Beobachtungen | Brier Messradar | Brier Basis | Kalibrierfehler |
| --- | ---: | ---: | ---: | ---: |
| Seltene Zufallsmeldungen | 328.446 | 0,019339 | 0,019341 | 0,37 Prozentpunkte |
| Feste Rate je Standort | 331.092 | 0,125724 | 0,125723 | 0,30 Prozentpunkte |
| Wiederkehrendes Zeitfenster Montag bis Freitag | 331.098 | 0,038484 | 0,053837 | 1,15 Prozentpunkte |
| Das Zeitmuster endet nach 350 Tagen | 331.278 | 0,078588 | 0,093192 | 0,69 Prozentpunkte |

Bei einer festen Rate je Standort ist die einfache Schätzung knapp besser. Den größten Vorteil zeigt das Zeitmodell beim wiederkehrenden Wochenmuster. Für echte Standorte sind die fortlaufenden Prüfungen im eigenen Datenbestand maßgeblich.


## Tagesverlauf ab 2.52

Auf **Duisburg · 20 km**, **Deutschland · erfasste Gebiete** oder **Auf diesem Gerät** tippen. Jede Zeile enthält einen Berliner Kalendertag, die Zahl der unterschiedlichen gemeldeten Standorte und die Zahl der beobachteten Standort-Zeitfenster. Eine Meldung am selben Standort zählt pro Tag einmal. Die Balken beziehen sich auf den stärksten angezeigten Tag. Die erste Zahl kann die zweite übersteigen, wenn Standorte am Rand der Abdeckung gemeldet werden. Tage ganz ohne Daten bleiben offen.

Der Radius von 20 km liegt um die Stadtmitte von Duisburg (51,4344° N, 6,7623° O). Der deutschlandweite Verlauf schließt Duisburg ein. Vor dem bundesweiten Ausbau stammen auch die überregionalen Werte aus dem damaligen Pilotgebiet. Bei älteren Beständen sind nur noch die gespeicherten Zeitfenster und Einsatztage rekonstruierbar.

Die erste Vergleichszeile zeigt die letzten sieben abgeschlossenen Tage, die zweite die vorangegangenen sieben. Links steht der Brier-Fehler des zum Beobachtungszeitpunkt berechneten Modells, rechts der Fehler der einfachen Standortquote für dieselben Fälle. Ein kleinerer Wert ist besser. Vor 100 Prüfungen je Zeitraum erscheint die Lernphase. Bei unterschiedlicher Gebietsabdeckung kann sich der Wert auch durch die Auswahl der beobachteten Orte ändern. Die Werte prüfen Meldungen aus der Quelle, keine unabhängigen Vor-Ort-Kontrollen.
