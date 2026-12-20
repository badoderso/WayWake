// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.engine

import app.waywake.model.AltitudeSample
import app.waywake.model.LocationSample
import app.waywake.model.SkiLiftArmState
import app.waywake.model.SkiLiftRuntimeState
import app.waywake.model.SkiLiveStatus
import app.waywake.model.SkiModeConfig
import app.waywake.model.SkiMotionState
import app.waywake.model.SkiResort
import app.waywake.model.SkiTriggerEvent
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin (pure JVM, no Android dependencies) evaluator for the ski mode.
 * Detects "approaching the top station of a lift while riding uphill" and
 * emits trigger events; includes downhill instant-rejection and hysteresis.
 */
object SkiLiftEvaluator {

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /** Speeds above this (m/s, ~48.6 km/h) mean downhill skiing: never trigger. */
    private const val MAX_TRIGGER_SPEED_MPS = 13.5f

    private const val ALTITUDE_WINDOW_MS = 60_000L
    private const val TRIGGER_COOLDOWN_MS = 300_000L
    private const val REARM_FAR_MARGIN_METERS = 150.0
    private const val DOWNHILL_REARM_MARGIN_METERS = 100.0
    private const val DESCENT_REARM_METERS = 30.0

    data class SkiEvalResult(
        val triggers: List<SkiTriggerEvent>,
        val updatedStates: Map<String, SkiLiftRuntimeState>,
        val status: SkiLiveStatus
    )

