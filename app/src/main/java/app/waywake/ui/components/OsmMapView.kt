// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.ui.components

import android.annotation.SuppressLint
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Color as AndroidColor
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.waywake.model.GeoAlarmPreset
import app.waywake.model.LocationSample
import app.waywake.model.RadiusZone
import app.waywake.model.ZoneAlertType
import app.waywake.model.formatDistance
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class MapFocusTarget(
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double,
    val nonce: Int
)

/**
 * Lightweight UI model for a ski lift drawn on the map. Step 3 fills this
 * from `app.waywake.model.SkiLift` once Worker 2 lands it.
 */
data class MapLiftOverlay(
    val id: String,
    val name: String,
    val bottomLat: Double,
    val bottomLon: Double,
    val topLat: Double,
    val topLon: Double,
    val isGondolaOrCable: Boolean
)

private data class PresetOverlaySignature(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val isEnabled: Boolean,
    val zones: List<RadiusZone>
)

private data class SkiLiftSignature(
    val id: String,
    val name: String,
    val bottomLat: Double,
    val bottomLon: Double,
    val topLat: Double,
    val topLon: Double,
    val isGondolaOrCable: Boolean
)

/**
 * Compares only plain data values (never lambdas), so unchanged input never
 * triggers an overlay rebuild.
 */
private data class OverlaySignature(
    val presets: List<PresetOverlaySignature>,
    val editorLatitude: Double?,
    val editorLongitude: Double?,
    val editorZones: List<RadiusZone>,
    val showEditorMarker: Boolean,
    val userLatitude: Double?,
    val userLongitude: Double?,
    val userAccuracyMeters: Float?,
    val skiLifts: List<SkiLiftSignature>,
    val skiAlertRadiusMeters: Double
)

private data class MarkerIconCache(
    val user: GradientDrawable,
    val presetEnabled: GradientDrawable,
    val presetDisabled: GradientDrawable,
    val editor: GradientDrawable,
    val skiSummit: GradientDrawable
)

fun zoneColorStroke(alertType: ZoneAlertType): Int = when (alertType) {
    ZoneAlertType.FULL_ALARM -> AndroidColor.parseColor("#FF5252")
    ZoneAlertType.GENTLE_ALERT -> AndroidColor.parseColor("#FFAB40")
    ZoneAlertType.VIBRATE_ONLY -> AndroidColor.parseColor("#3E91FF")
}

fun zoneColorFill(alertType: ZoneAlertType): Int = when (alertType) {
    ZoneAlertType.FULL_ALARM -> AndroidColor.parseColor("#26FF5252")
    ZoneAlertType.GENTLE_ALERT -> AndroidColor.parseColor("#2BFFAB40")
    ZoneAlertType.VIBRATE_ONLY -> AndroidColor.parseColor("#263E91FF")
}

private const val ACCURACY_FILL = "#223E91FF"
private const val ACCURACY_STROKE = "#663E91FF"
private const val CONNECTION_COLOR = "#553E91FF"
private const val LIFT_CABLE_COLOR = "#B388FF"
private const val LIFT_CHAIR_COLOR = "#40C4FF"
private const val SKI_ALERT_FILL = "#26FFAB40"
private const val SKI_ALERT_STROKE = "#66FFAB40"

private fun makeCircleDrawable(fillColor: Int, strokeColor: Int, strokePx: Int, sizePx: Int): GradientDrawable {
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fillColor)
        setStroke(strokePx, strokeColor)
        setSize(sizePx, sizePx)
    }
}

/**
 * Hue-preserving dark-mode filter for map tiles: RGB inversion shifts every
 * hue by 180° while inverting lightness, so a 180° hue-rotation afterwards
 * restores the original hues and leaves a pure lightness inversion
 * (white/beige map becomes dark, colored features keep their hue).
 * A subtle contrast/brightness tuning finishes the AMOLED look.
 */
