# Blitzer.me im Hintergrund

## Akkuprofil und GPS-Dauerbetrieb

Das **Akkuprofil** ist ab Werk aktiv. Es erfordert keinen Import. Blitzer.de warnt bei sichtbarer Karte und begleitet eine laufende Maps-Navigation im Hintergrund. Ohne Navigation endet die eigene GPS-Abfrage beim Verlassen von Maps. Eine manuell gestartete Fahrt ohne Ziel läuft bis zum Ende dieser Fahrt weiter.

Mit **Blitzer.de → Blitzer.me im Hintergrund → GPS-Dauerbetrieb** kannst du auch ohne Route beim App-Wechsel oder bei gesperrtem Display gewarnt werden. Der Schalter aktiviert unter **Wann warnen?** die Auswahl **Auch ohne Route und in anderen Apps**. Ausschalten stellt das Akkuprofil **Auch bei laufender Navigation** wieder her.

Beim ersten Update wechselt der bisherige Standard mit aktivem GPS-Dauerbetrieb, eingeschalteten Benachrichtigungen und ausgeschaltetem eigenem Vibrationsmuster einmalig zum Akkuprofil. Das gilt auch, wenn du diese Kombination selbst gewählt hast. Andere Kombinationen bleiben erhalten. Spätere Änderungen und importierte Einstellungen überdauern einen Neustart.

## Eine Fahrt ohne Ziel

1. Im Stand das Menü im Kästchen öffnen. Direkt über **Einstellungen** den Schalter **Blitzer.me im Hintergrund** einschalten. Er ist auch während der Navigation verfügbar.
2. **Blitzer.me im Hintergrund → Eine Fahrt ohne Ziel** enthält die Auswahl für Ton, Vibration und einen Abstand von 200 bis 3.000 Metern oder die gleichen Abstände wie in der Navigation. Die Auswahl der Warnarten, Einschränkungen nach Land, Stummschaltungen und Geschwindigkeitsfilter bleiben gültig.
3. Erst den Dienststatus, GPS und den lokalen Datenstand in der Benachrichtigung prüfen. Ein eingeschalteter Schalter zeigt den Startwunsch. Maßgeblich für den laufenden Dienst ist die Benachrichtigung. Dann kann das Display gesperrt werden.
4. Über denselben Schalter oder **Beenden** in der Benachrichtigung stoppen. Ein erneuter Start braucht eine bewusste Auswahl. Die Fahrt wird bei einem Prozessneustart nicht wiederhergestellt.

Ohne Ziel schätzt der Patch die nächste Strecke aus den Straßen und der Fahrtrichtung. Fehlen Straßendaten, bleibt der Blick entlang der GPS-Richtung. Abzweigungen, parallele Fahrbahnen und Ausfälle des Standorts können zu Fehlwarnungen oder verpassten Warnungen führen.

Bei ausgewählter App-Quelle werden für die manuelle Fahrt mobile Blitzer und Kontrollen mit der örtlichen App-Antwort abgeglichen. Der Patch verwirft zurückgezogene oder mindestens fünf Minuten alte Daten für diese Warnungen. Für feste Kameras muss die Meldung in der aktuellen Ausgabe der Datenbank stehen. Diese wird nach einem Tag zur Aktualisierung vorgemerkt. Ein frischer Abruf sagt nichts darüber aus, ob die Meldung vor Ort noch zutrifft. Bei fehlenden aktuellen Daten können Warnungen ausbleiben.

## Automatischer Betrieb

In den Blitzer.de-Einstellungen von Maps unter **Blitzer.me im Hintergrund → Wann warnen?** wählen. Im Kästchen öffnet **Einstellungen** die Übersicht. Die Auswahl im Einrichtungsassistenten gilt für dieselben Einstellungen.

| Auswahl | Was bei einem App-Wechsel oder gesperrtem Bildschirm passiert |
| --- | --- |
| Nur bei sichtbarer Karte | Die Warnungen pausieren, sobald Maps den Vordergrund verlässt oder das Display gesperrt ist. |
| Auch bei laufender Navigation | Das voreingestellte Akkuprofil begleitet eine von Maps erkannte Zielführung. |
| Navigation und gesperrter Bildschirm | Beim Sperren aus Maps bleibt der Standortdienst auch ohne Route aktiv. Beim Wechsel in eine andere App ohne Navigation beendet er sich nach einer kurzen Übergangszeit. |
| Auch ohne Route und in anderen Apps | Einmal Maps öffnen. Der Standortdienst bleibt beim Sperren und beim Wechsel in andere Apps aktiv. Dazu ist keine Route nötig. |

