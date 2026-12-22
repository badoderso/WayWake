<p align="center">
  <img src="docs/assets/banner.png" alt="WayWake — GPS- & Ski-Gondel-Wecker" width="100%" />
</p>

<h1 align="center">WayWake</h1>

<p align="center">
  <strong>FOSS GPS-Wecker im modernen AMOLED-Einhand-Design — nie wieder deine Haltestelle oder Ski-Gondel verschlafen.</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Version-4.2.0-0381FE?style=for-the-badge" alt="Version 4.2.0" />
  <img src="https://img.shields.io/badge/Lizenz-GNU%20AGPLv3-E53935?style=for-the-badge" alt="GNU AGPLv3" />
  <img src="https://img.shields.io/badge/Pure-FOSS-0A4FD6?style=for-the-badge" alt="Pure FOSS" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin / Jetpack Compose" />
  <img src="https://img.shields.io/badge/No-Telemetry-34D399?style=for-the-badge" alt="Keine Telemetrie" />
</p>

---

## Highlights (v4.2.0)

- **100 % Offline-Fähigkeit** — Kartenkacheln, Koordinaten-Eingabe und Orts-Labels funktionieren jetzt komplett ohne Netzempfang: auf der Piste, im Tunnel oder im Funkloch. Details siehe Abschnitt *100 % Offline-Fähigkeit*.
- **Weltweiter Ski-Katalog** — **2.433+ Skigebiete auf allen Kontinenten** via OpenSkiMap Cloud (statt bisher 30+ Alpen-Gebiete): inklusive Lift-Statistiken pro Gebiet und **automatischem Offline-Cache** — einmal geladen funktioniert der Katalog ohne Netzempfang auf der Piste. Funitel, Funicular, Gondeln, Seil- und Kombibahnen zählen als geschlossene Kabinen.
- **Zero-Freeze-Editor mit Center-Pin** — 120-Hz-Slider: Beim Ziehen der Radien wird nur die aktive Karte neu gezeichnet, nie der ganze Screen. Butterweich auch auf 120-Hz-Displays.
- **Ski-Modus** — Weck-Alarm kurz bevor die Gondel oder der Lift die Bergstation erreicht: Barometer-Höhenmessung (`Sensor.TYPE_PRESSURE`) kombiniert mit GPS, sichere Bergfahrt-Erkennung (Downhill-Ablehnung, Hysterese, Cooldown).
- **Variable Vorwarn-Ringe** — Kombiniere beliebig viele Zonen um denselben Punkt (z. B. `1,2 km` sanfte Vibration als Vorwarnung + `400 m` lauter Weck-Alarm).

---

## 100 % Offline-Fähigkeit (neu in v4.2.0)

WayWake lässt dich jetzt **vollständig ohne Netzempfang** wecken und planen — kein Mobilfunk, kein WLAN, kein Problem:

- **Offline-Kartenkacheln** — Lade OpenStreetMap-Kacheln für ein beliebiges Gebiet vorab herunter (Zoom-Stufen `11–13`, mit harter Kachel-Obergrenze gegen Speicher-Flooding). Die Karten im Editor und in der Übersicht funktionieren danach ohne jede Verbindung; die Kachel-Mathematik (`OfflineTileMath`) ist pure Kotlin und vollständig unit-getestet.
- **Koordinaten-Eingabe ohne Geocoding** — Eingaben wie `47.1234, 11.5678`, `47.1234 11.5678`, `47,1234; 11,5678` (deutsche Dezimalnotation) oder `geo:47.1234,11.5678` werden direkt als Ziel erkannt — **ohne** eine einzige Nominatim-Anfrage. Ungültige Werte (z. B. `99.0, 11.0`) werden sicher abgelehnt.
- **Offline-Koordinaten-Label** — Gespeicherte Ziele zeigen ihr Koordinaten-Label auch dann korrekt an, wenn kein Reverse-Geocoding möglich ist.
- **Bewährt offline weiter nutzbar** — Ski-Katalog (automatischer Offline-Cache), Sprachansage (TTS), alle Alarme, Radien, Presets und der Fahrt-Simulator liefen schon bisher lokal und bleiben es.

