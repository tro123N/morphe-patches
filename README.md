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

Die Warnkarte und die Symbole wurden gegenüber der ursprünglichen Blitzer.de-Darstellung angepasst, damit sie sich besser in Google Maps einfügen.

![Die zwölf 3D-Modelle der Navigation](docs/blitzer-3d.png)

## Screenshots

Die folgenden Beispiele zeigen die wichtigsten sichtbaren Funktionen direkt in Google Maps. Die Bilder stammen aus dem Patch und zeigen unterschiedliche Warnsituationen.

<table>
  <tr>
    <td><img src="docs/screenshots/warning-route.jpg" alt="Lila Warnkarte für einen Rotlicht- und Tempo-Blitzer auf der Route" width="260"><br><strong>Warnkarte auf der Route</strong><br>Entfernung, Tempolimit, Fahrgeschwindigkeit und nächste Meldung.</td>
    <td><img src="docs/screenshots/warning-near.jpg" alt="Lila Warnkarte kurz vor einem Blitzer" width="260"><br><strong>Warnung kurz vor dem Blitzer</strong><br>Das Kästchen zeigt den Countdown bis zur Meldung.</td>
    <td><img src="docs/screenshots/warning-compact.jpg" alt="Kompakte Warnanzeige am rechten Rand" width="260"><br><strong>Kompakte Anzeige</strong><br>Wenn keine ausführliche Warnung nötig ist, bleibt die Anzeige klein am Rand.</td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/camera-marker.jpg" alt="Lila Kamerasymbol auf der Google-Maps-Karte" width="260"><br><strong>Karten-Symbol</strong><br>Blitzer werden zusätzlich direkt auf der Karte markiert.</td>
    <td><img src="docs/screenshots/closure-route.jpg" alt="Lila Warnkarte für eine Sperrung auf der Route" width="260"><br><strong>Weitere Meldungen</strong><br>Auch Sperrungen und andere Gefahren erscheinen im Kästchen.</td>
    <td><img src="docs/blitzer-3d.png" alt="Zwölf 3D-Modelle für Blitzer und Gefahren" width="260"><br><strong>3D-Modelle</strong><br>Verschiedene Meldungstypen haben eigene Symbole und Modelle.</td>
  </tr>
</table>

Die Galerie zeigt eine Auswahl der Funktionen. Einstellungen, Waze-Meldungen, Messradar-Prognosen und Kommentare sind in den jeweiligen Abschnitten und Dokumenten beschrieben.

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