Für die letzten beiden Modi startet Maps einen sichtbaren Android-Standortdienst.

## Im Stand prüfen

1. **Warnungen** aktivieren. In Android den genauen Standort und Benachrichtigungen für das gepatchte Maps erlauben. Die Seite zeigt Probleme mit GPS, Benachrichtigungen und Akkuoptimierung. Bei einer Installation ohne gepatchtes Manifest, etwa über einen Root-Mount, fehlt der Standortdienst.
2. **Auch ohne Route und in anderen Apps** wählen. Unter **Dienststatus** auf den laufenden Dienst achten. Wenn die Karte keine Position findet, im Freien erneut prüfen.
3. **Warnung als Benachrichtigung** aktivieren und im Stand **Hintergrund testen** antippen. Innerhalb von zehn Sekunden die App wechseln und das Display sperren. Im Modus für den gesperrten Bildschirm direkt aus Maps sperren.
4. Die Probewarnung verwendet die gewählten Ausgaben. Stummschaltung, ausgeschlossene Länder, Systemeinstellungen und der Sperrbildschirmschutz können Ausgaben unterdrücken. Eine echte Warnung hat bei Ton und Vibration Vorrang. Die Probe prüft den Ausgabeweg. Sie simuliert weder eine Fahrt noch eine Serverantwort.

Über die laufende Benachrichtigung lassen sich Warnungen für 15 Minuten stummschalten, wieder aktivieren oder der Dienst beenden. Nach manuellem Stopp zum Neustart den **Dienststatus** antippen. Wegwischen von Maps beendet die Sitzung. Der Dienst startet weder beim Hochfahren noch nach einem erzwungenen Stopp von selbst.

Bei sichtbarer Karte oder laufender Navigation fordert der Patch jede Sekunde eine GPS-Position an. Läuft ein separater Standortdienst, gilt dies auch in Bewegung. Im Hintergrund ohne Navigation wechselt der Dienst nach zwei Minuten Stillstand auf drei Sekunden und nach zehn Minuten auf zehn Sekunden. Dann fragt er den Netzwerkstandort höchstens einmal pro Minute an. Der erste verlässliche Hinweis auf Bewegung schaltet wieder auf eine Sekunde um. Auch eine frische GPS-Position, die Android bereits für eine andere App ermittelt hat, kann den Wechsel auslösen.

Bei ausgeschaltetem Display hält der Dienst den Prozessor während der Navigation und bis zu zwei Minuten nach der letzten erkannten Bewegung wach. Ohne Navigation pausiert der Dienst nach drei Stunden Stillstand im Hintergrund. Android und herstellerspezifische Energiesparfunktionen können die Ausführung verzögern oder früher beenden. Dauerhaftes GPS verbraucht Akku.

## Daten und Anzeige

**Datenquelle → App-Quelle verwenden** wählt die App-Datenbanken mit ergänzenden Kartendaten. **Website als Ersatz** ist bei einer Neuinstallation eingeschaltet. Bei einem Ausfall zeigt **Aktive Quelle** den Ersatz und die verbleibende Zeit bis zum nächsten App-Versuch. Serverpausen bleiben wirksam. Die Quelle gibt den Weg für neue Anfragen an. Bereits geladene Meldungen können weiterhin sichtbar sein.

Beim Routenvergleich setzt der Haken aktuelle Daten für die ganze gewählte Route voraus. Während der Fahrt bezieht sich eine Kilometerangabe nur auf den geprüften Abschnitt. Auch vollständige Daten können Meldungen vermissen. Verbindungsfehler werden kurz erklärt, ohne das Kästchen bei jedem Standortwechsel neu zu öffnen.

Die fünf Bewegungen wirken zusammen. **Heraustreten** betont das Symbol, **Licht-Ring** zeigt die Annäherung, **Federnd** reagiert auf Druck und Ziehen, **Fließend** verbindet Knopf und Kästchen, **Tempo** passt die Zeit an die geglättete Geschwindigkeit an. Die Filterung gilt nur für die Animation. Die Warnentfernung bleibt unabhängig davon.

## Grenzen

Die Funktion arbeitet innerhalb von Maps und bildet ausgewählte Warnfunktionen nach. Es gibt keine Garantie für vollständige Meldungen, dauerhafte Ausführung oder die Funktionsgleichheit mit der separaten App. Vor der Nutzung die geltenden Vorschriften beachten. In Deutschland dürfen Fahrzeugführende die Blitzerwarnfunktion während der Fahrt nicht verwenden (§ 23 Absatz 1c StVO).
