// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.engine

import app.waywake.model.AltitudeSample
import app.waywake.model.LocationSample
import app.waywake.model.SkiLift
import app.waywake.model.SkiLiftArmState
import app.waywake.model.SkiLiftRuntimeState
import app.waywake.model.SkiLiftType
import app.waywake.model.SkiModeConfig
import app.waywake.model.SkiMotionState
import app.waywake.model.SkiResort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/**
 * Pure-JVM unit tests for [SkiLiftEvaluator]. The evaluator has no Android
 * dependencies, so the whole ski-mode state machine (uphill detection, top
 * station trigger, downhill/speed rejection, hysteresis) runs on the JVM.
 *
 * Geometry fixture: a gondola running due north from
 * (47.0000, 11.0000) "Talstation" to (47.0100, 11.0000) "Bergstation"
 * (~1112 m). The rider is placed on the lift line, X meters south of the
 * top station.
 */
class SkiLiftEvaluatorTest {

    private companion object {
        const val NOW = 1_000_000L
        const val BOTTOM_LAT = 47.0000
        const val BOTTOM_LON = 11.0000
        const val TOP_LAT = 47.0100 // ~1112 m north of the bottom station
        const val TOP_LON = 11.0000
        const val METERS_PER_DEG_LAT = 111_320.0
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private fun lift(
        id: String = "lift-1",
        name: String = "Gondel A",
        type: SkiLiftType = SkiLiftType.GONDOLA,
        bottomLat: Double = BOTTOM_LAT,
        bottomLon: Double = BOTTOM_LON,
        topLat: Double = TOP_LAT,
        topLon: Double = TOP_LON
    ): SkiLift = SkiLift(
        id = id,
        name = name,
        type = type,
        bottomLat = bottomLat,
        bottomLon = bottomLon,
        topLat = topLat,
        topLon = topLon,
        bottomEleMeters = 1000.0,
        topEleMeters = 1800.0
    )

    private fun resort(vararg lifts: SkiLift): SkiResort = SkiResort(
        id = "resort-1",
        name = "Test Resort",
        region = "Tirol",
        country = "AT",
        centerLat = 47.005,
        centerLon = 11.0,
        southLat = 47.0,
        westLon = 11.0,
        northLat = 47.02,
        eastLon = 11.02,
        lifts = lifts.toList()
    )

    private fun config(
        enabled: Boolean = true,
        radius: Double = 130.0,
        includeChairs: Boolean = false
    ): SkiModeConfig = SkiModeConfig(
        isEnabled = enabled,
        alertRadiusMeters = radius,
        includeChairLifts = includeChairs
    )

    /** Location on the lift line, [metersSouthOfTop] south of the top station. */
    private fun locNearTop(metersSouthOfTop: Double, speedMps: Float = 2f): LocationSample =
        LocationSample(
            latitude = TOP_LAT - metersSouthOfTop / METERS_PER_DEG_LAT,
            longitude = TOP_LON,
            accuracyMeters = 10f,
            speedMps = speedMps,
            timestampMs = NOW
        )

    private val bottomLoc: LocationSample
        get() = LocationSample(BOTTOM_LAT, BOTTOM_LON, 10f, 2f, NOW)

    /** Rising altitude track: [gain] meters over the trailing 60 s (11 samples, 6 s apart). */
    private fun ascendingSamples(
        now: Long = NOW,
        startAlt: Double = 1000.0,
        gain: Double = 40.0,
        barometric: Boolean = true
    ): List<AltitudeSample> = (0..10).map { i ->
        AltitudeSample(now - 60_000L + 6_000L * i, startAlt + gain * i / 10.0, barometric)
    }

    /** Falling altitude track: [drop] meters over the trailing 60 s. */
    private fun descendingSamples(now: Long = NOW, startAlt: Double = 1040.0, drop: Double = 80.0): List<AltitudeSample> =
        ascendingSamples(now, startAlt, -drop)

    /** Flat altitude track (standing still). */
    private fun flatSamples(now: Long = NOW, alt: Double = 1040.0): List<AltitudeSample> =
        (0..10).map { i -> AltitudeSample(now - 60_000L + 6_000L * i, alt, true) }

    private fun eval(
        resort: SkiResort?,
        cfg: SkiModeConfig = config(),
        loc: LocationSample = locNearTop(80.0),
        samples: List<AltitudeSample>? = null,
        states: Map<String, SkiLiftRuntimeState> = emptyMap(),
        now: Long = NOW,
        barometer: Boolean = true
    ): SkiLiftEvaluator.SkiEvalResult = SkiLiftEvaluator.evaluate(
        resort = resort,
        config = cfg,
        location = loc,
        altitudeSamples = samples ?: ascendingSamples(now),
        runtimeStates = states,
        nowEpochMs = now,
        currentBarometerActive = barometer
    )

    // ------------------------------------------------------------------
    // Geo helpers
    // ------------------------------------------------------------------

    @Test
    fun haversineMeters_knownLatitudeDistance() {
        val d = SkiLiftEvaluator.haversineMeters(BOTTOM_LAT, BOTTOM_LON, TOP_LAT, TOP_LON)
        assertTrue("expected ~1112m, got $d", d in 1100.0..1125.0)
        assertEquals(0.0, SkiLiftEvaluator.haversineMeters(47.0, 11.0, 47.0, 11.0), 0.0001)
    }

    @Test
    fun distanceToSegmentMeters_onSegmentAndBeside() {
        val onLine = SkiLiftEvaluator.distanceToSegmentMeters(47.005, 11.0, BOTTOM_LAT, BOTTOM_LON, TOP_LAT, TOP_LON)
        assertTrue("point on the segment must be ~0m away, got $onLine", onLine < 1.0)

        val metersPerDegLon = METERS_PER_DEG_LAT * cos(Math.toRadians(47.005))
        val beside = SkiLiftEvaluator.distanceToSegmentMeters(
            47.005, 11.0 + 100.0 / metersPerDegLon,
            BOTTOM_LAT, BOTTOM_LON, TOP_LAT, TOP_LON
        )
        assertTrue("expected ~100m, got $beside", beside in 90.0..110.0)
    }

    // ------------------------------------------------------------------
    // Core trigger behaviour
    // ------------------------------------------------------------------

    @Test
    fun uphillApproachAtTopStation_triggersImmediately() {
        val res = eval(resort(lift()))

        assertEquals(1, res.triggers.size)
        val event = res.triggers.first()
        assertEquals("lift-1", event.lift.id)
        assertTrue("dTop expected ~80m, got ${event.distanceToTopMeters}", event.distanceToTopMeters in 70.0..90.0)
        assertTrue("netGain expected ~38m, got ${event.netGainMeters}", event.netGainMeters in 30.0..45.0)
        assertTrue("vSpeed expected ~0.67m/s, got ${event.verticalSpeedMps}", event.verticalSpeedMps in 0.5..0.9)

        val state = res.updatedStates["lift-1"]!!
        assertEquals(SkiLiftArmState.TRIGGERED, state.state)
        assertEquals(NOW, state.lastTriggeredEpochMs)
        assertEquals(1040.0, state.altitudeAtTriggerMeters!!, 0.001)

        assertEquals(SkiMotionState.ASCENDING, res.status.motionState)
        assertTrue(res.status.isSkiModeActive)
        assertEquals("resort-1", res.status.activeResortId)
        assertEquals("Test Resort", res.status.activeResortName)
        assertEquals("Gondel A", res.status.nearestLiftName)
        assertTrue(res.status.nearestTopDistanceMeters!! in 70.0..90.0)
    }

    @Test
    fun twoConsecutiveApproachHits_triggerOnSecondEvaluation() {
        val r1 = eval(resort(lift()), loc = locNearTop(120.0))
        assertTrue("single weak hit (dTop=120 > radius*0.7) must not trigger", r1.triggers.isEmpty())
        assertEquals(1, r1.updatedStates["lift-1"]!!.consecutiveApproachHits)

        val r2 = eval(resort(lift()), loc = locNearTop(110.0), states = r1.updatedStates)
        assertEquals(1, r2.triggers.size)
        assertEquals(SkiLiftArmState.TRIGGERED, r2.updatedStates["lift-1"]!!.state)
    }

    @Test
    fun descendingAtTopStation_neverTriggers() {
        val res = eval(resort(lift()), loc = locNearTop(50.0), samples = descendingSamples())
        assertTrue(res.triggers.isEmpty())
        assertEquals(SkiMotionState.DESCENDING, res.status.motionState)
        assertEquals(SkiLiftArmState.ARMED, res.updatedStates["lift-1"]!!.state)
    }

    @Test
    fun highSpeedAboveThreshold_neverTriggers() {
        // 20 m/s = 72 km/h -> downhill skiing, even with a rising altitude track
        val res = eval(resort(lift()), loc = locNearTop(50.0, speedMps = 20f))
        assertTrue(res.triggers.isEmpty())
        assertEquals(SkiMotionState.DESCENDING, res.status.motionState)
        assertEquals(SkiLiftArmState.ARMED, res.updatedStates["lift-1"]!!.state)
    }

    @Test
    fun standingAtTopStation_atStation_doesNotRetrigger() {
        val r1 = eval(resort(lift()))
        assertEquals(1, r1.triggers.size)

        val r2 = eval(
            resort(lift()),
            loc = locNearTop(80.0, speedMps = 0f),
            samples = flatSamples(NOW + 10_000L),
            states = r1.updatedStates,
            now = NOW + 10_000L
        )
        assertTrue(r2.triggers.isEmpty())
        assertEquals(SkiMotionState.AT_STATION, r2.status.motionState)
        assertEquals("must stay TRIGGERED (no re-arm inside the margin)", SkiLiftArmState.TRIGGERED, r2.updatedStates["lift-1"]!!.state)
    }

    @Test
    fun idleAtTopStation_doesNotRetrigger() {
        val r1 = eval(resort(lift()))
        assertEquals(1, r1.triggers.size)

        val r2 = eval(
            resort(lift()),
            loc = locNearTop(80.0, speedMps = 2f), // moving slowly on flat ground -> IDLE
            samples = flatSamples(NOW + 10_000L),
            states = r1.updatedStates,
            now = NOW + 10_000L
        )
        assertTrue(r2.triggers.isEmpty())
        assertEquals(SkiMotionState.IDLE, r2.status.motionState)
        assertEquals(SkiLiftArmState.TRIGGERED, r2.updatedStates["lift-1"]!!.state)
    }

    @Test
    fun bottomStation_neverTriggers() {
        // At the valley station dTop (~1112m) is far outside the radius and dTop > dBottom
        val res = eval(resort(lift()), loc = bottomLoc)
        assertTrue(res.triggers.isEmpty())
        assertTrue(res.status.nearestTopDistanceMeters!! in 1100.0..1125.0)
        assertEquals(SkiLiftArmState.ARMED, res.updatedStates["lift-1"]!!.state)
    }

    // ------------------------------------------------------------------
    // Lift type filtering
    // ------------------------------------------------------------------

    @Test
    fun chairLift_ignoredWhenChairLiftsNotIncluded() {
        val res = eval(resort(lift(type = SkiLiftType.CHAIR_LIFT)), cfg = config(includeChairs = false))
        assertTrue(res.triggers.isEmpty())
        assertNull("no candidate lifts -> no nearest lift", res.status.nearestLiftName)
    }

    @Test
    fun chairLift_triggersWhenIncluded() {
        val res = eval(resort(lift(type = SkiLiftType.CHAIR_LIFT)), cfg = config(includeChairs = true))
        assertEquals(1, res.triggers.size)
        assertEquals(SkiLiftType.CHAIR_LIFT, res.triggers.first().lift.type)
    }

    @Test
    fun enclosedLiftTypes_allTriggerWithoutChairFlag() {
        for (type in listOf(SkiLiftType.GONDOLA, SkiLiftType.CABLE_CAR, SkiLiftType.MIXED_LIFT)) {
            val res = eval(resort(lift(type = type)), cfg = config(includeChairs = false))
            assertEquals("$type must trigger with includeChairLifts=false", 1, res.triggers.size)
            assertEquals(type, res.triggers.first().lift.type)
        }
    }

    // ------------------------------------------------------------------
    // Altitude source & status flag propagation
    // ------------------------------------------------------------------

    @Test
    fun barometerFlag_isPropagatedToStatus() {
        assertTrue(eval(resort(lift()), barometer = true).status.isBarometerActive)
        assertFalse(eval(resort(lift()), barometer = false).status.isBarometerActive)
    }

    @Test
    fun gpsAltitudeFallback_triggersSameAsBarometric() {
        // isBarometric=false on every sample (pure GPS altitude) must behave identically
        val res = eval(resort(lift()), samples = ascendingSamples(barometric = false))
        assertEquals(1, res.triggers.size)
        assertEquals(1040.0, res.status.currentAltitudeMeters!!, 0.001)
    }

    // ------------------------------------------------------------------
    // Hysteresis / re-arm
    // ------------------------------------------------------------------

    @Test
    fun hysteresis_staysTriggeredInsideFarMargin() {
        val r1 = eval(resort(lift()))
        assertEquals(1, r1.triggers.size)

        // 230 m from the top: inside radius+150 (=280m) -> still TRIGGERED, no re-arm
        val r2 = eval(resort(lift()), loc = locNearTop(230.0), states = r1.updatedStates, now = NOW + 10_000L)
        assertTrue(r2.triggers.isEmpty())
        assertEquals(SkiLiftArmState.TRIGGERED, r2.updatedStates["lift-1"]!!.state)
    }

    @Test
    fun hysteresis_rearmsWhenFarAway_andTriggersAgain() {
        val r1 = eval(resort(lift()))
        assertEquals(1, r1.triggers.size)

        // 300 m from the top: beyond radius+150 (=280m) -> re-arm to ARMED (no trigger this round)
        val r2 = eval(resort(lift()), loc = locNearTop(300.0), states = r1.updatedStates, now = NOW + 10_000L)
        assertTrue(r2.triggers.isEmpty())
        assertEquals(SkiLiftArmState.ARMED, r2.updatedStates["lift-1"]!!.state)

        // Approaching the top again -> triggers once more
        val r3 = eval(resort(lift()), loc = locNearTop(80.0), states = r2.updatedStates, now = NOW + 20_000L)
        assertEquals(1, r3.triggers.size)
        assertEquals(SkiLiftArmState.TRIGGERED, r3.updatedStates["lift-1"]!!.state)
    }

    @Test
    fun hysteresis_rearmsAfterDescentOf30m() {
        val r1 = eval(resort(lift())) // altitudeAtTrigger = 1040 m
        assertEquals(1, r1.triggers.size)

        // Descending 80 m (>= 30 m) while still at the top station -> re-arm
        val r2 = eval(
            resort(lift()),
            loc = locNearTop(80.0),
            samples = descendingSamples(NOW + 60_000L, startAlt = 1040.0, drop = 80.0),
            states = r1.updatedStates,
            now = NOW + 60_000L
        )
        assertTrue(r2.triggers.isEmpty())
        assertEquals(SkiMotionState.DESCENDING, r2.status.motionState)
        assertEquals(SkiLiftArmState.ARMED, r2.updatedStates["lift-1"]!!.state)
    }

    @Test
    fun hysteresis_rearmsAfterFiveMinuteCooldown() {
        val r1 = eval(resort(lift()))
        assertEquals(1, r1.triggers.size)

        // Same spot, 5 minutes later -> cooldown elapsed -> re-arm (no trigger this round)
        val r2 = eval(resort(lift()), states = r1.updatedStates, now = NOW + 300_000L)
        assertTrue(r2.triggers.isEmpty())
        assertEquals(SkiLiftArmState.ARMED, r2.updatedStates["lift-1"]!!.state)

        // Next evaluation at the top -> strong single hit -> triggers again
        val r3 = eval(resort(lift()), states = r2.updatedStates, now = NOW + 310_000L)
        assertEquals(1, r3.triggers.size)
    }

    // ------------------------------------------------------------------
    // Corridor & resort filtering
    // ------------------------------------------------------------------

    @Test
    fun parallelLiftOutsideCorridor_doesNotTrigger() {
        val liftA = lift(id = "lift-a", name = "Gondel A")
        val liftB = lift(
            id = "lift-b",
            name = "Gondel B",
            bottomLon = BOTTOM_LON + 0.005, // ~380 m east -> outside the corridor
            topLon = TOP_LON + 0.005
        )
        val res = eval(resort(liftA, liftB))
        assertEquals(1, res.triggers.size)
        assertEquals("lift-a", res.triggers.first().lift.id)
        assertEquals("Gondel A", res.status.nearestLiftName)
        assertEquals(SkiLiftArmState.ARMED, res.updatedStates["lift-b"]!!.state)
    }

    @Test
    fun disabledConfig_yieldsNoTriggers() {
        val res = eval(resort(lift()), cfg = config(enabled = false))
        assertTrue(res.triggers.isEmpty())
        assertFalse(res.status.isSkiModeActive)
        assertNull(res.status.nearestLiftName)
    }

    @Test
    fun nullResort_yieldsNoTriggers() {
        val res = eval(null)
        assertTrue(res.triggers.isEmpty())
        assertFalse(res.status.isSkiModeActive)
        assertNull(res.status.activeResortId)
        assertNull(res.status.activeResortName)
        assertNull(res.status.nearestLiftName)
    }

    // ------------------------------------------------------------------
    // Robustness
    // ------------------------------------------------------------------

    @Test
    fun liftWithNaNCoordinates_isIgnored() {
        val broken = lift().copy(topLat = Double.NaN)
        val res = eval(resort(broken))
        assertTrue(res.triggers.isEmpty())
        assertNull(res.status.nearestLiftName)
    }

    @Test
    fun nanLocation_doesNotThrowAndDoesNotTrigger() {
        val loc = LocationSample(Double.NaN, Double.NaN, 10f, 2f, NOW)
        val res = eval(resort(lift()), loc = loc)
        assertTrue(res.triggers.isEmpty())
    }

    @Test
    fun emptyAltitudeHistory_yieldsNoTrigger() {
        val res = eval(resort(lift()), samples = emptyList())
        assertTrue(res.triggers.isEmpty())
        assertNull(res.status.currentAltitudeMeters)
        assertEquals(SkiMotionState.IDLE, res.status.motionState)
    }

    // ------------------------------------------------------------------
    // Radius clamping & approach confirmation
    // ------------------------------------------------------------------

    @Test
    fun alertRadius_isClampedToMax300() {
        val cfg = config(radius = 1000.0) // coerced to 300
        // 250 m: inside 300 but outside strong-hit zone (300*0.7=210) -> single weak hit only
        val r1 = eval(resort(lift()), cfg = cfg, loc = locNearTop(250.0))
        assertTrue("250m must not strong-trigger with clamped radius 300", r1.triggers.isEmpty())
        assertEquals(1, r1.updatedStates["lift-1"]!!.consecutiveApproachHits)

        val r2 = eval(resort(lift()), cfg = cfg, loc = locNearTop(240.0), states = r1.updatedStates)
        assertEquals(1, r2.triggers.size)
    }

    @Test
    fun alertRadius_isClampedToMin60() {
        val cfg = config(radius = 10.0) // coerced to 60
        // 55 m: only inside the radius because of the 60 m minimum clamp
        val r1 = eval(resort(lift()), cfg = cfg, loc = locNearTop(55.0))
        assertTrue(r1.triggers.isEmpty())
        assertEquals("radius clamp to 60m must let 55m count as near-top", 1, r1.updatedStates["lift-1"]!!.consecutiveApproachHits)

        val r2 = eval(resort(lift()), cfg = cfg, loc = locNearTop(50.0), states = r1.updatedStates)
        assertEquals(1, r2.triggers.size)
    }

    @Test
    fun approachRegressionBeyond8m_resetsHitCounter() {
        val r1 = eval(resort(lift()), loc = locNearTop(100.0))
        assertTrue(r1.triggers.isEmpty())
        assertEquals(1, r1.updatedStates["lift-1"]!!.consecutiveApproachHits)

        // Distance grows by 20 m (> 8 m tolerance) -> not approaching -> hits reset
        val r2 = eval(resort(lift()), loc = locNearTop(120.0), states = r1.updatedStates)
        assertTrue(r2.triggers.isEmpty())
        assertEquals(0, r2.updatedStates["lift-1"]!!.consecutiveApproachHits)

        val r3 = eval(resort(lift()), loc = locNearTop(110.0), states = r2.updatedStates)
        assertTrue(r3.triggers.isEmpty())
        assertEquals(1, r3.updatedStates["lift-1"]!!.consecutiveApproachHits)

        val r4 = eval(resort(lift()), loc = locNearTop(105.0), states = r3.updatedStates)
        assertEquals(1, r4.triggers.size)
    }
}
