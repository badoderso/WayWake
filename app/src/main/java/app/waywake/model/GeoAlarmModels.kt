// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.model

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.util.Locale
import java.util.UUID

@Serializable
enum class AlarmCategory(val label: String) {
    BUS("Bus"),
    TRAIN("Zug / Bahn"),
    HOME("Zuhause"),
    SCHOOL_WORK("Schule / Arbeit"),
    CUSTOM("Sonstiges")
}

@Serializable
enum class RepeatMode(val label: String) {
    ONCE("Einmalig"),
    ALWAYS("Immer wiederholend"),
    WEEKLY("Wochentage")
}

@Serializable
enum class TimeConditionMode(val label: String) {
    ANYTIME("Immer (nur Ort)"),
    TIME_WINDOW("Ort + Zeitfenster"),
    AT_TIME_IF_IN_AREA("Ort + Uhrzeit")
}

@Serializable
enum class ZoneAlertType(val label: String) {
    FULL_ALARM("Weck-Alarm"),
    GENTLE_ALERT("Sanfter Hinweis"),
    VIBRATE_ONLY("Nur Vibration")
}

@Serializable
enum class TriggerDirection(val label: String) {
    ENTER("Beim Betreten"),
    EXIT("Beim Verlassen")
}

@Serializable
enum class AudioRoutingMode(val label: String) {
    SPEAKER_AND_HEADPHONES("Lautsprecher & Kopfhörer"),
    HEADPHONES_ONLY_IF_CONNECTED("Diskret über Kopfhörer (wenn verbunden)")
}

@Serializable
enum class ApproachTrend {
    APPROACHING,
    MOVING_AWAY,
    STATIONARY
}

@Serializable
data class TriggerHistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val presetName: String,
    val zoneLabel: String,
    val radiusMeters: Double,
    val distanceMeters: Double,
    val alertType: ZoneAlertType,
    val direction: TriggerDirection = TriggerDirection.ENTER,
    val isSimulated: Boolean = false
)

@Serializable
enum class GpsPowerMode(val label: String, val description: String) {
    ADAPTIVE(
        "Adaptiv (Empfohlen)",
        "Wechselt automatisch je nach Entfernung & Geschwindigkeit (3 s – 60 s)."
    ),
    HIGH_ACCURACY(
        "Max. Genauigkeit",
        "Prüft häufiger (3 s – 5 s). Ideal im Bus oder Zug, höherer Akkuverbrauch."
    ),
    BATTERY_SAVER(
        "Energiesparend",
        "Größere Intervalle (15 s – 90 s). Schont den Akku bei langen Strecken."
    )
}

@Serializable
data class RadiusZone(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "Weck-Alarm",
    val radiusMeters: Double = 500.0,
    val alertType: ZoneAlertType = ZoneAlertType.FULL_ALARM
)

@Serializable
data class GeoAlarmPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val subtitle: String = "",
    val category: AlarmCategory = AlarmCategory.BUS,
    val latitude: Double = 48.137154,
    val longitude: Double = 11.576124,
    val zones: List<RadiusZone> = listOf(
        RadiusZone(label = "Weck-Alarm", radiusMeters = 500.0, alertType = ZoneAlertType.FULL_ALARM)
    ),
    val isEnabled: Boolean = true,
    val repeatMode: RepeatMode = RepeatMode.ONCE,
    val weekdays: Set<Int> = setOf(1, 2, 3, 4, 5), // ISO 1=Mo .. 7=So
    val timeMode: TimeConditionMode = TimeConditionMode.ANYTIME,
    val startHour: Int = 6,
    val startMinute: Int = 30,
    val endHour: Int = 8,
    val endMinute: Int = 30,
    val soundEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val crescendoEnabled: Boolean = true,
    val ringtoneUri: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val triggerDirection: TriggerDirection = TriggerDirection.ENTER,
    val audioRouting: AudioRoutingMode = AudioRoutingMode.SPEAKER_AND_HEADPHONES,
    val profileGroup: String = "",
    val fallbackTimerMinutes: Int? = null,
    val armedAtEpochMs: Long? = null,
    val speakAnnouncement: Boolean = false,
    val isPinned: Boolean = false
)

@Serializable
enum class ZoneArmState {
    ARMED,
    TRIGGERED_INSIDE
}

