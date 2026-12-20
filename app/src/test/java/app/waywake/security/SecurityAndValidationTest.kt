// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.security

import app.waywake.model.AppSettings
import app.waywake.model.AppThemeMode
import app.waywake.model.GeoAlarmPreset
import app.waywake.model.GpsPowerMode
import app.waywake.model.InputSanitizer
import app.waywake.model.RadiusZone
import app.waywake.model.RepeatMode
import app.waywake.model.ZoneAlertType
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Security & validation unit tests for [InputSanitizer] and [AppSettings]
 * (introduced in v3.1.0). Pure JVM tests, no Android dependencies required.
 */
class SecurityAndValidationTest {

    // Same configuration as AlarmRepository for fidelity with persisted data.
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private fun validPreset(
        latitude: Double = 48.137154,
        longitude: Double = 11.576124
    ) = GeoAlarmPreset(latitude = latitude, longitude = longitude)

    private fun sanitizeOrFail(preset: GeoAlarmPreset): GeoAlarmPreset {
        val result = InputSanitizer.sanitizePreset(preset)
        assertNotNull("Expected preset to be sanitized, got null", result)
        return result!!
    }

    // ------------------------------------------------------------------
    // InputSanitizer.isAllowedRingtoneUri
    // ------------------------------------------------------------------

    @Test
    fun ringtoneUri_allowsNullAndBlank() {
        assertTrue(InputSanitizer.isAllowedRingtoneUri(null))
        assertTrue(InputSanitizer.isAllowedRingtoneUri(""))
        assertTrue(InputSanitizer.isAllowedRingtoneUri("   "))
    }

    @Test
    fun ringtoneUri_allowsMediaAndSettingsContentUris() {
        assertTrue(InputSanitizer.isAllowedRingtoneUri("content://media/internal/audio/media/42"))
        assertTrue(InputSanitizer.isAllowedRingtoneUri("content://settings/system/alarm_alert"))
    }

    @Test
    fun ringtoneUri_rejectsFileHttpJavascriptAndTraversalSchemes() {
        assertFalse(InputSanitizer.isAllowedRingtoneUri("file:///etc/passwd"))
        assertFalse(InputSanitizer.isAllowedRingtoneUri("http://evil.com/a.mp3"))
        assertFalse(InputSanitizer.isAllowedRingtoneUri("https://evil.com/a.mp3"))
        assertFalse(InputSanitizer.isAllowedRingtoneUri("javascript:alert(1)"))
        assertFalse(InputSanitizer.isAllowedRingtoneUri("content://media/../secret"))
    }

    @Test
    fun ringtoneUri_rejectsNewlineAndCarriageReturnCharacters() {
        assertFalse(InputSanitizer.isAllowedRingtoneUri("content://media/internal/audio/media/42\nhttp://evil.com/a.mp3"))
        assertFalse(InputSanitizer.isAllowedRingtoneUri("content://media/internal/audio/media/42\r"))
        assertFalse(InputSanitizer.isAllowedRingtoneUri("content://settings/system/\nalarm_alert"))
    }

    // ------------------------------------------------------------------
    // InputSanitizer.sanitizePreset – coordinates
    // ------------------------------------------------------------------

    @Test
    fun sanitizePreset_rejectsOutOfRangeAndNonFiniteCoordinates() {
        assertNull(InputSanitizer.sanitizePreset(validPreset(latitude = 95.0)))
        assertNull(InputSanitizer.sanitizePreset(validPreset(latitude = -91.0)))
        assertNull(InputSanitizer.sanitizePreset(validPreset(longitude = 181.0)))
        assertNull(InputSanitizer.sanitizePreset(validPreset(longitude = -181.0)))
        assertNull(InputSanitizer.sanitizePreset(validPreset(latitude = Double.NaN)))
        assertNull(InputSanitizer.sanitizePreset(validPreset(longitude = Double.NaN)))
        assertNull(InputSanitizer.sanitizePreset(validPreset(latitude = Double.POSITIVE_INFINITY)))
        assertNull(InputSanitizer.sanitizePreset(validPreset(longitude = Double.NEGATIVE_INFINITY)))
    }

