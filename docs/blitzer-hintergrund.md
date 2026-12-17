# Blitzer.de im Hintergrund

## Eine Fahrt ohne Ziel

1. Im Stand das Menü im Kästchen öffnen. Direkt über **Einstellungen** den Schalter **Blitzer.de im Hintergrund** einschalten. Er ist auch während der Navigation verfügbar.
2. **Blitzer.de im Hintergrund → Eine Fahrt ohne Ziel** enthält die Auswahl für Ton, Vibration und einen Abstand von 200 bis 3.000 Metern oder die gleichen Abstände wie in der Navigation. Die Auswahl der Warnarten, Einschränkungen nach Land, Stummschaltungen und Geschwindigkeitsfilter bleiben gültig.
3. Erst den Dienststatus, GPS und den lokalen Datenstand in der Benachrichtigung prüfen. Ein eingeschalteter Schalter zeigt den Startwunsch. Maßgeblich für den laufenden Dienst ist die Benachrichtigung. Dann kann das Display gesperrt werden.
4. Über denselben Schalter oder **Beenden** in der Benachrichtigung stoppen. Ein erneuter Start braucht eine bewusste Auswahl. Die Fahrt wird bei einem Prozessneustart nicht wiederhergestellt.

Ohne Ziel schätzt der Patch die nächste Strecke aus den Straßen und der Fahrtrichtung. Fehlen Straßendaten, bleibt der Blick entlang der GPS-Richtung. Abzweigungen, parallele Fahrbahnen und Ausfälle des Standorts können zu Fehlwarnungen oder verpassten Warnungen führen.

Bei ausgewählter App-Quelle gleicht der Patch die mobilen Blitzer und Kontrollen auf der Karte, im Kästchen und während der Navigation mit der örtlichen App-Antwort ab. Eine zurückgezogene Meldung, eine frühere Position oder eine mindestens fünf Minuten alte Antwort erzeugt keine aktuelle Warnung. Auch eine leere vollständige Antwort entfernt die mobilen Meldungen im angefragten Gebiet. Ein fehlgeschlagener Abruf zählt für Messradar nie als Beleg für eine freie Straße. Für feste Kameras muss die Meldung bei der manuellen Fahrt in der aktuellen Ausgabe der Datenbank stehen. Diese wird nach einem Tag zur Aktualisierung vorgemerkt. Ein frischer Abruf sagt nichts darüber aus, ob die Meldung vor Ort noch zutrifft. Bei fehlenden aktuellen Daten können Warnungen ausbleiben.

## Automatischer Betrieb

In den Blitzer.de-Einstellungen von Maps unter **Blitzer.de im Hintergrund → Wann warnen?** wählen. Im Kästchen öffnet **Einstellungen** die Übersicht. Die Auswahl im Einrichtungsassistenten gilt für dieselben Einstellungen.

| Auswahl | Was bei einem App-Wechsel oder gesperrtem Bildschirm passiert |
| --- | --- |
| Nur bei sichtbarer Karte | Die Warnungen pausieren, sobald Maps den Vordergrund verlässt oder das Display gesperrt ist. |
| Auch bei laufender Navigation | Die Warnungen begleiten eine von Maps erkannte Zielführung. Dies ist die Voreinstellung bei einer Neuinstallation. |
| Navigation und gesperrter Bildschirm | Beim Sperren aus Maps bleibt der Standortdienst auch ohne Route aktiv. Beim Wechsel in eine andere App ohne Navigation beendet er sich nach einer kurzen Übergangszeit. |
| Auch ohne Route und in anderen Apps | Einmal Maps öffnen. Der Standortdienst bleibt beim Sperren und beim Wechsel in andere Apps aktiv. Dazu ist keine Route nötig. |

Bei erkannter Navigation startet Maps im zweiten Modus einen sichtbaren Android-Standortdienst, sofern Maps noch im Vordergrund ist und genauen Standort nutzen darf. Der Dienst endet mit der Navigation. Für die letzten beiden Modi startet er bereits beim Öffnen von Maps. Bei einer Bildschirmsperre prüft der Patch auch den Navigationsdienst von Maps, wenn die Kartenkamera längere Zeit ruht. Eine laufende Zielführung kann deshalb auch nach mehr als vier Minuten ohne Kamera-Update weiter erkannt werden. Ausdrücklich gespeicherte Einstellungen für Hintergrunddienst, Vibration und Benachrichtigungen bleiben beim Update erhalten. Wer den früheren voreingestellten Wächter ohne eigene Auswahl verwendet hat, muss den gewünschten Modus einmal auswählen.

## Im Stand prüfen

1. **Warnungen** aktivieren. In Android den genauen Standort und Benachrichtigungen für das gepatchte Maps erlauben. Die Seite zeigt Probleme mit GPS, Benachrichtigungen und Akkuoptimierung. Bei einer Installation ohne gepatchtes Manifest, etwa über einen Root-Mount, fehlt der Standortdienst.
2. **Auch ohne Route und in anderen Apps** wählen. Unter **Dienststatus** auf den laufenden Dienst achten. Wenn die Karte keine Position findet, im Freien erneut prüfen.
3. **Warnung als Benachrichtigung** aktivieren und im Stand **Hintergrund testen** antippen. Innerhalb von zehn Sekunden die App wechseln und das Display sperren. Im Modus für den gesperrten Bildschirm direkt aus Maps sperren.
4. Die Probewarnung verwendet die gewählten Ausgaben. Stummschaltung, ausgeschlossene Länder, Systemeinstellungen und der Sperrbildschirmschutz können Ausgaben unterdrücken. Eine echte Warnung hat bei Ton und Vibration Vorrang. Die Probe prüft den Ausgabeweg. Sie simuliert weder eine Fahrt noch eine Serverantwort.

