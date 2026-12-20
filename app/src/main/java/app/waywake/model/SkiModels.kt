// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.model

import kotlinx.serialization.Serializable

@Serializable
enum class SkiLiftType(val label: String) {
    GONDOLA("Gondelbahn"),
    CABLE_CAR("Seilbahn"),
    MIXED_LIFT("Kombibahn"),
    CHAIR_LIFT("Sessellift")
}

@Serializable
data class SkiLift(
    val id: String,
    val name: String,
    val type: SkiLiftType,
    val bottomLat: Double,
    val bottomLon: Double,
    val topLat: Double,
    val topLon: Double,
    val bottomEleMeters: Double? = null,
    val topEleMeters: Double? = null
) {
    /** Enclosed cabins (gondola / cable car / mixed) protect against wind & cold. */
    val isEnclosed: Boolean
        get() = type != SkiLiftType.CHAIR_LIFT
}

@Serializable
data class SkiResort(
    val id: String,
    val name: String,
    val region: String,
    val country: String,
    val centerLat: Double,
    val centerLon: Double,
    val southLat: Double,
    val westLon: Double,
    val northLat: Double,
    val eastLon: Double,
    val lifts: List<SkiLift> = emptyList(),
    val lastUpdatedEpochMs: Long = 0L,
    val isCustom: Boolean = false,
    val countryCode: String = "",
    val expectedEnclosedLifts: Int = 0,
    val expectedChairLifts: Int = 0,
    val maxElevationMeters: Int? = null,
    val isFromGlobalCloud: Boolean = false
)

@Serializable
data class SkiCloudSyncMeta(
    val totalResorts: Int = 0,
    val lastSyncedEpochMs: Long = 0L,
    val sourceLabel: String = "Kuratierter Katalog",
    val isCloudSynced: Boolean = false
)

@Serializable
data class SkiModeConfig(
    val isEnabled: Boolean = false,
    val selectedResortId: String? = null,
    val alertRadiusMeters: Double = 130.0,
    val includeChairLifts: Boolean = false,
    val alertType: ZoneAlertType = ZoneAlertType.FULL_ALARM,
    val soundEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val crescendoEnabled: Boolean = true,
    val speakAnnouncement: Boolean = true,
    val audioRouting: AudioRoutingMode = AudioRoutingMode.SPEAKER_AND_HEADPHONES
)

@Serializable
data class AltitudeSample(
    val timestampMs: Long,
    val altitudeMeters: Double,
    val isBarometric: Boolean
)

@Serializable
enum class SkiLiftArmState {
    ARMED,
    TRIGGERED
}

@Serializable
data class SkiLiftRuntimeState(
    val state: SkiLiftArmState = SkiLiftArmState.ARMED,
    val lastTriggeredEpochMs: Long = 0L,
    val lastDistanceToTopMeters: Double? = null,
    val consecutiveApproachHits: Int = 0,
    val altitudeAtTriggerMeters: Double? = null
)

@Serializable
enum class SkiMotionState(val label: String) {
    IDLE("Bereit"),
    ASCENDING("↑ Bergfahrt"),
    DESCENDING("↓ Abfahrt"),
    AT_STATION("Station")
}

@Serializable
data class SkiLiveStatus(
    val isSkiModeActive: Boolean = false,
    val activeResortId: String? = null,
    val activeResortName: String? = null,
    val currentAltitudeMeters: Double? = null,
    val isBarometerActive: Boolean = false,
    val verticalSpeedMps: Double = 0.0,
    val netGain60sMeters: Double = 0.0,
    val motionState: SkiMotionState = SkiMotionState.IDLE,
    val nearestLiftName: String? = null,
    val nearestTopDistanceMeters: Double? = null,
    val isSimulating: Boolean = false,
    val lastSimulationMessage: String? = null
)

@Serializable
data class SkiTriggerEvent(
    val lift: SkiLift,
    val distanceToTopMeters: Double,
    val verticalSpeedMps: Double,
    val netGainMeters: Double
)
