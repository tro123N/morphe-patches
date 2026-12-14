# Blitzer.de im Hintergrund

In den Blitzer.de-Einstellungen von Maps unter **Blitzer.de im Hintergrund → Wann warnen?** wählen. Das Menü ist auch über die Aktionen im Kästchen erreichbar. Die Auswahl im Einrichtungsassistenten gilt für dieselben Einstellungen.

| Auswahl | Was bei einem App-Wechsel oder gesperrtem Bildschirm passiert |
| --- | --- |
| Nur bei sichtbarer Karte | Die Warnungen pausieren, sobald Maps den Vordergrund verlässt oder das Display gesperrt ist. |
| Auch bei laufender Navigation | Die Warnungen begleiten eine von Maps erkannte Zielführung. Dies ist die Voreinstellung bei einer Neuinstallation. |
| Navigation und gesperrter Bildschirm | Beim Sperren aus Maps bleibt der Standortdienst auch ohne Route aktiv. Beim Wechsel in eine andere App ohne Navigation beendet er sich nach einer kurzen Übergangszeit. |
| Auch ohne Route und in anderen Apps | Einmal Maps öffnen. Der Standortdienst bleibt beim Sperren und beim Wechsel in andere Apps aktiv. Dazu ist keine Route nötig. |

Für die letzten beiden Modi startet Maps einen sichtbaren Android-Standortdienst. Ausdrücklich gespeicherte Einstellungen für Hintergrunddienst, Vibration und Benachrichtigungen bleiben beim Update erhalten. Wer den früheren voreingestellten Wächter ohne eigene Auswahl verwendet hat, muss den gewünschten Modus einmal auswählen.

## Im Stand prüfen

1. **Warnungen** aktivieren. In Android den genauen Standort und Benachrichtigungen für das gepatchte Maps erlauben. Die Seite zeigt Probleme mit GPS, Benachrichtigungen und Akkuoptimierung. Bei einer Installation ohne gepatchtes Manifest, etwa über einen Root-Mount, fehlt der Standortdienst.
2. **Auch ohne Route und in anderen Apps** wählen. Unter **Dienststatus** auf den laufenden Dienst achten. Wenn die Karte keine Position findet, im Freien erneut prüfen.
3. **Warnung als Benachrichtigung** aktivieren und im Stand **Hintergrund testen** antippen. Innerhalb von zehn Sekunden die App wechseln und das Display sperren. Im Modus für den gesperrten Bildschirm direkt aus Maps sperren.
4. Die Probewarnung verwendet die gewählten Ausgaben. Stummschaltung, ausgeschlossene Länder, Systemeinstellungen und der Sperrbildschirmschutz können Ausgaben unterdrücken. Eine echte Warnung hat bei Ton und Vibration Vorrang. Die Probe prüft den Ausgabeweg. Sie simuliert weder eine Fahrt noch eine Serverantwort.

Über die laufende Benachrichtigung lassen sich Warnungen für 15 Minuten stummschalten, wieder aktivieren oder der Dienst beenden. Nach manuellem Stopp zum Neustart den **Dienststatus** antippen. Wegwischen von Maps beendet die Sitzung. Der Dienst startet weder beim Hochfahren noch nach einem erzwungenen Stopp von selbst.

Ohne Navigation im Hintergrund sinkt die GPS-Abfragerate nach zehn Minuten Stillstand auf eine Abfrage alle zehn Sekunden. Bewegung aktiviert wieder die normale Rate. Nach drei Stunden Stillstand pausiert der Dienst. Android und herstellerspezifische Energiesparfunktionen können die Ausführung früher beenden. Dauerhaftes GPS verbraucht Akku.

## Daten und Anzeige

**Datenquelle → App-Quelle verwenden** wählt die App-Datenbanken mit ergänzenden Kartendaten. **Website als Ersatz** ist optional und standardmäßig aus. Bei einem Ausfall zeigt **Aktive Quelle** den Ersatz und die verbleibende Zeit bis zum nächsten App-Versuch. Serverpausen bleiben wirksam. Die Quelle gibt den Weg für neue Anfragen an. Bereits geladene Meldungen können weiterhin sichtbar sein.

Beim Routenvergleich setzt der Haken aktuelle Daten für die ganze gewählte Route voraus. Während der Fahrt bezieht sich eine Kilometerangabe nur auf den geprüften Abschnitt. Auch vollständige Daten können Meldungen vermissen. Verbindungsfehler werden kurz erklärt, ohne das Kästchen bei jedem Standortwechsel neu zu öffnen.

Die fünf Bewegungen wirken zusammen. **Heraustreten** betont das Symbol, **Licht-Ring** zeigt die Annäherung, **Federnd** reagiert auf Druck und Ziehen, **Fließend** verbindet Knopf und Kästchen, **Tempo** passt die Zeit an die geglättete Geschwindigkeit an. Die Filterung gilt nur für die Animation. Die Warnentfernung bleibt unabhängig davon.

## Grenzen

Die Funktion arbeitet innerhalb von Maps und bildet ausgewählte Warnfunktionen nach. Es gibt keine Garantie für vollständige Meldungen, dauerhafte Ausführung oder die Funktionsgleichheit mit der separaten App. Vor der Nutzung die geltenden Vorschriften beachten. In Deutschland dürfen Fahrzeugführende die Blitzerwarnfunktion während der Fahrt nicht verwenden (§ 23 Absatz 1c StVO).
