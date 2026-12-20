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
import androidx.compose.material.icons.filled.CloudOff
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import app.waywake.model.LocationSample
import app.waywake.model.SkiCloudSyncMeta
import app.waywake.model.SkiLiveStatus
import app.waywake.model.SkiModeConfig
import app.waywake.model.SkiMotionState
import app.waywake.model.SkiResort
import app.waywake.model.ZoneAlertType
import app.waywake.model.formatDistance
import app.waywake.ui.theme.GeoColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val REGION_ALL = "Alle"
private const val INITIAL_VISIBLE_RESORTS = 12
private const val LOAD_MORE_STEP = 20

/** Regions-/Länder-Filter-Chip; matched gegen `SkiResort.countryCode` und `country`. */
private data class RegionFilter(
    val label: String,
    val countryCodes: Set<String> = emptySet(),
    val countryNames: Set<String> = emptySet(),
    val isNearby: Boolean = false,
    val isAll: Boolean = false,
    val isRest: Boolean = false
)

private val REGION_FILTER_NEARBY = RegionFilter(label = "In der Nähe", isNearby = true)

private val regionFilters: List<RegionFilter> = listOf(
    RegionFilter(label = REGION_ALL, isAll = true),
    RegionFilter(label = "Österreich", countryCodes = setOf("AT"), countryNames = setOf("Österreich", "Austria")),
    RegionFilter(label = "Schweiz", countryCodes = setOf("CH"), countryNames = setOf("Schweiz", "Switzerland")),
    RegionFilter(label = "Italien", countryCodes = setOf("IT"), countryNames = setOf("Italien", "Italy")),
    RegionFilter(label = "Frankreich", countryCodes = setOf("FR"), countryNames = setOf("Frankreich", "France")),
    RegionFilter(label = "Deutschland", countryCodes = setOf("DE"), countryNames = setOf("Deutschland", "Germany")),
    RegionFilter(label = "USA", countryCodes = setOf("US"), countryNames = setOf("USA", "United States")),
    RegionFilter(label = "Kanada", countryCodes = setOf("CA"), countryNames = setOf("Kanada", "Canada")),
    RegionFilter(label = "Japan", countryCodes = setOf("JP"), countryNames = setOf("Japan")),
    RegionFilter(
        label = "Skandinavien",
        countryCodes = setOf("NO", "SE", "FI"),
        countryNames = setOf("Norwegen", "Schweden", "Finnland", "Norway", "Sweden", "Finland")
    ),
    RegionFilter(label = "Weitere", isRest = true)
)

private val KNOWN_COUNTRY_CODES: Set<String> = regionFilters.flatMap { it.countryCodes }.toSet()
private val KNOWN_COUNTRY_NAMES: Set<String> = regionFilters.flatMap { it.countryNames }.toSet()

/**
 * Ski-Modus: Weckt nur bei Bergfahrt (Aufwind an der Gondel) zur Bergstation.
 *
 * Modell-API aus `app.waywake.model` (SkiModels.kt):
 * - [SkiModeConfig]: isEnabled, selectedResortId, alertRadiusMeters (Double),
 *   includeChairLifts, alertType (ZoneAlertType), speakAnnouncement,
 *   audioRouting (AudioRoutingMode)
 * - [SkiResort]: id, name, region, country, countryCode, expectedEnclosedLifts,
 *   expectedChairLifts, maxElevationMeters, isFromGlobalCloud,
 *   lifts (List<SkiLift> mit type: SkiLiftType, isEnclosed)
 * - [SkiLiveStatus]: currentAltitudeMeters (Double?), motionState (SkiMotionState mit label),
 *   isBarometerActive, verticalSpeedMps, nearestLiftName,
 *   nearestTopDistanceMeters (Double?), lastSimulationMessage
 * - [SkiMotionState]: IDLE, ASCENDING, DESCENDING, AT_STATION (jeweils mit label)
 * - Global Cloud: [SkiCloudSyncMeta] (totalResorts, lastSyncedEpochMs, sourceLabel,
 *   isCloudSynced) + optional [LocationSample] für "In der Nähe" (Haversine-Sortierung)
 */
