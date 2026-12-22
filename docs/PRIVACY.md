# Datenschutzerklärung (Privacy Policy) — WayWake

Stand: Dezember 2026

WayWake ist eine **quelloffene Android-App ohne Account, ohne Telemetrie, ohne Werbung und ohne eigenen Backend-Server**. Alle Weck-Presets, Radien, Verläufe, Ski-Einstellungen und lokal heruntergeladenen Kartenkacheln bleiben ausschließlich auf deinem Gerät.

## 1. Lokale Speicherung auf dem Gerät
- **Presets, Verläufe & Einstellungen** werden lokal im privaten App-Speicher abgelegt.
- **Such- & Adress-Cache (`nominatim_cache.properties`)**: Bereits gesuchte Orte und aufgelöste Ortsnamen werden lokal gespeichert, damit sie offline erneut verfügbar sind.
- **Kein Cloud-/ADB-Backup**: `android:allowBackup="false"` verhindert den automatischen Export deiner Standort- und Pendeldaten.
- **Keine Tracker**: Es sind keine Google Play Services, keine Analyse-SDKs und keine Crash-Reporter eingebunden.

## 2. Berechtigungen
- **Standort & Hintergrund-Standort (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`)**: Nur zur lokalen Auswertung deiner eingestellten Weck-Radien auf dem Gerät.
- **Internet (`INTERNET`, `ACCESS_NETWORK_STATE`)**: Ausschließlich für die unten genannten optionalen Online-Funktionen (alle Verbindungen nutzen strikt HTTPS).

## 3. Optionale Verbindungen zu Drittanbietern
Wenn du Online-Funktionen aktiv nutzt, verbindet sich dein Gerät **direkt** mit dem jeweiligen Dienst. Dabei erhält dieser Dienst technisch bedingt deine **IP-Adresse** und den App-`User-Agent`:

| Dienst / Host | Zweck | Zusätzlich übermittelte Daten |
| :--- | :--- | :--- |
| **OpenStreetMap Tile Server** (`tile.openstreetmap.org`) | Anzeige von Kartenkacheln & optionaler Offline-Download | Angeforderter Kartenausschnitt (Kachel-Koordinaten & Zoom) |
| **Nominatim** (`nominatim.openstreetmap.org`) | Ortssuche & Reverse-Geocoding | Eingegebener Suchbegriff bzw. **Koordinaten (`lat`/`lon`)** des gewählten Kartenpunkts |
| **Overpass API** (`overpass-api.de`, `overpass.kumi.systems`) | Lifte eines ausgewählten Skigebiets laden | Bounding-Box (`south, west, north, east`) des gewählten Skigebiets |
| **OpenSkiMap** (`tiles.openskimap.org`) | Optionales Aktualisieren des weltweiten Skigebiets-Katalogs | Keine Standort- oder Nutzerdaten |
| **GitHub API / Releases** (`api.github.com`, `github.com`) | Optionaler In-App-Updater (nur Flavor `standard`; im `fdroid`-Flavor deaktiviert) | Keine Standort- oder Nutzerdaten |

Bei **reiner Offline-Nutzung** (gespeicherte Presets, Koordinaten-Eingabe, Offline-Karten, vorinstallierter Ski-Katalog, TTS) werden **keine** Daten an diese Dienste gesendet.

## 4. Daten löschen
Du kannst alle lokal gespeicherten Daten jederzeit in den Android-Systemeinstellungen über *Apps → WayWake → Speicher → Daten löschen* oder durch Deinstallation der App vollständig entfernen.

## 5. Kontakt & Quellcode
Quellcode und Issue-Tracker: https://github.com/badoderso/WayWake  
Sicherheitslücken: siehe [`.github/SECURITY.md`](../.github/SECURITY.md).
