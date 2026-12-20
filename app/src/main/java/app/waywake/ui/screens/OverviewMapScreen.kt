// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.waywake.model.GeoAlarmPreset
import app.waywake.model.LiveTrackingState
import app.waywake.model.formatDistance
import app.waywake.ui.components.GeoOsmMapView
import app.waywake.ui.components.MapFocusTarget
import app.waywake.ui.components.MapLiftOverlay
import app.waywake.ui.theme.GeoColors
import org.osmdroid.views.MapView

@Composable
fun OverviewMapScreen(
    presets: List<GeoAlarmPreset>,
    liveState: LiveTrackingState,
    onTogglePreset: (String, Boolean) -> Unit,
    onEditPreset: (GeoAlarmPreset) -> Unit,
    onRefreshLocation: () -> Unit,
    isLocating: Boolean = false,
    darkTiles: Boolean = false,
    skiLifts: List<MapLiftOverlay> = emptyList(),
    skiAlertRadiusMeters: Double = 130.0
) {
    var nonce by remember { mutableIntStateOf(0) }
    var focusTarget by remember { mutableStateOf<MapFocusTarget?>(null) }
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    val activeCount = presets.count { it.isEnabled }

    Box(modifier = Modifier.fillMaxSize().background(GeoColors.Background)) {
        GeoOsmMapView(
            modifier = Modifier.fillMaxSize(),
            presets = presets,
            userLocation = liveState.lastLocation,
            focusTarget = focusTarget,
            darkTiles = darkTiles,
            skiLifts = skiLifts,
            skiAlertRadiusMeters = skiAlertRadiusMeters,
            mapControllerRef = { mapViewRef = it },
            onPresetTap = { preset ->
                nonce += 1
                val maxR = preset.zones.maxOfOrNull { it.radiusMeters } ?: 800.0
                focusTarget = MapFocusTarget(preset.latitude, preset.longitude, maxR, nonce)
            }
        )

        // Dezente + / − Zoom-Buttons am rechten Rand
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = GeoColors.Surface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, GeoColors.Outline.copy(alpha = 0.7f)),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .size(38.dp)
                    .clickable { mapViewRef?.controller?.zoomIn() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = "Vergrößern",
                        tint = GeoColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = GeoColors.Surface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, GeoColors.Outline.copy(alpha = 0.7f)),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .size(38.dp)
                    .clickable { mapViewRef?.controller?.zoomOut() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Remove,
                        contentDescription = "Verkleinern",
                        tint = GeoColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Surface(
            shape = CircleShape,
            color = GeoColors.Surface.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, GeoColors.Outline.copy(alpha = 0.8f)),
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (activeCount > 0) GeoColors.Mint else GeoColors.TextMuted)
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    text = "$activeCount von ${presets.size} Alarmen aktiv",
                    style = MaterialTheme.typography.labelMedium,
                    color = GeoColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        FloatingActionButton(
            onClick = {
                val loc = liveState.lastLocation
                if (loc != null) {
                    nonce += 1
                    focusTarget = MapFocusTarget(loc.latitude, loc.longitude, 900.0, nonce)
                }
                onRefreshLocation()
            },
            shape = CircleShape,
            containerColor = GeoColors.Cyan,
            contentColor = GeoColors.OnPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = 16.dp,
                    bottom = if (presets.isNotEmpty()) 170.dp else 24.dp
                )
                .height(56.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLocating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = GeoColors.OnPrimary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = null,
                        tint = GeoColors.OnPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Mein Standort",
                    color = GeoColors.OnPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (presets.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                presets.forEach { preset ->
                    val dist = liveState.distancesByPresetId[preset.id]
                    val maxR = preset.zones.maxOfOrNull { it.radiusMeters } ?: 800.0
                    Card(
                        shape = RoundedCornerShape(26.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = GeoColors.Surface.copy(alpha = 0.96f)
                        ),
                        border = if (preset.isEnabled) {
                            BorderStroke(1.dp, GeoColors.Cyan.copy(alpha = 0.38f))
                        } else {
                            null
                        },
                        modifier = Modifier
                            .width(280.dp)
                            .clickable {
                                nonce += 1
                                focusTarget = MapFocusTarget(
                                    preset.latitude,
                                    preset.longitude,
                                    maxR,
                                    nonce
                                )
                            }
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = categoryIcon(preset.category),
                                    contentDescription = null,
                                    tint = if (preset.isEnabled) GeoColors.Cyan else GeoColors.TextMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = preset.name.ifBlank { "Alarm" },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = GeoColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = preset.isEnabled,
                                    onCheckedChange = { onTogglePreset(preset.id, it) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = GeoColors.OnPrimary,
                                        checkedTrackColor = GeoColors.Cyan,
                                        uncheckedThumbColor = GeoColors.TextMuted,
                                        uncheckedTrackColor = GeoColors.SurfaceVariant
                                    ),
                                    modifier = Modifier
                                        .width(56.dp)
                                        .height(36.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = buildString {
                                        if (dist != null) {
                                            append(formatDistance(dist))
                                            append(" • ")
                                        }
                                        append(
                                            preset.zones.sortedBy { it.radiusMeters }
                                                .joinToString(" / ") { formatDistance(it.radiusMeters) }
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = GeoColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onEditPreset(preset) },
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Bearbeiten",
                                        tint = GeoColors.Cyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