@Serializable
data class ZoneRuntimeState(
    val state: ZoneArmState = ZoneArmState.ARMED,
    val lastTriggeredEpochMs: Long = 0L,
    val lastTriggeredDateKey: String? = null,
    val consecutiveInsideHits: Int = 0,
    val seenInsideForExit: Boolean = false
)

@Serializable
enum class AppThemeMode(val label: String) {
    SYSTEM("System (One UI)"),
    DARK("Dunkel (AMOLED)"),
    LIGHT("Hell")
}

@Serializable
data class AppSettings(
    val gpsPowerMode: GpsPowerMode = GpsPowerMode.ADAPTIVE,
    val defaultSnoozeMinutes: Int = 3,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val onboardingCompleted: Boolean = false,
    val signalLossAlertEnabled: Boolean = true,
    val volumeButtonSnooze: Boolean = true,
    val overrideAlarmVolumePercent: Int? = null,
    val darkMapTiles: Boolean = true,
    val updateRepoSlug: String = ""
)

data class LocationSample(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val timestampMs: Long,
    val altitudeMeters: Double? = null
)

data class ActiveRingingInfo(
    val presetId: String,
    val presetName: String,
    val zoneLabel: String,
    val radiusMeters: Double,
    val distanceMeters: Double,
    val ringtoneUri: String?,
    val soundEnabled: Boolean,
    val vibrateEnabled: Boolean,
    val crescendoEnabled: Boolean,
    val audioRouting: AudioRoutingMode = AudioRoutingMode.SPEAKER_AND_HEADPHONES,
    val isSimulated: Boolean = false,
    val speakAnnouncement: Boolean = false,
    val overrideAlarmVolumePercent: Int? = null,
    val isFallbackTrigger: Boolean = false
)

data class LiveTrackingState(
    val isServiceRunning: Boolean = false,
    val waitingForScheduledWindow: Boolean = false,
    val nextScheduledEpochMs: Long? = null,
    val lastLocation: LocationSample? = null,
    val distancesByPresetId: Map<String, Double> = emptyMap(),
    val activeRingStatus: ActiveRingingInfo? = null,
    val missingPermissionWarning: Boolean = false,
    val etaSecondsByPresetId: Map<String, Long> = emptyMap(),
    val trendByPresetId: Map<String, ApproachTrend> = emptyMap(),
    val isSimulating: Boolean = false,
    val simulatedPresetName: String? = null,
    val gpsSignalLostSeconds: Long = 0L,
    val signalLossWarningActive: Boolean = false,
    val skiStatus: SkiLiveStatus = SkiLiveStatus()
)

/**
 * Pure validation/sanitization helpers for externally influenced data
 * (imports, persisted state, intent extras). No Android dependencies.
 */
object InputSanitizer {

    private const val MAX_NAME_LENGTH = 80
    private const val MAX_SUBTITLE_LENGTH = 120
    private const val MAX_PROFILE_GROUP_LENGTH = 40
    private const val MAX_ZONE_LABEL_LENGTH = 40
    private const val MAX_ZONES = 8
    private const val MIN_RADIUS_METERS = 50.0
    private const val MAX_RADIUS_METERS = 15_000.0

    private val DEFAULT_WEEKDAYS = setOf(1, 2, 3, 4, 5)

    fun isAllowedRingtoneUri(uri: String?): Boolean {
        if (uri == null || uri.isBlank()) return true
        return (uri.startsWith("content://media/") || uri.startsWith("content://settings/")) &&
            !uri.contains("..") &&
            !uri.contains("\n") &&
            !uri.contains("\r")
    }

