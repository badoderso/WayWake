// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.waywake.BuildConfig
import app.waywake.model.AppSettings
import app.waywake.model.AppThemeMode
import app.waywake.model.GpsPowerMode
import app.waywake.model.TriggerHistoryEntry
import app.waywake.model.formatDistance
import app.waywake.ui.components.PermissionStatus
import app.waywake.ui.theme.GeoColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: AppSettings,
    permissionStatus: PermissionStatus,
    history: List<TriggerHistoryEntry>,
    onUpdateSettings: (AppSettings) -> Unit,
    onRequestLocation: () -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenFullScreenSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onTestAlarm: () -> Unit,
    onResetAllStates: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onClearHistory: () -> Unit,
    onOpenSetupWizard: () -> Unit,
    updateStatusText: String? = null,
    isCheckingUpdate: Boolean = false,
    updateRepoSlug: String = "",
    onUpdateRepoSlugChange: (String) -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
    availableUpdateVersion: String? = null,
    onInstallUpdate: () -> Unit = {},
    inAppUpdaterSupported: Boolean = true,
    offlineCacheBytes: Long = 0L,
    isDownloadingOfflineMaps: Boolean = false,
    offlineDownloadProgress: String? = null,
    onDownloadAllOfflineMaps: () -> Unit = {},
    onClearOfflineMaps: () -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(GeoColors.Background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Einstellungen",
                    style = MaterialTheme.typography.headlineLarge,
                    color = GeoColors.TextPrimary
                )
                Text(
                    text = "GPS-Genauigkeit, Akku & Zuverlässigkeit",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary
                )
            }
        }

        // Design / Theme
        item {
            SettingsCard(title = "Design") {
                Text(
                    text = "Darstellung der App – AMOLED-Dunkel oder helles Pearl-Design.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onUpdateSettings(settings.copy(themeMode = mode)) },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GeoColors.CyanDim,
                                selectedLabelColor = GeoColors.Cyan
                            )
                        )
                    }
                }
                SettingsToggleRow(
                    title = "Dunkle Kartenkacheln (AMOLED)",
                    subtitle = "Dunkle Map-Tiles im Dunkel-Modus – schont Akku und Augen",
                    checked = settings.darkMapTiles,
                    onCheckedChange = { onUpdateSettings(settings.copy(darkMapTiles = it)) }
                )
            }
        }

        // App updates & distribution
        item {
            SettingsCard(title = "App-Updates & Verteilung") {
                Text(
                    text = "Aktuelle Version: WayWake v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.titleSmall,
                    color = GeoColors.TextPrimary
                )
                OutlinedTextField(
                    value = updateRepoSlug,
                    onValueChange = onUpdateRepoSlugChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("GitHub-Repository (optional)") },
                    placeholder = { Text("owner/repo") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    enabled = !isCheckingUpdate
                )
                Text(
                    text = "Optional für eigene Releases oder Obtainium: owner/repo eintragen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary
                )
                Button(
                    onClick = onCheckForUpdates,
                    enabled = !isCheckingUpdate,
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GeoColors.Cyan,
                        contentColor = GeoColors.OnPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    if (isCheckingUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = GeoColors.OnPrimary
                        )
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("Nach Updates suchen", fontWeight = FontWeight.Bold)
                }
                if (!updateStatusText.isNullOrBlank()) {
                    Text(
                        text = updateStatusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = GeoColors.TextSecondary
                    )
                }
                if (availableUpdateVersion != null && inAppUpdaterSupported) {
                    Button(
                        onClick = onInstallUpdate,
                        shape = RoundedCornerShape(percent = 50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GeoColors.Cyan,
                            contentColor = GeoColors.OnPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Icon(
                            Icons.Default.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "v$availableUpdateVersion installieren",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (availableUpdateVersion != null && !inAppUpdaterSupported) {
                    Text(
                        text = "Update v$availableUpdateVersion über F-Droid / IzzyOnDroid installieren.",
                        style = MaterialTheme.typography.bodySmall,
                        color = GeoColors.TextSecondary
                    )
                }
                HorizontalDivider(color = GeoColors.Outline.copy(alpha = 0.5f))
                Text(
                    text = "Tipp: F-Droid, IzzyOnDroid oder Obtainium sorgen für automatische Updates ohne wiederholte „Unbekannte Quelle“-Warnungen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary
                )
                if (!inAppUpdaterSupported) {
                    Text(
                        text = "Diese Variante unterstützt keine direkte Installation aus der App.",
                        style = MaterialTheme.typography.bodySmall,
                        color = GeoColors.TextMuted
                    )
                }
            }
        }

        // GPS Power Mode
        item {
            SettingsCard(title = "GPS-Modus") {
                GpsPowerMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onUpdateSettings(settings.copy(gpsPowerMode = mode)) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.gpsPowerMode == mode,
                            onClick = { onUpdateSettings(settings.copy(gpsPowerMode = mode)) },
                            colors = RadioButtonDefaults.colors(selectedColor = GeoColors.Cyan)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = GeoColors.TextPrimary
                            )
                            Text(
                                text = mode.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = GeoColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Snooze duration
        item {
            SettingsCard(title = "Standard-Schlummerzeit") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 5, 10).forEach { min ->
                        FilterChip(
                            selected = settings.defaultSnoozeMinutes == min,
                            onClick = { onUpdateSettings(settings.copy(defaultSnoozeMinutes = min)) },
                            label = { Text("$min Min") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GeoColors.CyanDim,
                                selectedLabelColor = GeoColors.Cyan
                            )
                        )
                    }
                }
            }
        }

        // Alarm behavior
        item {
            SettingsCard(title = "Alarm-Verhalten") {
                SettingsToggleRow(
                    title = "Tunnel- & GPS-Ausfall-Schutz",
                    subtitle = "Warnt, wenn das GPS-Signal länger ausfällt (z. B. im Tunnel)",
                    checked = settings.signalLossAlertEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(signalLossAlertEnabled = it)) }
                )
                SettingsToggleRow(
                    title = "Lautstärketaste = Schlummern",
                    subtitle = "Lauter/Leiser schlummert den Alarm um die Standard-Schlummerzeit",
                    checked = settings.volumeButtonSnooze,
                    onCheckedChange = { onUpdateSettings(settings.copy(volumeButtonSnooze = it)) }
                )

                HorizontalDivider(color = GeoColors.Outline.copy(alpha = 0.5f))

                Text(
                    text = "Weck-Lautstärke automatisch anheben",
                    style = MaterialTheme.typography.titleSmall,
                    color = GeoColors.TextSecondary
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf<Pair<Int?, String>>(null to "Aus", 70 to "70 %", 85 to "85 %", 100 to "100 %").forEach { (percent, label) ->
                        FilterChip(
                            selected = settings.overrideAlarmVolumePercent == percent,
                            onClick = { onUpdateSettings(settings.copy(overrideAlarmVolumePercent = percent)) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GeoColors.CyanDim,
                                selectedLabelColor = GeoColors.Cyan
                            )
                        )
                    }
                }
                Text(
                    text = "Setzt die Weck-Lautstärke auf den gewählten Prozentwert – unabhängig von der aktuellen Medien-Lautstärke.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary
                )
            }
        }

        // Permission checklist
        item {
            SettingsCard(title = "System-Berechtigungen") {
                PermissionRow(
                    title = "Standort (Genau)",
                    subtitle = "Notwendig für Radius-Erkennung",
                    granted = permissionStatus.fineLocation,
                    onClick = onRequestLocation
                )
                PermissionRow(
                    title = "Hintergrund-Standort (Immer zulassen)",
                    subtitle = "Wichtig, wenn das Handy gesperrt ist",
                    granted = permissionStatus.backgroundLocation,
                    onClick = onRequestBackgroundLocation
                )
                PermissionRow(
                    title = "Benachrichtigungen",
                    subtitle = "Für aktive Statusleiste & Vorwarnungen",
                    granted = permissionStatus.notifications,
                    onClick = onRequestNotifications
                )
                PermissionRow(
                    title = "Vollbild-Alarm über Sperrbildschirm",
                    subtitle = "Öffnet den Weck-Bildschirm automatisch",
                    granted = permissionStatus.fullScreenIntent,
                    onClick = onOpenFullScreenSettings
                )
                PermissionRow(
                    title = "Exakte Zeitpläne",
                    subtitle = "Pünktlicher Start bei Ort + Uhrzeit",
                    granted = permissionStatus.exactAlarms,
                    onClick = onOpenExactAlarmSettings
                )
                PermissionRow(
                    title = "Akku-Optimierung deaktivieren",
                    subtitle = "Verhindert, dass Android GPS im Schlaf stoppt",
                    granted = permissionStatus.batteryUnrestricted,
                    onClick = onOpenBatterySettings
                )

                HorizontalDivider(color = GeoColors.Outline.copy(alpha = 0.5f))

                Button(
                    onClick = onOpenSetupWizard,
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GeoColors.Cyan,
                        contentColor = GeoColors.OnPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Icon(Icons.Default.Settings, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Einrichtungs-Assistent öffnen", fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "Galaxy-Tipp: Einstellungen → Apps → WayWake → Akku → „Nicht eingeschränkt“ auswählen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary
                )
            }
        }

        // Backup & Restore
        item {
            SettingsCard(title = "Backup & Wiederherstellung") {
                Text(
                    text = "Presets als JSON-Datei sichern oder wieder einspielen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary
                )
                Button(
                    onClick = onExportBackup,
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GeoColors.Cyan,
                        contentColor = GeoColors.OnPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.CloudUpload, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Presets exportieren (JSON)", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onImportBackup,
                    shape = RoundedCornerShape(percent = 50),
                    border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.CloudDownload, null, tint = GeoColors.Cyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Presets importieren (JSON)", color = GeoColors.Cyan)
                }
            }
        }

        // Offline maps & storage
        item {
            SettingsCard(title = "Offline-Karten & Speicher") {
                Text(
                    text = "Gespeicherte Kartendaten: ${formatCacheSize(offlineCacheBytes)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = GeoColors.TextPrimary
                )
                Button(
                    onClick = onDownloadAllOfflineMaps,
                    enabled = !isDownloadingOfflineMaps,
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GeoColors.Cyan,
                        contentColor = GeoColors.OnPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isDownloadingOfflineMaps) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = GeoColors.OnPrimary
                        )
                    } else {
                        Icon(
                            Icons.Default.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("Alarme & Skigebiet offline speichern", fontWeight = FontWeight.Bold)
                }
                if (offlineDownloadProgress != null) {
                    Text(
                        text = offlineDownloadProgress,
                        style = MaterialTheme.typography.bodySmall,
                        color = GeoColors.TextSecondary
                    )
                }
                OutlinedButton(
                    onClick = onClearOfflineMaps,
                    enabled = !isDownloadingOfflineMaps && offlineCacheBytes > 0L,
                    shape = RoundedCornerShape(percent = 50),
                    border = BorderStroke(1.dp, GeoColors.Coral.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.DeleteSweep, null, tint = GeoColors.Coral, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Kartencache leeren", color = GeoColors.Coral)
                }
                Text(
                    text = "Karten bleiben dauerhaft im App-Speicher und werden von Android nicht gelöscht.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary
                )
            }
        }

        // Alarm history
        item {
            SettingsCard(title = "Alarm-Verlauf") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            tint = GeoColors.Cyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Letzte Auslösungen",
                            style = MaterialTheme.typography.titleSmall,
                            color = GeoColors.TextPrimary
                        )
                    }
                    Text(
                        text = "Max. 10 Einträge",
                        style = MaterialTheme.typography.bodySmall,
                        color = GeoColors.TextMuted
                    )
                }

                if (history.isEmpty()) {
                    Text(
                        text = "Noch keine Alarme ausgelöst.",
                        style = MaterialTheme.typography.bodySmall,
                        color = GeoColors.TextMuted,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    val formatter = DateTimeFormatter.ofPattern("dd.MM. HH:mm")
                    history.take(10).forEachIndexed { index, entry ->
                        if (index > 0) {
                            HorizontalDivider(color = GeoColors.Outline.copy(alpha = 0.4f))
                        }
                        HistoryEntryRow(
                            entry = entry,
                            timeText = Instant.ofEpochMilli(entry.timestampEpochMs)
                                .atZone(ZoneId.systemDefault())
                                .format(formatter)
                        )
                    }
                }

                OutlinedButton(
                    onClick = onClearHistory,
                    shape = RoundedCornerShape(percent = 50),
                    border = BorderStroke(1.dp, GeoColors.Coral.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = history.isNotEmpty()
                ) {
                    Icon(Icons.Default.DeleteSweep, null, tint = GeoColors.Coral, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Verlauf leeren", color = GeoColors.Coral)
                }
            }
        }

        // Maintenance & Test
        item {
            SettingsCard(title = "Wartung & Test") {
                Button(
                    onClick = onTestAlarm,
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GeoColors.Amber,
                        contentColor = GeoColors.OnPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.NotificationsActive, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Test-Alarm (Ton + Vibration) starten", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onResetAllStates,
                    shape = RoundedCornerShape(percent = 50),
                    border = BorderStroke(1.dp, GeoColors.Outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Refresh, null, tint = GeoColors.Cyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Alle Zonen neu scharfschalten", color = GeoColors.Cyan)
                }
            }
        }

        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.BatteryChargingFull,
                        contentDescription = null,
                        tint = GeoColors.TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "WayWake v${BuildConfig.VERSION_NAME} • GNU AGPLv3 • Ohne Telemetrie",
                        style = MaterialTheme.typography.bodySmall,
                        color = GeoColors.TextMuted
                    )
                }
                Text(
                    text = "Kartendaten & Ski-Katalog: © OpenStreetMap contributors / OpenSkiMap (ODbL)",
                    style = MaterialTheme.typography.labelSmall,
                    color = GeoColors.TextMuted
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = GeoColors.Surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = GeoColors.TextPrimary
            )
            content()
        }
    }
}