Über die laufende Benachrichtigung lassen sich Warnungen für 15 Minuten stummschalten, wieder aktivieren oder der Dienst beenden. Nach manuellem Stopp zum Neustart den **Dienststatus** antippen. Wegwischen von Maps beendet die Sitzung. Der Dienst startet weder beim Hochfahren noch nach einem erzwungenen Stopp von selbst.

GPS-Meldungen älter als sechs Sekunden, ungültige Koordinaten und verspätete Doppelmeldungen erzeugen keine neue Warnung. Nach 15 Sekunden ohne verwertbares GPS entfernt die nächste Prüfung die alte Distanz, die letzte Warnung und die aus der Bewegung abgeleitete Geschwindigkeit. Die Prüfung läuft alle fünf Sekunden, bei längerem Stillstand alle zehn Sekunden. Netzwerkpositionen dienen nur dem Vorladen der Karte. Bei einem Ausfall wird die Standortabfrage nach 45 Sekunden erneut angefordert. Das Intervall verdoppelt sich bis auf sechs Minuten. Ein frischer GPS-Empfang setzt es zurück.

**GPS-Ausfälle ansagen** ist zunächst ausgeschaltet. Dafür muss auch **Wie gewarnt wird → Sprachansage** aktiv sein. Meldet der laufende Hintergrunddienst auf der Fahrt einen Ausfall, wird die Rückkehr erst nach mindestens vier Sekunden mit weiteren gültigen Messungen angesagt. Ohne vorangegangene Ausfallansage gibt es keine Rückkehransage. Bei erneuten Ausfällen innerhalb von zwei Minuten bleibt die Stimme aus. Laufende Warnungen haben Vorrang vor Statusansagen. Die Benachrichtigung zeigt bei einer Unterbrechung an, dass die Warnungen pausieren.

Die App prüft unmittelbar vor einer Ansage, ob die Meldung noch aktuell ist, die Geschwindigkeitsbedingung noch gilt und die Stimme nicht zwischenzeitlich stummgeschaltet wurde. Beim Start einer langsamen Android-Sprachausgabe verfällt eine wartende Ansage nach fünf Sekunden. Antwortet die Sprachengine acht Sekunden lang nicht, kann die nächste Warnung sie neu starten. Eine ältere Meldung kann die Lautstärke der nächsten Ansage nicht mehr durch einen verspäteten Abschluss beeinflussen.

Ohne Navigation im Hintergrund sinkt die GPS-Abfragerate nach zehn Minuten Stillstand auf eine Abfrage alle zehn Sekunden. Bewegung aktiviert wieder die normale Rate. Nach drei Stunden Stillstand pausiert der Dienst. Android und herstellerspezifische Energiesparfunktionen können die Ausführung früher beenden. Dauerhaftes GPS verbraucht Akku.

## Daten und Anzeige

**Datenquelle → App-Quelle verwenden** wählt die App-Datenbanken mit ergänzenden Kartendaten. **Website als Ersatz** ist optional und standardmäßig aus. Bei einem Ausfall zeigt **Aktive Quelle** den Ersatz und die verbleibende Zeit bis zum nächsten App-Versuch. Serverpausen bleiben wirksam. Die Quelle gibt den Weg für neue Anfragen an. Bereits geladene Meldungen können weiterhin sichtbar sein.

Sobald Maps die Zielführung gestartet hat und der Standort auf der Route liegt, zählt der Verlauf der Strecke. Biegst du zum Beispiel vor einer gemeldeten Stelle ab, erscheint dafür kein Hinweis allein aufgrund der bisherigen Fahrtrichtung. Bei mehreren noch möglichen Abzweigen berücksichtigt die Warnung zunächst nur gemeinsame Meldungen. Fehlt die Route oder hat das Gerät die Strecke verlassen, nutzt der Patch wieder den Fahrmodus oder die Fahrtrichtung. Bei parallel verlaufenden Straßen kann die räumliche Zuordnung ungenau sein.

Beim Routenvergleich setzt der Haken aktuelle Daten für die ganze gewählte Route voraus. Während der Fahrt bezieht sich eine Kilometerangabe nur auf den geprüften Abschnitt. Auch vollständige Daten können Meldungen vermissen. Verbindungsfehler werden kurz erklärt, ohne das Kästchen bei jedem Standortwechsel neu zu öffnen.

Die fünf Bewegungen wirken zusammen. **Heraustreten** betont das Symbol, **Licht-Ring** zeigt die Annäherung, **Federnd** reagiert auf Druck und Ziehen, **Fließend** verbindet Knopf und Kästchen, **Tempo** passt die Zeit an die geglättete Geschwindigkeit an. Die Filterung gilt nur für die Animation. Die Warnentfernung bleibt unabhängig davon.

## Grenzen

Die Funktion arbeitet innerhalb von Maps und bildet ausgewählte Warnfunktionen nach. Es gibt keine Garantie für vollständige Meldungen, dauerhafte Ausführung oder die Funktionsgleichheit mit der separaten App. Vor der Nutzung die geltenden Vorschriften beachten. In Deutschland dürfen Fahrzeugführende die Blitzerwarnfunktion während der Fahrt nicht verwenden (§ 23 Absatz 1c StVO).
