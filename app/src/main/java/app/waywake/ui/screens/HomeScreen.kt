// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.waywake.model.AlarmCategory
import app.waywake.model.ApproachTrend
import app.waywake.model.GeoAlarmPreset
import app.waywake.model.LiveTrackingState
import app.waywake.model.PresetTemplates
import app.waywake.model.TriggerDirection
import app.waywake.model.ZoneAlertType
import app.waywake.model.formatConditionSummary
import app.waywake.model.formatDistance
import app.waywake.model.formatEta
import app.waywake.ui.components.PermissionStatus
import app.waywake.ui.theme.GeoColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun categoryIcon(category: AlarmCategory): ImageVector = when (category) {
    AlarmCategory.BUS -> Icons.Default.DirectionsBus
    AlarmCategory.TRAIN -> Icons.Default.Train
    AlarmCategory.HOME -> Icons.Default.Home
    AlarmCategory.SCHOOL_WORK -> Icons.Default.Work
    AlarmCategory.CUSTOM -> Icons.Default.LocationOn
}

@Composable
fun zoneComposeColor(alertType: ZoneAlertType): Color = when (alertType) {
    ZoneAlertType.FULL_ALARM -> GeoColors.Coral
    ZoneAlertType.GENTLE_ALERT -> GeoColors.Amber
    ZoneAlertType.VIBRATE_ONLY -> GeoColors.Cyan
}

