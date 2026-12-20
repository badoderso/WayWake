// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.engine

import app.waywake.model.ApproachTrend
import app.waywake.model.GeoAlarmPreset
import app.waywake.model.GpsPowerMode
import app.waywake.model.LocationSample
import app.waywake.model.RadiusZone
import app.waywake.model.RepeatMode
import app.waywake.model.TimeConditionMode
import app.waywake.model.TriggerDirection
import app.waywake.model.ZoneAlertType
import app.waywake.model.ZoneArmState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class GeoAlarmEvaluatorTest {

    private val zoneId = ZoneId.of("Europe/Berlin")
    private val targetLat = 48.1402
    private val targetLon = 11.5586

    // Offset roughly ~111.32m per 0.001 deg latitude
    private fun sampleNorthOfTarget(
        metersNorth: Double,
        accuracy: Float = 15f,
        speedMps: Float = 0f,
        timestampMs: Long = 1_000_000L
    ): LocationSample {
        val dLat = metersNorth / 111_320.0
        return LocationSample(
            latitude = targetLat + dLat,
            longitude = targetLon,
            accuracyMeters = accuracy,
            speedMps = speedMps,
            timestampMs = timestampMs
        )
    }

    @Test
    fun haversineDistance_isAccurate() {
        val dist = GeoAlarmEvaluator.haversineMeters(targetLat, targetLon, targetLat + 0.01, targetLon)
        assertTrue("Expected ~1112m, got $dist", dist in 1100.0..1125.0)
    }

    @Test
    fun singleRadius_triggersInsideAndNotOutside() {
        val preset = GeoAlarmPreset(
            id = "p1",
            name = "Haltestelle",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z1", label = "Alarm", radiusMeters = 500.0, alertType = ZoneAlertType.FULL_ALARM)),
            repeatMode = RepeatMode.ONCE
        )
        val now = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zoneId) // Monday

        val outside = GeoAlarmEvaluator.evaluate(listOf(preset), emptyMap(), sampleNorthOfTarget(700.0), now)
        assertTrue(outside.triggers.isEmpty())
        assertTrue(outside.presetsToDisable.isEmpty())

        val inside = GeoAlarmEvaluator.evaluate(listOf(preset), outside.updatedStates, sampleNorthOfTarget(400.0), now)
        assertEquals(1, inside.triggers.size)
        assertEquals("z1", inside.triggers.first().zone.id)
        assertTrue(inside.presetsToDisable.contains("p1"))
    }

    @Test
    fun concentricRadii_outerTriggersFirst_innerTriggersLater_onceOnlyDisablesOnInner() {
        val outer = RadiusZone(id = "outer", label = "Vorwarnung", radiusMeters = 1500.0, alertType = ZoneAlertType.VIBRATE_ONLY)
        val inner = RadiusZone(id = "inner", label = "Aussteigen", radiusMeters = 400.0, alertType = ZoneAlertType.FULL_ALARM)
        val preset = GeoAlarmPreset(
            id = "bus",
            name = "Busstop",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(inner, outer),
            repeatMode = RepeatMode.ONCE
        )
        val now = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zoneId)

        // Enter outer ring (1200m)
        val step1 = GeoAlarmEvaluator.evaluate(listOf(preset), emptyMap(), sampleNorthOfTarget(1200.0), now)
        assertEquals(1, step1.triggers.size)
        assertEquals("outer", step1.triggers.first().zone.id)
        assertFalse("ONCE preset must NOT disable on outer pre-warning", step1.presetsToDisable.contains("bus"))

        // Stay inside outer ring (1000m) -> no repeat
        val step2 = GeoAlarmEvaluator.evaluate(listOf(preset), step1.updatedStates, sampleNorthOfTarget(1000.0), now.plusSeconds(10))
        assertTrue(step2.triggers.isEmpty())

        // Enter inner ring (300m) -> triggers main alarm AND disables ONCE preset
        val step3 = GeoAlarmEvaluator.evaluate(listOf(preset), step2.updatedStates, sampleNorthOfTarget(300.0), now.plusSeconds(20))
        assertEquals(1, step3.triggers.size)
        assertEquals("inner", step3.triggers.first().zone.id)
        assertTrue("ONCE preset MUST disable on innermost zone", step3.presetsToDisable.contains("bus"))
    }

    @Test
    fun concentricRadii_jumpDirectlyInsideInner_suppressesOuterWarning() {
        val outer = RadiusZone(id = "outer", label = "Vorwarnung", radiusMeters = 1500.0, alertType = ZoneAlertType.GENTLE_ALERT)
        val inner = RadiusZone(id = "inner", label = "Weck-Alarm", radiusMeters = 400.0, alertType = ZoneAlertType.FULL_ALARM)
        val preset = GeoAlarmPreset(
            id = "jump",
            name = "Bahnhof",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(outer, inner),
            repeatMode = RepeatMode.ALWAYS
        )
        val now = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zoneId)

        val res = GeoAlarmEvaluator.evaluate(listOf(preset), emptyMap(), sampleNorthOfTarget(250.0), now)
        assertEquals(1, res.triggers.size)
        assertEquals("inner", res.triggers.first().zone.id)
        assertEquals(
            ZoneArmState.TRIGGERED_INSIDE,
            res.updatedStates[GeoAlarmEvaluator.stateKey("jump", "outer")]?.state
        )
    }

    @Test
    fun repeatingHysteresis_rearmsOnlyAfterLeavingBufferAndCooldown() {
        val preset = GeoAlarmPreset(
            id = "rep",
            name = "Wiederholend",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z", label = "Alarm", radiusMeters = 500.0, alertType = ZoneAlertType.FULL_ALARM)),
            repeatMode = RepeatMode.ALWAYS
        )
        val t0 = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zoneId)

        // First trigger
        val r1 = GeoAlarmEvaluator.evaluate(listOf(preset), emptyMap(), sampleNorthOfTarget(300.0), t0)
        assertEquals(1, r1.triggers.size)
        assertTrue(r1.presetsToDisable.isEmpty())

        // Slightly outside (550m, inside hysteresis 500+150=650m) -> stays disarmed
        val r2 = GeoAlarmEvaluator.evaluate(listOf(preset), r1.updatedStates, sampleNorthOfTarget(550.0), t0.plusMinutes(5))
        assertEquals(
            ZoneArmState.TRIGGERED_INSIDE,
            r2.updatedStates[GeoAlarmEvaluator.stateKey("rep", "z")]?.state
        )

        // Clearly outside (750m) after cooldown -> re-arms!
        val r3 = GeoAlarmEvaluator.evaluate(listOf(preset), r2.updatedStates, sampleNorthOfTarget(750.0), t0.plusMinutes(5))
        assertEquals(
            ZoneArmState.ARMED,
            r3.updatedStates[GeoAlarmEvaluator.stateKey("rep", "z")]?.state
        )

        // Re-entry -> triggers again!
        val r4 = GeoAlarmEvaluator.evaluate(listOf(preset), r3.updatedStates, sampleNorthOfTarget(300.0), t0.plusMinutes(6))
        assertEquals(1, r4.triggers.size)
    }

    @Test
    fun weeklyFilter_respectsSelectedDays() {
        val preset = GeoAlarmPreset(
            id = "wk",
            name = "Schule",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z", radiusMeters = 500.0)),
            repeatMode = RepeatMode.WEEKLY,
            weekdays = setOf(1, 2, 3, 4, 5)
        )
        val monday = ZonedDateTime.of(2026, 12, 21, 7, 30, 0, 0, zoneId)
        val sunday = ZonedDateTime.of(2026, 12, 20, 7, 30, 0, 0, zoneId)

        assertFalse(GeoAlarmEvaluator.isTimeConditionSatisfied(preset, sunday))
        assertTrue(GeoAlarmEvaluator.isTimeConditionSatisfied(preset, monday))
    }

    @Test
    fun timeWindow_supportsDaytimeAndOvernightWrapAround() {
        val daytime = GeoAlarmPreset(
            id = "day",
            latitude = targetLat,
            longitude = targetLon,
            repeatMode = RepeatMode.ALWAYS,
            timeMode = TimeConditionMode.TIME_WINDOW,
            startHour = 6, startMinute = 30,
            endHour = 8, endMinute = 30
        )
        assertTrue(GeoAlarmEvaluator.isTimeConditionSatisfied(daytime, ZonedDateTime.of(2026, 12, 21, 7, 15, 0, 0, zoneId)))
        assertFalse(GeoAlarmEvaluator.isTimeConditionSatisfied(daytime, ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, zoneId)))

        val overnight = GeoAlarmPreset(
            id = "night",
            latitude = targetLat,
            longitude = targetLon,
            repeatMode = RepeatMode.WEEKLY,
            weekdays = setOf(1), // Monday night -> Tuesday early morning
            timeMode = TimeConditionMode.TIME_WINDOW,
            startHour = 22, startMinute = 30,
            endHour = 5, endMinute = 0
        )
        val monLate = ZonedDateTime.of(2026, 12, 21, 23, 15, 0, 0, zoneId)
        val tueEarly = ZonedDateTime.of(2026, 12, 22, 3, 0, 0, 0, zoneId)
        val tueNoon = ZonedDateTime.of(2026, 12, 22, 12, 0, 0, 0, zoneId)
        val sunEarly = ZonedDateTime.of(2026, 12, 20, 3, 0, 0, 0, zoneId)

        assertTrue(GeoAlarmEvaluator.isTimeConditionSatisfied(overnight, monLate))
        assertTrue(GeoAlarmEvaluator.isTimeConditionSatisfied(overnight, tueEarly))
        assertFalse(GeoAlarmEvaluator.isTimeConditionSatisfied(overnight, tueNoon))
        assertFalse(GeoAlarmEvaluator.isTimeConditionSatisfied(overnight, sunEarly))
    }

    @Test
    fun exactTimeAtLocation_triggersOncePerDayInsideAreaOnly() {
        val preset = GeoAlarmPreset(
            id = "clock",
            name = "Orts-Wecker",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z", radiusMeters = 300.0)),
            repeatMode = RepeatMode.ALWAYS,
            timeMode = TimeConditionMode.AT_TIME_IF_IN_AREA,
            startHour = 7,
            startMinute = 30
        )
        val t0715 = ZonedDateTime.of(2026, 12, 21, 7, 15, 0, 0, zoneId)
        val t0730 = ZonedDateTime.of(2026, 12, 21, 7, 30, 0, 0, zoneId)
        val t0731 = ZonedDateTime.of(2026, 12, 21, 7, 31, 0, 0, zoneId)

        // Too early
        assertTrue(GeoAlarmEvaluator.evaluate(listOf(preset), emptyMap(), sampleNorthOfTarget(100.0), t0715).triggers.isEmpty())
        // Right time, outside radius
        assertTrue(GeoAlarmEvaluator.evaluate(listOf(preset), emptyMap(), sampleNorthOfTarget(800.0), t0730).triggers.isEmpty())
        // Right time, inside radius -> fires!
        val fired = GeoAlarmEvaluator.evaluate(listOf(preset), emptyMap(), sampleNorthOfTarget(100.0), t0730)
        assertEquals(1, fired.triggers.size)
        // Same day 1 minute later -> deduplicated!
        val deduped = GeoAlarmEvaluator.evaluate(listOf(preset), fired.updatedStates, sampleNorthOfTarget(100.0), t0731)
        assertTrue(deduped.triggers.isEmpty())
    }

    @Test
    fun gpsAccuracyGuard_ignoresVeryCoarseFix() {
        val preset = GeoAlarmPreset(
            id = "acc",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z", radiusMeters = 200.0)),
            repeatMode = RepeatMode.ALWAYS
        )
        val now = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zoneId)

        val coarse = GeoAlarmEvaluator.evaluate(listOf(preset), emptyMap(), sampleNorthOfTarget(100.0, accuracy = 800f), now)
        assertTrue(coarse.triggers.isEmpty())

        val precise = GeoAlarmEvaluator.evaluate(listOf(preset), coarse.updatedStates, sampleNorthOfTarget(100.0, accuracy = 18f), now)
        assertEquals(1, precise.triggers.size)
    }

    @Test
    fun pollingPlan_adaptsIntervalAndSleepsOutsideWindow() {
        val nearPreset = GeoAlarmPreset(
            id = "p",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z", radiusMeters = 500.0)),
            repeatMode = RepeatMode.ALWAYS,
            timeMode = TimeConditionMode.ANYTIME
        )
        val now = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zoneId)

        val nearPlan = GeoAlarmEvaluator.computePollingPlan(
            listOf(nearPreset),
            sampleNorthOfTarget(1200.0),
            now,
            GpsPowerMode.ADAPTIVE
        )
        assertTrue(nearPlan.shouldTrackNow)
        assertEquals(3_000L, nearPlan.intervalMs)

        val farPlan = GeoAlarmEvaluator.computePollingPlan(
            listOf(nearPreset),
            sampleNorthOfTarget(25_000.0),
            now,
            GpsPowerMode.ADAPTIVE
        )
        assertTrue(farPlan.shouldTrackNow)
        assertEquals(60_000L, farPlan.intervalMs)

        val scheduledPreset = nearPreset.copy(
            timeMode = TimeConditionMode.TIME_WINDOW,
            startHour = 14, startMinute = 0,
            endHour = 15, endMinute = 0
        )
        val sleepPlan = GeoAlarmEvaluator.computePollingPlan(
            listOf(scheduledPreset),
            sampleNorthOfTarget(1000.0),
            now,
            GpsPowerMode.ADAPTIVE
        )
        assertFalse(sleepPlan.shouldTrackNow)
        assertNotNull(sleepPlan.nextWakeupEpochMs)
    }

    @Test
    fun exitDirection_neverInside_doesNotTrigger() {
        val preset = GeoAlarmPreset(
            id = "exit-never",
            name = "Nur beim Verlassen",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z", label = "Raus!", radiusMeters = 500.0, alertType = ZoneAlertType.FULL_ALARM)),
            repeatMode = RepeatMode.ALWAYS,
            triggerDirection = TriggerDirection.EXIT
        )
        val now = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zoneId)
        val key = GeoAlarmEvaluator.stateKey("exit-never", "z")

        // Outside the radius without ever being inside -> no trigger, no seenInsideForExit
        val r1 = GeoAlarmEvaluator.evaluate(listOf(preset), emptyMap(), sampleNorthOfTarget(700.0), now)
        assertTrue(r1.triggers.isEmpty())
        assertTrue(r1.updatedStates[key]?.seenInsideForExit != true)

        // Further outside fixes stay silent as well
        val r2 = GeoAlarmEvaluator.evaluate(listOf(preset), r1.updatedStates, sampleNorthOfTarget(2_000.0), now.plusSeconds(10))
        assertTrue(r2.triggers.isEmpty())
        assertTrue(r2.updatedStates[key]?.seenInsideForExit != true)
    }

    @Test
    fun exitDirection_fullLifecycle_armsInside_firesOnExit_rearmsAfterCooldown() {
        val preset = GeoAlarmPreset(
            id = "exit-life",
            name = "Ausstieg",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z", label = "Raus!", radiusMeters = 500.0, alertType = ZoneAlertType.FULL_ALARM)),
            repeatMode = RepeatMode.ALWAYS,
            triggerDirection = TriggerDirection.EXIT
        )
        val t0 = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zoneId)
        val key = GeoAlarmEvaluator.stateKey("exit-life", "z")

        // 1) Enter inside radius: no trigger, but seenInsideForExit is remembered
        val r1 = GeoAlarmEvaluator.evaluate(listOf(preset), emptyMap(), sampleNorthOfTarget(300.0), t0)
        assertTrue(r1.triggers.isEmpty())
        assertEquals(true, r1.updatedStates[key]?.seenInsideForExit)

        // 2) Staying inside: still no trigger
        val r2 = GeoAlarmEvaluator.evaluate(listOf(preset), r1.updatedStates, sampleNorthOfTarget(200.0), t0.plusSeconds(10))
        assertTrue(r2.triggers.isEmpty())

        // 3) Exiting outside radius: fires and transitions to TRIGGERED_INSIDE
        val r3 = GeoAlarmEvaluator.evaluate(listOf(preset), r2.updatedStates, sampleNorthOfTarget(700.0), t0.plusSeconds(20))
        assertEquals(1, r3.triggers.size)
        assertEquals("z", r3.triggers.first().zone.id)
        assertEquals(ZoneArmState.TRIGGERED_INSIDE, r3.updatedStates[key]?.state)

        // 4) Still outside: does NOT re-trigger
        val r4 = GeoAlarmEvaluator.evaluate(listOf(preset), r3.updatedStates, sampleNorthOfTarget(800.0), t0.plusSeconds(30))
        assertTrue(r4.triggers.isEmpty())
        assertEquals(ZoneArmState.TRIGGERED_INSIDE, r4.updatedStates[key]?.state)

        // 5) Returning inside the re-arm buffer after cooldown -> re-arms with seenInsideForExit
        val r5 = GeoAlarmEvaluator.evaluate(listOf(preset), r4.updatedStates, sampleNorthOfTarget(300.0), t0.plusMinutes(5))
        assertTrue(r5.triggers.isEmpty())
        assertEquals(ZoneArmState.ARMED, r5.updatedStates[key]?.state)
        assertEquals(true, r5.updatedStates[key]?.seenInsideForExit)

        // 6) Exiting again -> triggers again
        val r6 = GeoAlarmEvaluator.evaluate(listOf(preset), r5.updatedStates, sampleNorthOfTarget(700.0), t0.plusMinutes(6))
        assertEquals(1, r6.triggers.size)
        assertEquals(ZoneArmState.TRIGGERED_INSIDE, r6.updatedStates[key]?.state)
    }

    @Test
    fun staleGpsFix_enforceFreshness_computesDistancesButDoesNotTrigger() {
        val preset = GeoAlarmPreset(
            id = "stale",
            name = "Frischepflicht",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z", radiusMeters = 500.0)),
            repeatMode = RepeatMode.ALWAYS
        )
        val now = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zoneId)
        val nowMs = now.toInstant().toEpochMilli()

        // Fix is 5 minutes old -> stale under the default 180 s max age,
        // even though the position is well inside the radius
        val staleSample = sampleNorthOfTarget(100.0, timestampMs = nowMs - 5 * 60 * 1000L)
        val stale = GeoAlarmEvaluator.evaluate(
            listOf(preset), emptyMap(), staleSample, now,
            enforceFreshness = true
        )
        assertTrue(stale.triggers.isEmpty())
        assertTrue(stale.presetsToDisable.isEmpty())
        // Distances are still computed for UI display
        val staleDistance = stale.distancesByPresetId["stale"]
        assertNotNull(staleDistance)
        assertTrue("Expected ~100m, got $staleDistance", staleDistance!! in 50.0..150.0)

        // Fresh fix (10 s old) at the same position -> triggers normally
        val freshSample = sampleNorthOfTarget(100.0, timestampMs = nowMs - 10_000L)
        val fresh = GeoAlarmEvaluator.evaluate(
            listOf(preset), stale.updatedStates, freshSample, now,
            enforceFreshness = true
        )
        assertEquals(1, fresh.triggers.size)
        assertEquals("z", fresh.triggers.first().zone.id)
    }

    @Test
    fun computeEtaSeconds_reasonableWhenMovingTowardsTarget() {
        // (2000 m - 500 m) / 10 m/s = 150 s
        assertEquals(150L, GeoAlarmEvaluator.computeEtaSeconds(2000.0, 500.0, 10f))
        // (1500 m - 300 m) / 5 m/s = 240 s
        assertEquals(240L, GeoAlarmEvaluator.computeEtaSeconds(1500.0, 300.0, 5f))
    }

    @Test
    fun computeEtaSeconds_nullWhenTooSlowOrAlreadyInside() {
        // Speed below 1.5 m/s -> null
        assertNull(GeoAlarmEvaluator.computeEtaSeconds(2000.0, 500.0, 1.4f))
        assertNull(GeoAlarmEvaluator.computeEtaSeconds(2000.0, 500.0, 0f))
        // Already inside the innermost radius -> null
        assertNull(GeoAlarmEvaluator.computeEtaSeconds(300.0, 500.0, 10f))
        assertNull(GeoAlarmEvaluator.computeEtaSeconds(500.0, 500.0, 10f))
    }

    @Test
    fun signalLoss_triggersWhenApproachingAndEtaElapsed() {
        val preset = GeoAlarmPreset(
            id = "sig",
            name = "Signalverlust-Alarm",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z", radiusMeters = 500.0)),
            repeatMode = RepeatMode.ALWAYS,
            triggerDirection = TriggerDirection.ENTER
        )
        // Last fix ~2 km north of the target (outside 2x max radius, so the
        // near-timeout path stays silent and only the approach path can fire),
        // already 2 minutes old at evaluation time.
        val lastFix = sampleNorthOfTarget(2000.0, timestampMs = 1_000_000L)

        val alerts = GeoAlarmEvaluator.evaluateSignalLoss(
            presets = listOf(preset),
            lastLocation = lastFix,
            etaSecondsByPresetId = mapOf("sig" to 120L),
            trendByPresetId = mapOf("sig" to ApproachTrend.APPROACHING),
            nowEpochMs = 1_000_000L + 120_000L,
            alreadyAlertedPresetIds = emptySet()
        )

        assertEquals(1, alerts.size)
        assertEquals("sig", alerts.first().preset.id)
        assertEquals(120L, alerts.first().silentSeconds)
    }

    @Test
    fun signalLoss_doesNotTriggerWhenFixIsFreshOrMovingAwayOrAlreadyAlerted() {
        val preset = GeoAlarmPreset(
            id = "sig",
            name = "Signalverlust-Alarm",
            latitude = targetLat,
            longitude = targetLon,
            zones = listOf(RadiusZone(id = "z", radiusMeters = 500.0)),
            repeatMode = RepeatMode.ALWAYS,
            triggerDirection = TriggerDirection.ENTER
        )
        val lastFix = sampleNorthOfTarget(2000.0, timestampMs = 1_000_000L)
        val eta = mapOf("sig" to 120L)

        // 1) Fresh fix (30 s old < 60 s silent threshold) -> silence,
        //    even when approaching with a due ETA
        val fresh = GeoAlarmEvaluator.evaluateSignalLoss(
            presets = listOf(preset),
            lastLocation = lastFix,
            etaSecondsByPresetId = eta,
            trendByPresetId = mapOf("sig" to ApproachTrend.APPROACHING),
            nowEpochMs = 1_000_000L + 30_000L,
            alreadyAlertedPresetIds = emptySet()
        )
        assertTrue(fresh.isEmpty())

        // 2) Moving away from the target -> no approach-due alert.
        //    (Distance ~2 km > 2x max radius, so the near-timeout path is silent too.)
        val movingAway = GeoAlarmEvaluator.evaluateSignalLoss(
            presets = listOf(preset),
            lastLocation = lastFix,
            etaSecondsByPresetId = eta,
            trendByPresetId = mapOf("sig" to ApproachTrend.MOVING_AWAY),
            nowEpochMs = 1_000_000L + 120_000L,
            alreadyAlertedPresetIds = emptySet()
        )
        assertTrue(movingAway.isEmpty())

        // 3) Already alerted during this outage -> no duplicate alert,
        //    even though approach + ETA would otherwise fire
        val alreadyAlerted = GeoAlarmEvaluator.evaluateSignalLoss(
            presets = listOf(preset),
            lastLocation = lastFix,
            etaSecondsByPresetId = eta,
            trendByPresetId = mapOf("sig" to ApproachTrend.APPROACHING),
            nowEpochMs = 1_000_000L + 120_000L,
            alreadyAlertedPresetIds = setOf("sig")
        )
        assertTrue(alreadyAlerted.isEmpty())
    }
}