    @Test
    fun sanitizePreset_acceptsBoundaryCoordinates() {
        assertNotNull(InputSanitizer.sanitizePreset(validPreset(latitude = 90.0, longitude = 180.0)))
        assertNotNull(InputSanitizer.sanitizePreset(validPreset(latitude = -90.0, longitude = -180.0)))
        assertNotNull(InputSanitizer.sanitizePreset(validPreset(latitude = 0.0, longitude = 0.0)))
    }

    // ------------------------------------------------------------------
    // InputSanitizer.sanitizePreset – zones & radius
    // ------------------------------------------------------------------

    @Test
    fun sanitizePreset_clampsRadiusMetersToAllowedRange() {
        val preset = validPreset().copy(
            zones = listOf(
                RadiusZone(label = "zu klein", radiusMeters = 10.0),
                RadiusZone(label = "zu groß", radiusMeters = 999999.0),
                RadiusZone(label = "ok", radiusMeters = 500.0)
            )
        )
        val result = sanitizeOrFail(preset)
        assertEquals(3, result.zones.size)
        assertEquals(50.0, result.zones[0].radiusMeters, 0.0001)
        assertEquals(15000.0, result.zones[1].radiusMeters, 0.0001)
        assertEquals(500.0, result.zones[2].radiusMeters, 0.0001)
    }

    @Test
    fun sanitizePreset_filtersZonesWithNonFiniteRadius() {
        val preset = validPreset().copy(
            zones = listOf(
                RadiusZone(label = "nan", radiusMeters = Double.NaN),
                RadiusZone(label = "inf", radiusMeters = Double.POSITIVE_INFINITY),
                RadiusZone(label = "ok", radiusMeters = 500.0)
            )
        )
        val result = sanitizeOrFail(preset)
        assertEquals(1, result.zones.size)
        assertEquals("ok", result.zones[0].label)
        assertEquals(500.0, result.zones[0].radiusMeters, 0.0001)
    }

    @Test
    fun sanitizePreset_fallsBackToDefaultZoneWhenAllRadiiNonFinite() {
        val preset = validPreset().copy(
            zones = listOf(RadiusZone(label = "nan", radiusMeters = Double.NaN))
        )
        val result = sanitizeOrFail(preset)
        assertEquals(1, result.zones.size)
        assertEquals("Weck-Alarm", result.zones[0].label)
        assertEquals(500.0, result.zones[0].radiusMeters, 0.0001)
        assertEquals(ZoneAlertType.FULL_ALARM, result.zones[0].alertType)
    }

    @Test
    fun sanitizePreset_capsZonesToMaximumOfEight() {
        val preset = validPreset().copy(
            zones = (1..12).map { RadiusZone(label = "Zone $it", radiusMeters = 100.0 * it) }
        )
        val result = sanitizeOrFail(preset)
        assertEquals(8, result.zones.size)
        assertEquals((1..8).map { "Zone $it" }, result.zones.map { it.label })
    }

    @Test
    fun sanitizePreset_ensuresAtLeastOneDefaultZoneWhenEmpty() {
        val result = sanitizeOrFail(validPreset().copy(zones = emptyList()))
        assertEquals(1, result.zones.size)
        assertEquals("Weck-Alarm", result.zones[0].label)
        assertEquals(500.0, result.zones[0].radiusMeters, 0.0001)
        assertEquals(ZoneAlertType.FULL_ALARM, result.zones[0].alertType)
    }

    // ------------------------------------------------------------------
    // InputSanitizer.sanitizePreset – string lengths
    // ------------------------------------------------------------------

    @Test
    fun sanitizePreset_truncatesOversizedStrings() {
        val preset = validPreset().copy(
            name = "n".repeat(200),
            subtitle = "s".repeat(200),
            profileGroup = "p".repeat(100),
            zones = listOf(RadiusZone(label = "z".repeat(100), radiusMeters = 500.0))
        )
        val result = sanitizeOrFail(preset)
        assertEquals(80, result.name.length)
        assertEquals(120, result.subtitle.length)
        assertEquals(40, result.profileGroup.length)
        assertEquals(40, result.zones[0].label.length)
    }

    @Test
    fun sanitizePreset_replacesBlankNameAndZoneLabelWithDefaults() {
        val preset = validPreset().copy(
            name = "   ",
            zones = listOf(RadiusZone(label = "  ", radiusMeters = 500.0))
        )
        val result = sanitizeOrFail(preset)
        assertEquals("Mein Ziel", result.name)
        assertEquals("Weck-Alarm", result.zones[0].label)
    }