Online-Dienste (Nominatim-Suche, OpenSkiMap-Cloud, In-App-Updates) sind ab v4.2.0 **optional**: WayWake degradiert fehlerfrei in den Offline-Modus, statt zu scheitern.

---

## Installation & Updates

| Quelle | Verfügbar | Flavor | Updates | Anmerkung |
| :---: | :---: | :---: | :---: | :---: |
| **GitHub Releases** (empfohlen) | Ja | `standard` | In-App-Updater + manueller Download | Signierte APK + SHA-256-Datei bei jedem Release |
| **Obtainium** | Ja | `standard` | automatisch, 1-Klick-Update | Via `config/obtainium-config.json` importierbar |
| **F-Droid** | Ja | `fdroid` | über den Store | In-App-Updater deaktiviert, Fastlane-Metadaten in `de-DE` & `en-US` |
| **IzzyOnDroid** | Ja | `fdroid` | über den Store | Gleiches Repo wie F-Droid, schnellere Update-Zyklen |
| **Google Play Store** | Nein | — | — | Bewusst nicht veröffentlicht: WayWake kommt ohne Google Play Services aus; ein Play-Developer-Konto widerspräche dem anonymen FOSS-Ansatz |
| **Samsung Galaxy Store** | Nein | — | — | Erfordert ein verifiziertes **Corporate-Commercial-Seller-Konto inkl. D-U-N-S-Nummer** — für private bzw. anonyme Entwickler nicht praktikabel |

**GitHub Release (einfachste Installation):** [Neuestes Release herunterladen](../../releases/latest) — `WayWake-v4.2.0.apk` auf dem Smartphone (Android 8.0+) antippen, *Installieren* wählen (beim ersten Mal ggf. *„Unbekannte Quellen“* erlauben) und im Einrichtungs-Assistenten Standort (*Immer zulassen*), Vollbild-Alarm und Akku (*Nicht eingeschränkt*) freigeben.

**In-App-Updater (Flavor `standard`):** Die App prüft auf Wunsch selbst auf neue GitHub-Releases, lädt die APK über HTTPS und verifiziert den **SHA-256-Hash** vor der Installation. Nur der `standard`-Flavor enthält diesen Updater.

**Obtainium:** Importiere [`config/obtainium-config.json`](config/obtainium-config.json) in Obtainium (*Settings → Import/Export → Import from file*). Obtainium prüft dann automatisch auf neue Releases und bietet 1-Klick-Updates.

**F-Droid / IzzyOnDroid (Flavor `fdroid`):** Der `fdroid`-Flavor ist für die Veröffentlichung in F-Droid-kompatiblen Repositories vorbereitet (Fastlane-Metadaten unter `fastlane/metadata/android/`, In-App-Updater deaktiviert — Updates kommen ausschließlich über den Store). Die Metadaten liegen in `de-DE` und `en-US` vor.

---

## Features

