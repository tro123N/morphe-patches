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

Die beiden Darstellungen stammen direkt aus Google-Maps-Aufnahmen des Patches. Der Kartenhintergrund wurde weggelassen, damit nur das Kästchen im Mittelpunkt steht.

<table>
  <tr>
    <td><img src="docs/screenshots/warnkarte-kompakt.png" alt="Kompaktes Kästchen am rechten Rand" width="360"><br><strong>Kompakt</strong><br>Das Kästchen bleibt klein am rechten Rand und lässt die Maps-Schaltflächen frei.</td>
    <td><img src="docs/screenshots/warnkarte-warnung.png" alt="Geöffnete lila Warnkarte mit Blitzerinformationen" width="300"><br><strong>Warnung</strong><br>Die Karte zeigt Entfernung, Tempolimit, Route und weitere Meldungen.</td>
  </tr>
</table>

Beim Verkleinern kehrt das Kästchen wieder in den kompakten Zustand zurück.

## Weitere Ansichten

| Ansicht | Kurz erklärt |
| --- | --- |
| <img src="docs/screenshots/navigation-warnkarte.jpg" alt="Warnkarte während der Navigation" width="220"> | **Navigation:** Die kompakte Warnkarte bleibt neben den Maps-Schaltflächen und zeigt die nächste Meldung auf der Route. |
| <img src="docs/screenshots/blitzer-einstellungen.jpg" alt="Blitzer.de Einstellungen in Google Maps" width="220"> | **Einstellungen:** Datenstand, Einrichtung und Warnkategorien sind direkt in Maps erreichbar. |
| <img src="docs/screenshots/maps-startseite.jpg" alt="Google Maps Startseite mit Blitzer.de Kästchen" width="220"> | **Startseite:** Das Kästchen und das moderne Maps-Design verwenden dieselbe schwebende Oberfläche. |
| <img src="docs/screenshots/routen-uebersicht.jpg" alt="Routenübersicht mit Blitzer.de Meldungen" width="220"> | **Routenübersicht:** Meldungen und alternative Routen bleiben zusammen mit der normalen Maps-Auswahl sichtbar. |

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