    // ------------------------------------------------------------------
    // InputSanitizer.sanitizePreset – time fields & weekdays
    // ------------------------------------------------------------------

    @Test
    fun sanitizePreset_clampsTimeFieldsToValidRanges() {
        val preset = validPreset().copy(
            startHour = -5,
            startMinute = 75,
            endHour = 42,
            endMinute = -10
        )
        val result = sanitizeOrFail(preset)
        assertEquals(0, result.startHour)
        assertEquals(59, result.startMinute)
        assertEquals(23, result.endHour)
        assertEquals(0, result.endMinute)
    }

    @Test
    fun sanitizePreset_keepsValidTimeFieldsUnchanged() {
        val preset = validPreset().copy(
            startHour = 6, startMinute = 30, endHour = 8, endMinute = 45
        )
        val result = sanitizeOrFail(preset)
        assertEquals(6, result.startHour)
        assertEquals(30, result.startMinute)
        assertEquals(8, result.endHour)
        assertEquals(45, result.endMinute)
    }

    @Test
    fun sanitizePreset_filtersWeekdaysOutsideIsoRange() {
        val preset = validPreset().copy(
            repeatMode = RepeatMode.WEEKLY,
            weekdays = setOf(0, 1, 3, 7, 8, -2)
        )
        val result = sanitizeOrFail(preset)
        assertEquals(setOf(1, 3, 7), result.weekdays)
    }

    @Test
    fun sanitizePreset_defaultsWeeklyWeekdaysWhenEmptyAfterFiltering() {
        val allInvalid = validPreset().copy(
            repeatMode = RepeatMode.WEEKLY,
            weekdays = setOf(0, 8, -1)
        )
        val empty = validPreset().copy(
            repeatMode = RepeatMode.WEEKLY,
            weekdays = emptySet()
        )
        for (preset in listOf(allInvalid, empty)) {
            val result = sanitizeOrFail(preset)
            assertEquals(setOf(1, 2, 3, 4, 5), result.weekdays)
        }
    }

    @Test
    fun sanitizePreset_doesNotApplyWeeklyDefaultForNonWeeklyModes() {
        val preset = validPreset().copy(
            repeatMode = RepeatMode.ONCE,
            weekdays = setOf(0, 9)
        )
        val result = sanitizeOrFail(preset)
        assertEquals(emptySet<Int>(), result.weekdays)
    }

    // ------------------------------------------------------------------
    // InputSanitizer.sanitizePreset – ringtone URI
    // ------------------------------------------------------------------

    @Test
    fun sanitizePreset_stripsDisallowedRingtoneUri() {
        for (badUri in listOf(
            "file:///etc/passwd",
            "http://evil.com/a.mp3",
            "https://evil.com/a.mp3",
            "javascript:alert(1)",
            "content://media/../secret",
            "content://media/internal/audio/media/42\nhttp://evil.com"
        )) {
            val result = sanitizeOrFail(validPreset().copy(ringtoneUri = badUri))
            assertNull("URI must be stripped: $badUri", result.ringtoneUri)
        }
    }

    @Test
    fun sanitizePreset_keepsAllowedRingtoneUri() {
        for (goodUri in listOf(
            "content://media/internal/audio/media/42",
            "content://settings/system/alarm_alert"
        )) {
            val result = sanitizeOrFail(validPreset().copy(ringtoneUri = goodUri))
            assertEquals(goodUri, result.ringtoneUri)
        }
        val nullResult = sanitizeOrFail(validPreset().copy(ringtoneUri = null))
        assertNull(nullResult.ringtoneUri)
    }

    // ------------------------------------------------------------------
    // AppSettings JSON backwards compatibility (v2 -> v3) & round-trip
    // ------------------------------------------------------------------

    @Test
    fun appSettings_decodesEmptyJsonWithV3Defaults() {
        val settings = json.decodeFromString<AppSettings>("{}")
        assertEquals(AppThemeMode.SYSTEM, settings.themeMode)
        assertFalse(settings.onboardingCompleted)
        assertEquals(GpsPowerMode.ADAPTIVE, settings.gpsPowerMode)
        assertEquals(3, settings.defaultSnoozeMinutes)
    }

