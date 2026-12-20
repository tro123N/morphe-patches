# 📷 Blitzer.de für Google Maps

[![Built for Morphe](https://img.shields.io/badge/Built%20for-Morphe-1E5AA8?style=flat-square)](https://morphe.software)
[![Release](https://img.shields.io/github/v/release/tro123N/morphe-patches?style=flat-square)](https://github.com/tro123N/morphe-patches/releases/latest)
[![Enthält bearinmind patches](https://img.shields.io/badge/enth%C3%A4lt-bearinmind%20patches-orange?style=flat-square)](https://github.com/bearinmindcat/morphe-patches)

Dieses Bundle für [Morphe](https://morphe.software) enthält zwei getrennt auswählbare Patches für Google Maps.

* **BitChord for Maps** gestaltet die Maps-Oberfläche in Hell und Dunkel. Die Gestaltung betrifft auch Suche, Ortsansichten, Routenplanung, Navigation und Menüs.
* **Blitzer.de Morphe patch** bringt Meldungen, Warnungen und die historischen Schätzungen von Messradar in Maps. Die Einstellungen und das Kästchen verwenden dasselbe Design.

> [!NOTE]
> Ausgewählte Maps-Patches von [bearinmindcat](https://github.com/bearinmindcat/morphe-patches) sind enthalten (GPLv3). Der tägliche Import verwendet die Auswahl in `tools/maps_vendor.py`. Der Ausgangsstand steht in `vendor/bearinmind.txt`. Beim Patchen genügt diese eine Quelle.

## Installieren

> [!IMPORTANT]
> Die öffentliche Morphe-Quelle liefert das letzte Release. Für die Änderungen in diesem Entwicklungszweig das **bundle** des passenden Testlaufs oder ein lokal gebautes `.mpp` verwenden. [Anleitung für Import, Build und Tests](docs/build.md)

1. [Morphe Manager](https://morphe.software) installieren.
2. Quelle hinzufügen: [morphe.software/add-source?github=tro123N/morphe-patches](https://morphe.software/add-source?github=tro123N/morphe-patches)
3. In Morphe Google Maps (APKM) wählen. **BitChord for Maps** und **Blitzer.de Morphe patch** sind vorausgewählt. Das Bundle patchen und installieren.
   Ohne Root: „Change package name“ angehakt lassen (Maps kommt dann neben das vorinstallierte Maps).
   Hast du bearinminds Quelle auch hinzugefügt, wähle seine Maps-Patches dort ab – sonst wären sie doppelt.
4. Maps öffnen und den Standort erlauben.

## Design für Maps

Farben, Konturen, Rundungen, Typografie und die schwebende Startleiste orientieren sich an [BitChord](https://github.com/kushagrasinghx/BitChord/tree/7fea3d11b6e76d142ff78ce36fd24034c820cac0). Das Design folgt dem Maps-Modus. Die eigenständige Option **Black theme** erzwingt dagegen AMOLED-Schwarz und ist standardmäßig abgewählt. Für die Startleiste müssen die Navigationstabs sichtbar sein.

Der Patch verändert Android-Ressourcen, die Farbwahl von Maps zur Laufzeit und passende native Bedienelemente. Die Startleiste und die Auswahl der Verkehrsmittel verwenden Maps’ eigene Tasten und Klickziele. In der Routenplanung folgt die Auswahl dem aktiven Verkehrsmittel. Das Feld für Start und Ziel orientiert sich am Kontrast der Beschriftung. Bilder, Kartenkacheln und die eingefärbten Routen werden vom Design-Patch ausgespart. Für eingebettete Webseiten, selbst gezeichnete Flächen und je nach Maps-Version abweichende Ansichten kann das ursprüngliche Aussehen bestehen bleiben. Die vorhandenen Schriften von Maps ersetzen die Schriftdateien der Designvorlage. Die Auswahl des Design-Patches allein startet keine Standorterfassung.

### Leiste mit dem Finger steuern

Antippen öffnet einen Tab. Beim horizontalen Ziehen zählt die Strecke ab dem zuletzt ausgewählten Tab. Die Markierung folgt dem Finger, gibt an jeder Tabgrenze eine kurze haptische Rückmeldung und rastet beim Loslassen ein. Beim Richtungswechsel bleibt die Geschwindigkeit der Feder erhalten. Die Leiste der Verkehrsmittel behält das horizontale Scrollen von Maps.

Die Bewegung der Glaslinse folgt dem [BitChord-Quellcode](https://github.com/kushagrasinghx/BitChord/blob/7fea3d11b6e76d142ff78ce36fd24034c820cac0/app/src/main/java/com/music/bitchord/ui/components/floatingtabbar/GlassSelectionPill.kt). Beim Antippen hebt sich die Auswahl an. Beim Ziehen folgt sie mit einer Zeitkonstante von 50 ms. Breite und Höhe federn getrennt. Die Linse senkt sich nach 92 Prozent der Strecke ab. Die Leiste verwendet die Bildrate des Geräts und berücksichtigt abgeschaltete Systemanimationen.

Unter **Kästchen oben rechts → Maps-Leiste und Suchfeld** stehen drei Optionen. **Liquid Glass** verwendet ab Android 12 einen kleinen Ausschnitt der darunterliegenden Kartenfläche. Ab Android 13 verzerrt eine Linse die Ränder. **Progressive Blur** lässt die Unschärfe vom oberen Bildschirmrand unter dem Suchfeld auslaufen. Im unteren Glas nimmt sie zum Rand hin zu. **Better Performance for Glass** reduziert Auflösung und Aktualisierung und ersetzt die Linse durch stärkeres Milchglas. Androids Energiesparmodus schaltet diese Variante vorübergehend ein. Die Tabbewegung läuft unabhängig von der Bildverarbeitung. Der Patch verstärkt die Tönung, wenn der Kartenhintergrund zu hell oder zu dunkel für die Beschriftung ist. Ohne geeignete Android-SurfaceView bleibt die getönte Oberfläche sichtbar. Die Ausschnitte werden weder gespeichert noch versendet.

Im Patch selbst kannst du zwischen **Übersicht, Messradar, Fahrt und Quelle** wischen. Tippe auf den aktiven Bereich, um zum Seitenanfang zu gelangen. Die Routenplanung in Maps verwendet die gleiche Bewegung für die Auswahl, die Farben der Verkehrsmittel und die Zeitangaben bleiben erhalten.

Die Lichtbrechung in der Auswahl, dem Suchfeld und der Startleiste verwendet den [Shader für Farbzerstreuung aus BitChord](https://github.com/kushagrasinghx/BitChord/blob/7fea3d11b6e76d142ff78ce36fd24034c820cac0/app/src/main/java/com/music/bitchord/ui/components/backdrop/internal/Shaders.kt). Er stammt aus dem Projekt Kyant0/backdrop. Das obere Glas orientiert sich an [TopFadeBlur.kt](https://github.com/kushagrasinghx/BitChord/blob/7fea3d11b6e76d142ff78ce36fd24034c820cac0/app/src/main/java/com/music/bitchord/ui/components/TopFadeBlur.kt). Die [Lizenzhinweise](NOTICE) nennen die Anpassungen.

### So sieht der Patch in Maps aus

Die [Aufnahmen des vorigen Teststands vom Android-14-Emulator](https://github.com/tro123N/morphe-patches/actions/runs/50604539031) zeigen die gepatchte Maps-App mit einem Teststandort. Der Emulator erhielt in diesem Lauf keine Kartenkacheln und keine Route. Die helle Fläche in der Kartenansicht entsteht durch die fehlenden Kacheln.

| Maps am Tag | Geöffnetes Kästchen | Gespeichert bei Nacht | Einstellungen bei Nacht |
| --- | --- | --- | --- |
| <img src="docs/vorschau/maps-tag.png" width="202" alt="Suchfeld und Startleiste auf der Karte"> | <img src="docs/vorschau/maps-menue.png" width="202" alt="Geöffnetes Menü mit Statuszeile"> | <img src="docs/vorschau/maps-gespeichert.png" width="202" alt="Dunkle Maps-Ansicht mit aktiver Du-Registerkarte"> | <img src="docs/vorschau/maps-einstellungen.png" width="202" alt="Datenstand und Einstellungen"> |

## Kästchen und Navigation

Diese Android-Ansichten verwenden **erfundene Testwerte** auf einer simulierten Strecke. Die erste Zeile zeigt die stille historische Schätzung. In der zweiten Zeile hat eine aktuelle Meldung Vorrang.

| Hell | Dunkel |
| --- | --- |
| <img src="docs/vorschau/radar-card-light.png" width="210" alt="Messradar, Beispiel im hellen Modus"> | <img src="docs/vorschau/radar-card-dark.png" width="210" alt="Messradar, Beispiel im dunklen Modus"> |
| <img src="docs/vorschau/live-card-light.png" width="245" alt="Simulierte Warnung im hellen Modus"> | <img src="docs/vorschau/live-card-dark.png" width="245" alt="Simulierte Warnung im dunklen Modus"> |

Wenn Maps in einer Sitzung Meldungen angenommen, aber nach vier Sekunden noch kein einziges Symbol verarbeitet hat, kann der Patch die Punkte selbst in 2D zeichnen. Dazu braucht er die Kartenprojektion von Maps und mindestens Zoomstufe 10. Eine höhere eingestellte Mindeststufe bleibt wirksam. Sobald Maps das erste Symbol verarbeitet, endet diese Ersatzanzeige.

Während der Zielführung zeigt der Patch mobile Blitzer als Kamera auf einem Dreibein. Messanhänger, feste Säulen, Ampelblitzer, Abschnittskontrollen, Polizei und Gefahren haben eigene Modelle. Baustellen und Sperrungen bleiben in 2D. Die Vorschau zeigt die zwölf Modelle aus jeweils zwei Blickwinkeln. Sie entsteht direkt mit dem Renderer des Patches. [ModelGallery.java](tools/ModelGallery.java) enthält die beiden Befehle dafür.

![Die zwölf 3D-Modelle der Navigation](docs/blitzer-3d.png)

<details>
<summary>Drehung der 3D-Modelle und Trefferflächen im Android-Test</summary>

Diese drei Bilder zeigen die transparente Zeichenebene bei einer simulierten Kartenneigung von 52°. Die fiktive mobile Kamera in der Bildmitte bleibt am selben Ort. Bei einer Drehung der Karte sieht man erst ihre Vorderseite, dann die Seite und schließlich die Rückseite. Das Uhrsymbol weicht den Meldungen aus. Verlässt es den Bildausschnitt, verschwindet es.

| Norden oben | Osten oben | Süden oben |
| --- | --- | --- |
| <img src="docs/vorschau/navigation-0.png" width="266" alt="Vorderansicht des Stativs"> | <img src="docs/vorschau/navigation-90.png" width="266" alt="Seitenansicht des Stativs"> | <img src="docs/vorschau/navigation-180.png" width="266" alt="Rückansicht des Stativs"> |

Nach einem Wechsel der Kartenfläche verwirft der Patch alte Trefferflächen sofort. Bleibt die Kartenprojektion aus, verschwinden die eingeblendeten Symbole nach 450 Millisekunden. Eine kurze Unterbrechung erzwingt so keinen vollständigen Neuaufbau der Kartenbeschriftung.

</details>

Unter **Blitzer und Polizei → Auf der Karte** sind **Pins von Blitzer.de auf der Karte**, **In der Navigation immer sichtbar** und **3D-Modelle in der Navigation** dafür erforderlich. Die Modelle sitzen auf den von Maps projizierten Kartenpunkten. Sie werden in einer eigenen Ebene gezeichnet und können deshalb vor Gebäuden sichtbar bleiben. Explizite Angaben zur Fahrtrichtung in einer Meldung haben Vorrang. Bei festen Blitzern und fest installierten Ampelblitzern folgt die Blickrichtung aus OpenStreetMap, soweit vorhanden und aktiviert. Fehlen diese Angaben, nutzt der Patch zuerst die Route am Standort, dann den Straßenverlauf und zuletzt einen aktuellen GPS-Kurs. Die Detailansicht kennzeichnet gemeldete Fahrtrichtungen, OSM-Blickrichtungen und Schätzungen getrennt. Ohne Richtungsdaten zeigt die Vorschau die Vorderseite. Die Form steht für die gemeldete Art. Der genaue Gerätetyp und die tatsächliche Blickrichtung mobiler Kameras sind oft unbekannt.

**Gebäudekubaturen beim Start** schaltet in unterstützten Maps-Versionen die native Gebäudeebene beim Laden der Karte ein. Die Ebene bleibt über das Kartenmenü umschaltbar. Wer nur die eigene Maps-Auswahl nutzen möchte, schaltet die Option unter **Blitzer und Polizei → Auf der Karte** aus und wählt die Ebene in Maps ab.

In der Vorschau zeigt das Kästchen die Art der nächsten Meldung mit einem **?** für vier Sekunden. Ein Tipp auf diese Zeile öffnet die Details. Danach bleiben Symbol, Entfernung und geschätzte Zeit stehen. Neue Warnungen und laufende Abschnittskontrollen haben Vorrang. Das gelbe Kamerasymbol bezeichnet die Art der Meldung. Den Datenstand zeigt der kleine Punkt daneben.

Bei einer kurzen GPS-Lücke trägt die geschätzte Entfernung ein **≈**. Das Kästchen rechnet nur mit einer gemessenen, ausreichend genauen Geschwindigkeit weiter. Die Schätzung endet spätestens sechs Sekunden nach dem letzten Standort und reicht höchstens 120 m weit. Sie löst weder Warnungen noch Blitze oder einen Vorbeifahrt-Hinweis aus. Eine neue Messung ersetzt die Schätzung sofort. Bei ausgeschalteten Android-Animationen bleibt der letzte Messwert stehen.

Beim Ausfahren sucht das Kästchen standardmäßig **oben rechts** eine Lücke unter dem Navigationsfeld und den Abbiegehinweisen. Es berücksichtigt die Schaltflächen und den Verlauf der gerade sichtbaren Maps-Leiste. Wenn der Platz für alle Aktionen zu knapp ist, lässt sich die Liste unter der Statuszeile scrollen. Ist rechts keine passende Lücke frei, kann das Kästchen an den anderen Rand wechseln. Die Rückkehr erfolgt nach einer stabilen Lücke von 600 ms. Eine manuell gewählte Position bleibt gespeichert. Bei nicht einzeln erkennbaren Bedienelementen und sehr kleinen Fenstern sind Überschneidungen möglich.

**Bildschirmrand blinken** löst zu Beginn der Warnung einen kurzen farbigen Impuls aus. Beim Eintritt in die letzten Meter leuchtet das Kamerasymbol einmal auf. Das gilt nur für aktiv gewarnte Kameras. Ein stummer Hinweis, eine Gefahr oder eine Messradar-Prognose löst keinen Kamerablitz aus. Nachts ist die Helligkeit reduziert. Bei ausgeschalteten Android-Animationen entfallen beide Effekte.

Ein **Wisch nach rechts** klappt das Kästchen auch während der Navigation zum Kreis zusammen. Ein Tipp öffnet es wieder. Eine neue Vorschau oder Warnung öffnet es automatisch. Mit **Klein, wenn nichts ansteht** schrumpft es nach etwa 1,5 ruhigen Sekunden auch von selbst, wenn in der automatischen Vorschau im nächsten Kilometer keine Meldung oder Prognose ansteht. Aktive Warnungen und längere selbst gewählte Vorschauen bleiben sichtbar. Ein Häkchen bezieht sich nur auf geladene Meldungen. Die tatsächliche Verkehrslage kann abweichen.

Unter **Wie gewarnt wird → Tempolimit** erscheint der aktuelle Maps-Wert unten links. Fehlt der Wert, kann **Gespeicherte Straßen als Ersatz** ein bekanntes Limit aus den bereits geladenen Straßendaten mit der Kennzeichnung „OSM“ anzeigen. Das Laden zusätzlicher Straßen lässt sich getrennt einschalten. Ohne verwertbaren Wert bleibt das Schild ausgeblendet.

Unter **Route → Routenhinweise ausblenden** lassen sich 14 Gruppen von Hinweisen auswählen. Für geschlossene Geschäfte gibt es **Ziel geschlossen oder bei Ankunft geschlossen**. Die Erkennung umfasst Standarddialoge und lesbare Ankunftshinweise auf Ortsseiten. Unter **Weitere Hinweise ausblenden** lassen sich zusätzliche Meldungen mit ihrem genauen Text eintragen, eine pro Zeile.

## Sprache und Musik in der Navigation

* **Customization → Hide AI** ist bei einer Neuinstallation aus. Nach einer Änderung Maps neu starten. Beim Patchen unter **Remove permissions** die Option **Remove microphone permission** ausgeschaltet lassen und in Android den Mikrofonzugriff für das gepatchte Maps erlauben. Google steuert weiterhin die Verfügbarkeit von Gemini in Maps. In den Aktionen des Kästchens öffnet **Sprachassistent des Handys** bei laufender Navigation den Android-Assistenten. Ob dieser den Routenverlauf kennt, hängt vom Assistenten ab.
* **YouTube Music** in Maps als Standard-Musik-App auswählen. Bei einer geänderten Paketkennung den tatsächlich installierten Player unter **Customization → Media apps in navigation** wählen. Falls der Player einen leeren Medienbrowser meldet, kann **Follow playing media** mit dem freiwilligen Android-Benachrichtigungszugriff die aktive Wiedergabe desselben Pakets übernehmen. Welche Titel, Aktionen und Inhalte Google Maps erhält, bestimmt der Player. Ein Player ohne zugänglichen Mediendienst kann nicht vollständig eingebunden werden.

## Blitzer.de im Hintergrund

Im geöffneten Kästchen steht direkt über **Einstellungen** ein Schalter für eine Fahrt ohne Ziel. Vor dem Sperren im Stand in der Benachrichtigung prüfen, ob der Dienst läuft, GPS verfügbar ist und Warnungen hörbar sind. Mit demselben Schalter oder mit **Beenden** in der Benachrichtigung endet die Fahrt.

Unter **Blitzer.de → Blitzer.de im Hintergrund** lassen sich GPS-Ausfälle auf Wunsch ansagen. Dort stellst du auch Warnabstand, Ton, Vibration und das automatische Verhalten bei gesperrtem Bildschirm ein. [Modi, Berechtigungen und Funktionsprüfung](docs/blitzer-hintergrund.md)

## Messradar

**Blitzer.de → Messradar** zeigt, an welchen Stellen zu ähnlichen Zeiten wiederholt mobile Blitzer gemeldet wurden. Der Patch lernt lokal aus frischen Antworten der App-Quelle. Ein Uhrsymbol öffnet die Historie der letzten 60 abgeschlossenen Tage. Auf der Route erscheint ein stiller Hinweis im nächsten Kilometer. Die Zahl **10/60** steht zum Beispiel für zehn Tage mit einem erkannten neuen Einsatz. Eine Prozentzahl erscheint erst nach Prüfung der Schätzgenauigkeit. Sie beschreibt die Meldechance im Zeitfenster. Eine aktuelle Meldung hat Vorrang.

Die lokale Datenbank startet leer. Über **Lokale Statistik speichern** lassen sich Tageszahlen ohne Orte als CSV und Monatsdaten wiederkehrender Meldestellen mit genauen Koordinaten und Kalendertagen als CSV.gz sichern. Die Datei wählst du im Android-Dateidialog aus.

Der Sammler auf GitHub läuft auch bei geschlossener Maps-App. Pro Stunde ist ein Lauf geplant. GitHub kann Läufe verzögern oder auslassen. Vier erfolgreiche Läufe ergeben einen Durchgang durch die Gebietsgruppen. Die [Tageszahlen](https://raw.githubusercontent.com/tro123N/morphe-patches/messradar-data/days.csv) und [Monatsdaten als CSV.gz](https://raw.githubusercontent.com/tro123N/morphe-patches/messradar-data/history.csv.gz) stehen zum Herunterladen bereit. Während der Lernphase kann die Monatsdatei nur die Spaltennamen enthalten. Die gemeinsame Prognose für Deutschland wird standardmäßig von GitHub geladen. Duisburg und Umgebung werden in jedem Lauf aktualisiert. Unter **Messradar → Tagesverlauf** stehen tägliche Standortzahlen, beobachtete Zeitfenster und der Vergleich der letzten beiden Wochen. GitHub sieht die IP-Adresse. Der Download lässt sich unter Messradar abschalten. [Lernphase, Anzeige und Prüfung der Prognosen](docs/messradar.md)

## Was der Patch kann

| Funktion | Kurz erklärt |
|---|---|
| 📍 **Auf der Karte** | Mobile und feste Blitzer, Polizeikontrollen, Staus, Unfälle und Baustellen als Pins auf Maps' eigener Karte – standardmäßig direkt aus den Servern der Blitzer.de-App (feste Blitzer als Datenbank, mobile Blitzer und Gefahren alle zwei Minuten), optional von der Website. Pin antippen zeigt die Infos (Tempo, Straße). Sperrungen als rote Linie in beiden Quellen. |
| 📡 **Datenquelle** | Standard: Blitzer.de-App mit ihrem Schlüssel und ihren SQLite-Datenbanken. Die festen Blitzer kommen als Datenbank, mobile Blitzer und Gefahren alle 2 Minuten; Sperrungs-Linien und Verkehrsmeldungen aus der App-Karte. In den Einstellungen auf die Website umschaltbar; der optionale Website-Ersatz (Standard: aus) hält die Karte gefüllt, wenn die App-Quelle ausfällt. Die App-Datenbanken enthalten keine Melde-/Bestätigungszeiten: Der Patch sucht dieselbe Meldung auf der Blitzer.de-Karte (gleiche Nummer, sonst gleiche Art am selben Ort) und übernimmt Zeiten, Ort mit Stadt und Kommentare – beim Öffnen eines Pins und vorab für die nächsten Blitzer auf der Route. Bis dahin schätzt er die Zeiten selbst („ca.“: neu zwischen zwei Abfragen) oder zeigt „Gesehen seit“; ohne Zeit heißt die Verlässlichkeit ehrlich „unbekannt“. „Teilst.“ im Straßennamen der App wird als Blitzer-Anhänger erkannt. |
| 🚦 **Stau & Gefahren** | Stau mit Zeitverlust (z. B. „+12 Min.“) und Länge; Gefahren mit dem Namen aus der Blitzer.de-App, etwa **Pannenfahrzeug** statt „Hindernis“. |
| 💬 **Kommentare** | Zeigt die Kommentare zu einer Meldung und erlaubt, direkt aus Maps zu kommentieren – öffentlich bei Blitzer.de. Standardmäßig **aus**; in den Einstellungen einschaltbar. |
| 🔔 **Warnungen** | Vor dem nächsten Blitzer oder der nächsten Gefahr: Kästchen mit Meter-Countdown, Ton, Ansage, Vibration, leuchtender Bildschirmrand und Vorschau. Abschnittskontrolle mit deinem Ø-Tempo und dem, was du noch fahren darfst. Auf Wunsch nur, wenn du zu schnell bist. |
| 🧭 **Einrichtung** | Beim ersten Start fragt ein kurzer Assistent das Wichtigste ab: Sprache, wovor gewarnt wird, Gefahren, wie gewarnt wird, Fahrmodus und Hintergrund. Jederzeit wieder startbar. |
| 🎚️ **Was wo erscheint** | Für jede Art einzeln: auf der Karte, still im Kästchen oder mit Warnung (Ton, Ansage, Blinken). Die drei Stufen passen sich gegenseitig an, nichts widerspricht sich. Standard: Blitzer und Polizei mit Warnung, Staus, Baustellen und Sperrungen nur im Kästchen. Das Kästchen kann wie Maps, dauerhaft hell/dunkel oder **nur während der Navigation dunkel** sein. |
| 🚗 **Fahrmodus** | Ohne Route trotzdem wie auf einer Route gewarnt: per Knopf oder automatisch ab 20 km/h (einstellbar, standardmäßig aus). Der Patch erkennt aus den Straßen von OpenStreetMap, wo du wahrscheinlich hinfährst (3–10 km voraus), zeigt den Weg als blaue Linie mit eingefärbten letzten Metern vor jedem Blitzer (Farbe und Meter wie bei der Route), die Karte folgt dir. Knopf auf der Karte und/oder im Kästchen. |
| ↔️ **Gegenrichtung** | Filtert ab 20 km/h feste Blitzer und Gefahren der Gegenfahrbahn. Mobile Blitzer und Anhänger bleiben in beiden Fahrtrichtungen aktiv. Eine eindeutige feste Kamerarichtung aus OpenStreetMap im Umkreis von 22 m lässt sich zuschalten. Bei Heckaufnahmen kann die Annahme einer Frontaufnahme falsch sein. |
| 🛣️ **Route** | Was auf der gewählten Route liegt, mit Stau-Verzögerung; Vergleich der Alternativrouten; Route vor Blitzern einfärben; Sperrungen per Knopf umfahren. |
| 🗂️ **Kästchen oben rechts** | Passt sich an Maps, Routenwahl, Navigation und Fahrmodus an. Der kleine Knopf zeigt Datenstatus, Stummschaltung und bevorstehende Meldungen. Bei Lücken erscheint kurz ein Hinweis. Ein grüner Haken setzt aktuelle Daten für die geprüfte Strecke voraus. |
| 🪟 **Details** | Tippe eine Meldung oder eine Messradar-Uhr an. Die Ansicht am unteren Rand lässt sich zum Lesen aufziehen und zum Schließen nach unten wischen. |
| 🔘 **Kästchen in Maps' Knopf-Spalte** | Klein und nicht verschoben sitzt das Kästchen wie ein weiterer Maps-Knopf in der rechten Spalte: gleiche Größe, Mitte auf ihrer Mitte, gleicher Abstand wie zwischen Maps' Knöpfen. Wo dort kein Platz ist, bleibt es an seinem Platz. |
| 📏 **Eine Warnzone pro Blitzer** | Drei Stufen, jede einmal: Vorschau → Warnung → letzte Meter. Mit der Warnung beginnt die eingefärbte (lila) Linie vor dem Blitzer und das Kamerasymbol tritt mit einer kleinen Feder und einem Lichtstreif aus dem Kästchen; „Automatisch“ warnt 25 s vorher beim Tempolimit des Blitzers, schneller früher. Die letzten Meter kommen nie vor der Warnung; „Zweite Warnung“ ist jetzt „Am Anfang der letzten Meter noch mal warnen“ (keine zweite Abstands-Einstellung mehr). |
| ✨ **Bewegung wie ColorOS 17** | Das Symbol tritt hervor, der Licht-Ring folgt der Annäherung. Beim Ziehen gibt die Form in Bewegungsrichtung nach. Die Karte öffnet und schließt fließend, auch beim Richtungswechsel. Das Tempo passt sich an die Fahrt an. Mit deaktivierten Systemanimationen wechselt die Anzeige direkt. |
| 📸 **Kamerasymbol** | Erzählt den Blitzer mit: bei einer neuen Warnung wird sein Ring von oben herum gezeichnet und das Symbol federt herein; in der Warnzone tritt es heraus wie im Entwurf – erst sichtbar über seine Größe hinaus (in der Stadt 1,23, auf der Autobahn bis 1,27), dann auf 1,16 –, steigt leicht aus dem Kästchen, wirft einen Schatten in seiner Farbe, und ein schmaler schräger Lichtstreif zieht darüber (wächst das Kästchen gerade aus dem Knopf, erst wenn es angekommen ist); ein Lichtpunkt läuft am Ende des sich schließenden Rings; zu Beginn der letzten Meter blitzt es einmal (nachts gedämpft), danach laufen Lichtringe von der Mitte über seine Scheibe nach außen; vorbeigefahren schließt sich der Ring, das Symbol wird zum Häkchen und „vorbei“ steht kurz da. Zu schnell schüttelt das Tempo den Kopf und seine Pille wird weich rot; ein neues Tempolimit dreht das Schild um; die Anzeige der Abschnittskontrolle gleitet. |
| 🧠 **Kästchen weicht aus** | Die Karte klappt bevorzugt oben rechts auf und prüft beim Wachsen die sichtbaren Bedienelemente. Im kleinen Zustand reiht sie sich in die rechte Knopfleiste ein. Bei einer Warnung schließt sich die Erklärung zum Datenstand. |
| 📣 **Melden** | Auf der Karte gedrückt halten → „Hier melden“: Blitzer und Polizei an die Verkehrsredaktion von Blitzer.de (WhatsApp oder Telegram, wie auf [blitzer.de/melden](https://www.blitzer.de/melden/)) – oder mit dem dritten Knopf „Blitzer.de“ direkt über den Meldeweg der App, ohne eine andere App zu öffnen. Gefahren über denselben direkten Weg, die Blitzer.de-App oder Maps' Melden-Knopf in der Navigation. |
| 📳 **Bildschirm aus** | Vibrationswarnung vor Blitzern und Kontrollen, auch mit ausgeschaltetem Bildschirm. |
| 💾 **Offline** | Feste Blitzer für die Umgebung oder ganz Deutschland aufs Handy speichern – aus der App-Datenbank, in wenigen Minuten. |
| 🌐 **Sprache** | Alles auf Deutsch (Standard), Englisch oder Französisch: Einstellungen, Kästchen, Warnungen und Sprachansage. |
| 🩺 **Diagnose** | Zeigt, was in deiner Maps-Version läuft, wie flüssig die Navigation war, und hat eine Aufnahme für die Fehlersuche. |

Die **Einstellungen** erreichst du über das Kästchen, die App-Verknüpfung oder im Konto-Menü unter „Driving alerts“ und „Blitzer.de“.

Der Patch hat keine feste Liste von Maps-Versionen. Was eine Version nicht hergibt, fällt einzeln weg; unter *Diagnose* steht, was aktiv ist.

## Daten

Blitzer und Gefahren kommen von [Blitzer.de](https://www.blitzer.de). Standardmäßig nimmt der Patch dieselben Daten wie die Blitzer.de-App: die festen Blitzer als SQLite-Datenbank von `data-ssl.atudo.net` und die mobilen Blitzer und Gefahren alle 2 Minuten um deinen Standort, mit dem Schlüssel der App. Gefahren, Sperrungs-Linien und Verkehrsmeldungen holt die App-Quelle aus der App-Karte (dieselbe Karten-API, mit App-Kennung) – dadurch stehen auch in der App-Quelle Zeitverlust, Länge, Meldezeiten und der genaue Gefahrenname wie „Pannenfahrzeug“. Der App-Schlüssel ist im Patch enthalten; die Blitzer.de-App muss nicht installiert sein. Optional lässt sich unter *Einstellungen → 🔄 Datenquelle* auf die Website umschalten; der optionale Website-Ersatz (Standard: aus) springt bei einem Ausfall der App-Quelle für einige Minuten ein, mit sichtbarem Status und automatischer Rückkehr zur App. Kommentare kommen von derselben Blitzer.de-Karte und sind standardmäßig aus; einschalten unter *Einstellungen → Offline, Updates und Sprache → Kommentare*. Der Fahrmodus nutzt Straßendaten © [OpenStreetMap](https://www.openstreetmap.org/copyright)-Mitwirkende (ODbL) über Overpass; sie werden pro Gebiet einmal geladen und 30 Tage auf dem Handy gespeichert.

### Zuverlässigkeit der App-Quelle

Der kleine Punkt zeigt den Datenstand. Die Farbe des Kamerasymbols steht für die Art der Meldung. Türkis mit „Kameras hier“ zeigt den Abrufstand im Umkreis von etwa einem Kilometer um die Kartenmitte oder während der Fahrt um den Standort. Wenn Zusatzdaten oder andere Bereiche fehlen, bleibt die Route unbestätigt.

Bei unvollständigen Antworten bleiben geeignete gespeicherte Daten sichtbar. Während der Fahrt verfallen mobile App-Meldungen spätestens nach fünf Minuten ohne gültige Bestätigung. Der nächste Versuch für dasselbe Gebiet erfolgt frühestens nach einer Minute. Serverpausen bei HTTP 429 und 503 gelten auch bei aktiviertem Website-Ersatz. Unter *Diagnose → Ladevorgänge* sind Datenalter, Warteschlange und Anfragebudget zu sehen. [Technische Details, Tests und lokaler Paketbau](docs/blitzer-laden.md)

Die Symbole im Kästchen sind Googles [Material Symbols](https://github.com/google/material-design-icons) (Apache License 2.0, siehe [licenses/material-symbols-LICENSE.txt](licenses/material-symbols-LICENSE.txt)); `tools/gen_icons.py` schreibt sie nach `Icons.java`. Die Schrift Google Sans kommt aus Maps selbst und ist nicht im Patch enthalten.

## Entwicklung

Jeder Push baut den Patch, führt die Tests aus und patcht Maps automatisch mit bearinminds Patches. Routen, Navigation und Fahrmodus lassen sich nur am Handy prüfen.

> [!WARNING]
> In Deutschland dürfen Fahrer Blitzer-Warner während der Fahrt nicht benutzen (§ 23 Abs. 1c StVO).