- **100 % FOSS (ohne Google Play Services)** — Nutzt ausschließlich die Android-System-API (`LocationManager`), OpenStreetMap (`osmdroid`) und Nominatim.
- **100 % Offline-Fähigkeit** — Offline-Kartenkacheln (Zoom `11–13`), Koordinaten-Eingabe ohne Geocoding (`47.1234, 11.5678`, `47,1234; 11,5678`, `geo:…`) und Koordinaten-Labels ohne Reverse-Geocoding, siehe Abschnitt *100 % Offline-Fähigkeit*.
- **Variable konzentrische Radien (`50 m – 15.000 m`)** — Kombiniere beliebig viele Zonen um denselben Punkt (Vorwarn-Ringe, siehe Highlights).
- **Ski-Modus mit Barometer & weltweitem Ski-Katalog** — Bergfahrt-Erkennung für **2.433+ Skigebiete weltweit** via OpenSkiMap Cloud inkl. automatischem Offline-Cache und Lift-Statistiken pro Gebiet, siehe Highlights.
- **Presets, Favoriten & Profil-Gruppen** — Pinne tägliche Ziele nach oben und schalte ganze Gruppen wie *Hinfahrt* oder *Rückfahrt* mit einem Tipp um.
- **Wiederholung & Ort + Zeit** — Einmalig, immer wiederholend (mit Hysterese & Cooldown), wochentagsbezogen (`Mo–So`), `Ort + Zeitfenster` (auch über Mitternacht) oder `Ort + Uhrzeit`.
- **Betreten *oder* Verlassen** — Löst wahlweise beim Ankommen oder beim Verlassen eines Bereichs aus.
- **Tunnel- & GPS-Signalverlust-Schutz** — Dead-Reckoning-Warnung, wenn GPS kurz vor dem Ziel (z. B. im Tunnel oder Bus) abreißt.
- **Sicherheits-Timer (Fallback)** — Optionaler Timer (`15–60 Min`), der sicher weckt, selbst wenn GPS gar keinen Fix bekommt.
- **Google Maps / `geo:` / OSM teilen** — Teile Orte oder Links direkt an WayWake; der Editor springt sofort an die Position.
- **Offline-Sprachansage (TTS Deutsch) & Lautstärke-Anhebung** — Liest optional den Haltestellen-Namen vor und hebt `STREAM_ALARM` beim Wecken sauber an (stellt danach automatisch wieder zurück).
- **Modernes AMOLED-Einhand-Design** — AMOLED-Dunkel (`#000000`), Pearl-Hell (`#F2F2F5`), **AMOLED-Dunkle Kartenkacheln**, `26dp` Squircle-Cards, Sticky Bottom Action Bar und Progressive Disclosure.
- **Geführter Einrichtungs-Assistent, Smart Auto-Arm-on-Exit & Undo-Löschen** — Keine vergessenen Berechtigungen, kein sofortiger Fehlalarm an der Haltestelle, Löschen mit *„Rückgängig“*.
- **Eingebauter Busfahrt-Simulator (`⋮ → Fahrt simulieren`)** — Testet jedes Preset in ~12 Sekunden inkl. Live-ETA, Vorwarnung und Vollbild-Weck-Alarm.
- **Diskretes Kopfhörer-Routing & Lautstärketaste = Schlummern** — Klingelt bei verbundenen Kopfhörern diskret über `USAGE_MEDIA` (sonst Lautsprecher-Fallback über `USAGE_ALARM`), plus `+1 / +2 / +5 Min` Schlummern.
- **Home-Screen-Widget (`4×1`), Quick-Settings-Kachel, Verlauf & JSON-Backup** — Alles lokal steuer- und sicherbar.

---

## Screenshots (Android 15)

| Setup-Assistent | Presets (Smart Auto-Arm) | Editor (AMOLED / Hell) |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/setup.png" width="240" alt="Setup-Assistent" /> | <img src="docs/assets/screenshots/home.png" width="240" alt="Home" /> | <img src="docs/assets/screenshots/editor.png" width="240" alt="Editor" /> |

| Übersichtskarte | Vollbild-Weck-Alarm | Einstellungen (Hell) |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/map.png" width="240" alt="Karte" /> | <img src="docs/assets/screenshots/alarm.png" width="240" alt="Alarm" /> | <img src="docs/assets/screenshots/settings.png" width="240" alt="Einstellungen" /> |

---

## Sicherheit & Datenschutz-Garantie

Weitere Details siehe [`SECURITY.md`](SECURITY.md) und [`PRIVACY.md`](PRIVACY.md).