private fun buildDarkTileColorFilter(): ColorMatrixColorFilter {
    val invert = ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        )
    )
    val hueRotate180 = ColorMatrix(
        floatArrayOf(
            -0.574f, 1.43f, 0f, 0f, 0f,
            0.426f, 0.43f, 0.144f, 0f, 0f,
            0.426f, 1.43f, -0.856f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    )
    // setConcat(a, b) = a × b, applied as a(b(color)): invert first,
    // then rotate the hue back by 180°.
    val lightnessInvert = ColorMatrix()
    lightnessInvert.setConcat(hueRotate180, invert)

    val tuning = ColorMatrix(
        floatArrayOf(
            1.06f, 0f, 0f, 0f, -10f,
            0f, 1.06f, 0f, 0f, -10f,
            0f, 0f, 1.06f, 0f, -10f,
            0f, 0f, 0f, 1f, 0f
        )
    )
    val result = ColorMatrix()
    result.setConcat(tuning, lightnessInvert)
    return ColorMatrixColorFilter(result)
}

/**
 * Fast geodesic circle as a closed ring of [segments] points, without the
 * `Polygon.pointsAsCircle` overhead. `cos(lat)` is clamped to 0.15 so polar
 * regions cannot blow up the longitude delta.
 */
fun fastCirclePoints(
    lat: Double,
    lon: Double,
    radiusMeters: Double,
    segments: Int = 48
): List<GeoPoint> {
    val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.15)
    val dLat = radiusMeters / 111_320.0
    val dLon = radiusMeters / (111_320.0 * cosLat)
    val points = ArrayList<GeoPoint>(segments + 1)
    for (i in 0 until segments) {
        val angle = 2.0 * PI * i / segments
        points.add(GeoPoint(lat + dLat * sin(angle), lon + dLon * cos(angle)))
    }
    val first = points[0]
    points.add(GeoPoint(first.latitude, first.longitude)) // close the ring
    return points
}

/**
 * Zooms/centers the map so a circle of [radiusMeters] around (lat, lon) fits
 * the viewport. Pure math (log2 against the pixel scale at zoom 0), never
 * `zoomToBoundingBox(..., animated = true)` — that call deadlocks osmdroid
 * 6.1.20 during rapid editor updates. Safe to call any time: it no-ops while
 * the view is not laid out yet.
 */
fun safeZoomToRadius(
    map: MapView,
    lat: Double,
    lon: Double,
    radiusMeters: Double,
    animated: Boolean
) {
    if (!lat.isFinite() || !lon.isFinite() || !radiusMeters.isFinite() || radiusMeters <= 0.0) return
    if (!map.isLaidOut || map.width < 120 || map.height < 120) return
    val spanMeters = max(radiusMeters * 2.8, 350.0)
    val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.15)
    // meters per pixel at zoom z ~= 156543.03392 * cos(lat) / 2^z
    val mppAtZoom0 = 156543.03392 * cosLat
    val zoomW = log2(map.width.toDouble() * mppAtZoom0 / spanMeters)
    val zoomH = log2(map.height.toDouble() * mppAtZoom0 / spanMeters)
    val zoom = min(zoomW, zoomH).coerceIn(4.0, 18.5)
    val point = GeoPoint(lat, lon)
    map.controller.setZoom(zoom)
    if (animated) {
        map.controller.animateTo(point)
    } else {
        map.controller.setCenter(point)
    }
}

/**
 * Retries [safeZoomToRadius] until the view is laid out (bounded), so initial
 * camera moves never get lost when fired from a Compose update block.
 */
private fun focusWhenReady(
    map: MapView,
    lat: Double,
    lon: Double,
    radiusMeters: Double,
    animated: Boolean,
    attempt: Int = 0
) {
    if (attempt > 25) return
    if (map.isLaidOut && map.width >= 120 && map.height >= 120) {
        safeZoomToRadius(map, lat, lon, radiusMeters, animated)
    } else {
        map.postDelayed({ focusWhenReady(map, lat, lon, radiusMeters, animated, attempt + 1) }, 100)
    }
}

private fun withAlpha(color: Int, factor: Float): Int = AndroidColor.argb(
    (AndroidColor.alpha(color) * factor).toInt(),
    AndroidColor.red(color),
    AndroidColor.green(color),
    AndroidColor.blue(color)
)