    /**
     * Returns a sanitized copy of [preset], or null when the coordinates are
     * invalid (non-finite or out of range) and the preset must be rejected.
     */
    fun sanitizePreset(preset: GeoAlarmPreset): GeoAlarmPreset? {
        if (!preset.latitude.isFinite() || preset.latitude !in -90.0..90.0) return null
        if (!preset.longitude.isFinite() || preset.longitude !in -180.0..180.0) return null

        val name = preset.name.trim().take(MAX_NAME_LENGTH).ifBlank { "Mein Ziel" }
        val subtitle = preset.subtitle.trim().take(MAX_SUBTITLE_LENGTH)
        val profileGroup = preset.profileGroup.trim().take(MAX_PROFILE_GROUP_LENGTH)

        val filteredWeekdays = preset.weekdays.filter { it in 1..7 }.toSet()
        val weekdays = if (preset.repeatMode == RepeatMode.WEEKLY && filteredWeekdays.isEmpty()) {
            DEFAULT_WEEKDAYS
        } else {
            filteredWeekdays
        }

        val sanitizedZones = preset.zones
            .take(MAX_ZONES)
            .mapNotNull { zone ->
                if (!zone.radiusMeters.isFinite()) return@mapNotNull null
                zone.copy(
                    label = zone.label.trim().take(MAX_ZONE_LABEL_LENGTH).ifBlank { "Weck-Alarm" },
                    radiusMeters = zone.radiusMeters.coerceIn(MIN_RADIUS_METERS, MAX_RADIUS_METERS)
                )
            }
        val zones = sanitizedZones.ifEmpty {
            listOf(
                RadiusZone(
                    label = "Weck-Alarm",
                    radiusMeters = 500.0,
                    alertType = ZoneAlertType.FULL_ALARM
                )
            )
        }

        val fallbackTimerMinutes = preset.fallbackTimerMinutes?.let { minutes ->
            if (minutes <= 0) null else minutes.coerceIn(5, 720)
        }

        return preset.copy(
            name = name,
            subtitle = subtitle,
            profileGroup = profileGroup,
            startHour = preset.startHour.coerceIn(0, 23),
            startMinute = preset.startMinute.coerceIn(0, 59),
            endHour = preset.endHour.coerceIn(0, 23),
            endMinute = preset.endMinute.coerceIn(0, 59),
            weekdays = weekdays,
            zones = zones,
            ringtoneUri = if (isAllowedRingtoneUri(preset.ringtoneUri)) preset.ringtoneUri else null,
            fallbackTimerMinutes = fallbackTimerMinutes
        )
    }
}

fun formatDistance(meters: Double): String {
    return if (meters < 1000.0) {
        "${meters.toInt()} m"
    } else {
        String.format(Locale.GERMANY, "%.1f km", meters / 1000.0)
    }
}

fun formatEta(seconds: Long): String {
    if (seconds < 60L) return "< 1 Min"
    if (seconds < 3600L) return "~${(seconds + 30L) / 60L} Min"
    val h = seconds / 3600L
    val m = (seconds % 3600L) / 60L
    return "~${h} Std ${m} Min"
}

fun formatTime(hour: Int, minute: Int): String {
    return String.format(Locale.GERMANY, "%02d:%02d", hour, minute)
}

fun formatWeekdays(days: Set<Int>): String {
    if (days.isEmpty()) return "Keine Tage"
    if (days.size == 7) return "Täglich"
    if (days == setOf(1, 2, 3, 4, 5)) return "Mo–Fr"
    if (days == setOf(6, 7)) return "Wochenende"
    val labels = mapOf(
        1 to "Mo",
        2 to "Di",
        3 to "Mi",
        4 to "Do",
        5 to "Fr",
        6 to "Sa",
        7 to "So"
    )
    return days.sorted().mapNotNull { labels[it] }.joinToString(", ")
}

fun DayOfWeek.toIsoInt(): Int = this.value // Mon=1 .. Sun=7

fun formatConditionSummary(preset: GeoAlarmPreset): String {
    val repeatPart = when (preset.repeatMode) {
        RepeatMode.ONCE -> "Einmalig"
        RepeatMode.ALWAYS -> "Wiederholend"
        RepeatMode.WEEKLY -> formatWeekdays(preset.weekdays)
    }
    val timePart = when (preset.timeMode) {
        TimeConditionMode.ANYTIME -> null
        TimeConditionMode.TIME_WINDOW -> "${formatTime(preset.startHour, preset.startMinute)}–${formatTime(preset.endHour, preset.endMinute)}"
        TimeConditionMode.AT_TIME_IF_IN_AREA -> "Um ${formatTime(preset.startHour, preset.startMinute)} am Ort"
    }
    return if (timePart != null) "$repeatPart • $timePart" else repeatPart
}

object PresetTemplates {
    data class Template(
        val id: String,
        val title: String,
        val description: String,
        val create: (lat: Double, lon: Double) -> GeoAlarmPreset
    )

