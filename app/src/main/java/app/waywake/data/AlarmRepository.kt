// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data

import android.content.Context
import app.waywake.engine.GeoAlarmEvaluator
import app.waywake.model.AppSettings
import app.waywake.model.GeoAlarmPreset
import app.waywake.model.InputSanitizer
import app.waywake.model.LiveTrackingState
import app.waywake.model.LocationSample
import app.waywake.model.TriggerDirection
import app.waywake.model.TriggerHistoryEntry
import app.waywake.model.TimeConditionMode
import app.waywake.model.ZoneArmState
import app.waywake.model.ZoneRuntimeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class AlarmRepository(context: Context) {

    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val presetsFile = File(appContext.filesDir, "presets.json")
    private val runtimeFile = File(appContext.filesDir, "runtime_state.json")
    private val settingsFile = File(appContext.filesDir, "settings.json")
    private val historyFile = File(appContext.filesDir, "history.json")
    private val lastActiveIdsFile = File(appContext.filesDir, "last_active_ids.json")

    private val lock = Any()

    // Sequential IO scope: atomic disk writes never block the calling/Main
    // thread and cannot interleave (single-threaded limited parallelism).
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _presets = MutableStateFlow(loadPresets())
    val presets: StateFlow<List<GeoAlarmPreset>> = _presets.asStateFlow()

    private val _runtimeStates = MutableStateFlow(loadRuntimeStates())
    val runtimeStates: StateFlow<Map<String, ZoneRuntimeState>> = _runtimeStates.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _liveState = MutableStateFlow(LiveTrackingState())
    val liveState: StateFlow<LiveTrackingState> = _liveState.asStateFlow()

    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<TriggerHistoryEntry>> = _history.asStateFlow()

    private fun loadPresets(): List<GeoAlarmPreset> {
        return try {
            if (!presetsFile.exists()) return emptyList()
            json.decodeFromString<List<GeoAlarmPreset>>(presetsFile.readText())
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadRuntimeStates(): Map<String, ZoneRuntimeState> {
        return try {
            if (!runtimeFile.exists()) return emptyMap()
            json.decodeFromString<Map<String, ZoneRuntimeState>>(runtimeFile.readText())
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun loadSettings(): AppSettings {
        return try {
            if (!settingsFile.exists()) return AppSettings()
            json.decodeFromString<AppSettings>(settingsFile.readText())
        } catch (_: Exception) {
            AppSettings()
        }
    }

    private fun loadHistory(): List<TriggerHistoryEntry> {
        return try {
            if (!historyFile.exists()) return emptyList()
            json.decodeFromString<List<TriggerHistoryEntry>>(historyFile.readText())
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun atomicWrite(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }

    /** Dispatches an atomic disk write to the sequential IO scope. */
    private fun writeAsync(target: File, content: String) {
        ioScope.launch {
            runCatching { atomicWrite(target, content) }
        }
    }

    private fun savePresetsLocked(list: List<GeoAlarmPreset>) {
        // Pinned presets always sort first, then newest first.
        val sorted = list.sortedWith(
            compareByDescending<GeoAlarmPreset> { it.isPinned }
                .thenByDescending { it.createdAtEpochMs }
        )
        _presets.value = sorted
        writeAsync(presetsFile, json.encodeToString(sorted))
    }

    private fun saveRuntimeLocked(map: Map<String, ZoneRuntimeState>) {
        _runtimeStates.value = map
        writeAsync(runtimeFile, json.encodeToString(map))
    }

    private fun saveSettingsLocked(value: AppSettings) {
        _settings.value = value
        writeAsync(settingsFile, json.encodeToString(value))
    }

    fun getPresetById(id: String): GeoAlarmPreset? {
        return _presets.value.firstOrNull { it.id == id }
    }

    /**
     * Applies the armedAtEpochMs bookkeeping when a preset is saved:
     * enabled presets receive a fresh arm timestamp when missing,
     * disabled presets always clear it.
     */
    private fun applyArmedAtOnSave(preset: GeoAlarmPreset, nowMs: Long): GeoAlarmPreset {
        return when {
            !preset.isEnabled ->
                if (preset.armedAtEpochMs != null) preset.copy(armedAtEpochMs = null) else preset
            preset.armedAtEpochMs == null -> preset.copy(armedAtEpochMs = nowMs)
            else -> preset
        }
    }

    fun upsertPreset(preset: GeoAlarmPreset) {
        val sanitized = InputSanitizer.sanitizePreset(preset) ?: return
        val toSave = applyArmedAtOnSave(sanitized, System.currentTimeMillis())
        synchronized(lock) {
            val current = _presets.value.toMutableList()
            val idx = current.indexOfFirst { it.id == toSave.id }
            if (idx >= 0) {
                current[idx] = toSave
            } else {
                current.add(0, toSave)
            }
            savePresetsLocked(current)

            // Reset zone state when a preset is edited so new radii arm immediately
            val cleanedRuntime = _runtimeStates.value
                .filterKeys { !it.startsWith("${toSave.id}::") }
            saveRuntimeLocked(cleanedRuntime)
        }
    }

    fun deletePreset(presetId: String) {
        synchronized(lock) {
            savePresetsLocked(_presets.value.filterNot { it.id == presetId })
            saveRuntimeLocked(_runtimeStates.value.filterKeys { !it.startsWith("$presetId::") })
        }
    }

    fun togglePreset(presetId: String, enabled: Boolean) {
        synchronized(lock) {
            val nowMs = System.currentTimeMillis()
            val updated = _presets.value.map {
                if (it.id == presetId) {
                    it.copy(
                        isEnabled = enabled,
                        armedAtEpochMs = if (enabled) nowMs else null
                    )
                } else {
                    it
                }
            }
            savePresetsLocked(updated)
            if (enabled) {
                // Re-arm all zones cleanly when turned ON
                saveRuntimeLocked(_runtimeStates.value.filterKeys { !it.startsWith("$presetId::") })
            }
        }
    }

    /** Flips the pinned state of a preset (pinned presets sort first). */
    fun togglePin(presetId: String) {
        synchronized(lock) {
            val updated = _presets.value.map {
                if (it.id == presetId) it.copy(isPinned = !it.isPinned) else it
            }
            savePresetsLocked(updated)
        }
    }

    /**
     * Recomputes the live distance to every preset from a fresh location
     * sample, so distances are shown even when no alarm is actively tracking.
     */
    fun refreshDistancesForLocation(sample: LocationSample) {
        val distances = _presets.value.associate { preset ->
            preset.id to GeoAlarmEvaluator.haversineMeters(
                sample.latitude,
                sample.longitude,
                preset.latitude,
                preset.longitude
            )
        }
        updateLiveState { it.copy(distancesByPresetId = distances) }
    }

    fun disablePresets(ids: Set<String>) {
        if (ids.isEmpty()) return
        synchronized(lock) {
            val updated = _presets.value.map {
                if (ids.contains(it.id)) it.copy(isEnabled = false) else it
            }
            savePresetsLocked(updated)
        }
    }

    fun disableAllPresets() {
        synchronized(lock) {
            savePresetsLocked(_presets.value.map { it.copy(isEnabled = false) })
        }
    }

    fun duplicatePreset(presetId: String): GeoAlarmPreset? {
        return synchronized(lock) {
            val original = _presets.value.firstOrNull { it.id == presetId } ?: return null
            val copy = original.copy(
                id = UUID.randomUUID().toString(),
                name = "${original.name} (Kopie)",
                zones = original.zones.map { it.copy(id = UUID.randomUUID().toString()) },
                isEnabled = false,
                createdAtEpochMs = System.currentTimeMillis()
            )
            savePresetsLocked(listOf(copy) + _presets.value)
            copy
        }
    }

    fun resetPresetRuntimeState(presetId: String) {
        synchronized(lock) {
            saveRuntimeLocked(_runtimeStates.value.filterKeys { !it.startsWith("$presetId::") })
        }
    }

    fun resetAllRuntimeStates() {
        synchronized(lock) {
            saveRuntimeLocked(emptyMap())
        }
    }

    fun updateRuntimeStates(updated: Map<String, ZoneRuntimeState>) {
        synchronized(lock) {
            saveRuntimeLocked(updated)
        }
    }

    fun updateSettings(newSettings: AppSettings) {
        synchronized(lock) {
            saveSettingsLocked(newSettings)
        }
    }

    fun updateLiveState(transform: (LiveTrackingState) -> LiveTrackingState) {
        synchronized(lock) {
            _liveState.value = transform(_liveState.value)
        }
    }

    private fun saveHistoryLocked(list: List<TriggerHistoryEntry>) {
        _history.value = list
        writeAsync(historyFile, json.encodeToString(list))
    }

    fun appendHistory(entry: TriggerHistoryEntry) {
        synchronized(lock) {
            // Keep only the 30 newest entries, newest first
            val updated = (listOf(entry) + _history.value)
                .sortedByDescending { it.timestampEpochMs }
                .take(MAX_HISTORY_ENTRIES)
            saveHistoryLocked(updated)
        }
    }

    fun clearHistory() {
        synchronized(lock) {
            saveHistoryLocked(emptyList())
        }
    }

    fun toggleProfileGroup(groupName: String, enabled: Boolean) {
        if (groupName.isBlank()) return
        synchronized(lock) {
            val updated = _presets.value.map {
                if (it.profileGroup.equals(groupName, ignoreCase = true)) {
                    it.copy(isEnabled = enabled)
                } else {
                    it
                }
            }
            savePresetsLocked(updated)
            if (enabled) {
                // Re-arm zones of all presets in this group when turning ON
                val groupIds = updated
                    .filter { it.profileGroup.equals(groupName, ignoreCase = true) }
                    .map { it.id }
                val cleanedRuntime = _runtimeStates.value.filterKeys { key ->
                    groupIds.none { id -> key.startsWith("$id::") }
                }
                saveRuntimeLocked(cleanedRuntime)
            }
        }
    }

    fun exportPresetsJson(): String {
        return synchronized(lock) {
            json.encodeToString(_presets.value)
        }
    }

    fun importPresetsJson(rawJson: String): Result<Int> {
        return runCatching {
            require(rawJson.length <= MAX_IMPORT_JSON_CHARS) {
                "Import abgelehnt: Datei ist zu groß (max. 512 KB)."
            }
            val decoded = try {
                json.decodeFromString<List<GeoAlarmPreset>>(rawJson)
            } catch (e: Exception) {
                throw IllegalArgumentException("Import abgelehnt: Ungültiges JSON-Format.")
            }
            require(decoded.size <= MAX_IMPORT_PRESETS) {
                "Import abgelehnt: Zu viele Presets (max. $MAX_IMPORT_PRESETS)."
            }
            val sanitized = decoded.mapNotNull { InputSanitizer.sanitizePreset(it) }
            require(sanitized.isNotEmpty()) {
                "Import abgelehnt: Keine gültigen Presets gefunden (ungültige Koordinaten)."
            }

            synchronized(lock) {
                val existing = _presets.value.toMutableList()
                val existingIds = existing.map { it.id }.toMutableSet()
                val existingZoneIds = existing.flatMap { p -> p.zones.map { it.id } }.toMutableSet()
                var added = 0

                for (preset in sanitized) {
                    var newPreset = preset
                    if (existingIds.contains(newPreset.id)) {
                        newPreset = newPreset.copy(id = UUID.randomUUID().toString())
                    }
                    val newZones = newPreset.zones.map { zone ->
                        if (existingZoneIds.contains(zone.id)) {
                            zone.copy(id = UUID.randomUUID().toString())
                        } else {
                            zone
                        }
                    }
                    newPreset = newPreset.copy(zones = newZones)
                    existing.add(0, newPreset)
                    existingIds.add(newPreset.id)
                    existingZoneIds.addAll(newZones.map { it.id })
                    added++
                }

                savePresetsLocked(existing)
                added
            }
        }
    }

    /** Re-adds a deleted preset (Undo via Snackbar). No-op if the id already exists. */
    fun restorePreset(preset: GeoAlarmPreset) {
        val sanitized = InputSanitizer.sanitizePreset(preset) ?: return
        synchronized(lock) {
            if (_presets.value.none { it.id == sanitized.id }) {
                savePresetsLocked(listOf(sanitized) + _presets.value)
            }
        }
    }

    /**
     * Computes zone runtime states for smart auto-arm-on-exit: when an enabled
     * ENTER preset is saved/activated while the last known location is fresh
     * and inside one of its zones, that zone is pre-marked TRIGGERED_INSIDE so
     * it does not fire immediately; the evaluator re-arms it once the user
     * leaves the zone. Returns the pre-marked states (empty when not applicable).
     */
    private fun computeAutoArmStates(preset: GeoAlarmPreset, nowMs: Long): Map<String, ZoneRuntimeState> {
        if (!preset.isEnabled) return emptyMap()
        if (preset.triggerDirection != TriggerDirection.ENTER) return emptyMap()
        if (preset.timeMode == TimeConditionMode.AT_TIME_IF_IN_AREA) return emptyMap()
        val lastLocation = _liveState.value.lastLocation ?: return emptyMap()
        if (nowMs - lastLocation.timestampMs > MAX_LAST_LOCATION_AGE_MS) return emptyMap()

        val distance = GeoAlarmEvaluator.haversineMeters(
            lastLocation.latitude,
            lastLocation.longitude,
            preset.latitude,
            preset.longitude
        )
        return preset.zones.mapNotNull { zone ->
            if (distance <= zone.radiusMeters) {
                GeoAlarmEvaluator.stateKey(preset.id, zone.id) to ZoneRuntimeState(
                    state = ZoneArmState.TRIGGERED_INSIDE,
                    lastTriggeredEpochMs = nowMs
                )
            } else {
                null
            }
        }.toMap()
    }

    /**
     * Sanitizing upsert with smart auto-arm-on-exit.
     * Returns true when at least one zone was pre-marked (armedOnExit).
     */
    fun upsertPresetSmart(preset: GeoAlarmPreset): Boolean {
        val sanitized = InputSanitizer.sanitizePreset(preset) ?: return false
        return synchronized(lock) {
            val nowMs = System.currentTimeMillis()
            val toSave = applyArmedAtOnSave(sanitized, nowMs)
            val preMarked = computeAutoArmStates(toSave, nowMs)

            val current = _presets.value.toMutableList()
            val idx = current.indexOfFirst { it.id == toSave.id }
            if (idx >= 0) {
                current[idx] = toSave
            } else {
                current.add(0, toSave)
            }
            savePresetsLocked(current)

            val cleanedRuntime = _runtimeStates.value
                .filterKeys { !it.startsWith("${toSave.id}::") } + preMarked
            saveRuntimeLocked(cleanedRuntime)

            preMarked.isNotEmpty()
        }
    }

    /**
     * Toggle with smart auto-arm-on-exit when enabling.
     * Returns true when at least one zone was pre-marked (armedOnExit).
     */
    fun togglePresetSmart(presetId: String, enabled: Boolean): Boolean {
        return synchronized(lock) {
            val preset = _presets.value.firstOrNull { it.id == presetId }
                ?: return@synchronized false
            val nowMs = System.currentTimeMillis()
            val updated = preset.copy(
                isEnabled = enabled,
                armedAtEpochMs = if (enabled) nowMs else null
            )
            val preMarked = if (enabled) computeAutoArmStates(updated, nowMs) else emptyMap()

            savePresetsLocked(_presets.value.map { if (it.id == presetId) updated else it })
            if (enabled) {
                val cleanedRuntime = _runtimeStates.value
                    .filterKeys { !it.startsWith("$presetId::") } + preMarked
                saveRuntimeLocked(cleanedRuntime)
            }
            preMarked.isNotEmpty()
        }
    }

    fun saveLastActiveIds(ids: Set<String>) {
        synchronized(lock) {
            writeAsync(lastActiveIdsFile, json.encodeToString(ids))
        }
    }

    fun getLastActiveIds(): Set<String> {
        return synchronized(lock) {
            try {
                if (!lastActiveIdsFile.exists()) {
                    emptySet()
                } else {
                    json.decodeFromString<Set<String>>(lastActiveIdsFile.readText())
                }
            } catch (_: Exception) {
                emptySet()
            }
        }
    }

    private companion object {
        const val MAX_HISTORY_ENTRIES = 30
        const val MAX_IMPORT_JSON_CHARS = 512 * 1024
        const val MAX_IMPORT_PRESETS = 100
        const val MAX_LAST_LOCATION_AGE_MS = 180_000L
    }
}
