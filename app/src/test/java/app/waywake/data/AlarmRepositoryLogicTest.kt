// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data

import app.waywake.model.AlarmCategory
import app.waywake.model.AudioRoutingMode
import app.waywake.model.GeoAlarmPreset
import app.waywake.model.RadiusZone
import app.waywake.model.RepeatMode
import app.waywake.model.TimeConditionMode
import app.waywake.model.TriggerDirection
import app.waywake.model.TriggerHistoryEntry
import app.waywake.model.ZoneAlertType
import app.waywake.model.formatConditionSummary
import app.waywake.model.formatDistance
import app.waywake.model.formatEta
import app.waywake.model.formatWeekdays
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the serialization contract and formatting helpers used by
 * [AlarmRepository]. Mirrors the repository's Json configuration so the tests
 * validate exactly what production persists.
 */
class AlarmRepositoryLogicTest {

    // Same configuration as AlarmRepository
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private fun v2Preset() = GeoAlarmPreset(
        id = "preset-v2",
        name = "Zug-Ausstieg",
        subtitle = "Umstieg in München",
        category = AlarmCategory.TRAIN,
        latitude = 48.1402,
        longitude = 11.5586,
        zones = listOf(
            RadiusZone(id = "z-inner", label = "Aussteigen!", radiusMeters = 400.0, alertType = ZoneAlertType.FULL_ALARM),
            RadiusZone(id = "z-outer", label = "Gleich da", radiusMeters = 1200.0, alertType = ZoneAlertType.GENTLE_ALERT)
        ),
        isEnabled = true,
        repeatMode = RepeatMode.WEEKLY,
        weekdays = setOf(1, 2, 3, 4, 5),
        timeMode = TimeConditionMode.TIME_WINDOW,
        startHour = 6,
        startMinute = 30,
        endHour = 8,
        endMinute = 30,
        soundEnabled = true,
        vibrateEnabled = false,
        crescendoEnabled = true,
        ringtoneUri = "content://media/external/audio/media/42",
        createdAtEpochMs = 1_800_000_000_000L,
        triggerDirection = TriggerDirection.EXIT,
        audioRouting = AudioRoutingMode.HEADPHONES_ONLY_IF_CONNECTED,
        profileGroup = "Schule"
    )

    @Test
    fun geoAlarmPreset_v2_jsonRoundTrip_preservesAllFields() {
        val preset = v2Preset()

        val encoded = json.encodeToString(preset)
        val decoded = json.decodeFromString<GeoAlarmPreset>(encoded)

        assertEquals(preset, decoded)
        assertEquals(TriggerDirection.EXIT, decoded.triggerDirection)
        assertEquals(AudioRoutingMode.HEADPHONES_ONLY_IF_CONNECTED, decoded.audioRouting)
        assertEquals("Schule", decoded.profileGroup)
        assertEquals(2, decoded.zones.size)
        assertEquals(setOf(1, 2, 3, 4, 5), decoded.weekdays)
    }

    @Test
    fun triggerHistoryEntry_jsonRoundTrip_preservesAllFields() {
        val entry = TriggerHistoryEntry(
            id = "hist-1",
            timestampEpochMs = 1_800_000_000_000L,
            presetName = "Zug-Ausstieg",
            zoneLabel = "Aussteigen!",
            radiusMeters = 400.0,
            distanceMeters = 650.5,
            alertType = ZoneAlertType.FULL_ALARM,
            direction = TriggerDirection.EXIT,
            isSimulated = true
        )

        val decoded = json.decodeFromString<TriggerHistoryEntry>(json.encodeToString(entry))

        assertEquals(entry, decoded)
        assertEquals(TriggerDirection.EXIT, decoded.direction)
        assertTrue(decoded.isSimulated)
    }

    @Test
    fun geoAlarmPreset_v1Json_withoutV2Fields_decodesWithSafeDefaults() {
        // Minimal v1.0 preset: no triggerDirection, audioRouting or profileGroup
        val v1Json = """
            {
              "id": "v1-preset",
              "name": "Alte Haltestelle",
              "latitude": 48.1402,
              "longitude": 11.5586,
              "zones": [
                {"id": "z1", "label": "Alarm", "radiusMeters": 500.0, "alertType": "FULL_ALARM"}
              ],
              "isEnabled": true,
              "repeatMode": "ONCE",
              "weekdays": [1, 2, 3, 4, 5],
              "timeMode": "ANYTIME"
            }
        """.trimIndent()

        val decoded = json.decodeFromString<GeoAlarmPreset>(v1Json)

        assertEquals("v1-preset", decoded.id)
        assertEquals("Alte Haltestelle", decoded.name)
        assertEquals(1, decoded.zones.size)
        assertEquals(500.0, decoded.zones.first().radiusMeters, 0.001)
        assertEquals(RepeatMode.ONCE, decoded.repeatMode)
        // v2.0 fields must fall back to safe defaults
        assertEquals(TriggerDirection.ENTER, decoded.triggerDirection)
        assertEquals(AudioRoutingMode.SPEAKER_AND_HEADPHONES, decoded.audioRouting)
        assertEquals("", decoded.profileGroup)
    }