@Composable
private fun HistoryEntryRow(
    entry: TriggerHistoryEntry,
    timeText: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.presetName.ifBlank { "Alarm" },
                    style = MaterialTheme.typography.titleSmall,
                    color = GeoColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (entry.isSimulated) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = GeoColors.AmberDim,
                        border = BorderStroke(1.dp, GeoColors.Amber.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "Simulation",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = GeoColors.Amber,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = "${entry.zoneLabel} • ${formatDistance(entry.radiusMeters)}",
                style = MaterialTheme.typography.bodySmall,
                color = GeoColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = timeText,
            style = MaterialTheme.typography.labelSmall,
            color = GeoColors.TextMuted
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = if (granted) GeoColors.Mint else GeoColors.Amber,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = GeoColors.TextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = GeoColors.TextSecondary
            )
        }
        if (!granted) {
            Text(
                text = "Freigeben",
                style = MaterialTheme.typography.labelMedium,
                color = GeoColors.Amber,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = GeoColors.TextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = GeoColors.TextSecondary
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = GeoColors.OnPrimary,
                checkedTrackColor = GeoColors.Cyan
            )
        )
    }
}

/** Formats a byte count as a German-localized storage size (e.g. "14,2 MB"). */
private fun formatCacheSize(bytes: Long): String = when {
    bytes <= 0L -> "0 MB"
    bytes >= 1024L * 1024L * 1024L ->
        String.format(Locale.GERMANY, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    else ->
        String.format(Locale.GERMANY, "%.1f MB", bytes / (1024.0 * 1024.0))
}
