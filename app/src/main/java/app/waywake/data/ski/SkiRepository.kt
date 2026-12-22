// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.ski

import android.content.Context
import app.waywake.model.SkiCloudSyncMeta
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

class SkiRepository(context: Context) {

    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val configFile = File(appContext.filesDir, "ski_config.json")
    private val resortsFile = File(appContext.filesDir, "ski_resorts_cache.json")
    private val globalCloudCacheFile = File(appContext.filesDir, "global_ski_cloud_cache.json.gz")

    private val lock = Any()

    // Sequential IO scope: atomic disk writes never block the calling/Main
    // thread and cannot interleave (single-threaded limited parallelism).
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<SkiModeConfig> = _config.asStateFlow()

    // Initialized synchronously with curated catalog + disk cache: 0 ms startup block.
    private val _resorts = MutableStateFlow(loadResorts())
    val resorts: StateFlow<Map<String, SkiResort>> = _resorts.asStateFlow()

    private val _cloudSyncMeta = MutableStateFlow(SkiCloudSyncMeta())
    val cloudSyncMeta: StateFlow<SkiCloudSyncMeta> = _cloudSyncMeta.asStateFlow()

    init {
        // Background merge of the global cloud catalog (disk cache first, then
        // the bundled world index asset). Never blocks construction.
        ioScope.launch {
            val loaded = loadGlobalResortsFromDiskOrAsset()
            val global = loaded.first
            if (global.isEmpty()) return@launch
            val merged = synchronized(lock) {
                val m = mergeGlobalResorts(_resorts.value, global)
                _resorts.value = m
                m
            }
            _cloudSyncMeta.value = SkiCloudSyncMeta(
                totalResorts = merged.size,
                lastSyncedEpochMs = if (loaded.second) globalCloudCacheFile.lastModified() else System.currentTimeMillis(),
                sourceLabel = if (loaded.second) CLOUD_SOURCE_LABEL else BUNDLED_SOURCE_LABEL,
                isCloudSynced = loaded.second
            )
        }
    }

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

    /**
     * Loads the global resort index: the downloaded cloud cache
     * (global_ski_cloud_cache.json.gz) when present, otherwise the bundled
     * asset (global_ski_resorts.json.gz). Returns resorts + whether they
     * came from the cloud cache.
     */
    private fun loadGlobalResortsFromDiskOrAsset(): Pair<List<SkiResort>, Boolean> {
        try {
            if (globalCloudCacheFile.exists()) {
                val text = GZIPInputStream(FileInputStream(globalCloudCacheFile)).use {
                    it.readBytes().toString(Charsets.UTF_8)
                }
                val parsed = parseCompactIndexJson(text)
                if (parsed.isNotEmpty()) return parsed to true
            }
        } catch (_: Exception) {
            // fall through to the bundled asset
        }
        return try {
            appContext.assets.open(GLOBAL_ASSET_NAME).use { raw ->
                val text = GZIPInputStream(raw).use { gz ->
                    gz.readBytes().toString(Charsets.UTF_8)
                }
                parseCompactIndexJson(text) to false
            }
        } catch (_: Exception) {
            emptyList<SkiResort>() to false
        }
    }

    /**
     * Merges global cloud resorts into [existing]. Curated/cached resorts keep
     * their id and their (offline or Overpass-cached) lifts — a global resort
     * within [MERGE_MATCH_RADIUS_METERS] with a matching normalized name only
     * contributes its metadata instead of becoming a duplicate.
     */
    private fun mergeGlobalResorts(
        existing: Map<String, SkiResort>,
        global: List<SkiResort>
    ): Map<String, SkiResort> {
        val merged = existing.toMutableMap()
        for (g in global) {
            val match = merged.values.firstOrNull { current ->
                current.id != g.id &&
                    haversineMeters(
                        current.centerLat, current.centerLon,
                        g.centerLat, g.centerLon
                    ) < MERGE_MATCH_RADIUS_METERS &&
                    namesMatch(current.name, g.name)
            }
            if (match != null) {
                merged[match.id] = match.copy(
                    countryCode = g.countryCode.ifBlank { match.countryCode },
                    expectedEnclosedLifts = g.expectedEnclosedLifts.takeIf { it > 0 } ?: match.expectedEnclosedLifts,
                    expectedChairLifts = g.expectedChairLifts.takeIf { it > 0 } ?: match.expectedChairLifts,
                    maxElevationMeters = g.maxElevationMeters ?: match.maxElevationMeters,
                    isFromGlobalCloud = true
                )
            } else if (!merged.containsKey(g.id)) {
                merged[g.id] = g
            }
        }
        return merged
    }

    /** Downloads the global catalog from the OpenSkiMap cloud, caches it gzipped on disk and merges it. */
    suspend fun syncGlobalCatalogFromCloud(onProgress: (Int) -> Unit = {}): Result<Int> {
        val fetched = fetchFromCloud(onProgress)
        if (fetched.isFailure) {
            return Result.failure(fetched.exceptionOrNull() ?: IOException("Globaler Ski-Katalog konnte nicht geladen werden"))
        }
        val cloudResorts = fetched.getOrThrow()
        val now = System.currentTimeMillis()
        val payload = encodeCompactIndexJson(cloudResorts, now)

        // Atomic gzipped cache write via .tmp + renameTo
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(globalCloudCacheFile.parentFile, globalCloudCacheFile.name + ".tmp")
                GZIPOutputStream(FileOutputStream(tmp)).use { gz ->
                    gz.write(payload.toByteArray(Charsets.UTF_8))
                }
                if (!tmp.renameTo(globalCloudCacheFile)) {
                    FileOutputStream(globalCloudCacheFile).use { out ->
                        tmp.inputStream().use { it.copyTo(out) }
                    }
                    tmp.delete()
                }
            }
        }

        val merged = synchronized(lock) {
            val m = mergeGlobalResorts(_resorts.value, cloudResorts)
            _resorts.value = m
            m
        }
        _cloudSyncMeta.value = SkiCloudSyncMeta(
            totalResorts = merged.size,
            lastSyncedEpochMs = now,
            sourceLabel = CLOUD_SOURCE_LABEL,
            isCloudSynced = true
        )
        return Result.success(merged.size)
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

    private fun normalizeName(name: String): String =
        name.lowercase().filter { it.isLetterOrDigit() }

    private fun namesMatch(a: String, b: String): Boolean {
        val na = normalizeName(a)
        val nb = normalizeName(b)
        if (na.isEmpty() || nb.isEmpty()) return false
        if (na == nb) return true
        val shorter = if (na.length <= nb.length) na else nb
        val longer = if (na.length <= nb.length) nb else na
        return shorter.length >= 8 && longer.contains(shorter)
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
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

    private companion object {
        const val GLOBAL_ASSET_NAME = "global_ski_resorts.json.gz"
        const val CLOUD_SOURCE_LABEL = "OpenSkiMap Cloud"
        const val BUNDLED_SOURCE_LABEL = "Integrierter Welt-Index"
        const val MERGE_MATCH_RADIUS_METERS = 3000.0
        const val EARTH_RADIUS_METERS = 6_371_000.0
    }
}
