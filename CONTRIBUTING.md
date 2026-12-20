# Mitwirken an WayWake

Vielen Dank für dein Interesse an **WayWake** (v4.0.0)!

## Lizenz (GNU AGPL-3.0-or-later)

WayWake steht unter der **GNU Affero General Public License v3.0 or later** (siehe [`LICENSE`](LICENSE)).
Mit dem Einreichen eines Beitrags erklärst du dich einverstanden, dass dein Beitrag ebenfalls unter **AGPL-3.0-or-later** veröffentlicht wird.
Alle neuen `.kt`-Dateien beginnen mit:

```kotlin
// SPDX-License-Identifier: AGPL-3.0-or-later
```

## Datenschutz & Anonymität

Die CI prüft bei jedem Pull Request automatisch den **Privacy, Secret & License Guard**:

- **Keine** persönlichen Namen, E-Mail-Adressen, privaten Systempfade oder lokalen IP-Adressen committen.
- **Keine** Keystores (`*.jks`, `*.keystore`), `keystore.properties`, `local.properties` oder Passwörter committen.
- Empfohlene anonyme Git-Identität für Commits:
  ```bash
  git config user.name "WayWake Contributors"
  git config user.email "noreply@waywake.local"
  ```

## Lokal prüfen

```bash
./gradlew testStandardDebugUnitTest lintStandardDebug --no-daemon
```

Vor dem Pushen bitte außerdem sicherstellen, dass beide Flavors bauen:

```bash
./gradlew assembleStandardDebug assembleFdroidDebug --no-daemon
```
