# Blitzer.de and modern Design for Google Maps

[![Built for Morphe](https://img.shields.io/badge/Built%20for-Morphe-1E5AA8?style=flat-square)](https://morphe.software)
[![Release](https://img.shields.io/github/v/release/tro123N/morphe-patches?style=flat-square)](https://github.com/tro123N/morphe-patches/releases/latest)
[![Enthält bearinmind patches](https://img.shields.io/badge/enth%C3%A4lt-bearinmind%20patches-orange?style=flat-square)](https://github.com/bearinmindcat/morphe-patches)

Das Bundle bringt **Blitzer.de** und **modern Design** in Google Maps. Es zeigt Blitzer, Kontrollen, Staus, Baustellen und Sperrungen direkt auf der Karte. Die Bedienoberfläche umfasst eine schwebende Startleiste, ein anpassbares Suchfeld und ein aufklappbares Warnsymbol.

## Welcher Stand ist aktuell?

Für die Nutzung bitte das [aktuelle Release](https://github.com/tro123N/morphe-patches/releases/latest) verwenden. Für Mitarbeit am Code ist `main` der maßgebliche Branch. `dev` dient der Entwicklung. Der separate Branch `messradar-data` enthält nur die automatisch gepflegten Messradar-Daten.

Die Warnanzeige wurde gegenüber der ursprünglichen Blitzer.de-Darstellung angepasst, damit sie während der Navigation kompakter bleibt und Maps weniger verdeckt. Waze ist ebenfalls integriert. Waze-Meldungen können zusätzlich angezeigt und angekündigt werden. Wenn Blitzer.de und Waze dieselbe Meldung liefern, wird sie nach Ort und Typ zusammengeführt, damit keine doppelte Warnung entsteht. Waze ersetzt dabei keine Blitzer.de-Daten und benötigt die aktivierte Waze-Funktion zum Teilen der Meldungen mit Maps.

## Installieren

1. [Morphe Manager](https://morphe.software) installieren und [diese Quelle hinzufügen](https://morphe.software/add-source?github=tro123N/morphe-patches). Alternativ die Datei mit der Endung `.mpp` aus dem [aktuellen GitHub-Release](https://github.com/tro123N/morphe-patches/releases/latest) herunterladen.
2. In Morphe das Google-Maps-Paket (APKM) und für Maps nur diese eine Patch-Quelle auswählen. Bei einer gespeicherten alten Auswahl gegebenenfalls die Patch-Auswahl auf Standard zurücksetzen.
3. Die Auswahl prüfen, patchen und installieren. Bei der normalen Installation sind 26 von 30 Patches ausgewählt, darunter **Blitzer.de Morphe patch**, **modern Design**, **Black theme** und **Add microG-RE support**. **Light map**, **Proxy**, **Don't duck media for voice guidance** und **Add original microG support** sind optional.
4. Bei dieser Auswahl vor dem ersten Start [MicroG-RE](https://github.com/MorpheApp/MicroG-RE/releases/latest) installieren und aktivieren. Alternativ unterstützt der Patch ReVanced GmsCore. Im Android-14-Test schlugen ohne MicroG-RE auch Datenabrufe von Blitzer.de fehl. Bei einem Root-Mount ist microG-RE ausgeschlossen. Für ein Update einer bisherigen Installation den bisher gewählten microG-Modus und Paketnamen beibehalten, sonst installiert Android unter Umständen eine zweite App.
5. Maps öffnen und die Einstellungen im Kästchen oder unter **Kontomenü → Customization → Blitzer.de** prüfen. Standort und Benachrichtigungen müssen in Android erlaubt werden, damit die jeweiligen Funktionen arbeiten können.

Die enthaltenen Maps-Patches von [bearinmindcat](https://github.com/bearinmindcat/morphe-patches) stehen unter GPLv3 und werden täglich über [das Importskript](tools/sync_bearinmind.py) abgeglichen. Der [Quellstand](vendor/bearinmind.txt) lässt sich nachprüfen. Ausgenommen sind **Rectangle shapes**, **Avoid Flock cameras**, **Flock cameras**, **Speed cameras**, **Speeding chime**, **Waze alerts** und **Zoom controls in navigation**.

## Beim ersten Start

Die Vorgaben gelten schon im Einrichtungsassistenten. Vorhandene Einstellungen bleiben beim Update im selben App-Paket bis auf die unten beschriebenen einmaligen Umstellungen erhalten. **Positionen zurücksetzen** stellt die Positionen von Kästchen und Knöpfen wieder her. Sitzungskennungen, Gerätekennung und Downloadstände sind vom Einstellungsexport und -import ausgenommen.

- **Akkuprofil** ist als Standard eingebaut. Ohne zusätzliche Sicherungsdatei sind Warnungen bei sichtbarer Karte und im Hintergrund bei laufender Navigation aktiv. Für Warnungen auch ohne Route lässt sich **Blitzer.de → Blitzer.me im Hintergrund → GPS-Dauerbetrieb** einschalten. Das Ausschalten stellt das Akkuprofil wieder her. Beim ersten Update wechselt die vorherige Standardkombination (Dienst und Benachrichtigungen an, eigenes Vibrationsmuster aus) einmalig zum Akkuprofil, auch wenn sie von Hand eingestellt wurde. Spätere Änderungen bleiben erhalten.
- **Routenhinweise** sind in allen 14 Gruppen ausgeblendet. Dazu gehören auch Hinweise auf Maut, Privatstraßen, Umweltzonen und Zufahrtsbeschränkungen. Die beiden Schalter **Maut und Vignetten ausblenden** und **Zufahrtsbeschränkungen ausblenden** unter **Blitzer.de → Route** können einzeln ausgeschaltet werden. Dann zeigt Maps diese Hinweise wieder.
- **Warnungen** nutzen Sprache und Vibration. Signalton, Bildschirmblitz, Leuchtrand, automatischer Fahrmodus und die eigene Waze-Anbindung von Blitzer.de sind aus. Das Kästchen ist dunkel und zu 60 % deckend.

## Akku und Sicherungen

Der Hochleistungsmodus entfällt. Blitzer.de respektiert den Android-Energiesparmodus. War der alte Modus eingeschaltet, stellt das erste Update die bisher erzwungene 120-Hz-Option auf den Standard zurück. Sie lässt sich unter **Customization → 120 refresh rate** manuell einschalten.

Ohne Navigation fordert der Hintergrunddienst nach zwei Minuten Stillstand alle drei Sekunden GPS an, nach zehn Minuten alle zehn Sekunden. Bei erkannter Bewegung, sichtbarer Karte oder Navigation kehrt er zum Sekundentakt zurück. [Betriebsarten und Test des Hintergrunddiensts](docs/blitzer-hintergrund.md)

**Einstellungen einlesen** prüft die komplette Sicherung vor dem Speichern. Es werden nur von Blitzer.de unterstützte Einstellungen der Version 1 übernommen. Ungültige Datentypen, unzulässige Werte und Dateien über 1 MiB werden abgelehnt. Alte Sicherungen bleiben verwendbar. Die entfernte Leistungseinstellung wird ignoriert.

## modern Design

**modern Design** passt die hellen und dunklen Oberflächen von Maps an. Dazu gehören die untere Leiste, das Suchfeld, Ortsseiten, Routenwahl, Navigation, Menüs und Dialoge. Die Kartendarstellung, die Verkehrsfarben und die Bedeutung der Warnfarben bleiben erhalten. Welche Bedienelemente sich gestalten lassen, hängt von der Maps-Version ab. Das separate AMOLED-Design kann abgewählt werden. Bei einer vorhandenen Einstellung zum Ausblenden der Navigationstasten bleibt die Leiste verborgen.

- **Erkunden, Meine Maps und Beitragen** verwenden auf der Startseite dieselbe Leiste wie die Patch-Einstellungen. Die Tasten übernehmen die Symbole und Beschriftungen von Maps. Die Leiste bleibt beim Seitenwechsel bestehen und hat wie in den Einstellungen einen festen Hintergrund.
- **Tippen** öffnet die angetippte Seite mit der ursprünglichen Maps-Taste. Beim **horizontalen Ziehen** folgt die Markierung dem Finger. Loslassen wählt die Taste an dieser Position. Vertikale Bewegungen und ein zweiter Finger brechen die Tab-Auswahl ab.
- Die Patch-Einstellungen haben vier Bereiche mit eigener Scrollposition. Ein erneuter Tipp auf den aktiven Tab scrollt nach oben. Zurück führt von einem über die Leiste geöffneten Bereich zur Übersicht. Der Suchtext bleibt beim Wechsel erhalten.
- **Blitzer.de → Kästchen oben rechts → Maps-Leiste und Suchfeld** enthält **Liquid Glass** und **Progressive Blur** ab Android 12. Der Linseneffekt ab Android 13 verzerrt nur den Kartenhintergrund. Symbole und Text bleiben scharf. Bei fehlender Kartenfläche bleibt die Oberfläche deckend.
- **Better Performance for Glass** reduziert die Aktualisierungsrate des Glashintergrunds und lässt die Linsenbrechung weg. Diese Einstellung greift auch automatisch im Energiesparmodus. Die Auswahl folgt der Android-Einstellung für deaktivierte Animationen.

Die Gestaltung orientiert sich am Quellcode von [BitChord](https://github.com/kushagrasinghx/BitChord). [Herkunft und Lizenzen](licenses/BitChord-NOTICE.txt)

## Kästchen und Navigation

Während der Zielführung zeigt der Patch mobile Blitzer als Kamera auf einem Dreibein. Messanhänger, feste Säulen, Ampelblitzer, Abschnittskontrollen, Polizei und Gefahren haben eigene Modelle. Baustellen und Sperrungen bleiben in 2D. Die Vorschau zeigt die zwölf Modelle aus jeweils zwei Blickwinkeln.

![Die zwölf 3D-Modelle der Navigation](docs/blitzer-3d.png)

Unter **Blitzer und Polizei → Auf der Karte** sind **Pins von Blitzer.de auf der Karte**, **In der Navigation immer sichtbar** und **3D-Modelle in der Navigation** dafür erforderlich. Die Modelle sitzen auf den von Maps projizierten Kartenpunkten. Sie werden in einer eigenen Ebene gezeichnet und können deshalb vor Gebäuden sichtbar bleiben. Explizite Angaben zur Fahrtrichtung in einer Meldung haben Vorrang. Für feste und Ampelblitzer berücksichtigt der Patch danach die Blickrichtung aus OpenStreetMap, soweit vorhanden und aktiviert. Sonst orientiert er sich an der Fahrbahn, der Route und der GPS-Richtung. Ohne Richtungsdaten zeigt die Vorschau die Vorderseite. Die Form steht für die gemeldete Art. Der genaue Gerätetyp und die tatsächliche Blickrichtung mobiler Kameras sind oft unbekannt.

**Gebäudekubaturen beim Start** schaltet in unterstützten Maps-Versionen die native Gebäudeebene beim Laden der Karte ein. Die Ebene bleibt über das Kartenmenü umschaltbar. Wer nur die eigene Maps-Auswahl nutzen möchte, schaltet die Option unter **Blitzer und Polizei → Auf der Karte** aus und wählt die Ebene in Maps ab.

In der Vorschau zeigt das Kästchen die Art der nächsten Meldung mit einem **?** für vier Sekunden. Ein Tipp auf diese Zeile öffnet die Details. Danach bleiben Symbol, Entfernung und geschätzte Zeit stehen. Neue Warnungen und laufende Abschnittskontrollen haben Vorrang. Das gelbe Kamerasymbol bezeichnet die Art der Meldung. Den Datenstand zeigt der kleine Punkt daneben.

Ein **Wisch nach rechts** klappt das Kästchen auch während der Navigation zum Kreis zusammen. Ein Tipp öffnet es wieder. Eine neue Vorschau oder Warnung öffnet es automatisch. Mit **Klein, wenn nichts ansteht** schrumpft es nach etwa 1,5 ruhigen Sekunden auch von selbst, wenn in den nächsten fünf Kilometern oder der längeren eingestellten Vorschau keine Meldung bekannt ist. Ein Kreis ohne Häkchen bedeutet, dass die Strecke noch nicht sicher als frei bestätigt ist.

Unter **Wie gewarnt wird → Tempolimit** erscheint der aktuelle Maps-Wert unten links. Fehlt der Wert, kann **Gespeicherte Straßen als Ersatz** ein bekanntes Limit aus den bereits geladenen Straßendaten mit der Kennzeichnung „OSM“ anzeigen. Das Laden zusätzlicher Straßen lässt sich getrennt einschalten. Ohne verwertbaren Wert bleibt das Schild ausgeblendet.

Unter **Route → Routenhinweise ausblenden → Alle 14 Hinweisgruppen** lässt sich die komplette Auswahl ändern. Beide Direktschalter übernehmen diese Auswahl. Enthält eine gemeinsame Meldung mehrere Kategorien, bleibt sie sichtbar, wenn eine davon angezeigt werden soll. Dialoge mit mehreren Entscheidungen bleiben offen. Die Schalter ändern weder die Routenberechnung noch die Option „Mautstraßen vermeiden“. Für geschlossene Geschäfte gibt es **Ziel geschlossen oder bei Ankunft geschlossen**. Die Erkennung umfasst Standarddialoge und lesbare Ankunftshinweise auf Ortsseiten. Unter **Weitere Hinweise ausblenden** lassen sich zusätzliche Meldungen mit ihrem genauen Text eintragen, eine pro Zeile.

## Sprache und Musik in der Navigation

* **Customization → Hide AI** ist bei einer Neuinstallation aus. Nach einer Änderung Maps neu starten. Beim Patchen unter **Remove permissions** die Option **Remove microphone permission** ausgeschaltet lassen und in Android den Mikrofonzugriff für das gepatchte Maps erlauben. Google steuert weiterhin die Verfügbarkeit von Gemini in Maps. In den Aktionen des Kästchens öffnet **Sprachassistent des Handys** bei laufender Navigation den Android-Assistenten. Ob dieser den Routenverlauf kennt, hängt vom Assistenten ab.
* **YouTube Music** in Maps als Standard-Musik-App auswählen. Bei einer geänderten Paketkennung den tatsächlich installierten Player unter **Customization → Media apps in navigation** wählen. Falls der Player einen leeren Medienbrowser meldet, kann **Follow playing media** mit dem freiwilligen Android-Benachrichtigungszugriff die aktive Wiedergabe desselben Pakets übernehmen. Welche Titel, Aktionen und Inhalte Google Maps erhält, bestimmt der Player. Ein Player ohne zugänglichen Mediendienst kann nicht vollständig eingebunden werden.

## Blitzer.me im Hintergrund

Im geöffneten Kästchen steht direkt über **Einstellungen** ein Schalter für eine Fahrt ohne Ziel. Vor dem Sperren im Stand in der Benachrichtigung prüfen, ob der Dienst läuft, GPS verfügbar ist und Warnungen hörbar sind. Mit demselben Schalter oder mit **Beenden** in der Benachrichtigung endet die Fahrt.

Unter **Blitzer.de → Blitzer.me im Hintergrund** lassen sich Warnabstand, Ton und Vibration für die Fahrt sowie das automatische Verhalten bei gesperrtem Bildschirm einstellen. [Modi, Berechtigungen und Funktionsprüfung](docs/blitzer-hintergrund.md)

## Messradar

**Blitzer.de → Messradar** zeigt auf der Karte und in der Navigation kleine Punkte an Stellen, an denen zu ähnlichen Zeiten wiederholt mobile Blitzer gemeldet wurden. Gelb, Orange und Rot stehen für eine steigende Meldechance. Ein Tipp auf den Punkt zeigt den Verlauf. So bedeutet **10/60** zehn erkannte Einsatztage in den letzten 60 abgeschlossenen Tagen. Eine aktuelle Blitzermeldung in der Nähe hat Vorrang. Prognosen lösen keinen Alarm aus.

Ein zentraler Sammler wertet Meldungen für Deutschland aus, auch wenn Maps geschlossen ist. Ziel ist eine Sammlung pro Stunde. GitHub kann Läufe verzögern oder auslassen. Der Patch lädt die gemeinsame Prognose standardmäßig von GitHub. Unter **Messradar → Prognose jetzt aktualisieren** lässt sich der neueste Stand ohne erneutes Patchen abrufen. Die Prognose enthält getrennte Werte für den Veröffentlichungstag und den Folgetag. GitHub sieht die IP-Adresse. Der Download lässt sich abschalten. In der Lernphase können trotz vieler Meldungen noch alle Punkte fehlen. [Anzeige, Datenbasis und Grenzen der Prognose](docs/messradar.md)

## Was der Patch kann

| Funktion | Kurz erklärt |
|---|---|
| 📍 **Auf der Karte** | Mobile und feste Blitzer, Polizeikontrollen, Staus, Unfälle und Baustellen als Pins auf Maps' eigener Karte – standardmäßig direkt aus den Servern der Blitzer.de-App (feste Blitzer als Datenbank, mobile Blitzer und Gefahren alle zwei Minuten), optional von der Website. Tippe direkt auf das Symbol, um Tempo und Straße zu sehen. Bei kleinerem Zoom verkleinert sich die Trefferfläche der Maps-Pins. In der Navigation bleiben transparente Ränder der 2D- und 3D-Pins für Kartenaktionen frei. Sperrungen als rote Linie in beiden Quellen. |
| 📡 **Datenquelle** | Standard: Blitzer.de-App mit ihrem Schlüssel und ihren SQLite-Datenbanken. Die festen Blitzer kommen als Datenbank, mobile Blitzer und Gefahren alle 2 Minuten; Sperrungs-Linien und Verkehrsmeldungen aus der App-Karte. In den Einstellungen auf die Website umschaltbar; der standardmäßig aktive Website-Ersatz hält die Karte gefüllt, wenn die App-Quelle ausfällt. Die App-Datenbanken enthalten keine Melde-/Bestätigungszeiten: Der Patch sucht dieselbe Meldung auf der Blitzer.de-Karte (gleiche Nummer, sonst gleiche Art am selben Ort) und übernimmt Zeiten, Ort mit Stadt und Kommentare – beim Öffnen eines Pins und vorab für die nächsten Blitzer auf der Route. Bis dahin schätzt er die Zeiten selbst („ca.“: neu zwischen zwei Abfragen) oder zeigt „Gesehen seit“; ohne Zeit heißt die Verlässlichkeit ehrlich „unbekannt“. „Teilst.“ im Straßennamen der App wird als Blitzer-Anhänger erkannt. |
| 🚦 **Stau & Gefahren** | Stau mit Zeitverlust (z. B. „+12 Min.“) und Länge; Gefahren mit dem Namen aus der Blitzer.de-App, etwa **Pannenfahrzeug** statt „Hindernis“. |
| 💬 **Kommentare** | Zeigt die Kommentare zu einer Meldung und erlaubt, direkt aus Maps zu kommentieren – öffentlich bei Blitzer.de. Die Anzeige ist standardmäßig **an**. Das Schreiben erfordert eine eigene Aktion. |
| 🔔 **Warnungen** | Vor dem nächsten Blitzer oder der nächsten Gefahr: Kästchen mit Meter-Countdown, Ton, Ansage, Vibration, leuchtender Bildschirmrand und Vorschau. Abschnittskontrolle mit deinem Ø-Tempo und dem, was du noch fahren darfst. Auf Wunsch nur, wenn du zu schnell bist. |
| 🚧 **Baustellen in der Navigation** | Symbol, Entfernungsring und Meterangabe bleiben am Rand. Ein Tipp öffnet die Details und Aktionen. Bei zu wenig Platz weicht der Hinweis vorübergehend den Maps-Bedienelementen. Eine aktive Warnung vor einem mobilen Blitzer, Messanhänger oder einer Polizeikontrolle auf deiner Route hat Vorrang vor der Baustelle. |
| 🧭 **Einrichtung** | Beim ersten Start fragt ein kurzer Assistent das Wichtigste ab: Sprache, wovor gewarnt wird, Gefahren, wie gewarnt wird, Fahrmodus und Hintergrund. Jederzeit wieder startbar. |
| 🎚️ **Was wo erscheint** | Für jede Art einzeln: auf der Karte, still im Kästchen oder mit Warnung (Ton, Ansage, Blinken). Die drei Stufen passen sich gegenseitig an, nichts widerspricht sich. Standard: Blitzer und Polizei mit Warnung, Staus, Baustellen und Sperrungen nur im Kästchen. Das Kästchen kann wie Maps, dauerhaft hell/dunkel oder **nur während der Navigation dunkel** sein. |
| 🚗 **Fahrmodus** | Ohne Route trotzdem wie auf einer Route gewarnt: per Knopf oder automatisch ab 20 km/h (einstellbar, standardmäßig aus). Der Patch erkennt aus den Straßen von OpenStreetMap, wo du wahrscheinlich hinfährst (3–10 km voraus), zeigt den Weg als blaue Linie mit eingefärbten letzten Metern vor jedem Blitzer (Farbe und Meter wie bei der Route), die Karte folgt dir. Knopf auf der Karte und/oder im Kästchen. |
| ↔️ **Gegenrichtung** | Ab 20 km/h, mit und ohne Route: erkennt anhand der Straßen von OpenStreetMap deine Fahrbahn und warnt nicht vor Blitzern auf der Gegenfahrbahn (Autobahn, Straßen mit getrennten Fahrbahnen). Abschaltbar. |
| 🛣️ **Route** | Was auf der gewählten Route liegt, mit Stau-Verzögerung; Vergleich der Alternativrouten; Route vor Blitzern einfärben; Sperrungen per Knopf umfahren. |
| 🗂️ **Kästchen oben rechts** | Passt sich an Maps, Routenwahl, Navigation und Fahrmodus an. Der kleine Knopf zeigt Datenstatus, Stummschaltung und bevorstehende Meldungen. Bei Lücken erscheint kurz ein Hinweis. Ein grüner Haken setzt aktuelle Daten für die geprüfte Strecke voraus. |
| 🪟 **Detailfenster** | Pin, Liste und Waze öffnen dasselbe Fenster von unten, wie die Gedanken in der Claude-App: es kommt höchstens bis ¾ des Bildschirms, hochziehen holt es ganz nach oben, runterziehen (am Griff oder am Inhalt, wenn er oben ist) geht eine Stufe tiefer oder schließt es; Wischen zählt mit, Tippen über dem Fenster oder Zurück schließt es. Kommentare wie in der Blitzer.de-App: Anzahl neben der Überschrift, Monats-Trenner, Datum mit Jahr und „Melden“ (öffnet Blitzer.de an der Stelle). |
| 🔘 **Kästchen in Maps' Knopf-Spalte** | Das eingeklappte Symbol lässt unter der Ebenen-Taste Platz für den Kompass. Es berücksichtigt die Schaltflächen von Maps, auch die gemeinsam gezeichneten Steuerelemente, sofern die Maps-Version deren Positionen liefert. Eine von Hand gewählte Höhe bleibt erhalten, solange der Platz frei ist. Ist die Spalte voll, weicht das Symbol seitlich aus. Ist gar kein Platz, verschwindet es vorübergehend. **Positionen zurücksetzen** stellt die automatische Platzierung wieder her. |
| 📏 **Eine Warnzone pro Blitzer** | Drei Stufen, jede einmal: Vorschau → Warnung → letzte Meter. Mit der Warnung beginnt die eingefärbte (lila) Linie vor dem Blitzer und das Kamerasymbol tritt mit einer kleinen Feder und einem Lichtstreif aus dem Kästchen; „Automatisch“ warnt 25 s vorher beim Tempolimit des Blitzers, schneller früher. Die letzten Meter kommen nie vor der Warnung; „Zweite Warnung“ ist jetzt „Am Anfang der letzten Meter noch mal warnen“ (keine zweite Abstands-Einstellung mehr). |
| ✨ **Bewegung wie ColorOS 17** | Das Symbol tritt hervor, der Licht-Ring folgt der Annäherung. Beim Ziehen gibt die Form in Bewegungsrichtung nach. Die Karte öffnet und schließt fließend, auch beim Richtungswechsel. Das Tempo passt sich an die Fahrt an. Mit deaktivierten Systemanimationen wechselt die Anzeige direkt. |
| 📸 **Kamerasymbol** | Erzählt den Blitzer mit: bei einer neuen Warnung wird sein Ring von oben herum gezeichnet und das Symbol federt herein; in der Warnzone tritt es heraus wie im Entwurf – erst sichtbar über seine Größe hinaus (in der Stadt 1,23, auf der Autobahn bis 1,27), dann auf 1,16 –, steigt leicht aus dem Kästchen, wirft einen Schatten in seiner Farbe, und ein schmaler schräger Lichtstreif zieht darüber (wächst das Kästchen gerade aus dem Knopf, erst wenn es angekommen ist); ein Lichtpunkt läuft am Ende des sich schließenden Rings; zu Beginn der letzten Meter blitzt es einmal (nachts gedämpft), danach laufen Lichtringe von der Mitte über seine Scheibe nach außen; vorbeigefahren schließt sich der Ring, das Symbol wird zum Häkchen und „vorbei“ steht kurz da. Zu schnell schüttelt das Tempo den Kopf und seine Pille wird weich rot; ein neues Tempolimit dreht das Schild um; die Anzeige der Abschnittskontrolle gleitet. |
| 🧠 **Kästchen weicht klug aus** | Wird das Kästchen länger (Warnung, Erklärung zum Punkt), wächst es nach oben in den freien Platz – unter dem grünen Banner und dem, was daran hängt („Dann:“) – statt über Maps' Knöpfe oder in die Bildschirmmitte, Bild für Bild mit dem Aufklappen, und beim Kürzerwerden zurück. Eine Warnung schließt die Erklärung sofort; deren Sekunden zählen mit dem Punkt herunter. Am rechten Rand steht es so weit innen wie Maps' Knöpfe und reiht sich klein in ihre Spalte ein – beim Verschieben an den Rand rastet es nur waagerecht ein. Kommt nach einer Warnung nichts mehr („Danach frei“), klappt die untere Zeile samt Trennstrich weg und nur der Frische-Punkt rückt in die Warnzeile – das Kästchen wird eine Zeile kleiner. Bei einer Warnung wird es fast deckend; ohne GPS-Fix (Tunnel) zählen die Meter mit dem letzten Tempo kurz weiter; ab 60 km/h schließen Erklärung (7 s) und Aktionen (6 s) früher. |
| 📣 **Melden** | Auf der Karte gedrückt halten → „Hier melden“: Blitzer und Polizei an die Verkehrsredaktion von Blitzer.de (WhatsApp oder Telegram, wie auf [blitzer.de/melden](https://www.blitzer.de/melden/)) – oder mit dem dritten Knopf „Blitzer.de“ direkt über den Meldeweg der App, ohne eine andere App zu öffnen. Gefahren über denselben direkten Weg, die Blitzer.de-App oder Maps' Melden-Knopf in der Navigation. |
| 📳 **Bildschirm aus** | Vibrationswarnung vor Blitzern und Kontrollen, auch mit ausgeschaltetem Bildschirm. |
| 🔵 **Waze** | Die optionale Waze-Anbindung von Blitzer.de ist ausgeschaltet. Sie benötigt Waze mit bearinminds Patch „Share alerts with Maps“. |
| 💾 **Offline** | Feste Blitzer für die Umgebung oder ganz Deutschland aufs Handy speichern – aus der App-Datenbank, in wenigen Minuten. |
| 🌐 **Sprache** | Alles auf Deutsch (Standard), Englisch oder Französisch: Einstellungen, Kästchen, Warnungen und Sprachansage. |
| 🩺 **Diagnose** | Zeigt, was in deiner Maps-Version läuft, wie flüssig die Navigation war, und hat eine Aufnahme für die Fehlersuche. |

Alles lässt sich einzeln ein- und ausschalten. **Einstellungen:** in Maps unter „Customization“ → „Blitzer.de“, oder das Kästchen oben rechts antippen → „⚙️ Einstellungen“.

Der Patch hat keine feste Liste von Maps-Versionen. Was eine Version nicht hergibt, fällt einzeln weg; unter *Diagnose* steht, was aktiv ist.

## Daten

Blitzer und Gefahren kommen von [Blitzer.de](https://www.blitzer.de). Standardmäßig nimmt der Patch dieselben Daten wie die Blitzer.de-App: die festen Blitzer als SQLite-Datenbank von `data-ssl.atudo.net` und die mobilen Blitzer und Gefahren alle 2 Minuten um deinen Standort, mit dem Schlüssel der App. Gefahren, Sperrungs-Linien und Verkehrsmeldungen holt die App-Quelle aus der App-Karte (dieselbe Karten-API, mit App-Kennung) – dadurch stehen auch in der App-Quelle Zeitverlust, Länge, Meldezeiten und der genaue Gefahrenname wie „Pannenfahrzeug“. Der App-Schlüssel ist im Patch enthalten; die Blitzer.de-App muss nicht installiert sein. Unter **Einstellungen → Datenquelle → Aktive Quelle** siehst du die aktuell genutzte Quelle. Ein Tipp öffnet die Auswahl zwischen Blitzer.de-App und Website. Bei der Voreinstellung „Website als Ersatz“ wechselt der Patch bei einem Ausfall der App-Quelle vorübergehend zur Website. Deine Auswahl bleibt gespeichert. Kommentare kommen von derselben Blitzer.de-Karte und sind standardmäßig aktiv. Die Einstellung findest du unter *Einstellungen → Offline, Updates und Sprache → Kommentare*. Waze-Meldungen kommen aus der Waze-App auf dem Handy. Der Fahrmodus nutzt Straßendaten © [OpenStreetMap](https://www.openstreetmap.org/copyright)-Mitwirkende (ODbL) über Overpass; sie werden pro Gebiet einmal geladen und 30 Tage auf dem Handy gespeichert.

### Zuverlässigkeit der App-Quelle

Der kleine Punkt zeigt den Datenstand. Die Farbe des Kamerasymbols steht für die Art der Meldung. Türkis mit „Kameras hier“ zeigt den Abrufstand im Umkreis von etwa einem Kilometer um die Kartenmitte oder während der Fahrt um den Standort. Wenn Zusatzdaten oder andere Bereiche fehlen, bleibt die Route unbestätigt.

Bei unvollständigen Antworten bleiben gespeicherte Daten sichtbar. Der nächste Versuch für dasselbe Gebiet erfolgt frühestens nach einer Minute. Serverpausen bei HTTP 429 und 503 gelten auch bei aktiviertem Website-Ersatz. Unter *Diagnose → Ladevorgänge* sind Datenalter, Warteschlange und Anfragebudget zu sehen. [Technische Details, Tests und lokaler Paketbau](docs/blitzer-laden.md)

Die Symbole im Kästchen sind Googles [Material Symbols](https://github.com/google/material-design-icons) (Apache License 2.0, siehe [licenses/material-symbols-LICENSE.txt](licenses/material-symbols-LICENSE.txt)); `tools/gen_icons.py` schreibt sie nach `Icons.java`. Die Schrift Google Sans kommt aus Maps selbst und ist nicht im Patch enthalten.

## Entwicklung

Jeder Push baut den Patch, führt die Tests aus und patcht Maps automatisch mit bearinminds Patches. Routen, Navigation und Fahrmodus lassen sich nur am Handy prüfen.

> [!WARNING]
> In Deutschland dürfen Fahrer Blitzer-Warner während der Fahrt nicht benutzen (§ 23 Abs. 1c StVO).