@Composable
fun SkiModeScreen(
    config: SkiModeConfig,
    resorts: List<SkiResort>,
    selectedResort: SkiResort?,
    liveStatus: SkiLiveStatus,
    isLoadingLifts: Boolean = false,
    liftLoadMessage: String? = null,
    userLocation: LocationSample? = null,
    cloudSyncMeta: SkiCloudSyncMeta = SkiCloudSyncMeta(),
    isSyncingCloud: Boolean = false,
    cloudSyncProgressCount: Int = 0,
    cloudSyncMessage: String? = null,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectResort: (String) -> Unit,
    onRefreshResortLifts: (SkiResort) -> Unit,
    onSearchOnlineResort: (String) -> Unit,
    onUpdateConfig: ((SkiModeConfig) -> SkiModeConfig) -> Unit,
    onSimulateUphill: () -> Unit,
    onSimulateDownhill: () -> Unit,
    onOpenMapTab: () -> Unit,
    onSyncGlobalCloud: () -> Unit = {},
    isOffline: Boolean = false,
    isDownloadingResortMap: Boolean = false,
    onDownloadResortMap: (SkiResort) -> Unit = {}
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedRegion by rememberSaveable { mutableStateOf(REGION_ALL) }
    var visibleCount by rememberSaveable { mutableIntStateOf(INITIAL_VISIBLE_RESORTS) }
    var sliderRadius by remember(config.alertRadiusMeters) {
        mutableFloatStateOf(config.alertRadiusMeters.toFloat())
    }

    // Pagination zurücksetzen, sobald sich Suche/Filter/Standort ändern
    LaunchedEffect(query, selectedRegion, userLocation) {
        visibleCount = INITIAL_VISIBLE_RESORTS
    }

    val filteredResorts = remember(resorts, query, selectedRegion, userLocation) {
        val q = query.trim()
        val filter = regionFilters.firstOrNull { it.label == selectedRegion }
            ?: regionFilters.first()
        // "In der Nähe" ohne GPS-Fix degeneriert zu "Alle"
        val effectiveFilter = if (filter.isNearby && userLocation == null) {
            regionFilters.first()
        } else {
            filter
        }
        var list = resorts.filter { resort ->
            val matchesRegion = when {
                effectiveFilter.isAll -> true
                effectiveFilter.isNearby -> true
                effectiveFilter.isRest ->
                    resort.countryCode !in KNOWN_COUNTRY_CODES &&
                        resort.country !in KNOWN_COUNTRY_NAMES
                else ->
                    resort.countryCode in effectiveFilter.countryCodes ||
                        resort.country in effectiveFilter.countryNames
            }
            val matchesQuery = q.isEmpty() ||
                resort.name.contains(q, ignoreCase = true) ||
                resort.region.contains(q, ignoreCase = true) ||
                resort.country.contains(q, ignoreCase = true) ||
                resort.countryCode.contains(q, ignoreCase = true)
            matchesRegion && matchesQuery
        }
        val loc = userLocation
        if (effectiveFilter.isNearby && loc != null) {
            list = list.sortedBy { resort ->
                haversineMeters(loc.latitude, loc.longitude, resort.centerLat, resort.centerLon)
            }
        }
        list
    }
    val visibleResorts = filteredResorts.take(visibleCount)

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
                if (isOffline) {
                    Surface(
                        shape = RoundedCornerShape(percent = 50),
                        color = GeoColors.SurfaceVariant,
                        border = BorderStroke(1.dp, GeoColors.Outline),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = GeoColors.TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Offline – lokale Lifte & 2.433 Gebiete verfügbar",
                                style = MaterialTheme.typography.labelSmall,
                                color = GeoColors.TextSecondary
                            )
                        }
                    }
                }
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
                // Global Cloud Banner: weltweiter Katalog + Sync-Status
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = GeoColors.CyanDim,
                    border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${resorts.size} Skigebiete weltweit • ${cloudSyncMeta.sourceLabel}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = GeoColors.Cyan,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (cloudSyncMeta.lastSyncedEpochMs > 0L) {
                                    Text(
                                        text = "Zuletzt synchronisiert: " +
                                            formatSyncTimestamp(cloudSyncMeta.lastSyncedEpochMs),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = GeoColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = onSyncGlobalCloud,
                                enabled = !isSyncingCloud,
                                shape = RoundedCornerShape(percent = 50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = GeoColors.Cyan,
                                    contentColor = GeoColors.OnPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                if (isSyncingCloud) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = GeoColors.OnPrimary,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Lade... $cloudSyncProgressCount",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.CloudDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Cloud synchronisieren",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        if (cloudSyncMessage != null) {
                            Text(
                                text = cloudSyncMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = GeoColors.TextSecondary
                            )
                        }
                    }
                }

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
                    val chips = if (userLocation != null) {
                        listOf(REGION_FILTER_NEARBY) + regionFilters
                    } else {
                        regionFilters
                    }
                    chips.forEach { filter ->
                        FilterChip(
                            selected = selectedRegion == filter.label,
                            onClick = { selectedRegion = filter.label },
                            label = { Text(filter.label) },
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
                        val distanceMeters = userLocation?.let { loc ->
                            haversineMeters(
                                loc.latitude,
                                loc.longitude,
                                resort.centerLat,
                                resort.centerLon
                            )
                        }
                        ResortRow(
                            resort = resort,
                            isSelected = selectedResort?.id == resort.id,
                            distanceMeters = distanceMeters,
                            onClick = { onSelectResort(resort.id) }
                        )
                    }
                }

                if (filteredResorts.size > visibleCount) {
                    OutlinedButton(
                        onClick = { visibleCount += LOAD_MORE_STEP },
                        shape = RoundedCornerShape(percent = 50),
                        border = BorderStroke(1.dp, GeoColors.Outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "+$LOAD_MORE_STEP weitere anzeigen " +
                                "(${filteredResorts.size - visibleCount} verbleibend)",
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
                    OutlinedButton(
                        onClick = { onDownloadResortMap(selectedResort) },
                        enabled = !isOffline && !isDownloadingResortMap,
                        shape = RoundedCornerShape(percent = 50),
                        border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isDownloadingResortMap) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = GeoColors.Cyan
                            )
                        } else {
                            Icon(
                                Icons.Default.CloudDownload,
                                contentDescription = null,
                                tint = GeoColors.Cyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("Skigebiets-Karte offline speichern", color = GeoColors.Cyan)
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
    distanceMeters: Double? = null,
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
            Text(
                text = resort.name,
                style = MaterialTheme.typography.titleSmall,
                color = if (isSelected) GeoColors.Cyan else GeoColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append("${resort.region} • ${resort.country}")
                    if (distanceMeters != null) {
                        append(" • ${formatDistance(distanceMeters)}")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = GeoColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = resort.liftInfoSummary(),
                style = MaterialTheme.typography.bodySmall,
                color = if (resort.lifts.isNotEmpty()) GeoColors.Mint else GeoColors.TextMuted,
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

/**
 * Lift-Infozeile einer Resort-Zeile:
 * - Lifte geladen: "Offline bereit • N Lifte (x Gondeln, y Sessel)"
 * - nur Cloud-Metadaten: "x Gondeln • y Sessel"
 * - optional hinten: "bis Z m" (maxElevationMeters)
 */
private fun SkiResort.liftInfoSummary(): String {
    val liftPart = when {
        lifts.isNotEmpty() -> {
            val enclosed = lifts.count { it.isEnclosed }
            val chairs = lifts.size - enclosed
            buildString {
                append("Offline bereit • ${lifts.size} Lifte")
                if (enclosed > 0 || chairs > 0) {
                    append(" (")
                    if (enclosed > 0) append("$enclosed Gondeln")
                    if (enclosed > 0 && chairs > 0) append(", ")
                    if (chairs > 0) append("$chairs Sessel")
                    append(")")
                }
            }
        }
        expectedEnclosedLifts + expectedChairLifts > 0 -> {
            buildString {
                if (expectedEnclosedLifts > 0) append("$expectedEnclosedLifts Gondeln")
                if (expectedEnclosedLifts > 0 && expectedChairLifts > 0) append(" • ")
                if (expectedChairLifts > 0) append("$expectedChairLifts Sessel")
            }
        }
        else -> "Noch keine Lifte geladen"
    }
    val elevationPart = maxElevationMeters?.let { " • bis $it m" } ?: ""
    return liftPart + elevationPart
}

/** Great-circle distance in meters (haversine) between two WGS84 points. */
private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val earthRadiusMeters = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2.0).pow(2.0) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2.0).pow(2.0)
    return 2.0 * earthRadiusMeters * asin(sqrt(a))
}

private fun formatSyncTimestamp(epochMs: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(epochMs))
