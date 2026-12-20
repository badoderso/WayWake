// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.engine

import app.waywake.model.GeoAlarmPreset
import app.waywake.model.ApproachTrend
import app.waywake.model.GpsPowerMode
import app.waywake.model.LocationSample
import app.waywake.model.RadiusZone
import app.waywake.model.RepeatMode
import app.waywake.model.TimeConditionMode
import app.waywake.model.TriggerDirection
import app.waywake.model.ZoneArmState
import app.waywake.model.ZoneRuntimeState
import app.waywake.model.toIsoInt
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object GeoAlarmEvaluator {

    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val REARM_COOLDOWN_MS = 120_000L
    private const val EXACT_TIME_GRACE_MINUTES = 5L
    private const val WARMUP_LEAD_MINUTES = 2L
    private const val MIN_SCHEDULE_DELAY_MS = 10_000L

    data class ZoneTriggerEvent(
        val preset: GeoAlarmPreset,
        val zone: RadiusZone,
        val distanceMeters: Double,
        val isInnermostZone: Boolean
    )

    data class EvaluationResult(
        val triggers: List<ZoneTriggerEvent>,
        val updatedStates: Map<String, ZoneRuntimeState>,
        val presetsToDisable: Set<String>,
        val distancesByPresetId: Map<String, Double>
    )

    data class PollingPlan(
        val shouldTrackNow: Boolean,
        val intervalMs: Long,
        val highAccuracy: Boolean,
        val nextWakeupEpochMs: Long?
    )

    data class SignalLossAlert(
        val preset: GeoAlarmPreset,
        val silentSeconds: Long
    )

    fun stateKey(presetId: String, zoneId: String): String = "$presetId::$zoneId"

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

    fun dayMatches(preset: GeoAlarmPreset, isoDayOfWeek: Int): Boolean {
        return when (preset.repeatMode) {
            RepeatMode.ONCE, RepeatMode.ALWAYS -> true
            RepeatMode.WEEKLY -> preset.weekdays.contains(isoDayOfWeek)
        }
    }

    fun isTimeConditionSatisfied(preset: GeoAlarmPreset, now: ZonedDateTime): Boolean {
        val nowTime = now.toLocalTime()
        val todayIso = now.dayOfWeek.toIsoInt()

        return when (preset.timeMode) {
            TimeConditionMode.ANYTIME -> dayMatches(preset, todayIso)

            TimeConditionMode.TIME_WINDOW -> {
                val start = LocalTime.of(preset.startHour.coerceIn(0, 23), preset.startMinute.coerceIn(0, 59))
                val end = LocalTime.of(preset.endHour.coerceIn(0, 23), preset.endMinute.coerceIn(0, 59))

                if (start == end) {
                    // Full 24h window when start == end
                    dayMatches(preset, todayIso)
                } else if (start.isBefore(end)) {
                    // Standard daytime window
                    dayMatches(preset, todayIso) && !nowTime.isBefore(start) && !nowTime.isAfter(end)
                } else {
                    // Overnight wrap-around (e.g. 22:30 -> 05:00)
                    if (!nowTime.isBefore(start)) {
                        dayMatches(preset, todayIso)
                    } else if (!nowTime.isAfter(end)) {
                        val yesterdayIso = now.minusDays(1).dayOfWeek.toIsoInt()
                        dayMatches(preset, yesterdayIso)
                    } else {
                        false
                    }
                }
            }

            TimeConditionMode.AT_TIME_IF_IN_AREA -> {
                val target = LocalTime.of(preset.startHour.coerceIn(0, 23), preset.startMinute.coerceIn(0, 59))
                val targetStart = now.toLocalDate().atTime(target).atZone(now.zone)
                val targetEnd = targetStart.plusMinutes(EXACT_TIME_GRACE_MINUTES)
                dayMatches(preset, todayIso) && !now.isBefore(targetStart) && !now.isAfter(targetEnd)
            }
        }
    }

    fun evaluate(
        presets: List<GeoAlarmPreset>,
        runtimeStates: Map<String, ZoneRuntimeState>,
        location: LocationSample,
        now: ZonedDateTime,
        enforceFreshness: Boolean = false,
        maxLocationAgeMs: Long = 180_000L
    ): EvaluationResult {
        val nowMs = now.toInstant().toEpochMilli()
        val todayKey = now.toLocalDate().toString()
        val updatedStates = runtimeStates.toMutableMap()
        val triggers = mutableListOf<ZoneTriggerEvent>()
        val presetsToDisable = mutableSetOf<String>()
        val distancesByPresetId = mutableMapOf<String, Double>()

        // Stale GPS guard: distances are still computed, but no triggers or
        // state transitions are derived from an outdated fix.
        val staleFix = enforceFreshness &&
            location.timestampMs > 0L &&
            (nowMs - location.timestampMs) > maxLocationAgeMs

        for (preset in presets) {
            val distance = haversineMeters(
                location.latitude,
                location.longitude,
                preset.latitude,
                preset.longitude
            )
            distancesByPresetId[preset.id] = distance

            if (staleFix) continue

            if (!preset.isEnabled || preset.zones.isEmpty()) continue

            // Sort innermost first so inner wake-up alarm always wins priority
            val sortedZones = preset.zones.sortedBy { it.radiusMeters }
            val timeOk = isTimeConditionSatisfied(preset, now)

            var presetTriggeredZoneIndex: Int? = null

            for ((index, zone) in sortedZones.withIndex()) {
                val key = stateKey(preset.id, zone.id)
                val current = updatedStates[key] ?: ZoneRuntimeState()

                val isInsideRadius = distance <= zone.radiusMeters

                if (preset.triggerDirection == TriggerDirection.EXIT) {
                    val rearmThreshold = max(30.0, zone.radiusMeters - min(150.0, zone.radiusMeters * 0.25))
                    val singleHitAccuracyLimit = max(150.0, zone.radiusMeters * 0.85)
                    val doubleHitAccuracyLimit = max(400.0, zone.radiusMeters * 2.0)
                    val accuracy = location.accuracyMeters.toDouble()

                    // Handle re-arm for EXIT zones that already triggered:
                    // re-arm when returning well inside the zone, after cooldown
                    // (or immediately when deep inside).
                    if (current.state == ZoneArmState.TRIGGERED_INSIDE) {
                        val cooldownDone = (nowMs - current.lastTriggeredEpochMs) >= REARM_COOLDOWN_MS
                        val deepInside = distance <= max(30.0, zone.radiusMeters * 0.5)
                        if (distance <= rearmThreshold && (cooldownDone || deepInside)) {
                            updatedStates[key] = current.copy(
                                state = ZoneArmState.ARMED,
                                consecutiveInsideHits = 0,
                                seenInsideForExit = true
                            )
                        }
                        continue
                    }

                    // Zone is ARMED
                    if (!timeOk) {
                        if (current.seenInsideForExit || current.consecutiveInsideHits > 0) {
                            updatedStates[key] = current.copy(
                                seenInsideForExit = false,
                                consecutiveInsideHits = 0
                            )
                        }
                        continue
                    }

                    // For AT_TIME_IF_IN_AREA deduplicate per calendar day
                    if (preset.timeMode == TimeConditionMode.AT_TIME_IF_IN_AREA &&
                        current.lastTriggeredDateKey == todayKey
                    ) {
                        continue
                    }

                    // Concentric priority: an inner zone of this preset already
                    // fired on THIS fix, so suppress this enclosing outer zone.
                    if (presetTriggeredZoneIndex != null && index > presetTriggeredZoneIndex) {
                        updatedStates[key] = ZoneRuntimeState(
                            state = ZoneArmState.TRIGGERED_INSIDE,
                            lastTriggeredEpochMs = nowMs,
                            lastTriggeredDateKey = todayKey,
                            consecutiveInsideHits = 0,
                            seenInsideForExit = false
                        )
                        continue
                    }

                    if (isInsideRadius) {
                        // Remember the first accurate fix inside the zone
                        if (!current.seenInsideForExit && accuracy <= singleHitAccuracyLimit) {
                            updatedStates[key] = current.copy(seenInsideForExit = true)
                        }
                        continue
                    }

                    // Outside the radius: only fire if we were inside before
                    if (!current.seenInsideForExit) {
                        if (current.consecutiveInsideHits > 0) {
                            updatedStates[key] = current.copy(consecutiveInsideHits = 0)
                        }
                        continue
                    }

                    val shouldFire = when {
                        accuracy <= singleHitAccuracyLimit -> true
                        accuracy <= doubleHitAccuracyLimit -> (current.consecutiveInsideHits + 1) >= 2
                        else -> false
                    }

                    if (shouldFire) {
                        val isInnermost = (index == 0)
                        presetTriggeredZoneIndex = index
                        updatedStates[key] = ZoneRuntimeState(
                            state = ZoneArmState.TRIGGERED_INSIDE,
                            lastTriggeredEpochMs = nowMs,
                            lastTriggeredDateKey = todayKey,
                            consecutiveInsideHits = 0,
                            seenInsideForExit = false
                        )
                        triggers += ZoneTriggerEvent(
                            preset = preset,
                            zone = zone,
                            distanceMeters = distance,
                            isInnermostZone = isInnermost
                        )
                        if (preset.repeatMode == RepeatMode.ONCE && isInnermost) {
                            presetsToDisable += preset.id
                        }
                    } else if (accuracy <= doubleHitAccuracyLimit) {
                        updatedStates[key] = current.copy(
                            consecutiveInsideHits = current.consecutiveInsideHits + 1
                        )
                    }
                    continue
                }

                val rearmMargin = max(150.0, zone.radiusMeters * 0.25)
                val farRearmMargin = max(400.0, zone.radiusMeters * 0.50)

                // Handle hysteresis re-arm for zones that already triggered
                if (current.state == ZoneArmState.TRIGGERED_INSIDE) {
                    val outsideRearm = distance > zone.radiusMeters + rearmMargin
                    val cooldownDone = (nowMs - current.lastTriggeredEpochMs) >= REARM_COOLDOWN_MS
                    val farOutside = distance > zone.radiusMeters + farRearmMargin
                    if (outsideRearm && (cooldownDone || farOutside)) {
                        updatedStates[key] = current.copy(
                            state = ZoneArmState.ARMED,
                            consecutiveInsideHits = 0
                        )
                    } else if (!isInsideRadius && current.consecutiveInsideHits > 0) {
                        updatedStates[key] = current.copy(consecutiveInsideHits = 0)
                    }
                    continue
                }

                // Zone is ARMED
                if (!timeOk) {
                    if (current.consecutiveInsideHits > 0) {
                        updatedStates[key] = current.copy(consecutiveInsideHits = 0)
                    }
                    continue
                }

                // For AT_TIME_IF_IN_AREA deduplicate per calendar day
                if (preset.timeMode == TimeConditionMode.AT_TIME_IF_IN_AREA &&
                    current.lastTriggeredDateKey == todayKey
                ) {
                    continue
                }

                // If an inner zone of this same preset already triggered on THIS fix,
                // suppress this enclosing outer zone and mark it triggered so it won't fire later.
                if (presetTriggeredZoneIndex != null && index > presetTriggeredZoneIndex) {
                    updatedStates[key] = ZoneRuntimeState(
                        state = ZoneArmState.TRIGGERED_INSIDE,
                        lastTriggeredEpochMs = nowMs,
                        lastTriggeredDateKey = todayKey,
                        consecutiveInsideHits = 0
                    )
                    continue
                }

                if (!isInsideRadius) {
                    if (current.consecutiveInsideHits > 0) {
                        updatedStates[key] = current.copy(consecutiveInsideHits = 0)
                    }
                    continue
                }

                // GPS accuracy guard
                val singleHitAccuracyLimit = max(150.0, zone.radiusMeters * 0.85)
                val doubleHitAccuracyLimit = max(400.0, zone.radiusMeters * 2.0)
                val accuracy = location.accuracyMeters.toDouble()

                val shouldFire = when {
                    accuracy <= singleHitAccuracyLimit -> true
                    accuracy <= doubleHitAccuracyLimit -> (current.consecutiveInsideHits + 1) >= 2
                    else -> false
                }

                if (shouldFire) {
                    val isInnermost = (index == 0)
                    presetTriggeredZoneIndex = index
                    updatedStates[key] = ZoneRuntimeState(
                        state = ZoneArmState.TRIGGERED_INSIDE,
                        lastTriggeredEpochMs = nowMs,
                        lastTriggeredDateKey = todayKey,
                        consecutiveInsideHits = 0
                    )
                    triggers += ZoneTriggerEvent(
                        preset = preset,
                        zone = zone,
                        distanceMeters = distance,
                        isInnermostZone = isInnermost
                    )
                    if (preset.repeatMode == RepeatMode.ONCE && isInnermost) {
                        presetsToDisable += preset.id
                    }
                } else if (accuracy <= doubleHitAccuracyLimit) {
                    updatedStates[key] = current.copy(
                        consecutiveInsideHits = current.consecutiveInsideHits + 1
                    )
                }
            }
        }

        return EvaluationResult(
            triggers = triggers,
            updatedStates = updatedStates,
            presetsToDisable = presetsToDisable,
            distancesByPresetId = distancesByPresetId
        )
    }

    /**
     * Pure ETA helper: estimated seconds until the innermost zone is reached,
     * based on current distance to center and speed. Returns null when the
     * speed is too low to be meaningful or the target is already reached.
     */
    fun computeEtaSeconds(
        distanceToCenter: Double,
        innermostRadius: Double,
        speedMps: Float
    ): Long? {
        if (speedMps < 1.5f) return null
        if (distanceToCenter <= innermostRadius) return null
        return ((distanceToCenter - innermostRadius) / speedMps.toDouble()).toLong()
    }

    /**
     * Pure GPS-signal-loss heuristic: detects enabled ENTER presets that are
     * likely reached (approach due or near timeout) while no fresh GPS fix
     * has arrived for at least [silentThresholdMs]. Presets already alerted
     * during the current outage (in [alreadyAlertedPresetIds]) are skipped.
     */
    fun evaluateSignalLoss(
        presets: List<GeoAlarmPreset>,
        lastLocation: LocationSample?,
        etaSecondsByPresetId: Map<String, Long>,
        trendByPresetId: Map<String, ApproachTrend>,
        nowEpochMs: Long,
        alreadyAlertedPresetIds: Set<String>,
        silentThresholdMs: Long = 60_000L
    ): List<SignalLossAlert> {
        if (lastLocation == null || lastLocation.timestampMs <= 0L) return emptyList()

        val silentMs = nowEpochMs - lastLocation.timestampMs
        if (silentMs < silentThresholdMs) return emptyList()

        val alerts = mutableListOf<SignalLossAlert>()
        for (preset in presets) {
            if (!preset.isEnabled) continue
            if (preset.triggerDirection != TriggerDirection.ENTER) continue
            if (alreadyAlertedPresetIds.contains(preset.id)) continue

            val eta = etaSecondsByPresetId[preset.id]
            val approachDue = trendByPresetId[preset.id] == ApproachTrend.APPROACHING &&
                eta != null && eta <= 300L &&
                silentMs >= (eta * 850L).coerceAtLeast(silentThresholdMs)

            val maxRadius = preset.zones.maxOfOrNull { it.radiusMeters } ?: 500.0
            val distance = haversineMeters(
                lastLocation.latitude,
                lastLocation.longitude,
                preset.latitude,
                preset.longitude
            )
            val nearTimeout = distance <= maxRadius * 2.0 && silentMs >= 90_000L

            if (approachDue || nearTimeout) {
                alerts += SignalLossAlert(preset = preset, silentSeconds = silentMs / 1000L)
            }
        }
        return alerts
    }

    fun computePollingPlan(
        presets: List<GeoAlarmPreset>,
        location: LocationSample?,
        now: ZonedDateTime,
        powerMode: GpsPowerMode
    ): PollingPlan {
        val enabled = presets.filter { it.isEnabled && it.zones.isNotEmpty() }
        if (enabled.isEmpty()) {
            return PollingPlan(
                shouldTrackNow = false,
                intervalMs = 60_000L,
                highAccuracy = false,
                nextWakeupEpochMs = null
            )
        }

        val activeNow = enabled.filter { isTrackingWindowActiveNow(it, now) }
        val nextWakeup = computeNextScheduledCheckEpochMs(enabled, now)

        if (activeNow.isEmpty()) {
            return PollingPlan(
                shouldTrackNow = false,
                intervalMs = 60_000L,
                highAccuracy = false,
                nextWakeupEpochMs = nextWakeup
            )
        }

        // Compute smallest distance to outer edge across active presets
        val minEdgeDistance = if (location != null) {
            activeNow.minOfOrNull { preset ->
                val centerDist = haversineMeters(
                    location.latitude,
                    location.longitude,
                    preset.latitude,
                    preset.longitude
                )
                val maxZoneRadius = preset.zones.maxOfOrNull { it.radiusMeters } ?: 0.0
                max(0.0, centerDist - maxZoneRadius)
            } ?: Double.MAX_VALUE
        } else {
            0.0 // Unknown location -> get an immediate fix
        }

        val speedMps = max(0f, location?.speedMps ?: 0f).toDouble()
        val etaSeconds = if (speedMps > 2.0) minEdgeDistance / speedMps else Double.MAX_VALUE

        val adaptiveInterval = when {
            location == null -> 3_000L
            minEdgeDistance < 1_200.0 || etaSeconds < 180.0 -> 3_000L
            minEdgeDistance < 4_000.0 || etaSeconds < 420.0 -> 10_000L
            minEdgeDistance < 15_000.0 -> 25_000L
            else -> 60_000L
        }

        val (intervalMs, highAccuracy) = when (powerMode) {
            GpsPowerMode.ADAPTIVE -> adaptiveInterval to (adaptiveInterval <= 10_000L)
            GpsPowerMode.HIGH_ACCURACY -> (if (minEdgeDistance < 4_000.0 || location == null) 3_000L else 5_000L) to true
            GpsPowerMode.BATTERY_SAVER -> {
                val saverInterval = when {
                    minEdgeDistance < 1_200.0 || location == null -> 15_000L
                    minEdgeDistance < 5_000.0 -> 30_000L
                    else -> 90_000L
                }
                saverInterval to (minEdgeDistance < 1_500.0 || location == null)
            }
        }

        return PollingPlan(
            shouldTrackNow = true,
            intervalMs = intervalMs,
            highAccuracy = highAccuracy,
            nextWakeupEpochMs = nextWakeup
        )
    }

    private fun isTrackingWindowActiveNow(preset: GeoAlarmPreset, now: ZonedDateTime): Boolean {
        if (isTimeConditionSatisfied(preset, now)) return true
        // Also start tracking during the 2-minute GPS warm-up right before a scheduled window/time
        return when (preset.timeMode) {
            TimeConditionMode.ANYTIME -> false
            TimeConditionMode.TIME_WINDOW,
            TimeConditionMode.AT_TIME_IF_IN_AREA -> isTimeConditionSatisfied(preset, now.plusMinutes(WARMUP_LEAD_MINUTES))
        }
    }

    fun computeNextScheduledCheckEpochMs(
        presets: List<GeoAlarmPreset>,
        now: ZonedDateTime
    ): Long? {
        val nowMs = now.toInstant().toEpochMilli()
        var earliest: Long? = null

        for (preset in presets) {
            if (!preset.isEnabled || preset.timeMode == TimeConditionMode.ANYTIME) continue
            val startTime = LocalTime.of(preset.startHour.coerceIn(0, 23), preset.startMinute.coerceIn(0, 59))

            for (dayOffset in 0..8) {
                val date = now.toLocalDate().plusDays(dayOffset.toLong())
                if (!dayMatches(preset, date.dayOfWeek.toIsoInt())) continue

                val candidateStart = date.atTime(startTime).atZone(now.zone)
                val warmupTime = candidateStart.minusMinutes(WARMUP_LEAD_MINUTES)
                val candidateMs = warmupTime.toInstant().toEpochMilli()

                if (candidateMs > nowMs + MIN_SCHEDULE_DELAY_MS) {
                    if (earliest == null || candidateMs < earliest) {
                        earliest = candidateMs
                    }
                    break
                } else if (candidateStart.toInstant().toEpochMilli() > nowMs + MIN_SCHEDULE_DELAY_MS) {
                    val clampedMs = nowMs + MIN_SCHEDULE_DELAY_MS
                    if (earliest == null || clampedMs < earliest) {
                        earliest = clampedMs
                    }
                    break
                }
            }
        }

        return earliest
    }
}
