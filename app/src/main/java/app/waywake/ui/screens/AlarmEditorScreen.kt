// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.ui.screens

import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.waywake.data.geo.NominatimGeocoder
import app.waywake.data.geo.SearchPlace
import app.waywake.model.AlarmCategory
import app.waywake.model.AudioRoutingMode
import app.waywake.model.GeoAlarmPreset
import app.waywake.model.LocationSample
import app.waywake.model.RadiusZone
import app.waywake.model.RepeatMode
import app.waywake.model.TimeConditionMode
import app.waywake.model.TriggerDirection
import app.waywake.model.ZoneAlertType
import app.waywake.model.formatDistance
import app.waywake.model.formatTime
import app.waywake.ui.components.GeoOsmMapView
import app.waywake.ui.components.MapFocusTarget
import app.waywake.ui.theme.GeoColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val MIN_RADIUS = 50.0
private const val SLIDER_MAX_RADIUS = 15_000.0
private const val ABS_MAX_RADIUS = 15_000.0
private const val MAX_ZONES = 6
private const val REVERSE_DEBOUNCE_MS = 650L
private val DEFAULT_WEEKDAYS = setOf(1, 2, 3, 4, 5)

private fun radiusToSlider(radiusMeters: Double): Float {
    val clamped = radiusMeters.coerceIn(MIN_RADIUS, SLIDER_MAX_RADIUS)
    return sqrt((clamped - MIN_RADIUS) / (SLIDER_MAX_RADIUS - MIN_RADIUS)).toFloat()
}