/**
 * A polygon that never swallows taps: no info window and a click listener that
 * returns false, so taps inside the circle fall through to the
 * [MapEventsOverlay] at the bottom of the overlay stack.
 */
private fun newTapThroughPolygon(map: MapView): Polygon = Polygon(map).apply {
    infoWindow = null
    setOnClickListener { _, _, _ -> false }
}

private fun newTapThroughPolyline(map: MapView): Polyline = Polyline(map).apply {
    infoWindow = null
    setOnClickListener { _, _, _ -> false }
}

/**
 * Owns every overlay of one [MapView] for its whole lifetime. Overlays are
 * created once and then patched in place (points / position / colors), so
 * `map.overlays.clear()` is never called and no overlay is ever destroyed
 * while the map lives. The [MapEventsOverlay] tap layer is added exactly once
 * at the bottom (index 0).
 */
private class MapOverlayController {
    private var map: MapView? = null
    private var tapOverlay: MapEventsOverlay? = null
    private var mapListener: MapListener? = null
    private var isUserDragging = false
    private var movedSinceDown = false
    private var lastReportedLat = Double.NaN
    private var lastReportedLon = Double.NaN

    var userAccuracyCircle: Polygon? = null
    var userMarker: Marker? = null
    val connectionPolylines = mutableListOf<Polyline>()
    val presetPolygons = mutableListOf<Polygon>()
    val presetMarkers = mutableListOf<Marker>()
    val editorZonePolygons = mutableListOf<Polygon>()
    var editorCenterMarker: Marker? = null
    val skiLiftLines = mutableListOf<Polyline>()
    val skiSummitCircles = mutableListOf<Polygon>()
    val skiSummitMarkers = mutableListOf<Marker>()

