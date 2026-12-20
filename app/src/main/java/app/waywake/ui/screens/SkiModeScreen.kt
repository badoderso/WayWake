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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.waywake.model.AudioRoutingMode
import app.waywake.model.SkiLiveStatus
import app.waywake.model.SkiModeConfig
import app.waywake.model.SkiMotionState
import app.waywake.model.SkiResort
import app.waywake.model.ZoneAlertType
import app.waywake.model.formatDistance
import app.waywake.ui.theme.GeoColors
import java.util.Locale

/**
 * Ski-Modus: Weckt nur bei Bergfahrt (Aufwind an der Gondel) zur Bergstation.
 *
 * Modell-API aus `app.waywake.model` (SkiModels.kt):
 * - [SkiModeConfig]: isEnabled, selectedResortId, alertRadiusMeters (Double),
 *   includeChairLifts, alertType (ZoneAlertType), speakAnnouncement,
 *   audioRouting (AudioRoutingMode)
 * - [SkiResort]: id, name, region, country, lifts (List<SkiLift> mit type: SkiLiftType,
 *   isEnclosed)
 * - [SkiLiveStatus]: currentAltitudeMeters (Double?), motionState (SkiMotionState mit label),
 *   isBarometerActive, verticalSpeedMps, nearestLiftName,
 *   nearestTopDistanceMeters (Double?), lastSimulationMessage
 * - [SkiMotionState]: IDLE, ASCENDING, DESCENDING, AT_STATION (jeweils mit label)
 */