- **Kein Account, keine Telemetrie, kein eigener Server.** Alle Presets, Verläufe, Ski-Daten und Einstellungen verbleiben lokal auf dem Gerät. Optionale Online-Funktionen (Kartenkacheln via `tile.openstreetmap.org`, Ortssuche/Reverse-Geocoding via `nominatim.openstreetmap.org`, Ski-Lifte via Overpass, Ski-Katalog via OpenSkiMap, In-App-Updater via GitHub) verbinden sich direkt per HTTPS mit den jeweiligen Drittanbietern — Details siehe [`PRIVACY.md`](PRIVACY.md).
- **`android:allowBackup="false"`** — Sensible Wohnort-, Pendel- und Ski-GPS-Daten werden nicht per Cloud- oder ADB-Backup exportiert.
- **Strikter HTTPS-Zwang** — `network_security_config.xml` mit `cleartextTrafficPermitted="false"` und ausschließlichem Vertrauen in System-Stammzertifikate.
- **Input- & URI-Sanitizing (`InputSanitizer`)** — Strikte Grenzen für Koordinaten, Radien, Stringlängen, Klingelton-URIs, HTTP-Antworten (`256 KB`) und JSON-Imports (`512 KB`).
- **Update-Integrität** — Der In-App-Updater lädt nur von vertrauten Release-Hosts und prüft den SHA-256-Hash jeder APK vor der Installation.
- **Automatisierter Privacy & License Guard in CI** — Prüft bei jedem Push/PR auf fehlende Lizenz, versehentliche Secrets/PII und ein anonymes APK-Signaturzertifikat.

---

## Projektstruktur

Eine vollständige Übersicht über Ordner, Pakete und Architektur findest du in [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

```text
app/src/main/java/app/waywake/
├── data/          # Persistenz & Netzwerk-Überwachung
│   ├── geo/       # Standort, Nominatim, Geo-Links & Offline-Karten
│   ├── ski/       # Ski-Katalog, Cloud-Sync & Overpass-Abfrage
│   └── update/    # In-App-Updater (nur Flavor standard)
├── engine/        # Reine Kotlin-Logik (Alarm-, Lift- & Höhenauswertung)
├── model/         # Datenmodelle
├── receiver/      # BroadcastReceiver
├── service/       # GPS-Service, Audio-Engine, Widget & QS-Tile
└── ui/            # Jetpack-Compose-Screens, Komponenten & Theme
config/            # obtainium-config.json & keystore.properties.example
docs/              # ARCHITECTURE.md & Assets (Banner, Logo, Screenshots)
fastlane/          # F-Droid / IzzyOnDroid Store-Metadaten (de-DE, en-US)
scripts/           # build_global_ski_index.py
```

---

## Lokal bauen & signieren

```bash
# Optional: eigene Release-Signatur konfigurieren (steht in .gitignore!)
cp config/keystore.properties.example keystore.properties

# Unit-Tests & Lint (Standard-Flavor)
./gradlew testStandardDebugUnitTest lintStandardDebug --no-daemon

# Signierte Release-APK (Standard-Flavor, mit In-App-Updater)
./gradlew assembleStandardRelease --no-daemon

# F-Droid-Flavor (ohne In-App-Updater)
./gradlew assembleFdroidRelease --no-daemon
```

Alternativ können die Signaturwerte über die Umgebungsvariablen `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` und `KEY_PASSWORD` übergeben werden. Die CI (`.github/workflows/android-ci.yml`) baut bei Tags (`v*`) automatisch die signierte `standard`-Release-APK inklusive SHA-256-Datei und hängt beide an das GitHub Release.

---

## Lizenz, Kartendaten & Hinweise

- **Quellcode:** **[GNU Affero General Public License v3.0 or later](LICENSE)** (starkes Copyleft).
  - Du darfst WayWake frei nutzen, untersuchen, verändern und weitergeben.
  - **Jede Weiterentwicklung, jeder Fork und jede abgeleitete Version** — einschließlich Modifikationen, die über ein Netzwerk oder als Dienst bereitgestellt werden — **muss ebenfalls öffentlich unter der GNU AGPL-3.0-or-later bereitgestellt werden.**
  - Lizenz- und Urheberrechtshinweise müssen erhalten bleiben.
- **Kartendaten & Ski-Katalog:** © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) / OpenSkiMap, lizenziert unter der **Open Database License (ODbL)** (getrennt vom App-Quellcode). Details siehe [`NOTICE`](NOTICE).
- **Markenhinweis:** WayWake ist ein unabhängiges Open-Source-Projekt und steht in keiner Verbindung zu Samsung Electronics oder Google LLC. Produktnamen dienen ausschließlich beschreibenden Zwecken (z. B. Akku-Optimierungshinweise).