    fun attach(
        map: MapView,
        tapHandler: State<((GeoPoint) -> Unit)?>,
        centerHandler: State<((GeoPoint, Boolean) -> Unit)?>
    ) {
        this.map = map
        if (tapOverlay == null) {
            val created = MapEventsOverlay(object : MapEventsReceiver {
                override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                    val handler = tapHandler.value ?: return false
                    handler(p)
                    return true
                }

                override fun longPressHelper(p: GeoPoint): Boolean {
                    val handler = tapHandler.value ?: return false
                    handler(p)
                    return true
                }
            })
            tapOverlay = created
            if (!map.overlays.contains(created)) {
                map.overlays.add(0, created)
            }
        }
        if (mapListener == null) {
            val listener = object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean {
                    reportCenter(centerHandler.value, force = false)
                    return false
                }

                override fun onZoom(event: ZoomEvent?): Boolean {
                    reportCenter(centerHandler.value, force = false)
                    return false
                }
            }
            mapListener = listener
            map.addMapListener(listener)
        }
    }

    fun detach(map: MapView) {
        mapListener?.let { map.removeMapListener(it) }
        mapListener = null
        tapOverlay = null
        this.map = null
    }

    /**
     * Tracks drag state from raw touch events (called from the view's
     * OnTouchListener, which still returns false so osmdroid handles the
     * gesture itself).
     */
    fun onTouch(event: MotionEvent, centerHandler: ((GeoPoint, Boolean) -> Unit)?) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isUserDragging = true
                movedSinceDown = false
            }
            MotionEvent.ACTION_MOVE -> {
                isUserDragging = true
                movedSinceDown = true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isUserDragging = false
                if (movedSinceDown) {
                    // finger lifted after a real drag: always emit the final
                    // center with isDragging = false
                    reportCenter(centerHandler, force = true)
                }
                movedSinceDown = false
            }
        }
    }

    private fun reportCenter(handler: ((GeoPoint, Boolean) -> Unit)?, force: Boolean) {
        if (handler == null) return
        val map = map ?: return
        val center = map.mapCenter
        val lat = center.latitude
        val lon = center.longitude
        if (!lat.isFinite() || !lon.isFinite()) return
        val moved = abs(lat - lastReportedLat) > 0.00001 || abs(lon - lastReportedLon) > 0.00001
        if (force || moved) {
            lastReportedLat = lat
            lastReportedLon = lon
            handler(GeoPoint(lat, lon), isUserDragging)
        }
    }

    private fun <T : Overlay> syncList(
        map: MapView,
        list: MutableList<T>,
        count: Int,
        create: () -> T,
        update: (T, Int) -> Unit
    ) {
        while (list.size > count) {
            val removed = list.removeAt(list.size - 1)
            map.overlays.remove(removed)
        }
        while (list.size < count) {
            val created = create()
            list.add(created)
            map.overlays.add(created)
        }
        for (i in 0 until list.size) {
            update(list[i], i)
        }
    }

    private fun removeOverlay(map: MapView, overlay: Overlay?) {
        if (overlay != null) {
            map.overlays.remove(overlay)
        }
    }

    fun syncOverlays(
        map: MapView,
        presets: List<GeoAlarmPreset>,
        editorCenter: GeoPoint?,
        editorZones: List<RadiusZone>,
        showEditorMarker: Boolean,
        userLocation: LocationSample?,
        skiLifts: List<MapLiftOverlay>,
        skiAlertRadiusMeters: Double,
        icons: MarkerIconCache,
        presetTapHandler: State<((GeoAlarmPreset) -> Unit)?>
    ) {
        syncUser(map, userLocation, icons)
        syncConnections(map, userLocation, presets)
        syncPresets(map, presets, icons, presetTapHandler)
        syncEditor(map, editorCenter, editorZones, showEditorMarker, icons)
        syncSkiLifts(map, skiLifts, skiAlertRadiusMeters, icons)
    }

    private fun syncUser(map: MapView, location: LocationSample?, icons: MarkerIconCache) {
        if (location == null) {
            removeOverlay(map, userAccuracyCircle)
            userAccuracyCircle = null
            removeOverlay(map, userMarker)
            userMarker = null
            return
        }
        val point = GeoPoint(location.latitude, location.longitude)
        val accuracy = location.accuracyMeters
        if (accuracy.isFinite() && accuracy in 5f..1500f) {
            val circle = userAccuracyCircle ?: newTapThroughPolygon(map).also {
                userAccuracyCircle = it
                map.overlays.add(it)
            }
            circle.points = fastCirclePoints(location.latitude, location.longitude, accuracy.toDouble())
            circle.fillPaint.color = AndroidColor.parseColor(ACCURACY_FILL)
            circle.outlinePaint.color = AndroidColor.parseColor(ACCURACY_STROKE)
            circle.outlinePaint.strokeWidth = 2f
        } else {
            removeOverlay(map, userAccuracyCircle)
            userAccuracyCircle = null
        }
        val marker = userMarker ?: Marker(map).also {
            it.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            userMarker = it
            map.overlays.add(it)
        }
        marker.position = point
        marker.icon = icons.user
        marker.title = "Mein Standort"
        marker.snippet = "Genauigkeit: ±${accuracy.toInt()} m"
    }

    private fun syncConnections(map: MapView, userLocation: LocationSample?, presets: List<GeoAlarmPreset>) {
        val enabled = presets.filter { it.isEnabled }
        val count = if (userLocation != null) enabled.size else 0
        syncList(
            map,
            connectionPolylines,
            count,
            create = { newTapThroughPolyline(map) }
        ) { line, i ->
            val userPoint = GeoPoint(userLocation!!.latitude, userLocation.longitude)
            val preset = enabled[i]
            line.setPoints(listOf(userPoint, GeoPoint(preset.latitude, preset.longitude)))
            line.outlinePaint.color = AndroidColor.parseColor(CONNECTION_COLOR)
            line.outlinePaint.strokeWidth = 3f
            line.outlinePaint.pathEffect = DashPathEffect(floatArrayOf(14f, 12f), 0f)
        }
    }

    private fun syncPresets(
        map: MapView,
        presets: List<GeoAlarmPreset>,
        icons: MarkerIconCache,
        presetTapHandler: State<((GeoAlarmPreset) -> Unit)?>
    ) {
        // largest circle first so smaller rings stay crisp on top
        val flatZones = presets.flatMap { preset ->
            preset.zones.sortedByDescending { it.radiusMeters }.map { preset to it }
        }
        syncList(map, presetPolygons, flatZones.size, create = { newTapThroughPolygon(map) }) { poly, i ->
            val (preset, zone) = flatZones[i]
            poly.points = fastCirclePoints(preset.latitude, preset.longitude, zone.radiusMeters)
            val stroke = zoneColorStroke(zone.alertType)
            val fill = zoneColorFill(zone.alertType)
            poly.fillPaint.color = if (preset.isEnabled) fill else withAlpha(fill, 0.35f)
            poly.outlinePaint.color = if (preset.isEnabled) stroke else withAlpha(stroke, 0.43f)
            poly.outlinePaint.strokeWidth = if (preset.isEnabled) 5f else 3f
            poly.title = "${preset.name} • ${zone.label} (${formatDistance(zone.radiusMeters)})"
        }
        syncList(map, presetMarkers, presets.size, create = {
            Marker(map).apply {
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                setOnMarkerClickListener { marker, _ ->
                    val preset = marker.relatedObject as? GeoAlarmPreset
                    val handler = presetTapHandler.value
                    if (preset != null && handler != null) {
                        handler(preset)
                        true
                    } else {
                        false
                    }
                }
            }
        }) { marker, i ->
            val preset = presets[i]
            marker.position = GeoPoint(preset.latitude, preset.longitude)
            marker.icon = if (preset.isEnabled) icons.presetEnabled else icons.presetDisabled
            marker.title = preset.name.ifBlank { "Alarm" }
            marker.snippet = preset.zones.sortedBy { it.radiusMeters }
                .joinToString(" • ") { formatDistance(it.radiusMeters) }
            marker.relatedObject = preset
        }
    }

    private fun syncEditor(
        map: MapView,
        editorCenter: GeoPoint?,
        editorZones: List<RadiusZone>,
        showEditorMarker: Boolean,
        icons: MarkerIconCache
    ) {
        val center = editorCenter
        val sortedDesc = editorZones.sortedByDescending { it.radiusMeters }
        val zoneCount = if (center != null) sortedDesc.size else 0
        syncList(map, editorZonePolygons, zoneCount, create = { newTapThroughPolygon(map) }) { poly, i ->
            val zone = sortedDesc[i]
            poly.points = fastCirclePoints(center!!.latitude, center.longitude, zone.radiusMeters)
            poly.fillPaint.color = zoneColorFill(zone.alertType)
            poly.outlinePaint.color = zoneColorStroke(zone.alertType)
            poly.outlinePaint.strokeWidth = 5f
            poly.title = "${zone.label} (${formatDistance(zone.radiusMeters)})"
        }
        if (center != null && showEditorMarker) {
            val marker = editorCenterMarker ?: Marker(map).also {
                it.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                editorCenterMarker = it
                map.overlays.add(it)
            }
            marker.position = center
            marker.icon = icons.editor
            marker.title = "Zielpunkt"
        } else {
            removeOverlay(map, editorCenterMarker)
            editorCenterMarker = null
        }
    }

    private fun syncSkiLifts(
        map: MapView,
        skiLifts: List<MapLiftOverlay>,
        skiAlertRadiusMeters: Double,
        icons: MarkerIconCache
    ) {
        val alertRadius = if (skiAlertRadiusMeters.isFinite() && skiAlertRadiusMeters > 0.0) {
            skiAlertRadiusMeters
        } else {
            130.0
        }
        syncList(map, skiLiftLines, skiLifts.size, create = { newTapThroughPolyline(map) }) { line, i ->
            val lift = skiLifts[i]
            line.setPoints(
                listOf(
                    GeoPoint(lift.bottomLat, lift.bottomLon),
                    GeoPoint(lift.topLat, lift.topLon)
                )
            )
            if (lift.isGondolaOrCable) {
                line.outlinePaint.color = AndroidColor.parseColor(LIFT_CABLE_COLOR)
                line.outlinePaint.strokeWidth = 7f
                line.outlinePaint.pathEffect = null
            } else {
                line.outlinePaint.color = AndroidColor.parseColor(LIFT_CHAIR_COLOR)
                line.outlinePaint.strokeWidth = 5f
                line.outlinePaint.pathEffect = DashPathEffect(floatArrayOf(16f, 12f), 0f)
            }
            line.title = lift.name
        }
        syncList(map, skiSummitCircles, skiLifts.size, create = { newTapThroughPolygon(map) }) { poly, i ->
            val lift = skiLifts[i]
            poly.points = fastCirclePoints(lift.topLat, lift.topLon, alertRadius)
            poly.fillPaint.color = AndroidColor.parseColor(SKI_ALERT_FILL)
            poly.outlinePaint.color = AndroidColor.parseColor(SKI_ALERT_STROKE)
            poly.outlinePaint.strokeWidth = 3f
            poly.title = lift.name
        }
        syncList(map, skiSummitMarkers, skiLifts.size, create = {
            Marker(map).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER) }
        }) { marker, i ->
            val lift = skiLifts[i]
            marker.position = GeoPoint(lift.topLat, lift.topLon)
            marker.icon = icons.skiSummit
            marker.title = lift.name
            marker.snippet = if (lift.isGondolaOrCable) "Gondel / Seilbahn" else "Sessellift"
        }
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable
fun GeoOsmMapView(
    modifier: Modifier = Modifier,
    presets: List<GeoAlarmPreset> = emptyList(),
    editorCenter: GeoPoint? = null,
    editorZones: List<RadiusZone> = emptyList(),
    userLocation: LocationSample? = null,
    focusTarget: MapFocusTarget? = null,
    onMapTap: ((GeoPoint) -> Unit)? = null,
    onPresetTap: ((GeoAlarmPreset) -> Unit)? = null,
    centerPinMode: Boolean = false,
    onCenterChanged: ((GeoPoint, Boolean) -> Unit)? = null,
    mapControllerRef: ((MapView) -> Unit)? = null,
    skiLifts: List<MapLiftOverlay> = emptyList(),
    skiAlertRadiusMeters: Double = 130.0,
    showEditorMarker: Boolean = true,
    darkTiles: Boolean = false,
    isOffline: Boolean = false
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapTapHandler = rememberUpdatedState(onMapTap)
    val presetTapHandler = rememberUpdatedState(onPresetTap)
    val centerChangedHandler = rememberUpdatedState(onCenterChanged)
    val mapControllerRefHandler = rememberUpdatedState(mapControllerRef)

    var lastFocusNonce by remember { mutableStateOf(-1) }
    var didInitialZoom by remember { mutableStateOf(false) }
    var lastOverlaySignature by remember { mutableStateOf<Any?>(null) }
    var lastDarkTiles by remember { mutableStateOf<Boolean?>(null) }
    var lastIsOffline by remember { mutableStateOf<Boolean?>(null) }

    val darkTileFilter = remember { buildDarkTileColorFilter() }

    val markerIcons = remember {
        MarkerIconCache(
            user = makeCircleDrawable(
                fillColor = AndroidColor.parseColor("#3E91FF"),
                strokeColor = AndroidColor.WHITE,
                strokePx = 6,
                sizePx = 38
            ),
            presetEnabled = makeCircleDrawable(
                fillColor = AndroidColor.parseColor("#FF5252"),
                strokeColor = AndroidColor.WHITE,
                strokePx = 5,
                sizePx = 36
            ),
            presetDisabled = makeCircleDrawable(
                fillColor = AndroidColor.parseColor("#73737C"),
                strokeColor = AndroidColor.WHITE,
                strokePx = 5,
                sizePx = 36
            ),
            editor = makeCircleDrawable(
                fillColor = AndroidColor.parseColor("#FF5252"),
                strokeColor = AndroidColor.WHITE,
                strokePx = 6,
                sizePx = 42
            ),
            skiSummit = makeCircleDrawable(
                fillColor = AndroidColor.parseColor("#FFAB40"),
                strokeColor = AndroidColor.WHITE,
                strokePx = 5,
                sizePx = 34
            )
        )
    }

    val overlayController = remember { MapOverlayController() }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 3.0
            maxZoomLevel = 20.0
            controller.setZoom(14.5)
            controller.setCenter(editorCenter ?: GeoPoint(48.137154, 11.576124))

            // Track drag state for center-pin reporting, and allow smooth
            // panning/zooming inside scrollable Compose screens.
            setOnTouchListener { view, event ->
                overlayController.onTouch(event, centerChangedHandler.value)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            overlayController.detach(mapView)
            mapView.onDetach()
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { mapView },
            update = { map ->
            // Tap layer + center listener are attached exactly once; overlays
            // are never cleared, only patched in place.
            overlayController.attach(map, mapTapHandler, centerChangedHandler)
            mapControllerRefHandler.value?.invoke(map)

            if (lastDarkTiles != darkTiles) {
                lastDarkTiles = darkTiles
                map.overlayManager.tilesOverlay.setColorFilter(
                    if (darkTiles) darkTileFilter else null
                )
                map.invalidate()
            }

            if (lastIsOffline != isOffline) {
                lastIsOffline = isOffline
                // Offline: keine hängenden Tile-Download-Retries, spart Akku.
                map.setUseDataConnection(!isOffline)
            }

            val signature = OverlaySignature(
                presets = presets.map { preset ->
                    PresetOverlaySignature(
                        id = preset.id,
                        name = preset.name,
                        latitude = preset.latitude,
                        longitude = preset.longitude,
                        isEnabled = preset.isEnabled,
                        zones = preset.zones
                    )
                },
                editorLatitude = editorCenter?.latitude,
                editorLongitude = editorCenter?.longitude,
                editorZones = editorZones,
                showEditorMarker = showEditorMarker,
                userLatitude = userLocation?.latitude,
                userLongitude = userLocation?.longitude,
                userAccuracyMeters = userLocation?.accuracyMeters?.takeIf { it.isFinite() },
                skiLifts = skiLifts.map { lift ->
                    SkiLiftSignature(
                        id = lift.id,
                        name = lift.name,
                        bottomLat = lift.bottomLat,
                        bottomLon = lift.bottomLon,
                        topLat = lift.topLat,
                        topLon = lift.topLon,
                        isGondolaOrCable = lift.isGondolaOrCable
                    )
                },
                skiAlertRadiusMeters = skiAlertRadiusMeters
            )

            if (lastOverlaySignature != signature) {
                lastOverlaySignature = signature
                overlayController.syncOverlays(
                    map = map,
                    presets = presets,
                    editorCenter = editorCenter,
                    editorZones = editorZones,
                    showEditorMarker = showEditorMarker,
                    userLocation = userLocation,
                    skiLifts = skiLifts,
                    skiAlertRadiusMeters = skiAlertRadiusMeters,
                    icons = markerIcons,
                    presetTapHandler = presetTapHandler
                )
                map.invalidate()
            }

            // Focus changes move the camera without rebuilding any overlays.
            val target = focusTarget
            if (target != null && target.nonce != lastFocusNonce) {
                lastFocusNonce = target.nonce
                didInitialZoom = true
                focusWhenReady(map, target.latitude, target.longitude, target.radiusMeters, animated = true)
            } else if (!didInitialZoom) {
                didInitialZoom = true
                when {
                    editorCenter != null -> {
                        val maxR = editorZones.maxOfOrNull { it.radiusMeters } ?: 600.0
                        focusWhenReady(map, editorCenter.latitude, editorCenter.longitude, maxR, animated = false)
                    }
                    presets.isNotEmpty() -> {
                        val first = presets.firstOrNull { it.isEnabled } ?: presets.first()
                        val maxR = first.zones.maxOfOrNull { it.radiusMeters } ?: 1000.0
                        focusWhenReady(map, first.latitude, first.longitude, maxR, animated = false)
                    }
                    userLocation != null -> {
                        map.post {
                            map.controller.setZoom(14.5)
                            map.controller.setCenter(GeoPoint(userLocation.latitude, userLocation.longitude))
                        }
                    }
                }
            }
        }
        )
        Text(
            text = "© OpenStreetMap contributors",
            color = if (darkTiles) Color(0xFFE0E0E0) else Color(0xFF1C1C1E),
            fontSize = 9.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp)
                .background(
                    color = if (darkTiles) Color(0x99000000) else Color(0xB3FFFFFF),
                    shape = RoundedCornerShape(4.dp)
                )
                .padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}