    @Test
    fun appSettings_decodesPartialV2JsonWithV3Defaults() {
        val settings = json.decodeFromString<AppSettings>(
            """{"gpsPowerMode":"ADAPTIVE","defaultSnoozeMinutes":5}"""
        )
        assertEquals(GpsPowerMode.ADAPTIVE, settings.gpsPowerMode)
        assertEquals(5, settings.defaultSnoozeMinutes)
        assertEquals(AppThemeMode.SYSTEM, settings.themeMode)
        assertFalse(settings.onboardingCompleted)
    }

    @Test
    fun appSettings_ignoresUnknownKeysFromNewerVersions() {
        val settings = json.decodeFromString<AppSettings>(
            """{"gpsPowerMode":"HIGH_ACCURACY","themeMode":"LIGHT","onboardingCompleted":true,"futureField":42}"""
        )
        assertEquals(GpsPowerMode.HIGH_ACCURACY, settings.gpsPowerMode)
        assertEquals(AppThemeMode.LIGHT, settings.themeMode)
        assertTrue(settings.onboardingCompleted)
    }

    @Test
    fun appSettings_v3RoundTripPreservesThemeModeAndOnboarding() {
        val original = AppSettings(
            gpsPowerMode = GpsPowerMode.BATTERY_SAVER,
            defaultSnoozeMinutes = 7,
            themeMode = AppThemeMode.DARK,
            onboardingCompleted = true
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<AppSettings>(encoded)
        assertEquals(AppThemeMode.DARK, decoded.themeMode)
        assertTrue(decoded.onboardingCompleted)
        assertEquals(original, decoded)
    }

    @Test
    fun appSettings_v3RoundTripPreservesAllThemeModes() {
        for (theme in AppThemeMode.entries) {
            val original = AppSettings(themeMode = theme, onboardingCompleted = true)
            val decoded = json.decodeFromString<AppSettings>(json.encodeToString(original))
            assertEquals(theme, decoded.themeMode)
            assertTrue(decoded.onboardingCompleted)
        }
    }

    // ------------------------------------------------------------------
    // InputSanitizer.sanitizePreset – fallback timer (v3.1)
    // ------------------------------------------------------------------

    @Test
    fun sanitizePreset_sanitizesFallbackTimerMinutes() {
        // Non-positive values disable the fallback timer
        assertNull(sanitizeOrFail(validPreset().copy(fallbackTimerMinutes = -5)).fallbackTimerMinutes)
        assertNull(sanitizeOrFail(validPreset().copy(fallbackTimerMinutes = 0)).fallbackTimerMinutes)
        // Clamped into the allowed 5..720 minute range
        assertEquals(5, sanitizeOrFail(validPreset().copy(fallbackTimerMinutes = 2)).fallbackTimerMinutes)
        assertEquals(720, sanitizeOrFail(validPreset().copy(fallbackTimerMinutes = 9999)).fallbackTimerMinutes)
        // Valid values and null pass through unchanged
        assertEquals(30, sanitizeOrFail(validPreset().copy(fallbackTimerMinutes = 30)).fallbackTimerMinutes)
        assertNull(sanitizeOrFail(validPreset().copy(fallbackTimerMinutes = null)).fallbackTimerMinutes)
    }

    // ------------------------------------------------------------------
    // JSON backwards compatibility v3.0 -> v3.1 (new fields default safely)
    // ------------------------------------------------------------------

    /** Exactly the field set [GeoAlarmPreset] had in v3.0.0 (no v3.1 keys). */
    private val v30PresetJson = """
        {
            "id": "preset-v30",
            "name": "Zug-Ausstieg",
            "subtitle": "Umstieg in München",
            "category": "TRAIN",
            "latitude": 48.1402,
            "longitude": 11.5586,
            "zones": [
                {
                    "id": "z-inner",
                    "label": "Aussteigen!",
                    "radiusMeters": 400.0,
                    "alertType": "FULL_ALARM"
                }
            ],
            "isEnabled": true,
            "repeatMode": "WEEKLY",
            "weekdays": [1, 2, 3, 4, 5],
            "timeMode": "TIME_WINDOW",
            "startHour": 6,
            "startMinute": 30,
            "endHour": 8,
            "endMinute": 30,
            "soundEnabled": true,
            "vibrateEnabled": false,
            "crescendoEnabled": true,
            "ringtoneUri": "content://media/external/audio/media/42",
            "createdAtEpochMs": 1800000000000,
            "triggerDirection": "EXIT",
            "audioRouting": "HEADPHONES_ONLY_IF_CONNECTED",
            "profileGroup": "Schule"
        }
    """.trimIndent()

    @Test
    fun geoAlarmPreset_decodesV30JsonWithSafeV31Defaults() {
        val preset = json.decodeFromString<GeoAlarmPreset>(v30PresetJson)

        // All v3.0 fields are preserved
        assertEquals("preset-v30", preset.id)
        assertEquals("Zug-Ausstieg", preset.name)
        assertEquals(48.1402, preset.latitude, 0.0001)
        assertEquals(11.5586, preset.longitude, 0.0001)
        assertEquals(RepeatMode.WEEKLY, preset.repeatMode)
        assertEquals(setOf(1, 2, 3, 4, 5), preset.weekdays)
        assertEquals(1, preset.zones.size)
        assertEquals(400.0, preset.zones[0].radiusMeters, 0.0001)
        assertEquals("content://media/external/audio/media/42", preset.ringtoneUri)

        // All v3.1 fields default safely when absent from v3.0 JSON
        assertNull(preset.fallbackTimerMinutes)
        assertNull(preset.armedAtEpochMs)
        assertFalse(preset.speakAnnouncement)
        assertFalse(preset.isPinned)
    }

    @Test
    fun geoAlarmPreset_v31RoundTripPreservesNewFields() {
        val original = validPreset().copy(
            id = "preset-v31",
            createdAtEpochMs = 1_800_000_000_000L,
            fallbackTimerMinutes = 15,
            armedAtEpochMs = 1_800_000_000_000L,
            speakAnnouncement = true,
            isPinned = true
        )
        val decoded = json.decodeFromString<GeoAlarmPreset>(json.encodeToString(original))
        assertEquals(original, decoded)
        assertEquals(15, decoded.fallbackTimerMinutes)
        assertEquals(1_800_000_000_000L, decoded.armedAtEpochMs)
        assertTrue(decoded.speakAnnouncement)
        assertTrue(decoded.isPinned)
    }

    @Test
    fun appSettings_decodesV30JsonWithSafeV31Defaults() {
        // Exactly the field set AppSettings had in v3.0.0 (no v3.1 keys)
        val v30Json =
            """{"gpsPowerMode":"HIGH_ACCURACY","defaultSnoozeMinutes":5,"themeMode":"DARK","onboardingCompleted":true}"""
        val settings = json.decodeFromString<AppSettings>(v30Json)

        // All v3.0 fields are preserved
        assertEquals(GpsPowerMode.HIGH_ACCURACY, settings.gpsPowerMode)
        assertEquals(5, settings.defaultSnoozeMinutes)
        assertEquals(AppThemeMode.DARK, settings.themeMode)
        assertTrue(settings.onboardingCompleted)

        // All v3.1 fields default safely when absent from v3.0 JSON
        assertTrue(settings.signalLossAlertEnabled)
        assertTrue(settings.volumeButtonSnooze)
        assertNull(settings.overrideAlarmVolumePercent)
        assertTrue(settings.darkMapTiles)
    }

    @Test
    fun appSettings_v31RoundTripPreservesNewFields() {
        val original = AppSettings(
            gpsPowerMode = GpsPowerMode.BATTERY_SAVER,
            defaultSnoozeMinutes = 7,
            themeMode = AppThemeMode.DARK,
            onboardingCompleted = true,
            signalLossAlertEnabled = false,
            volumeButtonSnooze = false,
            overrideAlarmVolumePercent = 80,
            darkMapTiles = false
        )
        val decoded = json.decodeFromString<AppSettings>(json.encodeToString(original))
        assertEquals(original, decoded)
        assertFalse(decoded.signalLossAlertEnabled)
        assertFalse(decoded.volumeButtonSnooze)
        assertEquals(80, decoded.overrideAlarmVolumePercent)
        assertFalse(decoded.darkMapTiles)
    }
}