    val all: List<Template> = listOf(
        Template(
            id = "bus_stop",
            title = "Bus-Haltestelle",
            description = "Einmaliger Alarm mit 1,2 km Vorwarnung + 400 m Weck-Alarm",
            create = { lat, lon ->
                GeoAlarmPreset(
                    name = "Meine Haltestelle",
                    subtitle = "Bus-Ausstieg",
                    category = AlarmCategory.BUS,
                    latitude = lat,
                    longitude = lon,
                    zones = listOf(
                        RadiusZone(
                            label = "Aussteigen!",
                            radiusMeters = 400.0,
                            alertType = ZoneAlertType.FULL_ALARM
                        ),
                        RadiusZone(
                            label = "Gleich da",
                            radiusMeters = 1200.0,
                            alertType = ZoneAlertType.GENTLE_ALERT
                        )
                    ),
                    repeatMode = RepeatMode.ONCE,
                    timeMode = TimeConditionMode.ANYTIME,
                    isEnabled = true
                )
            }
        ),
        Template(
            id = "commute_window",
            title = "Pendel-Strecke (Ort + Zeitfenster)",
            description = "Mo–Fr 06:30–08:30 • 2 km Vibration + 500 m Weck-Alarm",
            create = { lat, lon ->
                GeoAlarmPreset(
                    name = "Schule / Arbeit Pendeln",
                    subtitle = "Werktags morgens",
                    category = AlarmCategory.SCHOOL_WORK,
                    latitude = lat,
                    longitude = lon,
                    zones = listOf(
                        RadiusZone(
                            label = "Weck-Alarm",
                            radiusMeters = 500.0,
                            alertType = ZoneAlertType.FULL_ALARM
                        ),
                        RadiusZone(
                            label = "Vorwarnung",
                            radiusMeters = 2000.0,
                            alertType = ZoneAlertType.VIBRATE_ONLY
                        )
                    ),
                    repeatMode = RepeatMode.WEEKLY,
                    weekdays = setOf(1, 2, 3, 4, 5),
                    timeMode = TimeConditionMode.TIME_WINDOW,
                    startHour = 6,
                    startMinute = 30,
                    endHour = 8,
                    endMinute = 30,
                    isEnabled = true
                )
            }
        ),
        Template(
            id = "train_station",
            title = "Zug / Bahnhof",
            description = "Große Radien (3 km Hinweis + 900 m Weck-Alarm)",
            create = { lat, lon ->
                GeoAlarmPreset(
                    name = "Zielbahnhof",
                    subtitle = "Zug-Ausstieg",
                    category = AlarmCategory.TRAIN,
                    latitude = lat,
                    longitude = lon,
                    zones = listOf(
                        RadiusZone(
                            label = "Bahnhof erreicht",
                            radiusMeters = 900.0,
                            alertType = ZoneAlertType.FULL_ALARM
                        ),
                        RadiusZone(
                            label = "Vorwarnung Zug",
                            radiusMeters = 3000.0,
                            alertType = ZoneAlertType.GENTLE_ALERT
                        )
                    ),
                    repeatMode = RepeatMode.ONCE,
                    timeMode = TimeConditionMode.ANYTIME,
                    isEnabled = true
                )
            }
        ),
        Template(
            id = "location_clock",
            title = "Orts-Wecker (Ort + Uhrzeit)",
            description = "Klingelt um 07:30, nur wenn du im 300 m Bereich bist",
            create = { lat, lon ->
                GeoAlarmPreset(
                    name = "Morgenwecker Zuhause",
                    subtitle = "Nur wenn du an diesem Ort bist",
                    category = AlarmCategory.HOME,
                    latitude = lat,
                    longitude = lon,
                    zones = listOf(
                        RadiusZone(
                            label = "Zuhause-Bereich",
                            radiusMeters = 300.0,
                            alertType = ZoneAlertType.FULL_ALARM
                        )
                    ),
                    repeatMode = RepeatMode.WEEKLY,
                    weekdays = setOf(1, 2, 3, 4, 5),
                    timeMode = TimeConditionMode.AT_TIME_IF_IN_AREA,
                    startHour = 7,
                    startMinute = 30,
                    endHour = 7,
                    endMinute = 35,
                    isEnabled = true
                )
            }
        )
    )
}