    @Test
    fun formatEta_formatsSubMinuteMinutesAndHours() {
        assertEquals("< 1 Min", formatEta(0L))
        assertEquals("< 1 Min", formatEta(45L))
        assertEquals("~2 Min", formatEta(90L))          // (90 + 30) / 60 = 2
        assertEquals("~10 Min", formatEta(570L))        // (570 + 30) / 60 = 10
        assertEquals("~1 Std 0 Min", formatEta(3600L))
        assertEquals("~1 Std 5 Min", formatEta(3900L))  // 3900 % 3600 = 300 s = 5 min
        assertEquals("~2 Std 30 Min", formatEta(9000L)) // 9000 % 3600 = 1800 s = 30 min
    }

    @Test
    fun formatDistance_formatsMetersAndKilometers() {
        assertEquals("0 m", formatDistance(0.0))
        assertEquals("500 m", formatDistance(500.0))
        assertEquals("999 m", formatDistance(999.9)) // toInt() truncates
        assertEquals("1,0 km", formatDistance(1000.0))
        assertEquals("1,5 km", formatDistance(1500.0))
        assertEquals("12,3 km", formatDistance(12_340.0))
    }

    @Test
    fun formatWeekdays_handlesSpecialCasesAndSortedLists() {
        assertEquals("Keine Tage", formatWeekdays(emptySet()))
        assertEquals("Täglich", formatWeekdays(setOf(1, 2, 3, 4, 5, 6, 7)))
        assertEquals("Mo–Fr", formatWeekdays(setOf(1, 2, 3, 4, 5)))
        assertEquals("Wochenende", formatWeekdays(setOf(6, 7)))
        assertEquals("Mo, Mi, Fr", formatWeekdays(setOf(1, 3, 5)))
        assertEquals("Di, Do", formatWeekdays(setOf(4, 2))) // output is sorted
    }

    @Test
    fun formatConditionSummary_combinesRepeatAndTimeParts() {
        val base = GeoAlarmPreset(id = "base", repeatMode = RepeatMode.ONCE, timeMode = TimeConditionMode.ANYTIME)
        assertEquals("Einmalig", formatConditionSummary(base))

        val alwaysAnytime = base.copy(id = "b", repeatMode = RepeatMode.ALWAYS)
        assertEquals("Wiederholend", formatConditionSummary(alwaysAnytime))

        val weeklyAnytime = base.copy(id = "c", repeatMode = RepeatMode.WEEKLY, weekdays = setOf(1, 2, 3, 4, 5))
        assertEquals("Mo–Fr", formatConditionSummary(weeklyAnytime))

        val windowed = base.copy(
            id = "d",
            repeatMode = RepeatMode.ALWAYS,
            timeMode = TimeConditionMode.TIME_WINDOW,
            startHour = 6, startMinute = 30,
            endHour = 8, endMinute = 30
        )
        assertEquals("Wiederholend • 06:30–08:30", formatConditionSummary(windowed))

        val atTime = base.copy(
            id = "e",
            repeatMode = RepeatMode.WEEKLY,
            weekdays = setOf(1, 2, 3, 4, 5),
            timeMode = TimeConditionMode.AT_TIME_IF_IN_AREA,
            startHour = 7, startMinute = 30
        )
        assertEquals("Mo–Fr • Um 07:30 am Ort", formatConditionSummary(atTime))
    }

    @Test
    fun geoAlarmPreset_encodedJson_containsV2Fields() {
        // Guard against accidentally dropping v2 fields from the persisted format
        val encoded = json.encodeToString(v2Preset())
        assertTrue(encoded.contains("\"triggerDirection\""))
        assertTrue(encoded.contains("\"audioRouting\""))
        assertTrue(encoded.contains("\"profileGroup\""))
        assertNotNull(json.decodeFromString<GeoAlarmPreset>(encoded).profileGroup)
    }
}
