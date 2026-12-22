// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.geo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

data class SearchPlace(
    val displayName: String,
    val shortName: String,
    val latitude: Double,
    val longitude: Double
)

object NominatimGeocoder {

    private const val USER_AGENT = "WayWakeAndroid/4.2 (+https://github.com/badoderso/WayWake)"
    private const val MIN_REQUEST_INTERVAL_MS = 1_100L
    @Volatile
    private var lastRequestAtMs = 0L

    private suspend fun awaitRateLimit() {
        val waitMs = synchronized(cacheLock) {
            val now = System.currentTimeMillis()
            val remaining = MIN_REQUEST_INTERVAL_MS - (now - lastRequestAtMs)
            if (remaining <= 0L) {
                lastRequestAtMs = now
                0L
            } else {
                lastRequestAtMs = now + remaining
                remaining
            }
        }
        if (waitMs > 0L) delay(waitMs)
    }
    private const val MAX_QUERY_LENGTH = 120
    private const val MAX_RESPONSE_BYTES = 256 * 1024
    private const val TIMEOUT_MS = 5_000
    private const val CACHE_FILE_NAME = "nominatim_cache.properties"

    /**
     * Two numbers separated by comma, semicolon or whitespace. Each number
     * may use dot or comma as decimal separator ("47.1234, 11.5678",
     * "47.1234 11.5678", "47,1234; 11,5678"). Anchored so plain text
     * queries never match.
     */
    private val REGEX_COORD_QUERY =
        Regex("""^\s*(-?\d+(?:[.,]\d+)?)\s*[,;\s]\s*(-?\d+(?:[.,]\d+)?)\s*$""")

    // ------------------------------------------------------------------
    // Offline caches (in-memory + optional persistent properties file)
    // ------------------------------------------------------------------

    private val localSearchCache = ConcurrentHashMap<String, List<SearchPlace>>()
    private val reverseCache = ConcurrentHashMap<String, String>()
    private val cacheLock = Any()

    @Volatile
    private var cacheFile: File? = null

    /**
     * Optionally enables the persistent cache backed by a properties file in
     * [filesDir]. Existing callers that never call this keep working with
     * the in-memory cache only. Safe to call once at app start.
     */
    fun initCache(filesDir: File) {
        synchronized(cacheLock) {
            val file = File(filesDir, CACHE_FILE_NAME)
            cacheFile = file
            if (!file.isFile) return
            try {
                val props = Properties()
                file.inputStream().use { props.load(it) }
                for (key in props.stringPropertyNames()) {
                    val value = props.getProperty(key) ?: continue
                    when {
                        key.startsWith("r/") -> reverseCache[key.substring(2)] = value
                        key.startsWith("s/") -> decodePlaces(value)?.let { places ->
                            localSearchCache[key.substring(2)] = places
                        }
                    }
                }
            } catch (_: Exception) {
                // Corrupt/unreadable cache file: start with an empty cache.
            }
        }
    }

    private fun persistCache() {
        val file = cacheFile ?: return
        synchronized(cacheLock) {
            try {
                val props = Properties()
                reverseCache.forEach { (key, value) -> props.setProperty("r/$key", value) }
                localSearchCache.forEach { (key, value) ->
                    props.setProperty("s/$key", encodePlaces(value))
                }
                file.parentFile?.mkdirs()
                file.outputStream().use { props.store(it, "WayWake offline geocoder cache") }
            } catch (_: Exception) {
                // Persistence is best-effort; the in-memory cache still works.
            }
        }
    }

    private fun encodePlaces(places: List<SearchPlace>): String =
        places.joinToString("\n") { place ->
            listOf(
                place.latitude.toString(),
                place.longitude.toString(),
                URLEncoder.encode(place.displayName, "UTF-8"),
                URLEncoder.encode(place.shortName, "UTF-8")
            ).joinToString("\t")
        }

    private fun decodePlaces(raw: String): List<SearchPlace>? = try {
        raw.split("\n").filter { it.isNotBlank() }.map { line ->
            val fields = line.split("\t")
            SearchPlace(
                displayName = URLDecoder.decode(fields[2], "UTF-8"),
                shortName = URLDecoder.decode(fields[3], "UTF-8"),
                latitude = fields[0].toDouble(),
                longitude = fields[1].toDouble()
            )
        }
    } catch (_: Exception) {
        null
    }

    // ------------------------------------------------------------------
    // Pure-JVM offline helpers
    // ------------------------------------------------------------------

