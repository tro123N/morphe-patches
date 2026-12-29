# Blitzer.de für Google Maps

[![Morphe](https://img.shields.io/badge/Built%20for-Morphe-1E5AA8?style=flat-square)](https://morphe.software)
[![Release](https://img.shields.io/github/v/release/tro123N/morphe-patches?style=flat-square)](https://github.com/tro123N/morphe-patches/releases/latest)
[![Lizenz](https://img.shields.io/badge/Lizenz-GPLv3-blue?style=flat-square)](LICENSE)

Dieses Morphe-Bundle integriert Blitzer.de, Warnungen und weitere Kartenfunktionen direkt in Google Maps. Es benötigt kein schwebendes Fenster und keinen App-Wechsel während der Navigation.

## Installation

1. [Morphe Manager](https://morphe.software) installieren.
2. Diese [Quelle in Morphe hinzufügen](https://morphe.software/add-source?github=tro123N/morphe-patches).
3. Google Maps patchen und installieren.
4. Beim ersten Start Standort- und Benachrichtigungsrechte erlauben.

Alternativ kann das aktuelle `.mpp`-Paket aus dem [GitHub-Release](https://github.com/tro123N/morphe-patches/releases/latest) geladen werden.

## Funktionen

| Symbol | Funktion |
| --- | --- |
| 📍 | Blitzer.de-Kameras, Polizeikontrollen, Gefahren, Staus, Baustellen und Sperrungen auf der Karte |
| 🔔 | Routenbezogene Warnungen mit Entfernung, Sprachansage, Ton und Vibration |
| 🚗 | Warnungen im Fahrmodus auch ohne aktives Ziel |
| 💬 | Kommentare und Meldungsdetails von Blitzer.de |
| 🗂️ | Kompakte Warnkarte, die Maps-Schaltflächen, Banner und die Routenmitte möglichst frei hält |
| 🔵 | Waze-Meldungen als optionale zusätzliche Quelle |
| 💾 | Mehrere Datenquellen mit lokaler Speicherung und automatischer Aktualisierung |
| 🌐 | Deutsch, Englisch und Französisch |

## Positionierung des Kästchens

![Animation der vorgesehenen Positionierung des Kästchens](docs/screenshots/warnkarte-position.gif)

Die sichtbaren Kästchen stammen direkt aus Google-Maps-Aufnahmen des Patches. Der Kartenhintergrund wurde weggelassen, damit nur die Anzeige im Mittelpunkt steht. Das Kästchen bleibt rechts, weicht den Maps-Schaltflächen aus, wächst bei einer Warnung nach oben und kehrt beim Verkleinern an seine kompakte Ausgangsposition zurück. Die GIF-Bewegung setzt diese echten Zustände zu einer kurzen Sequenz zusammen.

- **Kompakt:** Das Kästchen bleibt klein am rechten Rand.
- **Warnung:** Es wird größer, ohne in die Bildschirmmitte zu springen oder die grünen Navigationshinweise zu verdecken.
- **Danach:** Der Inhalt wird wieder verkleinert und die ursprüngliche Position wird hergestellt.

## Waze

Waze ist bereits integriert. Waze kann zusätzliche Meldungen wie Polizei, Unfälle, Gefahren, Staus, Sperrungen und Kameras an Google Maps übergeben. Wenn Blitzer.de und Waze dieselbe Meldung erkennen, wird sie nach Ort und Meldungstyp zusammengeführt, damit keine doppelte Warnung entsteht.

Waze ersetzt die Blitzer.de-Daten nicht. Die Waze-App muss installiert sein, im Hintergrund laufen dürfen und **„Meldungen mit Maps teilen“** aktiviert haben. Ohne diese Verbindung kommen keine Waze-Meldungen an. Die ursprünglichen separaten Bearinmind-Waze-Patches bleiben deshalb deaktiviert, damit keine doppelte Anzeige und kein doppelter Ton entsteht.

## Messradar

Das Messradar erstellt Prognosen aus wiederkehrenden mobilen Blitzer-Meldungen. Es sucht nach Orten und Uhrzeiten, an denen in den letzten abgeschlossenen Tagen häufiger Meldungen aufgetreten sind. Die Punkte zeigen eine geschätzte Meldewahrscheinlichkeit und sind keine Garantie für einen aktuellen Blitzer.

Die Prognose löst selbst keinen Alarm aus. Eine aktuelle Blitzer.de-Meldung hat immer Vorrang. Weitere Informationen stehen in [docs/messradar.md](docs/messradar.md).

## Daten und Datenschutz

Die Standarddaten kommen von Blitzer.de. Feste Blitzer werden lokal gespeichert, mobile Meldungen und Gefahren regelmäßig aktualisiert. Optional kann die Website-Datenquelle verwendet werden. Waze-Daten kommen direkt von der Waze-App auf demselben Gerät.

Der Fahrmodus nutzt Straßendaten von [OpenStreetMap](https://www.openstreetmap.org/copyright). Weitere technische Einzelheiten stehen in [docs/blitzer-laden.md](docs/blitzer-laden.md) und [docs/blitzer-hintergrund.md](docs/blitzer-hintergrund.md).

## Aktueller Stand

- Für Nutzer ist das [aktuelle GitHub-Release](https://github.com/tro123N/morphe-patches/releases/latest) vorgesehen.
- Für die Entwicklung ist `main` der maßgebliche Branch.
- `dev` enthält laufende Entwicklungsarbeit.
- `messradar-data` enthält nur automatisch gepflegte Messradar-Daten.

## Entwicklung

Der Patch wird mit automatisierten Tests gebaut und gegen unterstützte Google-Maps-Versionen geprüft. Die enthaltenen Bearinmind-Patches stehen unter GPLv3 und werden über [tools/sync_bearinmind.py](tools/sync_bearinmind.py) übernommen. Einige separate Speed- und Waze-Patches bleiben absichtlich ausgeschlossen, weil dieses Bundle dafür eigene Funktionen verwendet.

> In Deutschland dürfen Fahrer Blitzer-Warnungen während der Fahrt nicht verwenden (§ 23 Abs. 1c StVO).