private fun sliderToRadius(sliderValue: Float): Double {
    val t = sliderValue.coerceIn(0f, 1f).toDouble()
    val raw = MIN_RADIUS + (t * t) * (SLIDER_MAX_RADIUS - MIN_RADIUS)
    return when {
        raw < 500.0 -> ((raw / 10.0).roundToInt() * 10).toDouble()
        raw < 2000.0 -> ((raw / 50.0).roundToInt() * 50).toDouble()
        else -> ((raw / 100.0).roundToInt() * 100).toDouble()
    }.coerceIn(MIN_RADIUS, SLIDER_MAX_RADIUS)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditorScreen(
    initialPreset: GeoAlarmPreset,
    isNew: Boolean,
    userLocation: LocationSample?,
    selectedRingtoneUri: String?,
    onPickRingtone: (String?) -> Unit,
    onTestAlarm: (GeoAlarmPreset) -> Unit,
    onSave: (GeoAlarmPreset) -> Unit,
    onCancel: () -> Unit,
    onRequestCurrentLocation: () -> Unit,
    isLocating: Boolean = false,
    darkTiles: Boolean = false,
    isOffline: Boolean = false,
    onSaveAreaOffline: ((Double, Double, Double) -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    var draft by remember(initialPreset.id) { mutableStateOf(initialPreset) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<SearchPlace>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var mapFullscreen by remember { mutableStateOf(false) }
    var mapCompact by remember { mutableStateOf(false) }
    var advancedExpanded by remember { mutableStateOf(false) }

    var focusNonce by remember { mutableIntStateOf(0) }
    var focusTarget by remember { mutableStateOf<MapFocusTarget?>(null) }
    var pendingLocationRequestAt by remember { mutableStateOf<Long?>(null) }
    var pinJump by remember { mutableStateOf<Triple<Double, Double, Int>?>(null) }

    // Live preview radii while a zone slider is dragged. Only read inside
    // PinnedEditorMapBox, so 120 Hz slider drags never recompose this screen.
    val previewRadii = remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var liveAddress by remember { mutableStateOf<String?>(null) }
    var isReverseLoading by remember { mutableStateOf(false) }

    val effectiveRingtone = selectedRingtoneUri ?: draft.ringtoneUri

    fun currentPreset(): GeoAlarmPreset = draft.copy(
        name = draft.name.trim().ifBlank { "Ziel-Alarm" },
        subtitle = draft.subtitle.trim(),
        ringtoneUri = effectiveRingtone,
        weekdays = if (draft.repeatMode == RepeatMode.WEEKLY && draft.weekdays.isEmpty()) {
            DEFAULT_WEEKDAYS
        } else {
            draft.weekdays
        },
        zones = draft.zones.ifEmpty {
            listOf(RadiusZone(label = "Weck-Alarm", radiusMeters = 500.0, alertType = ZoneAlertType.FULL_ALARM))
        }
    )

    fun animateTo(lat: Double, lon: Double, radius: Double) {
        focusNonce += 1
        focusTarget = MapFocusTarget(lat, lon, radius, focusNonce)
    }

    fun jumpPinTo(lat: Double, lon: Double) {
        focusNonce += 1
        pinJump = Triple(lat, lon, focusNonce)
    }

    fun requestCurrentLocation() {
        pendingLocationRequestAt = System.currentTimeMillis()
        onRequestCurrentLocation()
    }

    fun submitSearch() {
        if (searchQuery.isBlank() || isSearching) return
        keyboardController?.hide()
        scope.launch {
            isSearching = true
            searchResults = NominatimGeocoder.search(searchQuery)
            isSearching = false
        }
    }

    fun pickSearchResult(place: SearchPlace) {
        keyboardController?.hide()
        draft = draft.copy(
            latitude = place.latitude,
            longitude = place.longitude,
            name = draft.name.ifBlank { place.shortName },
            subtitle = place.displayName.substringAfter(",").trim().take(60)
        )
        val maxR = draft.zones.maxOfOrNull { it.radiusMeters } ?: 600.0
        animateTo(place.latitude, place.longitude, maxR)
        jumpPinTo(place.latitude, place.longitude)
        searchResults = emptyList()
    }

    LaunchedEffect(isLocating, userLocation?.timestampMs, pendingLocationRequestAt) {
        val requestedAt = pendingLocationRequestAt
        if (requestedAt != null && !isLocating) {
            val location = userLocation
            if (location != null && location.timestampMs >= requestedAt) {
                val maxR = draft.zones.maxOfOrNull { it.radiusMeters } ?: 600.0
                animateTo(location.latitude, location.longitude, maxR)
                jumpPinTo(location.latitude, location.longitude)
                draft = draft.copy(latitude = location.latitude, longitude = location.longitude)
            }
            pendingLocationRequestAt = null
        }
    }

    val advancedSummary = buildString {
        append(draft.category.label)
        append(" • ")
        append(if (draft.triggerDirection == TriggerDirection.ENTER) "Beim Betreten" else "Beim Verlassen")
        append(" • ")
        append(
            if (draft.audioRouting == AudioRoutingMode.SPEAKER_AND_HEADPHONES) {
                "Lautsprecher"
            } else {
                "Kopfhörer"
            }
        )
        append(" • ")
        append(
            when {
                draft.soundEnabled && draft.vibrateEnabled -> "Ton & Vibration"
                draft.soundEnabled -> "Nur Ton"
                draft.vibrateEnabled -> "Nur Vibration"
                else -> "Stumm"
            }
        )
    }

    Scaffold(
        containerColor = GeoColors.Background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (isNew) "Neuer GPS-Alarm" else "Alarm bearbeiten",
                        color = GeoColors.TextPrimary
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Zurück",
                            tint = GeoColors.TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = GeoColors.Surface)
            )
        },
        bottomBar = {
            Surface(
                color = GeoColors.Surface,
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        shape = RoundedCornerShape(percent = 50),
                        border = BorderStroke(1.dp, GeoColors.Outline),
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                    ) {
                        Text(
                            text = "Abbrechen",
                            color = GeoColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Button(
                        onClick = { onSave(currentPreset()) },
                        shape = RoundedCornerShape(percent = 50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GeoColors.Cyan,
                            contentColor = GeoColors.OnPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                    ) {
                        Icon(Icons.Default.Check, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Speichern", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { innerPadding ->
        // The map lives OUTSIDE the LazyColumn and is never disposed, so there
        // is exactly one persistent MapView for the whole editor lifetime.
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            PinnedEditorMapBox(
                modifier = if (mapFullscreen) {
                    Modifier.fillMaxWidth().weight(1f)
                } else {
                    Modifier.fillMaxWidth().height(if (mapCompact) 160.dp else 245.dp)
                },
                draft = draft,
                previewRadii = previewRadii,
                userLocation = userLocation,
                focusTarget = focusTarget,
                pinJump = pinJump,
                darkTiles = darkTiles,
                isOffline = isOffline,
                mapFullscreen = mapFullscreen,
                mapCompact = mapCompact,
                isLocating = isLocating,
                onRequestFocus = { lat, lon, radius -> animateTo(lat, lon, radius) },
                onPinCommit = { lat, lon -> draft = draft.copy(latitude = lat, longitude = lon) },
                onAutoSubtitle = { label ->
                    if (draft.subtitle.isBlank()) draft = draft.copy(subtitle = label)
                },
                onLiveAddress = { label -> liveAddress = label },
                onReverseLoading = { loading -> isReverseLoading = loading },
                onMyLocation = { requestCurrentLocation() },
                onToggleFullscreen = { mapFullscreen = !mapFullscreen },
                onToggleCompact = { mapCompact = !mapCompact }
            )

            if (!mapFullscreen) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Card 1: Ortssuche & Live-Adresse (OHNE MapView!)
                    item {
                        OneUiEditorCard(
                            title = "Ort suchen",
                            subtitle = "Suche einen Ort – der Pin wird mittig auf der Karte gesetzt. Du kannst die Karte auch ziehen oder antippen."
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Ort, Adresse oder 47.12, 11.56") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                                shape = RoundedCornerShape(16.dp),
                                leadingIcon = { Icon(Icons.Default.Search, null, tint = GeoColors.Cyan) },
                                trailingIcon = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (isSearching) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = GeoColors.Cyan
                                            )
                                        } else if (searchQuery.isNotBlank()) {
                                            IconButton(onClick = { submitSearch() }) {
                                                Text("Los", color = GeoColors.Cyan, fontWeight = FontWeight.Bold)
                                            }
                                            IconButton(onClick = {
                                                searchQuery = ""
                                                searchResults = emptyList()
                                            }) {
                                                Icon(Icons.Default.Close, null, tint = GeoColors.TextMuted)
                                            }
                                        }
                                    }
                                },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = GeoColors.Cyan,
                                    unfocusedBorderColor = GeoColors.Outline
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (searchResults.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(GeoColors.SurfaceElevated)
                                ) {
                                    searchResults.forEach { place ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { pickSearchResult(place) }
                                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                        ) {
                                            Text(
                                                text = place.shortName,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = GeoColors.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = place.displayName,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = GeoColors.TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        HorizontalDivider(color = GeoColors.Outline.copy(alpha = 0.5f))
                                    }
                                }
                            }

                            // Live-Adresse des Pins (debounced Reverse-Geocoding)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = GeoColors.SurfaceElevated,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isReverseLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = GeoColors.Cyan
                                        )
                                    } else {
                                        Icon(
                                            Icons.Default.LocationOn,
                                            null,
                                            tint = GeoColors.Cyan,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Aktueller Pin",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = GeoColors.TextMuted
                                        )
                                        Text(
                                            text = liveAddress
                                                ?: String.format(Locale.US, "%.5f, %.5f", draft.latitude, draft.longitude),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = GeoColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            val saveAreaOffline = onSaveAreaOffline
                            if (saveAreaOffline != null) {
                                OutlinedButton(
                                    onClick = {
                                        val maxR = draft.zones.maxOfOrNull { it.radiusMeters } ?: 600.0
                                        saveAreaOffline(draft.latitude, draft.longitude, maxR)
                                    },
                                    shape = RoundedCornerShape(percent = 50),
                                    border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.55f))
                                ) {
                                    Icon(
                                        Icons.Default.CloudDownload,
                                        null,
                                        tint = GeoColors.Cyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Bereich offline speichern", color = GeoColors.Cyan)
                                }
                            }
                        }
                    }

                    // Card 2: Name & Radien
                    item {
                        OneUiEditorCard(
                            title = "Name & Radien",
                            subtitle = "Haupt-Weckradius plus optional größere Vorwarn-Ringe um denselben Punkt."
                        ) {
                            OutlinedTextField(
                                value = draft.name,
                                onValueChange = { draft = draft.copy(name = it) },
                                label = { Text("Name (z. B. Hauptbahnhof)") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = GeoColors.Cyan,
                                    unfocusedBorderColor = GeoColors.Outline
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = draft.subtitle,
                                onValueChange = { draft = draft.copy(subtitle = it) },
                                label = { Text("Notiz / Adresse (optional)") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = GeoColors.Cyan,
                                    unfocusedBorderColor = GeoColors.Outline
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            draft.zones.forEachIndexed { idx, zone ->
                                key(zone.id) {
                                    RadiusZoneEditorCard(
                                        zone = zone,
                                        canDelete = draft.zones.size > 1,
                                        onUpdate = { updated ->
                                            val newZones = draft.zones.toMutableList()
                                            newZones[idx] = updated
                                            draft = draft.copy(zones = newZones)
                                        },
                                        onDelete = {
                                            val newZones = draft.zones.filterIndexed { i, _ -> i != idx }
                                            draft = draft.copy(zones = newZones)
                                            previewRadii.value = previewRadii.value - zone.id
                                        },
                                        onPreviewRadius = { zoneId, radius ->
                                            previewRadii.value = previewRadii.value + (zoneId to radius)
                                        },
                                        onPreviewClear = { zoneId ->
                                            previewRadii.value = previewRadii.value - zoneId
                                        }
                                    )
                                }
                            }

                            val canAddZone = draft.zones.size < MAX_ZONES
                            OutlinedButton(
                                onClick = {
                                    val maxCurrent = draft.zones.maxOfOrNull { it.radiusMeters } ?: 500.0
                                    val nextRadius = (maxCurrent + 1000.0).coerceAtMost(ABS_MAX_RADIUS)
                                    val newZone = RadiusZone(
                                        label = if (draft.zones.size == 1) "Vorwarnung" else "Ring ${draft.zones.size + 1}",
                                        radiusMeters = nextRadius,
                                        alertType = if (draft.zones.size == 1) ZoneAlertType.GENTLE_ALERT else ZoneAlertType.VIBRATE_ONLY
                                    )
                                    draft = draft.copy(zones = draft.zones + newZone)
                                    animateTo(draft.latitude, draft.longitude, nextRadius)
                                },
                                enabled = canAddZone,
                                shape = RoundedCornerShape(percent = 50),
                                border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Add, null, tint = GeoColors.Cyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (canAddZone) "Vorwarn-Ring hinzufügen" else "Max. $MAX_ZONES Ringe erreicht",
                                    color = if (canAddZone) GeoColors.Cyan else GeoColors.TextMuted
                                )
                            }
                        }
                    }

                    // Card 3: Wann wecken?
                    item {
                        OneUiEditorCard(
                            title = "Wann wecken?",
                            subtitle = "Lege fest, wie oft und zu welchen Zeiten der Alarm aktiv ist."
                        ) {
                            Text(
                                text = "Wiederholung",
                                style = MaterialTheme.typography.titleSmall,
                                color = GeoColors.TextSecondary
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RepeatMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = draft.repeatMode == mode,
                                        onClick = {
                                            draft = if (mode == RepeatMode.WEEKLY && draft.weekdays.isEmpty()) {
                                                draft.copy(repeatMode = mode, weekdays = DEFAULT_WEEKDAYS)
                                            } else {
                                                draft.copy(repeatMode = mode)
                                            }
                                        },
                                        label = { Text(mode.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = GeoColors.CyanDim,
                                            selectedLabelColor = GeoColors.Cyan
                                        )
                                    )
                                }
                            }

                            if (draft.repeatMode == RepeatMode.WEEKLY) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    listOf(
                                        1 to "Mo", 2 to "Di", 3 to "Mi", 4 to "Do",
                                        5 to "Fr", 6 to "Sa", 7 to "So"
                                    ).forEach { (isoDay, label) ->
                                        val selected = draft.weekdays.contains(isoDay)
                                        Surface(
                                            shape = CircleShape,
                                            color = if (selected) GeoColors.Cyan else GeoColors.SurfaceVariant,
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clickable {
                                                    val next = if (selected) {
                                                        draft.weekdays - isoDay
                                                    } else {
                                                        draft.weekdays + isoDay
                                                    }
                                                    // Auto-Guard: WEEKLY darf niemals 0 Tage haben
                                                    if (next.isNotEmpty()) {
                                                        draft = draft.copy(weekdays = next)
                                                    }
                                                }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) GeoColors.OnPrimary else GeoColors.TextSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    QuickDayChip("Mo–Fr") { draft = draft.copy(weekdays = setOf(1, 2, 3, 4, 5)) }
                                    QuickDayChip("Wochenende") { draft = draft.copy(weekdays = setOf(6, 7)) }
                                    QuickDayChip("Alle") { draft = draft.copy(weekdays = setOf(1, 2, 3, 4, 5, 6, 7)) }
                                }
                            }

                            HorizontalDivider(color = GeoColors.Outline.copy(alpha = 0.5f))

                            Text(
                                text = "Zeitbedingung",
                                style = MaterialTheme.typography.titleSmall,
                                color = GeoColors.TextSecondary
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TimeConditionMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = draft.timeMode == mode,
                                        onClick = { draft = draft.copy(timeMode = mode) },
                                        label = { Text(mode.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = GeoColors.AmberDim,
                                            selectedLabelColor = GeoColors.Amber
                                        )
                                    )
                                }
                            }

                            when (draft.timeMode) {
                                TimeConditionMode.ANYTIME -> {
                                    Text(
                                        text = "Der Alarm weckt dich rund um die Uhr, sobald du den gewählten Radius betrittst.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = GeoColors.TextSecondary
                                    )
                                }

                                TimeConditionMode.TIME_WINDOW -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        TimePickerButton(
                                            label = "Startzeit",
                                            hour = draft.startHour,
                                            minute = draft.startMinute,
                                            modifier = Modifier.weight(1f)
                                        ) { h, m ->
                                            draft = draft.copy(startHour = h, startMinute = m)
                                        }
                                        TimePickerButton(
                                            label = "Endzeit",
                                            hour = draft.endHour,
                                            minute = draft.endMinute,
                                            modifier = Modifier.weight(1f)
                                        ) { h, m ->
                                            draft = draft.copy(endHour = h, endMinute = m)
                                        }
                                    }
                                    Text(
                                        text = "GPS prüft nur innerhalb dieses Zeitfensters (auch über Mitternacht möglich, z. B. 22:30–05:00).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = GeoColors.TextSecondary
                                    )
                                }

                                TimeConditionMode.AT_TIME_IF_IN_AREA -> {
                                    TimePickerButton(
                                        label = "Uhrzeit für Alarm",
                                        hour = draft.startHour,
                                        minute = draft.startMinute,
                                        modifier = Modifier.fillMaxWidth()
                                    ) { h, m ->
                                        draft = draft.copy(startHour = h, startMinute = m)
                                    }
                                    Text(
                                        text = "Klingelt um ${formatTime(draft.startHour, draft.startMinute)} Uhr, aber nur dann, wenn du dich zu dieser Zeit im gewählten Radius befindest.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = GeoColors.TextSecondary
                                    )
                                }
                            }
                        }
                    }

                    // Card 4: Erweiterte Optionen (progressive disclosure)
                    item {
                        Card(
                            shape = RoundedCornerShape(26.dp),
                            colors = CardDefaults.cardColors(containerColor = GeoColors.Surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { advancedExpanded = !advancedExpanded }
                                        .padding(18.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Erweiterte Optionen",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = GeoColors.TextPrimary
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = advancedSummary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = GeoColors.TextSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = if (advancedExpanded) {
                                            Icons.Default.ExpandLess
                                        } else {
                                            Icons.Default.ExpandMore
                                        },
                                        contentDescription = if (advancedExpanded) "Zuklappen" else "Aufklappen",
                                        tint = GeoColors.TextMuted
                                    )
                                }

                                AnimatedVisibility(
                                    visible = advancedExpanded,
                                    enter = fadeIn() + expandVertically(),
                                    exit = fadeOut() + shrinkVertically()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .padding(horizontal = 18.dp)
                                            .padding(bottom = 18.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        HorizontalDivider(color = GeoColors.Outline.copy(alpha = 0.5f))

                                        Text(
                                            text = "Kategorie",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = GeoColors.TextSecondary
                                        )
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            AlarmCategory.entries.forEach { cat ->
                                                FilterChip(
                                                    selected = draft.category == cat,
                                                    onClick = { draft = draft.copy(category = cat) },
                                                    label = { Text(cat.label) },
                                                    leadingIcon = {
                                                        Icon(categoryIcon(cat), null, modifier = Modifier.size(16.dp))
                                                    },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = GeoColors.CyanDim,
                                                        selectedLabelColor = GeoColors.Cyan,
                                                        selectedLeadingIconColor = GeoColors.Cyan
                                                    )
                                                )
                                            }
                                        }

                                        Text(
                                            text = "Profil-Gruppe",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = GeoColors.TextSecondary
                                        )
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf("Hinfahrt", "Rückfahrt", "Schule", "Freizeit").forEach { group ->
                                                val selected = draft.profileGroup.trim().equals(group, ignoreCase = true)
                                                FilterChip(
                                                    selected = selected,
                                                    onClick = {
                                                        draft = draft.copy(
                                                            profileGroup = if (selected) "" else group
                                                        )
                                                    },
                                                    label = { Text(group) },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = GeoColors.CyanDim,
                                                        selectedLabelColor = GeoColors.Cyan
                                                    )
                                                )
                                            }
                                        }
                                        OutlinedTextField(
                                            value = draft.profileGroup,
                                            onValueChange = { draft = draft.copy(profileGroup = it) },
                                            label = { Text("Eigene Gruppe (optional)") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = GeoColors.Cyan,
                                                unfocusedBorderColor = GeoColors.Outline
                                            ),
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        Text(
                                            text = "Auslöser-Richtung",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = GeoColors.TextSecondary
                                        )
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf(TriggerDirection.ENTER, TriggerDirection.EXIT).forEach { direction ->
                                                FilterChip(
                                                    selected = draft.triggerDirection == direction,
                                                    onClick = { draft = draft.copy(triggerDirection = direction) },
                                                    label = { Text(direction.label) },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = GeoColors.CyanDim,
                                                        selectedLabelColor = GeoColors.Cyan
                                                    )
                                                )
                                            }
                                        }

                                        Text(
                                            text = "Kopfhörer-Modus",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = GeoColors.TextSecondary
                                        )
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf(
                                                AudioRoutingMode.SPEAKER_AND_HEADPHONES,
                                                AudioRoutingMode.HEADPHONES_ONLY_IF_CONNECTED
                                            ).forEach { mode ->
                                                FilterChip(
                                                    selected = draft.audioRouting == mode,
                                                    onClick = { draft = draft.copy(audioRouting = mode) },
                                                    label = { Text(mode.label) },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = GeoColors.CyanDim,
                                                        selectedLabelColor = GeoColors.Cyan
                                                    )
                                                )
                                            }
                                        }

                                        ToggleOptionRow("Weckton abspielen", draft.soundEnabled) {
                                            draft = draft.copy(soundEnabled = it)
                                        }
                                        ToggleOptionRow("Starke Vibration", draft.vibrateEnabled) {
                                            draft = draft.copy(vibrateEnabled = it)
                                        }
                                        ToggleOptionRow("Lautstärke sanft ansteigend (Crescendo)", draft.crescendoEnabled) {
                                            draft = draft.copy(crescendoEnabled = it)
                                        }

                                        Text(
                                            text = "Sicherheits-Timer (Fallback)",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = GeoColors.TextSecondary
                                        )
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf(null, 15, 30, 45, 60).forEach { minutes ->
                                                FilterChip(
                                                    selected = draft.fallbackTimerMinutes == minutes,
                                                    onClick = { draft = draft.copy(fallbackTimerMinutes = minutes) },
                                                    label = { Text(if (minutes == null) "Aus" else "$minutes Min") },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = GeoColors.AmberDim,
                                                        selectedLabelColor = GeoColors.Amber
                                                    )
                                                )
                                            }
                                        }
                                        Text(
                                            text = draft.fallbackTimerMinutes?.let { minutes ->
                                                "Weckt sicher nach $minutes Min, falls GPS komplett ausfällt."
                                            } ?: "Aus – bei komplettem GPS-Ausfall wird nicht geweckt.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = GeoColors.TextSecondary
                                        )
                                        ToggleOptionRow(
                                            label = "Sprachansage (TTS)",
                                            subtitle = "Liest beim Wecken den Namen der Haltestelle vor",
                                            checked = draft.speakAnnouncement
                                        ) {
                                            draft = draft.copy(speakAnnouncement = it)
                                        }

                                        OutlinedButton(
                                            onClick = { onPickRingtone(effectiveRingtone) },
                                            shape = RoundedCornerShape(percent = 50),
                                            border = BorderStroke(1.dp, GeoColors.Outline),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Default.MusicNote, null, tint = GeoColors.Cyan, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = if (effectiveRingtone != null) "Klingelton ändern" else "System-Weckton wählen",
                                                color = GeoColors.TextPrimary
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { onTestAlarm(currentPreset()) },
                                            shape = RoundedCornerShape(percent = 50),
                                            border = BorderStroke(1.dp, GeoColors.Amber.copy(alpha = 0.6f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Default.NotificationsActive, null, tint = GeoColors.Amber, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Alarm testen", color = GeoColors.Amber)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        }
    }
}

/**
 * The single persistent map of the editor, pinned OUTSIDE the LazyColumn.
 * Center-crosshair mode: the pin stays fixed in the middle of the box while
 * the map pans underneath it. Pin coordinates live in local state while
 * dragging, so a map pan never recomposes the editor cards; [onPinCommit]
 * is only invoked when the finger is lifted.
 */
@Composable
private fun PinnedEditorMapBox(
    modifier: Modifier = Modifier,
    draft: GeoAlarmPreset,
    previewRadii: State<Map<String, Double>>,
    userLocation: LocationSample?,
    focusTarget: MapFocusTarget?,
    pinJump: Triple<Double, Double, Int>?,
    darkTiles: Boolean,
    isOffline: Boolean,
    mapFullscreen: Boolean,
    mapCompact: Boolean,
    isLocating: Boolean,
    onRequestFocus: (Double, Double, Double) -> Unit,
    onPinCommit: (Double, Double) -> Unit,
    onAutoSubtitle: (String) -> Unit,
    onLiveAddress: (String?) -> Unit,
    onReverseLoading: (Boolean) -> Unit,
    onMyLocation: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onToggleCompact: () -> Unit
) {
    var pinLat by remember { mutableDoubleStateOf(draft.latitude) }
    var pinLon by remember { mutableDoubleStateOf(draft.longitude) }
    var isMapDragging by remember { mutableStateOf(false) }
    var reverseLabel by remember { mutableStateOf<String?>(null) }
    var isReverseLoading by remember { mutableStateOf(false) }
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }

    // External pin jumps (search result picked / "Mein Standort")
    LaunchedEffect(pinJump) {
        pinJump?.let { (lat, lon, _) ->
            pinLat = lat
            pinLon = lon
        }
    }

    // Debounced reverse geocoding of the pin. Every pin movement restarts
    // this effect, which automatically cancels the previous request.
    LaunchedEffect(pinLat, pinLon) {
        delay(REVERSE_DEBOUNCE_MS)
        val lat = pinLat
        val lon = pinLon
        isReverseLoading = true
        onReverseLoading(true)
        val label = NominatimGeocoder.reverse(lat, lon)
        if (pinLat == lat && pinLon == lon) {
            reverseLabel = label
            onLiveAddress(label)
            if (label != null) onAutoSubtitle(label)
        }
        isReverseLoading = false
        onReverseLoading(false)
    }

    // Read here (inside this composable only) so slider previews at 120 Hz
    // recompose just the map box, not the whole editor.
    val preview = previewRadii.value
    val editorZones = remember(draft.zones, preview) {
        draft.zones.map { zone -> preview[zone.id]?.let { zone.copy(radiusMeters = it) } ?: zone }
    }
    val currentMaxRadius = editorZones.maxOfOrNull { it.radiusMeters } ?: 600.0

    val pinLift by animateDpAsState(
        targetValue = if (isMapDragging) (-30).dp else (-22).dp,
        label = "pinLift"
    )

    Box(modifier = modifier.clip(RoundedCornerShape(20.dp))) {
        GeoOsmMapView(
            modifier = Modifier.fillMaxSize(),
            editorCenter = GeoPoint(pinLat, pinLon),
            editorZones = editorZones,
            userLocation = userLocation,
            focusTarget = focusTarget,
            centerPinMode = true,
            showEditorMarker = false,
            darkTiles = darkTiles,
            isOffline = isOffline,
            onCenterChanged = { pt, dragging ->
                pinLat = pt.latitude
                pinLon = pt.longitude
                isMapDragging = dragging
                if (!dragging) {
                    onPinCommit(pt.latitude, pt.longitude)
                }
            },
            mapControllerRef = { mapViewRef = it },
            onMapTap = { pt -> onRequestFocus(pt.latitude, pt.longitude, currentMaxRadius) }
        )

        // Fixed center-crosshair pin with shadow dot; lifts while dragging
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(GeoColors.TextPrimary.copy(alpha = 0.4f))
            )
            Icon(
                imageVector = Icons.Default.LocationOn,
                contentDescription = null,
                tint = GeoColors.Cyan,
                modifier = Modifier
                    .size(44.dp)
                    .offset(y = pinLift)
            )
        }

        // Top-left: live address / coordinates pill
        Surface(
            shape = RoundedCornerShape(percent = 50),
            color = GeoColors.Background.copy(alpha = 0.88f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .widthIn(max = 240.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isReverseLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = GeoColors.Cyan
                    )
                } else {
                    Icon(
                        Icons.Default.LocationOn,
                        null,
                        tint = GeoColors.Cyan,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = reverseLabel ?: String.format(Locale.US, "%.5f, %.5f", pinLat, pinLon),
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Top-right: compact toggle + fullscreen toggle
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!mapFullscreen) {
                IconButton(
                    onClick = onToggleCompact,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(GeoColors.Background.copy(alpha = 0.88f))
                ) {
                    Icon(
                        imageVector = if (mapCompact) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                        contentDescription = if (mapCompact) "Karte vergrößern" else "Karte verkleinern",
                        tint = GeoColors.Cyan
                    )
                }
            }
            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(GeoColors.Background.copy(alpha = 0.88f))
            ) {
                Icon(
                    imageVector = if (mapFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    contentDescription = if (mapFullscreen) "Vollbild schließen" else "Vollbild",
                    tint = GeoColors.Cyan
                )
            }
        }

        // Right-middle: + / − zoom buttons
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = { mapViewRef?.controller?.zoomIn() },
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(GeoColors.Background.copy(alpha = 0.88f))
            ) {
                Icon(Icons.Default.Add, contentDescription = "Vergrößern", tint = GeoColors.Cyan)
            }
            IconButton(
                onClick = { mapViewRef?.controller?.zoomOut() },
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(GeoColors.Background.copy(alpha = 0.88f))
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Verkleinern", tint = GeoColors.Cyan)
            }
        }

        // Bottom-left: Mein Standort
        CurrentLocationMapButton(
            isLocating = isLocating,
            onClick = onMyLocation,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp)
        )

        // Bottom-right: Auf Kreis zoomen
        Surface(
            shape = RoundedCornerShape(percent = 50),
            color = GeoColors.Background.copy(alpha = 0.88f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .clickable { onRequestFocus(pinLat, pinLon, currentMaxRadius) }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.ZoomOutMap,
                    contentDescription = null,
                    tint = GeoColors.Cyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Auf Kreis zoomen",
                    color = GeoColors.Cyan,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun OneUiEditorCard(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = GeoColors.Surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = GeoColors.TextPrimary
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = GeoColors.TextSecondary
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun RadiusZoneEditorCard(
    zone: RadiusZone,
    canDelete: Boolean,
    onUpdate: (RadiusZone) -> Unit,
    onDelete: () -> Unit,
    onPreviewRadius: (String, Double) -> Unit,
    onPreviewClear: (String) -> Unit
) {
    val accent = zoneComposeColor(zone.alertType)
    // Local slider state: 120 Hz drags only recompose this card, never the
    // whole editor. The draft is only committed in onValueChangeFinished.
    var sliderPos by remember(zone.id) { mutableFloatStateOf(radiusToSlider(zone.radiusMeters)) }
    var meterText by remember(zone.id) {
        mutableStateOf(zone.radiusMeters.roundToInt().toString())
    }
    var isMeterFocused by remember(zone.id) { mutableStateOf(false) }

    // Sync local display state when the committed radius changes from
    // outside (chips, ±50 m buttons). Never clobber the meter field while
    // the user is typing in it — that was the old recomposition loop.
    LaunchedEffect(zone.radiusMeters) {
        sliderPos = radiusToSlider(zone.radiusMeters)
        if (!isMeterFocused && meterText.toDoubleOrNull() != zone.radiusMeters) {
            meterText = zone.radiusMeters.roundToInt().toString()
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = GeoColors.SurfaceElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = zone.label,
                    onValueChange = { onUpdate(zone.copy(label = it)) },
                    label = { Text("Bezeichnung") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = GeoColors.Outline
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatDistance(zone.radiusMeters),
                    style = MaterialTheme.typography.titleMedium,
                    color = accent,
                    fontWeight = FontWeight.Bold
                )
                if (canDelete) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Entfernen", tint = GeoColors.Coral)
                    }
                }
            }

            // Smooth quadratic slider (50 m .. 15 km) with local state +
            // lightweight circle preview; commit only on release
            Slider(
                value = sliderPos,
                onValueChange = { v ->
                    sliderPos = v
                    val radius = sliderToRadius(v)
                    onPreviewRadius(zone.id, radius)
                    if (!isMeterFocused) {
                        meterText = radius.roundToInt().toString()
                    }
                },
                onValueChangeFinished = {
                    val radius = sliderToRadius(sliderPos)
                    onUpdate(zone.copy(radiusMeters = radius))
                    onPreviewClear(zone.id)
                },
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = GeoColors.Outline
                ),
                modifier = Modifier.fillMaxWidth()
            )

            // Exact meter adjustment row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = {
                        val next = (zone.radiusMeters - 50.0).coerceIn(MIN_RADIUS, ABS_MAX_RADIUS)
                        onUpdate(zone.copy(radiusMeters = next))
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(GeoColors.SurfaceVariant)
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "-50 m", tint = GeoColors.TextPrimary)
                }

                OutlinedTextField(
                    value = meterText,
                    onValueChange = { text ->
                        meterText = text.filter { it.isDigit() }
                        val parsed = meterText.toDoubleOrNull()
                        if (parsed != null && parsed in MIN_RADIUS..ABS_MAX_RADIUS) {
                            onUpdate(zone.copy(radiusMeters = parsed))
                        }
                    },
                    label = { Text("Meter (50–15000)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = GeoColors.Outline
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { isMeterFocused = it.isFocused }
                )

                IconButton(
                    onClick = {
                        val next = (zone.radiusMeters + 50.0).coerceIn(MIN_RADIUS, ABS_MAX_RADIUS)
                        onUpdate(zone.copy(radiusMeters = next))
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(GeoColors.SurfaceVariant)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "+50 m", tint = GeoColors.TextPrimary)
                }
            }

            // Quick radius chips
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    150.0 to "150 m",
                    300.0 to "300 m",
                    500.0 to "500 m",
                    1000.0 to "1 km",
                    2000.0 to "2 km"
                ).forEach { (presetR, label) ->
                    val selected = zone.radiusMeters == presetR
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdate(zone.copy(radiusMeters = presetR)) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.22f),
                            selectedLabelColor = accent
                        )
                    )
                }
            }

            // Alert type selector
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ZoneAlertType.entries.forEach { type ->
                    val c = zoneComposeColor(type)
                    FilterChip(
                        selected = zone.alertType == type,
                        onClick = { onUpdate(zone.copy(alertType = type)) },
                        label = { Text(type.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.copy(alpha = 0.22f),
                            selectedLabelColor = c
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun CurrentLocationMapButton(
    isLocating: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(percent = 50),
        color = GeoColors.Background.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.5f)),
        modifier = modifier.clickable(enabled = !isLocating) { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isLocating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = GeoColors.Cyan
                )
            } else {
                Icon(
                    Icons.Default.MyLocation,
                    contentDescription = null,
                    tint = GeoColors.Cyan,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Mein Standort",
                color = GeoColors.Cyan,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun QuickDayChip(label: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(percent = 50),
        color = GeoColors.SurfaceVariant,
        modifier = Modifier.clickable { onClick() }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = GeoColors.Cyan,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun TimePickerButton(
    label: String,
    hour: Int,
    minute: Int,
    modifier: Modifier = Modifier,
    onTimeSelected: (Int, Int) -> Unit
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = GeoColors.SurfaceElevated,
        border = BorderStroke(1.dp, GeoColors.Outline),
        modifier = modifier.clickable {
            TimePickerDialog(
                context,
                { _, selectedHour, selectedMinute ->
                    onTimeSelected(selectedHour, selectedMinute)
                },
                hour,
                minute,
                true
            ).show()
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(label, style = MaterialTheme.typography.labelSmall, color = GeoColors.TextMuted)
                Text(
                    text = "${formatTime(hour, minute)} Uhr",
                    style = MaterialTheme.typography.titleMedium,
                    color = GeoColors.Amber,
                    fontWeight = FontWeight.Bold
                )
            }
            Icon(Icons.Default.Schedule, null, tint = GeoColors.Amber, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ToggleOptionRow(
    label: String,
    checked: Boolean,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = GeoColors.TextPrimary
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = GeoColors.TextSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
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