@Composable
fun SkiModeScreen(
    config: SkiModeConfig,
    resorts: List<SkiResort>,
    selectedResort: SkiResort?,
    liveStatus: SkiLiveStatus,
    isLoadingLifts: Boolean = false,
    liftLoadMessage: String? = null,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectResort: (String) -> Unit,
    onRefreshResortLifts: (SkiResort) -> Unit,
    onSearchOnlineResort: (String) -> Unit,
    onUpdateConfig: ((SkiModeConfig) -> SkiModeConfig) -> Unit,
    onSimulateUphill: () -> Unit,
    onSimulateDownhill: () -> Unit,
    onOpenMapTab: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var countryFilter by rememberSaveable { mutableStateOf("Alle") }
    var showAllResorts by rememberSaveable { mutableStateOf(false) }
    var sliderRadius by remember(config.alertRadiusMeters) {
        mutableFloatStateOf(config.alertRadiusMeters.toFloat())
    }

    val filteredResorts = remember(query, countryFilter, resorts) {
        resorts.filter { resort ->
            val matchesCountry = countryFilter == "Alle" || resort.country == countryFilter
            val q = query.trim()
            val matchesQuery = q.isEmpty() ||
                resort.name.contains(q, ignoreCase = true) ||
                resort.region.contains(q, ignoreCase = true)
            matchesCountry && matchesQuery
        }
    }
    val visibleResorts = if (showAllResorts) filteredResorts else filteredResorts.take(8)

    val motionColor = when (liveStatus.motionState) {
        SkiMotionState.ASCENDING -> GeoColors.Mint
        SkiMotionState.AT_STATION -> GeoColors.Amber
        SkiMotionState.DESCENDING -> GeoColors.Cyan
        else -> GeoColors.TextMuted
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(GeoColors.Background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1) Header
        item(key = "ski_header") {
            Column {
                Text(
                    text = "Ski-Modus",
                    style = MaterialTheme.typography.headlineLarge,
                    color = GeoColors.TextPrimary
                )
                Text(
                    text = "Weckt nur bei Bergfahrt zur Gondel-Bergstation",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary
                )
            }
        }

        // 2) Hero Master Toggle + Live-Telemetrie
        item(key = "ski_master_toggle") {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = GeoColors.Surface),
                border = if (config.isEnabled) {
                    BorderStroke(1.5.dp, GeoColors.Cyan)
                } else {
                    BorderStroke(1.dp, GeoColors.Outline)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (config.isEnabled) "Ski-Modus aktiv" else "Ski-Modus aus",
                                style = MaterialTheme.typography.titleMedium,
                                color = GeoColors.TextPrimary
                            )
                            Text(
                                text = selectedResort?.name ?: "Bitte Skigebiet wählen",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selectedResort != null) GeoColors.Cyan else GeoColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(
                            checked = config.isEnabled,
                            onCheckedChange = onToggleEnabled,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = GeoColors.OnPrimary,
                                checkedTrackColor = GeoColors.Cyan
                            )
                        )
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryPill(
                            label = "Höhe",
                            value = liveStatus.currentAltitudeMeters?.let { "${it.toInt()} m" } ?: "— m"
                        )
                        TelemetryPill(
                            label = "Bewegung",
                            value = liveStatus.motionState.label,
                            valueColor = motionColor
                        )
                        TelemetryPill(
                            label = "Sensor",
                            value = if (liveStatus.isBarometerActive) "Barometer" else "GPS-Höhe"
                        )
                        TelemetryPill(
                            label = "Steigrate",
                            value = String.format(
                                Locale.GERMANY,
                                "%+.1f m/s",
                                liveStatus.verticalSpeedMps
                            )
                        )
                    }

                    val nearestName = liveStatus.nearestLiftName
                    if (nearestName != null) {
                        val distanceText = liveStatus.nearestTopDistanceMeters?.let {
                            " • ${formatDistance(it)}"
                        } ?: ""
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = GeoColors.CyanDim,
                            border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Nächste Bergstation: $nearestName$distanceText",
                                style = MaterialTheme.typography.bodySmall,
                                color = GeoColors.Cyan,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenMapTab,
                        shape = RoundedCornerShape(percent = 50),
                        border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.Default.Map,
                            contentDescription = null,
                            tint = GeoColors.Cyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Lifte auf Karte anzeigen", color = GeoColors.Cyan)
                    }
                }
            }
        }

        // 3) Skigebiet auswählen
        item(key = "ski_resort_selection") {
            SkiCard(title = "Skigebiet auswählen") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Skigebiet filtern oder weltweit suchen...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    leadingIcon = {
                        Icon(Icons.Default.Search, null, tint = GeoColors.Cyan)
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GeoColors.Cyan,
                        unfocusedBorderColor = GeoColors.Outline
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = { onSearchOnlineResort(query.trim()) },
                    enabled = query.isNotBlank(),
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GeoColors.Cyan,
                        contentColor = GeoColors.OnPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Default.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Online suchen", fontWeight = FontWeight.Bold)
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Alle", "Österreich", "Schweiz", "Italien", "Deutschland").forEach { code ->
                        FilterChip(
                            selected = countryFilter == code,
                            onClick = { countryFilter = code },
                            label = { Text(code) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GeoColors.CyanDim,
                                selectedLabelColor = GeoColors.Cyan
                            )
                        )
                    }
                }

                if (visibleResorts.isEmpty()) {
                    Text(
                        text = "Keine Skigebiete gefunden.",
                        style = MaterialTheme.typography.bodySmall,
                        color = GeoColors.TextMuted,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    visibleResorts.forEachIndexed { index, resort ->
                        if (index > 0) {
                            HorizontalDivider(color = GeoColors.Outline.copy(alpha = 0.4f))
                        }
                        ResortRow(
                            resort = resort,
                            isSelected = selectedResort?.id == resort.id,
                            onClick = { onSelectResort(resort.id) }
                        )
                    }
                }

                if (!showAllResorts && filteredResorts.size > 8) {
                    OutlinedButton(
                        onClick = { showAllResorts = true },
                        shape = RoundedCornerShape(percent = 50),
                        border = BorderStroke(1.dp, GeoColors.Outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Alle anzeigen (${filteredResorts.size})",
                            color = GeoColors.Cyan
                        )
                    }
                }

                if (selectedResort != null) {
                    HorizontalDivider(color = GeoColors.Outline.copy(alpha = 0.5f))
                    Button(
                        onClick = { onRefreshResortLifts(selectedResort) },
                        enabled = !isLoadingLifts,
                        shape = RoundedCornerShape(percent = 50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GeoColors.Cyan,
                            contentColor = GeoColors.OnPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        if (isLoadingLifts) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = GeoColors.OnPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Lifte von OpenStreetMap aktualisieren",
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (liftLoadMessage != null) {
                        Text(
                            text = liftLoadMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = GeoColors.TextSecondary
                        )
                    }
                }
            }
        }

        // 4) Warn-Einstellungen
        item(key = "ski_warn_settings") {
            SkiCard(title = "Warn-Einstellungen") {
                Text(
                    text = "Warn-Radius: ${sliderRadius.toInt()} m",
                    style = MaterialTheme.typography.titleSmall,
                    color = GeoColors.TextPrimary
                )
                Slider(
                    value = sliderRadius,
                    onValueChange = { sliderRadius = it },
                    onValueChangeFinished = {
                        onUpdateConfig { it.copy(alertRadiusMeters = sliderRadius.toDouble()) }
                    },
                    valueRange = 60f..300f,
                    steps = 23,
                    colors = SliderDefaults.colors(
                        thumbColor = GeoColors.Cyan,
                        activeTrackColor = GeoColors.Cyan,
                        inactiveTrackColor = GeoColors.SurfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(80, 130, 180, 250).forEach { meters ->
                        FilterChip(
                            selected = config.alertRadiusMeters.toInt() == meters,
                            onClick = {
                                sliderRadius = meters.toFloat()
                                onUpdateConfig { it.copy(alertRadiusMeters = meters.toDouble()) }
                            },
                            label = { Text("$meters m") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GeoColors.CyanDim,
                                selectedLabelColor = GeoColors.Cyan
                            )
                        )
                    }
                }

                HorizontalDivider(color = GeoColors.Outline.copy(alpha = 0.5f))

                SkiToggleRow(
                    title = "Auch Sessellifte einschließen",
                    subtitle = "Aus = nur Gondeln, Seilbahnen & Kombibahnen",
                    checked = config.includeChairLifts,
                    onCheckedChange = { checked ->
                        onUpdateConfig { cfg -> cfg.copy(includeChairLifts = checked) }
                    }
                )

                Text(
                    text = "Alarm-Typ",
                    style = MaterialTheme.typography.titleSmall,
                    color = GeoColors.TextSecondary
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ZoneAlertType.entries.forEach { alertType ->
                        FilterChip(
                            selected = config.alertType == alertType,
                            onClick = { onUpdateConfig { it.copy(alertType = alertType) } },
                            label = { Text(alertType.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GeoColors.CyanDim,
                                selectedLabelColor = GeoColors.Cyan
                            )
                        )
                    }
                }

                SkiToggleRow(
                    title = "Sprachansage (TTS)",
                    subtitle = "Liest den Namen der Bergstation vor",
                    checked = config.speakAnnouncement,
                    onCheckedChange = { checked ->
                        onUpdateConfig { cfg -> cfg.copy(speakAnnouncement = checked) }
                    }
                )

                Text(
                    text = "Audio-Wiedergabe",
                    style = MaterialTheme.typography.titleSmall,
                    color = GeoColors.TextSecondary
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioRoutingMode.entries.forEach { mode ->
                        FilterChip(
                            selected = config.audioRouting == mode,
                            onClick = { onUpdateConfig { it.copy(audioRouting = mode) } },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GeoColors.CyanDim,
                                selectedLabelColor = GeoColors.Cyan
                            )
                        )
                    }
                }
            }
        }

        // 5) Live-Test / Simulator
        item(key = "ski_simulator") {
            SkiCard(title = "Live-Test / Simulator") {
                Text(
                    text = "Teste ohne Skigebiet: Bergfahrt muss wecken, Abfahrt muss stumm bleiben.",
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = onSimulateUphill,
                        shape = RoundedCornerShape(percent = 50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GeoColors.Cyan,
                            contentColor = GeoColors.OnPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Default.TrendingUp,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Gondelfahrt (↑)", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onSimulateDownhill,
                        shape = RoundedCornerShape(percent = 50),
                        border = BorderStroke(1.dp, GeoColors.Outline),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Default.TrendingDown,
                            contentDescription = null,
                            tint = GeoColors.Cyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Abfahrt (↓)", color = GeoColors.Cyan)
                    }
                }
                val simulationMessage = liveStatus.lastSimulationMessage
                if (simulationMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = GeoColors.CyanDim,
                        border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = simulationMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = GeoColors.Cyan,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SkiCard(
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
private fun TelemetryPill(
    label: String,
    value: String,
    valueColor: Color = GeoColors.TextPrimary
) {
    Surface(
        shape = RoundedCornerShape(percent = 50),
        color = GeoColors.SurfaceElevated,
        border = BorderStroke(1.dp, GeoColors.Outline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = GeoColors.TextMuted
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = valueColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ResortRow(
    resort: SkiResort,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = resort.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isSelected) GeoColors.Cyan else GeoColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (resort.lifts.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = GeoColors.MintDim,
                        border = BorderStroke(1.dp, GeoColors.Mint.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "Offline bereit",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = GeoColors.Mint,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = "${resort.region} • ${resort.country}",
                style = MaterialTheme.typography.bodySmall,
                color = GeoColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = resort.liftCountSummary(),
                style = MaterialTheme.typography.bodySmall,
                color = GeoColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isSelected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = null,
                tint = GeoColors.Cyan,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SkiToggleRow(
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

private fun SkiResort.liftCountSummary(): String {
    if (lifts.isEmpty()) return "Noch keine Lifte geladen"
    val cabins = lifts.count { it.isEnclosed }
    val chairs = lifts.count { !it.isEnclosed }
    return buildString {
        if (cabins > 0) append("$cabins Gondeln/Seilbahnen")
        if (chairs > 0) {
            if (isNotEmpty()) append(" • ")
            append("$chairs Sessellifte")
        }
        if (isEmpty()) append("${lifts.size} Lifte")
    }
}