@Composable
fun HomeScreen(
    presets: List<GeoAlarmPreset>,
    liveState: LiveTrackingState,
    permissionStatus: PermissionStatus,
    onTogglePreset: (String, Boolean) -> Unit,
    onDisableAll: () -> Unit,
    onEditPreset: (GeoAlarmPreset) -> Unit,
    onDuplicatePreset: (String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    onResetPresetState: (String) -> Unit,
    onTestPreset: (GeoAlarmPreset) -> Unit,
    onCreateNew: () -> Unit,
    onApplyTemplate: (PresetTemplates.Template) -> Unit,
    onFixPermissions: () -> Unit,
    onToggleProfileGroup: (String, Boolean) -> Unit,
    onSimulatePreset: (GeoAlarmPreset) -> Unit,
    onStopSimulation: () -> Unit,
    skiActiveResortName: String? = null,
    onOpenSkiMode: () -> Unit = {},
    isOffline: Boolean = false
) {
    var selectedCategory by remember { mutableStateOf<AlarmCategory?>(null) }

    val filteredPresets = remember(presets, selectedCategory) {
        if (selectedCategory == null) presets else presets.filter { it.category == selectedCategory }
    }
    val activeCount = remember(presets) { presets.count { it.isEnabled } }
    val activeLabel = if (activeCount == 1) "Alarm" else "Alarme"
    val nearestActive = presets
        .filter { it.isEnabled }
        .minByOrNull { liveState.distancesByPresetId[it.id] ?: Double.MAX_VALUE }
    val nearestDistance = nearestActive?.let { liveState.distancesByPresetId[it.id] }
    val headerSummary = when {
        liveState.waitingForScheduledWindow && liveState.nextScheduledEpochMs != null ->
            "Wartet auf Zeitplan"
        activeCount == 0 ->
            "Alles aus — tippe einen Schalter an"
        nearestDistance != null ->
            "$activeCount $activeLabel scharf • Nächstes Ziel in ${formatDistance(nearestDistance)}"
        liveState.isServiceRunning ->
            "$activeCount $activeLabel scharf • GPS-Überwachung aktiv"
        else ->
            "$activeCount $activeLabel scharf • Bereit für deine Fahrt"
    }
    val profileGroups = remember(presets) {
        presets.map { it.profileGroup.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    Box(modifier = Modifier.fillMaxSize().background(GeoColors.Background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 20.dp,
                bottom = 112.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "WayWake",
                            style = MaterialTheme.typography.headlineLarge,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            color = GeoColors.TextPrimary
                        )
                        Text(
                            text = headerSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = GeoColors.TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp, end = 8.dp)
                        )
                    }
                    if (activeCount > 0) {
                        Surface(
                            shape = CircleShape,
                            color = GeoColors.CoralDim,
                            border = BorderStroke(1.dp, GeoColors.Coral.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .height(44.dp)
                                .clickable { onDisableAll() }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PowerSettingsNew,
                                    contentDescription = null,
                                    tint = GeoColors.Coral,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Alle aus",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = GeoColors.Coral,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            if (isOffline) {
                item(key = "offline_status", contentType = "offline_status") {
                    Card(
                        shape = RoundedCornerShape(26.dp),
                        colors = CardDefaults.cardColors(containerColor = GeoColors.Surface),
                        border = BorderStroke(1.dp, GeoColors.Outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = GeoColors.TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Offline-Modus – GPS, Barometer & gespeicherte Alarme funktionieren normal weiter.",
                                style = MaterialTheme.typography.bodySmall,
                                color = GeoColors.TextSecondary
                            )
                        }
                    }
                }
            }

            if (skiActiveResortName != null) {
                item(key = "ski_mode", contentType = "ski_mode") {
                    Card(
                        shape = RoundedCornerShape(26.dp),
                        colors = CardDefaults.cardColors(containerColor = GeoColors.CyanDim),
                        border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSkiMode() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = GeoColors.Cyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Ski-Modus aktiv • $skiActiveResortName",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = GeoColors.Cyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Tippen, um zum Ski-Tab zu wechseln.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = GeoColors.TextSecondary,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = GeoColors.Cyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            item {
                LiveStatusCard(
                    activeCount = activeCount,
                    presets = presets,
                    liveState = liveState
                )
            }

            if (liveState.signalLossWarningActive) {
                item {
                    Card(
                        shape = RoundedCornerShape(26.dp),
                        colors = CardDefaults.cardColors(containerColor = GeoColors.AmberDim),
                        border = BorderStroke(1.dp, GeoColors.Amber.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = GeoColors.Amber,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "Kein GPS-Signal seit ${liveState.gpsSignalLostSeconds} s — Tunnel-Schutz aktiv",
                                style = MaterialTheme.typography.titleSmall,
                                color = GeoColors.Amber,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (liveState.isSimulating) {
                item {
                    Card(
                        shape = RoundedCornerShape(26.dp),
                        colors = CardDefaults.cardColors(containerColor = GeoColors.AmberDim),
                        border = BorderStroke(1.dp, GeoColors.Amber.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = GeoColors.Amber,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Simulation läuft: ${liveState.simulatedPresetName ?: "Fahrt"}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = GeoColors.Amber,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = onStopSimulation,
                                modifier = Modifier.height(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription = null,
                                    tint = GeoColors.Coral,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Stoppen", color = GeoColors.Coral, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (!permissionStatus.allCoreGranted || liveState.missingPermissionWarning) {
                item {
                    PermissionWarningBanner(
                        status = permissionStatus,
                        onFixClick = onFixPermissions
                    )
                }
            }

            if (profileGroups.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        profileGroups.forEach { group ->
                            val members = presets.filter {
                                it.profileGroup.trim().equals(group, ignoreCase = true)
                            }
                            val enabledCount = members.count { it.isEnabled }
                            val allEnabled = enabledCount == members.size
                            FilterChip(
                                selected = allEnabled,
                                onClick = { onToggleProfileGroup(group, !allEnabled) },
                                label = { Text("$group ($enabledCount/${members.size})") },
                                shape = CircleShape,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = GeoColors.CyanDim,
                                    selectedLabelColor = GeoColors.Cyan
                                ),
                                modifier = Modifier.height(44.dp)
                            )
                        }
                    }
                }
            }

            if (presets.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("Alle (${presets.size})") },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GeoColors.CyanDim,
                                selectedLabelColor = GeoColors.Cyan
                            ),
                            modifier = Modifier.height(44.dp)
                        )
                        AlarmCategory.entries.forEach { category ->
                            val count = presets.count { it.category == category }
                            if (count > 0) {
                                FilterChip(
                                    selected = selectedCategory == category,
                                    onClick = {
                                        selectedCategory = if (selectedCategory == category) null else category
                                    },
                                    label = { Text("${category.label} ($count)") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = categoryIcon(category),
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    shape = CircleShape,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = GeoColors.CyanDim,
                                        selectedLabelColor = GeoColors.Cyan,
                                        selectedLeadingIconColor = GeoColors.Cyan
                                    ),
                                    modifier = Modifier.height(44.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (presets.isEmpty()) {
                item {
                    EmptyStateTemplates(
                        onApplyTemplate = onApplyTemplate,
                        onCreateBlank = onCreateNew
                    )
                }
            } else {
                items(
                    filteredPresets,
                    key = { it.id },
                    contentType = { "preset_card" }
                ) { preset ->
                    PresetCard(
                        preset = preset,
                        distanceMeters = liveState.distancesByPresetId[preset.id],
                        etaSeconds = liveState.etaSecondsByPresetId[preset.id],
                        trend = liveState.trendByPresetId[preset.id],
                        onToggle = { enabled -> onTogglePreset(preset.id, enabled) },
                        onClick = { onEditPreset(preset) },
                        onDuplicate = { onDuplicatePreset(preset.id) },
                        onDelete = { onDeletePreset(preset.id) },
                        onTogglePin = { onTogglePin(preset.id) },
                        onResetState = { onResetPresetState(preset.id) },
                        onTest = { onTestPreset(preset) },
                        onSimulate = { onSimulatePreset(preset) }
                    )
                }

                item {
                    Column {
                        Text(
                            text = "Schnell-Vorlagen",
                            style = MaterialTheme.typography.titleSmall,
                            color = GeoColors.TextSecondary,
                            modifier = Modifier.padding(top = 8.dp, bottom = 10.dp)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PresetTemplates.all.forEach { template ->
                                Surface(
                                    shape = CircleShape,
                                    color = GeoColors.SurfaceVariant,
                                    modifier = Modifier
                                        .height(44.dp)
                                        .clickable { onApplyTemplate(template) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = null,
                                            tint = GeoColors.Cyan,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = template.title,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = GeoColors.TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onCreateNew,
            shape = RoundedCornerShape(20.dp),
            containerColor = GeoColors.Cyan,
            contentColor = GeoColors.OnPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = "Neuer Alarm")
        }
    }
}

@Composable
private fun LiveStatusCard(
    activeCount: Int,
    presets: List<GeoAlarmPreset>,
    liveState: LiveTrackingState
) {
    val pulseAlpha = if (activeCount > 0 && liveState.isServiceRunning) {
        val pulseTransition = rememberInfiniteTransition(label = "gps_pulse")
        val alpha by pulseTransition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(900),
                repeatMode = AnimRepeatMode.Reverse
            ),
            label = "pulse_alpha"
        )
        alpha
    } else {
        1f
    }

    val (dotColor, statusText, detailText) = when {
        liveState.isServiceRunning -> {
            val acc = liveState.lastLocation?.let { "±${it.accuracyMeters.toInt()} m" } ?: "suche Signal..."
            val speedKmh = liveState.lastLocation?.let { (it.speedMps * 3.6f).toInt() } ?: 0
            val speedPart = if (speedKmh >= 4) " • $speedKmh km/h" else ""
            Triple(
                GeoColors.Mint,
                "GPS-Überwachung aktiv",
                "$activeCount ${if (activeCount == 1) "Alarm" else "Alarme"} scharf • Genauigkeit $acc$speedPart"
            )
        }
        liveState.waitingForScheduledWindow && liveState.nextScheduledEpochMs != null -> {
            val fmt = DateTimeFormatter.ofPattern("EE HH:mm 'Uhr'")
            val nextStr = Instant.ofEpochMilli(liveState.nextScheduledEpochMs)
                .atZone(ZoneId.systemDefault())
                .format(fmt)
            Triple(
                GeoColors.Amber,
                "Wartet auf Zeitplan",
                "Nächster GPS-Start: $nextStr"
            )
        }
        activeCount > 0 -> {
            Triple(
                GeoColors.Amber,
                "Bereit – starte Überwachung",
                "Prüfe Standort-Berechtigungen."
            )
        }
        else -> {
            Triple(
                GeoColors.TextMuted,
                "Alles aus",
                "Schalte einen Alarm ein, um geweckt zu werden."
            )
        }
    }

    val nearestActive = presets
        .filter { it.isEnabled }
        .minByOrNull { liveState.distancesByPresetId[it.id] ?: Double.MAX_VALUE }
    val nearestDist = nearestActive?.let { liveState.distancesByPresetId[it.id] }

    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = GeoColors.Surface),
        border = if (liveState.isServiceRunning) {
            BorderStroke(1.dp, GeoColors.Mint.copy(alpha = 0.25f))
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .alpha(pulseAlpha)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleMedium,
                        color = GeoColors.TextPrimary
                    )
                    Text(
                        text = detailText,
                        style = MaterialTheme.typography.bodySmall,
                        color = GeoColors.TextSecondary,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }

            if (nearestActive != null && nearestDist != null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GeoColors.SurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = GeoColors.Cyan,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Nächstes Ziel: ${nearestActive.name.ifBlank { "Alarm" }}",
                                style = MaterialTheme.typography.labelMedium,
                                color = GeoColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatDistance(nearestDist),
                            style = MaterialTheme.typography.titleSmall,
                            color = GeoColors.Cyan
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionWarningBanner(
    status: PermissionStatus,
    onFixClick: () -> Unit
) {
    val missing = buildList {
        if (!status.fineLocation) add("Standort (Genau)")
        if (!status.backgroundLocation) add("Hintergrund-Standort")
        if (!status.notifications) add("Benachrichtigungen")
        if (!status.fullScreenIntent) add("Vollbild-Alarm")
        if (!status.batteryUnrestricted) add("Akku-Ausnahme")
    }
    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = GeoColors.AmberDim),
        border = BorderStroke(1.dp, GeoColors.Amber.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = GeoColors.Amber,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Zuverlässigkeit verbessern",
                    style = MaterialTheme.typography.titleSmall,
                    color = GeoColors.Amber
                )
                Text(
                    text = "Fehlt: ${missing.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
            TextButton(
                onClick = onFixClick,
                modifier = Modifier.height(44.dp)
            ) {
                Text("Beheben", color = GeoColors.Amber, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PresetCard(
    preset: GeoAlarmPreset,
    distanceMeters: Double?,
    etaSeconds: Long?,
    trend: ApproachTrend?,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit,
    onResetState: () -> Unit,
    onTest: () -> Unit,
    onSimulate: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (preset.isEnabled) GeoColors.Cyan.copy(alpha = 0.38f) else GeoColors.Outline,
        label = "preset_border"
    )
    val sortedZones = remember(preset.zones) { preset.zones.sortedBy { it.radiusMeters } }
    val maxRadius = sortedZones.lastOrNull()?.radiusMeters ?: 0.0
    val isInside = distanceMeters != null && distanceMeters <= maxRadius

    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (preset.isEnabled) GeoColors.SurfaceElevated else GeoColors.Surface
        ),
        border = if (preset.isEnabled) BorderStroke(1.dp, borderColor) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (preset.isEnabled) GeoColors.CyanDim else GeoColors.SurfaceVariant,
                    modifier = Modifier.size(46.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = categoryIcon(preset.category),
                            contentDescription = null,
                            tint = if (preset.isEnabled) GeoColors.Cyan else GeoColors.TextMuted,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = preset.name.ifBlank { "Unbenannter Alarm" },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (preset.isEnabled) GeoColors.TextPrimary else GeoColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (preset.isPinned) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Default.PushPin,
                                contentDescription = "Angeheftet",
                                tint = GeoColors.Cyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (preset.subtitle.isNotBlank()) {
                        Text(
                            text = preset.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = GeoColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
                Switch(
                    checked = preset.isEnabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = GeoColors.OnPrimary,
                        checkedTrackColor = GeoColors.Cyan,
                        uncheckedThumbColor = GeoColors.TextMuted,
                        uncheckedTrackColor = GeoColors.SurfaceVariant
                    ),
                    modifier = Modifier
                        .width(60.dp)
                        .height(38.dp)
                )
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Optionen",
                            tint = GeoColors.TextSecondary
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(GeoColors.SurfaceElevated)
                    ) {
                        DropdownMenuItem(
                            text = { Text("Fahrt simulieren", color = GeoColors.TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, null, tint = GeoColors.Cyan) },
                            onClick = {
                                menuExpanded = false
                                onSimulate()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Test-Alarm", color = GeoColors.TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.NotificationsActive, null, tint = GeoColors.Amber) },
                            onClick = {
                                menuExpanded = false
                                onTest()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Duplizieren", color = GeoColors.TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, null, tint = GeoColors.Cyan) },
                            onClick = {
                                menuExpanded = false
                                onDuplicate()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Neu scharfschalten", color = GeoColors.TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.Refresh, null, tint = GeoColors.Mint) },
                            onClick = {
                                menuExpanded = false
                                onResetState()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (preset.isPinned) "Lösen" else "Anheften",
                                    color = GeoColors.TextPrimary
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.PushPin, null, tint = GeoColors.Cyan) },
                            onClick = {
                                menuExpanded = false
                                onTogglePin()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Löschen", color = GeoColors.Coral) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = GeoColors.Coral) },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (distanceMeters != null) {
                    val trendLabel = when (trend) {
                        ApproachTrend.APPROACHING -> "Näher"
                        ApproachTrend.MOVING_AWAY -> "Entfernt"
                        else -> ""
                    }
                    val trendPrefix = if (trendLabel.isEmpty()) "" else "$trendLabel • "
                    val etaSuffix = etaSeconds?.let { " • ${formatEta(it)}" } ?: ""
                    Surface(
                        shape = CircleShape,
                        color = if (isInside && preset.isEnabled) GeoColors.CoralDim else GeoColors.MintDim
                    ) {
                        Text(
                            text = if (isInside && preset.isEnabled) {
                                "IM BEREICH • ${formatDistance(distanceMeters)}"
                            } else {
                                "$trendPrefix${formatDistance(distanceMeters)}$etaSuffix"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isInside && preset.isEnabled) GeoColors.Coral else GeoColors.Mint,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
                if (preset.triggerDirection == TriggerDirection.EXIT) {
                    Surface(
                        shape = CircleShape,
                        color = GeoColors.AmberDim,
                        border = BorderStroke(1.dp, GeoColors.Amber.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = "Verlassen",
                            style = MaterialTheme.typography.labelSmall,
                            color = GeoColors.Amber,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
                if (preset.profileGroup.isNotBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = GeoColors.CyanDim,
                        border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.3f))
                    ) {
                        Text(
                            text = preset.profileGroup,
                            style = MaterialTheme.typography.labelSmall,
                            color = GeoColors.Cyan,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
                if (preset.fallbackTimerMinutes != null) {
                    Surface(
                        shape = CircleShape,
                        color = GeoColors.AmberDim,
                        border = BorderStroke(1.dp, GeoColors.Amber.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = "⏱ ${preset.fallbackTimerMinutes} Min",
                            style = MaterialTheme.typography.labelSmall,
                            color = GeoColors.Amber,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
                if (preset.speakAnnouncement) {
                    Surface(
                        shape = CircleShape,
                        color = GeoColors.CyanDim,
                        border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.3f))
                    ) {
                        Text(
                            text = "🔊 Ansage",
                            style = MaterialTheme.typography.labelSmall,
                            color = GeoColors.Cyan,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
                sortedZones.forEach { zone ->
                    val zColor = zoneComposeColor(zone.alertType)
                    Surface(
                        shape = CircleShape,
                        color = zColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, zColor.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(zColor)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${formatDistance(zone.radiusMeters)} ${zone.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = GeoColors.TextPrimary
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = GeoColors.TextMuted,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatConditionSummary(preset),
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EmptyStateTemplates(
    onApplyTemplate: (PresetTemplates.Template) -> Unit,
    onCreateBlank: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = GeoColors.CyanDim,
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Alarm,
                    contentDescription = null,
                    tint = GeoColors.Cyan,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Text(
            text = "Dein erster Bus-Wecker",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = GeoColors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 18.dp)
        )
        Text(
            text = "Wähle ein Ziel und einen Radius. WayWake meldet sich, wenn du ankommst.",
            style = MaterialTheme.typography.bodyMedium,
            color = GeoColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp)
        )
        Button(
            onClick = onCreateBlank,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = GeoColors.Cyan,
                contentColor = GeoColors.OnPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) {
            Icon(
                imageVector = Icons.Default.DirectionsBus,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Ersten Bus-Wecker erstellen",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = "Oder wähle eine Schnell-Vorlage",
            style = MaterialTheme.typography.titleSmall,
            color = GeoColors.TextSecondary,
            modifier = Modifier.padding(top = 26.dp, bottom = 10.dp)
        )
        Card(
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = GeoColors.Surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                PresetTemplates.all.take(4).forEachIndexed { index, template ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = GeoColors.Outline
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .clickable { onApplyTemplate(template) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = GeoColors.CyanDim,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Alarm,
                                    contentDescription = null,
                                    tint = GeoColors.Cyan,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = template.title,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = GeoColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = template.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = GeoColors.TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp)
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = GeoColors.Cyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