    fun haversineMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val sinDLat = sin(dLat / 2.0)
        val sinDLon = sin(dLon / 2.0)
        val a = sinDLat * sinDLat + cos(rLat1) * cos(rLat2) * sinDLon * sinDLon
        val c = 2.0 * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
        return EARTH_RADIUS_METERS * c
    }

    /**
     * Distance from point (lat, lon) to the great-circle segment A->B using a
     * local equirectangular projection around the point. Pure Kotlin.
     */
    fun distanceToSegmentMeters(
        lat: Double,
        lon: Double,
        latA: Double,
        lonA: Double,
        latB: Double,
        lonB: Double
    ): Double {
        val metersPerRadLat = EARTH_RADIUS_METERS
        val metersPerRadLon = EARTH_RADIUS_METERS * cos(Math.toRadians(lat))
        fun x(lonDeg: Double) = Math.toRadians(lonDeg - lon) * metersPerRadLon
        fun y(latDeg: Double) = Math.toRadians(latDeg - lat) * metersPerRadLat
        val ax = x(lonA); val ay = y(latA)
        val bx = x(lonB); val by = y(latB)
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        val t = if (lenSq <= 0.0) 0.0 else ((-ax) * dx + (-ay) * dy) / lenSq
        val tc = t.coerceIn(0.0, 1.0)
        val cx = ax + tc * dx
        val cy = ay + tc * dy
        return sqrt(cx * cx + cy * cy)
    }

    fun evaluate(
        resort: SkiResort?,
        config: SkiModeConfig,
        location: LocationSample,
        altitudeSamples: List<AltitudeSample>,
        runtimeStates: Map<String, SkiLiftRuntimeState>,
        nowEpochMs: Long,
        currentBarometerActive: Boolean = false
    ): SkiEvalResult {
        val updatedStates = runtimeStates.toMutableMap()
        val triggers = mutableListOf<SkiTriggerEvent>()

        // ---- 1. Altitude analysis over the trailing 60 s window ----
        val window = altitudeSamples
            .filter { it.timestampMs <= nowEpochMs && it.timestampMs >= nowEpochMs - ALTITUDE_WINDOW_MS }
            .sortedBy { it.timestampMs }

        val currentAltitude = window.lastOrNull()?.altitudeMeters
        val last10s = window.filter { it.timestampMs >= nowEpochMs - 10_000L }
        val prev10to25s = window.filter { it.timestampMs in (nowEpochMs - 25_000L)..(nowEpochMs - 10_000L) }
        val ref20to60s = window.filter { it.timestampMs in (nowEpochMs - ALTITUDE_WINDOW_MS)..(nowEpochMs - 20_000L) }

        // netGain60s: average of the newest samples minus the lowest value in the 20-60 s old window
        val newestAvg = if (last10s.isNotEmpty()) last10s.map { it.altitudeMeters }.average() else currentAltitude
        val referenceAlt = when {
            ref20to60s.isNotEmpty() -> ref20to60s.minOf { it.altitudeMeters }
            window.size >= 2 -> window.first().altitudeMeters
            else -> currentAltitude
        }
        val netGain60sMeters = if (newestAvg != null && referenceAlt != null && window.size >= 2) {
            newestAvg - referenceAlt
        } else {
            0.0
        }

        // recentDelta15s: altitude change over the last 10-25 s
        val recentDelta15s = when {
            last10s.size >= 2 -> last10s.last().altitudeMeters - last10s.first().altitudeMeters
            last10s.isNotEmpty() && prev10to25s.isNotEmpty() ->
                last10s.last().altitudeMeters - prev10to25s.map { it.altitudeMeters }.average()
            window.size >= 2 -> window.last().altitudeMeters - window.first().altitudeMeters
            else -> 0.0
        }

        // verticalSpeedMps: climb/sink rate over the last 10-30 s
        val speedRef = window.filter { it.timestampMs in (nowEpochMs - 30_000L)..(nowEpochMs - 10_000L) }
        val verticalSpeedMps = when {
            window.size >= 2 && window.last().timestampMs > window.first().timestampMs -> {
                val (refAlt, refTs) = if (speedRef.isNotEmpty()) {
                    speedRef.map { it.altitudeMeters }.average() to speedRef.map { it.timestampMs }.average()
                } else {
                    window.first().altitudeMeters to window.first().timestampMs.toDouble()
                }
                val last = window.last()
                val dtSeconds = (last.timestampMs - refTs) / 1000.0
                if (dtSeconds > 0.0) (last.altitudeMeters - refAlt) / dtSeconds else 0.0
            }
            else -> 0.0
        }.let { if (it.isFinite()) it else 0.0 }

        val motionState = when {
            recentDelta15s <= -8.0 || verticalSpeedMps <= -0.35 || location.speedMps > MAX_TRIGGER_SPEED_MPS ->
                SkiMotionState.DESCENDING
            netGain60sMeters >= 10.0 && verticalSpeedMps >= 0.25 ->
                SkiMotionState.ASCENDING
            location.speedMps <= 1.0f -> SkiMotionState.AT_STATION
            else -> SkiMotionState.IDLE
        }

        val isDescending = motionState == SkiMotionState.DESCENDING || location.speedMps > MAX_TRIGGER_SPEED_MPS
        val radius = config.alertRadiusMeters.coerceIn(60.0, 300.0)
        val isActive = config.isEnabled && resort != null

        // ---- 2./3. Lift filtering (uphill-only candidates) ----
        val candidateLifts = if (isActive) {
            resort!!.lifts.filter { lift ->
                (config.includeChairLifts || lift.isEnclosed) &&
                    lift.bottomLat.isFinite() && lift.bottomLon.isFinite() &&
                    lift.topLat.isFinite() && lift.topLon.isFinite()
            }
        } else {
            emptyList()
        }

        var nearestLiftName: String? = null
        var nearestTopDistance: Double? = null

        for (lift in candidateLifts) {
            val dTop = haversineMeters(location.latitude, location.longitude, lift.topLat, lift.topLon)
            val dBottom = haversineMeters(location.latitude, location.longitude, lift.bottomLat, lift.bottomLon)
            val corridorDist = distanceToSegmentMeters(
                location.latitude, location.longitude,
                lift.bottomLat, lift.bottomLon,
                lift.topLat, lift.topLon
            )
            if (nearestTopDistance == null || dTop < nearestTopDistance) {
                nearestTopDistance = dTop
                nearestLiftName = lift.name
            }

            val state = updatedStates[lift.id] ?: SkiLiftRuntimeState()

            // ---- 4. Hysteresis: re-arm TRIGGERED lifts ----
            if (state.state == SkiLiftArmState.TRIGGERED) {
                val descentSinceTrigger = currentAltitude != null &&
                    state.altitudeAtTriggerMeters != null &&
                    currentAltitude <= state.altitudeAtTriggerMeters - DESCENT_REARM_METERS
                if (isDescending) {
                    // Downhill instant rejection: re-arm immediately when clearly away or descending
                    if (dTop > radius + DOWNHILL_REARM_MARGIN_METERS || descentSinceTrigger) {
                        updatedStates[lift.id] = state.copy(
                            state = SkiLiftArmState.ARMED,
                            consecutiveApproachHits = 0
                        )
                    }
                } else {
                    val farAway = dTop > radius + REARM_FAR_MARGIN_METERS
                    val cooldownDone = nowEpochMs - state.lastTriggeredEpochMs >= TRIGGER_COOLDOWN_MS
                    if (farAway || descentSinceTrigger || cooldownDone) {
                        updatedStates[lift.id] = state.copy(
                            state = SkiLiftArmState.ARMED,
                            consecutiveApproachHits = 0
                        )
                    }
                }
                continue
            }

            // ---- Downhill protection: never trigger while skiing downhill ----
            if (!isActive || isDescending) {
                updatedStates[lift.id] = state.copy(lastDistanceToTopMeters = dTop)
                continue
            }

            // ---- 3. Uphill-only top-station detection ----
            val isUphill = netGain60sMeters >= 10.0 &&
                recentDelta15s >= -8.0 &&
                (verticalSpeedMps >= 0.25 || netGain60sMeters >= 20.0)
            if (!isUphill) {
                updatedStates[lift.id] = state.copy(lastDistanceToTopMeters = dTop)
                continue
            }

            val nearTop = dTop <= radius &&
                dTop < dBottom &&
                corridorDist <= max(radius * 1.5, 180.0)
            if (!nearTop) {
                updatedStates[lift.id] = state.copy(lastDistanceToTopMeters = dTop)
                continue
            }

            // Approach confirmation: distance must not grow by more than 8 m
            val prevDist = state.lastDistanceToTopMeters
            val approaching = prevDist == null || dTop <= prevDist + 8.0
            if (!approaching) {
                updatedStates[lift.id] = state.copy(
                    lastDistanceToTopMeters = dTop,
                    consecutiveApproachHits = 0
                )
                continue
            }

            val hits = state.consecutiveApproachHits + 1
            val strongSingleHit = dTop <= radius * 0.70 && verticalSpeedMps >= 0.6
            if (hits >= 2 || strongSingleHit) {
                updatedStates[lift.id] = SkiLiftRuntimeState(
                    state = SkiLiftArmState.TRIGGERED,
                    lastTriggeredEpochMs = nowEpochMs,
                    lastDistanceToTopMeters = dTop,
                    consecutiveApproachHits = 0,
                    altitudeAtTriggerMeters = currentAltitude
                )
                triggers += SkiTriggerEvent(
                    lift = lift,
                    distanceToTopMeters = dTop,
                    verticalSpeedMps = verticalSpeedMps,
                    netGainMeters = netGain60sMeters
                )
            } else {
                updatedStates[lift.id] = state.copy(
                    lastDistanceToTopMeters = dTop,
                    consecutiveApproachHits = hits
                )
            }
        }

        val status = SkiLiveStatus(
            isSkiModeActive = isActive,
            activeResortId = resort?.id,
            activeResortName = resort?.name,
            currentAltitudeMeters = currentAltitude,
            isBarometerActive = currentBarometerActive,
            verticalSpeedMps = verticalSpeedMps,
            netGain60sMeters = netGain60sMeters,
            motionState = motionState,
            nearestLiftName = nearestLiftName,
            nearestTopDistanceMeters = nearestTopDistance
        )

        return SkiEvalResult(
            triggers = triggers,
            updatedStates = updatedStates,
            status = status
        )
    }
}
