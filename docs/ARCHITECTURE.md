# WayWake — Projektstruktur & Architektur

Diese Übersicht beschreibt die aufgeräumte Ordner- und Paketstruktur von WayWake.

## Repository-Struktur

```text
WayWake/
├── .github/                    # Workflows, Templates, scripts/, CONTRIBUTING.md & SECURITY.md
├── app/
│   └── src/
│       ├── main/               # Gemeinsamer App-Code, Ressourcen & Assets
│       │   ├── assets/         # Komprimierter Ski-Katalog (global_ski_resorts.json.gz, ODbL)
│       │   ├── java/app/waywake/
│       │   │   ├── data/       # Persistenz & Netzwerk-Überwachung (AlarmRepository, NetworkMonitor)
│       │   │   │   ├── geo/    # Standort, Geocoding, Geo-Links & Offline-Kartenkacheln
│       │   │   │   ├── ski/    # Ski-Katalog, Cloud-Sync & Overpass-Abfrage
│       │   │   │   └── update/ # GitHub-Release-Update-Checker
│       │   │   ├── engine/     # Reine Kotlin-Logik (Alarm-/Lift-Auswertung, Höhen-Tracker)
│       │   │   ├── model/      # Datenmodelle (GeoAlarmModels, SkiModels)
│       │   │   ├── receiver/   # BroadcastReceiver (Boot, geplante Alarme, Aktionen)
│       │   │   ├── service/    # Foreground-GPS-Service, Audio-Engine, Widget & QS-Tile
│       │   │   └── ui/         # Jetpack-Compose-UI (Screens, Komponenten, Theme)
│       │   └── res/            # Layouts, Icons, Strings, Network-Security-Config
│       ├── standard/           # Flavor mit In-App-Updater (GitHub Releases)
│       ├── fdroid/             # Flavor ohne In-App-Updater (F-Droid / IzzyOnDroid)
│       └── test/               # Unit-Tests (spiegeln die Hauptpakete)
├── docs/
│   ├── ARCHITECTURE.md         # Diese Datei
│   ├── NOTICE                  # Drittanbieter-, ODbL- & Markenhinweise
│   ├── PRIVACY.md              # Datenschutzerklärung & optionale Drittanbieter
│   ├── assets/                 # Banner, Logo & Screenshots
│   └── config/                 # Vorlagen (keystore.properties.example, obtainium-config.json)
├── fastlane/metadata/android/  # Store-Metadaten für F-Droid / IzzyOnDroid (de-DE, en-US)
├── gradle/                     # Gradle-Wrapper
├── .gitignore
├── LICENSE                     # GNU AGPL-3.0-or-later (Quellcode)
├── README.md                   # Projektübersicht
└── WayWake-v4.2.0.apk          # Signierte Release-APK (auch unter GitHub Releases)
```

## Architekturprinzipien

```mermaid
flowchart LR
    UI["ui/ (Compose)"] --> Main["MainActivity / WayWakeApp"]
    Main --> Data["data/ (AlarmRepository, NetworkMonitor)"]
    Main --> Geo["data/geo/ (Nominatim, OfflineMap, GeoLinks)"]
    Main --> Ski["data/ski/ (Catalog, CloudSync, Overpass)"]
    Main --> Update["data/update/ (Flavor: standard / fdroid)"]
    Data --> Engine["engine/ (Pure Kotlin)"]
    Ski --> Engine
    Service["service/ (LocationAlarmService, Audio)"] --> Engine
```

- **Pure Kotlin in `engine/`**: Alle Alarm- und Lift-Bewertungen (`GeoAlarmEvaluator`, `SkiLiftEvaluator`, `AltitudeTracker`, `AlarmScheduleController`) sind Android-frei und direkt über JUnit testbar.
- **Klare Flavor-Trennung**: Nur `app/src/standard/` enthält die APK-Installation für den In-App-Updater; `app/src/fdroid/` stellt einen No-Op-Stub bereit, damit F-Droid-Builds ohne Self-Updater sauber durchlaufen.
- **Strikt getrenntes Recht**: Quellcode (`AGPL-3.0-or-later`) und gebündelter Ski-Katalog (`global_ski_resorts.json.gz`, `ODbL`) sind in `LICENSE` und `docs/NOTICE` sauber getrennt dokumentiert.
- **Release-APK**: Die signierte aktuelle APK (`WayWake-v4.2.0.apk`) liegt direkt im Repository-Root und zusätzlich inkl. SHA-256-Prüfsumme an den GitHub Releases (`android-ci.yml`).
