// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data

import android.content.Context
import app.waywake.model.SkiLift
import app.waywake.model.SkiModeConfig
import app.waywake.model.SkiResort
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

class SkiRepository(context: Context) {

    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val configFile = File(appContext.filesDir, "ski_config.json")
    private val resortsFile = File(appContext.filesDir, "ski_resorts_cache.json")

    private val lock = Any()

    // Sequential IO scope: atomic disk writes never block the calling/Main
    // thread and cannot interleave (single-threaded limited parallelism).
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<SkiModeConfig> = _config.asStateFlow()

    private val _resorts = MutableStateFlow(loadResorts())
    val resorts: StateFlow<Map<String, SkiResort>> = _resorts.asStateFlow()

    private fun loadConfig(): SkiModeConfig {
        return try {
            if (!configFile.exists()) return SkiModeConfig()
            json.decodeFromString<SkiModeConfig>(configFile.readText())
        } catch (_: Exception) {
            SkiModeConfig()
        }
    }

    private fun loadResorts(): Map<String, SkiResort> {
        val cached = try {
            if (!resortsFile.exists()) return SkiResortCatalog.curated.associateBy { it.id }
            json.decodeFromString<Map<String, SkiResort>>(resortsFile.readText())
        } catch (_: Exception) {
            emptyMap()
        }
        // Curated catalog first (offline fallback), then overridden/extended by cache
        return SkiResortCatalog.curated.associateBy { it.id } + cached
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

    private fun saveConfigLocked(value: SkiModeConfig) {
        _config.value = value
        writeAsync(configFile, json.encodeToString(value))
    }

    private fun saveResortsLocked(map: Map<String, SkiResort>) {
        _resorts.value = map
        writeAsync(resortsFile, json.encodeToString(map))
    }

    fun getSelectedResort(): SkiResort? {
        return _config.value.selectedResortId?.let { id -> _resorts.value[id] }
    }

    fun allResorts(): List<SkiResort> {
        return _resorts.value.values.sortedBy { it.name }
    }

    fun updateConfig(transform: (SkiModeConfig) -> SkiModeConfig) {
        synchronized(lock) {
            saveConfigLocked(transform(_config.value))
        }
    }

    fun selectResort(resortId: String) {
        updateConfig { it.copy(selectedResortId = resortId) }
    }

    fun cacheResortLifts(resortId: String, lifts: List<SkiLift>) {
        synchronized(lock) {
            val current = _resorts.value.toMutableMap()
            val resort = current[resortId] ?: return
            current[resortId] = resort.copy(
                lifts = lifts,
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
            saveResortsLocked(current)
        }
    }

    fun addOrUpdateCustomResort(resort: SkiResort) {
        synchronized(lock) {
            val current = _resorts.value.toMutableMap()
            current[resort.id] = resort.copy(isCustom = true)
            saveResortsLocked(current)
        }
    }
}
