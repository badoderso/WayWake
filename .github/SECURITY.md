# Sicherheitsrichtlinie (Security Policy)

## Sicherheitskonzept

WayWake ist konsequent **datenschutzfreundlich, ohne Account und ohne eigenen Server** aufgebaut:

- **Keine Telemetrie, kein Account, kein Tracking** — alle Presets, Verläufe, Ski-Daten und Einstellungen verbleiben lokal im privaten App-Speicher. Optionale Drittanbieter-Verbindungen (OpenStreetMap, Nominatim, Overpass, OpenSkiMap, GitHub-Updater) sind in [`docs/PRIVACY.md`](../docs/PRIVACY.md) dokumentiert.
- **`android:allowBackup="false"`** — sensible Standort-/Pendel-Daten werden nicht per Cloud- oder ADB-Backup exportiert.
- **Strikter HTTPS-Zwang** — `network_security_config.xml` blockiert unverschlüsseltes HTTP (`cleartextTrafficPermitted="false"`) und vertraut ausschließlich System-Stammzertifikaten.
- **Input- & URI-Sanitizing (`InputSanitizer`)** — strikte Validierung von Koordinaten, Radien (`50–15.000 m`), Stringlängen, Klingelton-URIs (nur `content://media/` & `content://settings/`) sowie Größenlimits bei HTTP-Antworten (`256 KB`) und JSON-Imports (`512 KB`).
- **Update-Integrität** — der In-App-Updater (Flavor `standard`) akzeptiert ausschließlich HTTPS-Verbindungen zu vertrauten Release-Hosts und verifiziert den SHA-256-Hash jeder heruntergeladenen APK vor der Installation.
- **100 % FOSS** — keine proprietären Google Play Services im App-Code; Standortbestimmung nutzt ausschließlich die Android-System-API (`LocationManager`). Auch die Barometer-Auswertung im Ski-Modus erfolgt vollständig offline auf dem Gerät.

## Sicherheitslücken melden

Bitte melde Sicherheitslücken **nicht** über öffentliche Issues, sondern privat über die Funktion **„Report a vulnerability“** (GitHub Security Advisories) im Repository-Tab **Security**.

Bitte gib nach Möglichkeit an:
1. App-Version & Android-Version
2. Schritte zur Reproduktion
3. Mögliche Auswirkungen & ggf. Vorschlag zur Behebung