    /**
     * Recognizes plain coordinate input completely offline:
     * "47.1234, 11.5678", "47.1234 11.5678", "47,1234; 11,5678" and
     * "geo:47.1234,11.5678" (optionally with ?q=... or (label) suffix).
     * Returns null for anything that is not a valid lat/lon pair.
     */
    fun parseCoordinatesQuery(raw: String): SearchPlace? {
        val trimmed = raw.trim().take(MAX_QUERY_LENGTH)
        if (trimmed.isEmpty()) return null

        var body = trimmed
        if (body.startsWith("geo:", ignoreCase = true)) {
            body = body.substring(4).trim()
        }
        // Strip geo-URI query/label suffixes: "?q=..." or "(label)".
        val suffixIndex = body.indexOfAny(charArrayOf('?', '('))
        if (suffixIndex >= 0) {
            body = body.substring(0, suffixIndex).trim()
        }

        val match = REGEX_COORD_QUERY.matchEntire(body) ?: return null
        val lat = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val lon = match.groupValues[2].replace(',', '.').toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null

        val label = formatOfflineCoordLabel(lat, lon)
        return SearchPlace(label, label, lat, lon)
    }

    /** Formats a coordinate pair as a compact offline label, e.g. "47.1234, 11.5678". */
    fun formatOfflineCoordLabel(lat: Double, lon: Double): String =
        String.format(Locale.US, "%.4f, %.4f", lat, lon)

    // ------------------------------------------------------------------
    // Network access (Nominatim)
    // ------------------------------------------------------------------

    /** Reads at most [maxBytes] from [stream] so oversized responses cannot OOM. */
    private fun readBoundedUtf8(stream: InputStream, maxBytes: Int = MAX_RESPONSE_BYTES): String {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(chunk, 0, minOf(chunk.size, maxBytes - total))
            if (read < 0) break
            buffer.write(chunk, 0, read)
            total += read
        }
        return buffer.toString(Charsets.UTF_8.name())
    }

    suspend fun search(query: String): List<SearchPlace> = withContext(Dispatchers.IO) {
        val trimmed = query.trim().take(MAX_QUERY_LENGTH)

        // 1) Coordinate input resolves instantly and 100% offline.
        parseCoordinatesQuery(trimmed)?.let { return@withContext listOf(it) }

        if (trimmed.length < 2) return@withContext emptyList()

        var connection: HttpURLConnection? = null
        try {
            awaitRateLimit()
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val url = URL(
                "https://nominatim.openstreetmap.org/search?format=json&limit=6&addressdetails=1&q=$encoded"
            )
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept-Language", "de")
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                // Offline/server error: serve the cached result if present.
                return@withContext localSearchCache[trimmed] ?: emptyList()
            }
            val body = connection.inputStream.use { readBoundedUtf8(it) }
            val arr = JSONArray(body)
            val results = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val display = obj.optString("display_name")
                    val name = obj.optString("name").ifBlank {
                        display.substringBefore(",").trim()
                    }
                    val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                    val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                    add(SearchPlace(display, name, lat, lon))
                }
            }
            if (results.isNotEmpty()) {
                localSearchCache[trimmed] = results
                persistCache()
            }
            results
        } catch (_: Exception) {
            // Network failure: fall back to the offline cache.
            localSearchCache[trimmed] ?: emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun reverse(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        // Round to 4 decimals (~11 m) so nearby lookups share one cache entry.
        val key = String.format(Locale.US, "%.4f,%.4f", lat, lon)

        // 1) Cache hit: return immediately, no HTTP call, works offline.
        reverseCache[key]?.let { return@withContext it }

        var connection: HttpURLConnection? = null
        try {
            awaitRateLimit()
            val url = URL(
                "https://nominatim.openstreetmap.org/reverse?format=json&zoom=17&lat=$lat&lon=$lon"
            )
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept-Language", "de")
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            val body = connection.inputStream.use { readBoundedUtf8(it) }
            val obj = JSONObject(body)
            val address = obj.optJSONObject("address")
            val candidate = obj.optString("name").takeIf { it.isNotBlank() }
                ?: address?.let { addr ->
                    val road = addr.optString("road")
                    val house = addr.optString("house_number")
                    val suburb = addr.optString("suburb").ifBlank { addr.optString("city") }
                        .ifBlank { addr.optString("town") }
                        .ifBlank { addr.optString("village") }
                    listOfNotNull(
                        listOf(road, house).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() },
                        suburb.takeIf { it.isNotBlank() }
                    ).joinToString(", ").takeIf { it.isNotBlank() }
                }
                ?: obj.optString("display_name").substringBefore(",").takeIf { it.isNotBlank() }
            if (candidate != null) {
                reverseCache[key] = candidate
                persistCache()
            }
            candidate
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
