// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.ski

import app.waywake.model.SkiResort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Global cloud ski catalog sync, 100 % pure JVM (no Android classes) so every
 * parser runs directly in JUnit unit tests.
 *
 * Source: OpenSkiMap ski areas GeoJSON stream
 * (https://tiles.openskimap.org/geojson/ski_areas.geojson), newline-delimited
 * features that are parsed line by line — the ~20 MB payload is never loaded
 * into memory as a whole.
 */

const val OPENSKIMAP_SKI_AREAS_URL = "https://tiles.openskimap.org/geojson/ski_areas.geojson"

private const val USER_AGENT = "WayWakeAndroid/4.2 (+https://github.com/badoderso/WayWake)"
private const val CONNECT_TIMEOUT_MS = 25_000
private const val READ_TIMEOUT_MS = 25_000
private const val MAX_DECOMPRESSED_BYTES = 35L * 1024 * 1024 // 35 MB safety limit
private const val POLYGON_PADDING_DEG = 0.003 // ~330 m
private const val POINT_PADDING_METERS = 4500.0
private const val METERS_PER_DEG_LAT = 111_320.0

private val compactJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** German country names keyed by ISO 3166-1 alpha-2 code (mirrors scripts/build_global_ski_index.py). */
private val ISO2_COUNTRY_DE: Map<String, String> = mapOf(
    "AT" to "Österreich", "CH" to "Schweiz", "IT" to "Italien", "FR" to "Frankreich",
    "DE" to "Deutschland", "US" to "USA", "CA" to "Kanada", "JP" to "Japan",
    "NO" to "Norwegen", "SE" to "Schweden", "FI" to "Finnland", "PL" to "Polen",
    "CZ" to "Tschechien", "ES" to "Spanien", "AD" to "Andorra", "SI" to "Slowenien",
    "SK" to "Slowakei", "BG" to "Bulgarien", "RO" to "Rumänien", "AU" to "Australien",
    "NZ" to "Neuseeland", "CL" to "Chile", "AR" to "Argentinien", "KR" to "Südkorea",
    "CN" to "China", "GB" to "Großbritannien", "RU" to "Russland", "TR" to "Türkei",
    "GE" to "Georgien", "UA" to "Ukraine", "BA" to "Bosnien", "RS" to "Serbien",
    "ME" to "Montenegro", "MK" to "Nordmazedonien", "HR" to "Kroatien",
    "KZ" to "Kasachstan", "IR" to "Iran", "LB" to "Libanon", "ZA" to "Südafrika",
    "MA" to "Marokko"
)

/** Maps an ISO 3166-1 alpha-2 code to a clean German country name. */
fun countryNameFromIso(iso2: String?, fallback: String? = null): String {
    val code = iso2?.trim()?.uppercase().orEmpty()
    ISO2_COUNTRY_DE[code]?.let { return it }
    return fallback?.takeIf { it.isNotBlank() } ?: "Weltweit"
}

/** Compact wire format of one resort inside the global index (short keys to keep the payload small). */
@Serializable
data class CompactSkiResort(
    val id: String,
    val n: String,
    val r: String = "",
    val cc: String = "",
    val c: String = "Weltweit",
    val lat: Double,
    val lon: Double,
    val s: Double,
    val w: Double,
    val no: Double,
    val e: Double,
    val g: Int = 0,
    val ch: Int = 0,
    val maxE: Int? = null
)

/** Compact global ski resort index DTO. */
@Serializable
data class CompactSkiIndex(
    val version: Int = 1,
    val generatedAt: Long = 0L,
    val resorts: List<CompactSkiResort> = emptyList()
)

/** Legacy asset layout (app/src/main/assets/global_ski_resorts.json.gz) with bbox/center arrays. */
@Serializable
private data class LegacyCompactSkiResort(
    val id: String,
    val n: String,
    val r: String = "",
    val cc: String = "",
    val c: String = "Weltweit",
    val bbox: List<Double>? = null,
    val center: List<Double>? = null,
    val g: Int = 0,
    val ch: Int = 0,
    val maxE: Int? = null
)

@Serializable
private data class LegacyCompactSkiIndex(
    val version: Int = 1,
    val generatedAt: Long = 0L,
    val resorts: List<LegacyCompactSkiResort> = emptyList()
)

private fun CompactSkiResort.toSkiResort(): SkiResort = SkiResort(
    id = id,
    name = n,
    region = r,
    country = c,
    countryCode = cc,
    centerLat = lat,
    centerLon = lon,
    southLat = s,
    westLon = w,
    northLat = no,
    eastLon = e,
    expectedEnclosedLifts = g,
    expectedChairLifts = ch,
    maxElevationMeters = maxE,
    isFromGlobalCloud = true
)

private fun LegacyCompactSkiResort.toSkiResortOrNull(): SkiResort? {
    val box = bbox ?: return null
    if (box.size < 4) return null
    val lat = center?.getOrNull(0) ?: (box[0] + box[2]) / 2.0
    val lon = center?.getOrNull(1) ?: (box[1] + box[3]) / 2.0
    return SkiResort(
        id = id,
        name = n,
        region = r,
        country = c,
        countryCode = cc,
        centerLat = lat,
        centerLon = lon,
        southLat = box[0],
        westLon = box[1],
        northLat = box[2],
        eastLon = box[3],
        expectedEnclosedLifts = g,
        expectedChairLifts = ch,
        maxElevationMeters = maxE,
        isFromGlobalCloud = true
    )
}

/**
 * Parses a compact global index JSON string into [SkiResort]s.
 * Never throws: broken JSON yields an empty list. Both the flat
 * [CompactSkiResort] layout and the legacy bbox/center asset layout are
 * accepted. Every parsed resort is flagged with `isFromGlobalCloud = true`.
 */
fun parseCompactIndexJson(rawJson: String): List<SkiResort> {
    if (rawJson.isBlank()) return emptyList()
    val json = Json { ignoreUnknownKeys = true }
    val compact = runCatching { json.decodeFromString<CompactSkiIndex>(rawJson) }.getOrNull()
    if (compact != null) return compact.resorts.map { it.toSkiResort() }
    val legacy = runCatching { json.decodeFromString<LegacyCompactSkiIndex>(rawJson) }.getOrNull()
    if (legacy != null) return legacy.resorts.mapNotNull { it.toSkiResortOrNull() }
    return emptyList()
}

private fun round4(value: Double): Double = round(value * 10_000.0) / 10_000.0

/** Encodes [resorts] into the compact index JSON (coordinates rounded to 4 decimals). */
fun encodeCompactIndexJson(resorts: List<SkiResort>, generatedAtMs: Long): String {
    val index = CompactSkiIndex(
        version = 1,
        generatedAt = generatedAtMs,
        resorts = resorts.map {
            CompactSkiResort(
                id = it.id,
                n = it.name,
                r = it.region,
                cc = it.countryCode,
                c = it.country,
                lat = round4(it.centerLat),
                lon = round4(it.centerLon),
                s = round4(it.southLat),
                w = round4(it.westLon),
                no = round4(it.northLat),
                e = round4(it.eastLon),
                g = it.expectedEnclosedLifts,
                ch = it.expectedChairLifts,
                maxE = it.maxElevationMeters
            )
        }
    )
    return compactJson.encodeToString(index)
}

// ---------------------------------------------------------------------------
// OpenSkiMap GeoJSON stream parsing (line by line, pure JVM)
// ---------------------------------------------------------------------------

@Serializable
private data class OsmFeature(
    val type: String? = null,
    val id: JsonElement? = null,
    val properties: OsmProps? = null,
    val geometry: OsmGeometry? = null
)

@Serializable
private data class OsmProps(
    val id: JsonElement? = null,
    val name: String? = null,
    val status: String? = null,
    val activities: List<String>? = null,
    val places: List<OsmPlace>? = null,
    val statistics: OsmStats? = null,
    val viewportHint: JsonElement? = null
)

@Serializable
private data class OsmPlace(
    val iso3166_1Alpha2: String? = null,
    val localized: Map<String, OsmLocalized>? = null
)

@Serializable
private data class OsmLocalized(
    val country: String? = null,
    val region: String? = null,
    val locality: String? = null
)

@Serializable
private data class OsmStats(
    val lifts: OsmLiftStats? = null,
    val maxElevation: Double? = null
)

@Serializable
private data class OsmLiftStats(
    val byType: Map<String, JsonElement>? = null
)

@Serializable
private data class OsmGeometry(
    val type: String? = null,
    val coordinates: JsonElement? = null
)

/** Enclosed (weather-protected) aerial lift types counted toward `g`. */
private val ENCLOSED_LIFT_TYPES = listOf("gondola", "cable_car", "mixed_lift", "funitel", "funicular")
private const val CHAIR_LIFT_TYPE = "chair_lift"

/**
 * Parses a newline-delimited OpenSkiMap GeoJSON stream line by line without
 * ever holding the whole payload in memory. Wrapper lines (`FeatureCollection`,
 * `[`, `]`, `}`, `,`, blank) are skipped and trailing commas stripped; every
 * feature line is decoded defensively via `runCatching`.
 *
 * Keeps only `status == "operating"` features with `"downhill"` in
 * `properties.activities`, a non-blank name and at least one aerial lift.
 * Results are deduplicated by id and sorted deterministically by
 * `(-enclosedLifts, -chairLifts, name, id)`. [onProgress] fires every 50 found
 * resorts and once at the end.
 */
fun parseOpenSkiMapGeoJsonStream(
    reader: BufferedReader,
    onProgress: (Int) -> Unit = {}
): List<SkiResort> {
    val json = Json { ignoreUnknownKeys = true }
    val byId = LinkedHashMap<String, SkiResort>()
    var found = 0
    var line = reader.readLine()
    while (line != null) {
        var trimmed = line.trim()
        if (trimmed.endsWith(",")) trimmed = trimmed.dropLast(1).trimEnd()
        if (trimmed.isNotEmpty() &&
            !trimmed.contains("FeatureCollection") &&
            trimmed.any { it !in "[]{}, \t\r" }
        ) {
            val feature = runCatching { json.decodeFromString<OsmFeature>(trimmed) }.getOrNull()
            if (feature != null) {
                val resort = runCatching { featureToResort(feature) }.getOrNull()
                if (resort != null && byId.putIfAbsent(resort.id, resort) == null) {
                    found++
                    if (found % 50 == 0) onProgress(found)
                }
            }
        }
        line = reader.readLine()
    }
    onProgress(found)
    return byId.values.sortedWith(
        compareByDescending<SkiResort> { it.expectedEnclosedLifts }
            .thenByDescending { it.expectedChairLifts }
            .thenBy { it.name }
            .thenBy { it.id }
    )
}

/** Converts one parsed feature into a [SkiResort] or null if it must be skipped. */
private fun featureToResort(feature: OsmFeature): SkiResort? {
    val props = feature.properties ?: return null
    if (props.status != "operating") return null
    val activities = props.activities ?: return null
    if ("downhill" !in activities) return null
    val name = props.name?.trim()?.takeIf { it.isNotEmpty() } ?: return null

    val byType = props.statistics?.lifts?.byType
    fun liftCount(type: String): Int = when (val v = byType?.get(type)) {
        null -> 0
        is JsonPrimitive -> v.intOrNull?.takeIf { it > 0 } ?: 0
        is JsonObject -> (v["count"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 } ?: 0
        else -> 0
    }
    val enclosed = ENCLOSED_LIFT_TYPES.sumOf { liftCount(it) }
    val chairs = liftCount(CHAIR_LIFT_TYPE)
    if (enclosed + chairs < 1) return null

    val rawId = listOfNotNull(props.id, feature.id)
        .filterIsInstance<JsonPrimitive>()
        .firstOrNull()
        ?.content
        ?: return null
    if (rawId.isBlank()) return null
    val id = "osm-" + rawId.take(12)

    val bbox = computeBbox(feature, props) ?: return null
    val (south, west, north, east) = bbox
    val centerLat = (south + north) / 2.0
    val centerLon = (west + east) / 2.0

    val place = props.places?.firstOrNull()
    val iso2 = place?.iso3166_1Alpha2?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
    val en = place?.localized?.get("en")
    val country = countryNameFromIso(iso2, en?.country?.trim())
    val region = (en?.region ?: en?.locality)?.trim()?.takeIf { it.isNotEmpty() } ?: ""

    val maxE = props.statistics?.maxElevation
        ?.takeIf { it != null && it.isFinite() }
        ?.roundToInt()

    return SkiResort(
        id = id,
        name = name.take(90),
        region = region,
        country = country,
        countryCode = iso2 ?: "",
        centerLat = round4(centerLat),
        centerLon = round4(centerLon),
        southLat = round4(south),
        westLon = round4(west),
        northLat = round4(north),
        eastLon = round4(east),
        expectedEnclosedLifts = enclosed,
        expectedChairLifts = chairs,
        maxElevationMeters = maxE,
        isFromGlobalCloud = true
    )
}

/** Returns bbox as [south, west, north, east] or null when no geometry hint exists. */
private fun computeBbox(feature: OsmFeature, props: OsmProps): DoubleArray? {
    val geometry = feature.geometry
    val gtype = geometry?.type
    if (gtype == "Polygon" || gtype == "MultiPolygon") {
        val coords = mutableListOf<Pair<Double, Double>>()
        geometry?.coordinates?.let { collectCoords(it, coords) }
        if (coords.isNotEmpty()) {
            val lats = coords.map { it.second }
            val lons = coords.map { it.first }
            return doubleArrayOf(
                lats.min() - POLYGON_PADDING_DEG,
                lons.min() - POLYGON_PADDING_DEG,
                lats.max() + POLYGON_PADDING_DEG,
                lons.max() + POLYGON_PADDING_DEG
            )
        }
    }
    viewportHintBbox(props.viewportHint)?.let { return it }
    if (gtype == "Point") {
        val c = geometry?.coordinates as? JsonArray
        val lon = c?.getOrNull(0)?.jsonPrimitive?.doubleOrNull
        val lat = c?.getOrNull(1)?.jsonPrimitive?.doubleOrNull
        if (lon != null && lat != null) return bboxFromCenterMeters(lat, lon, POINT_PADDING_METERS)
    }
    return null
}

/** Recursively collects (lon, lat) pairs from arbitrary GeoJSON coordinate nesting. */
private fun collectCoords(el: JsonElement, out: MutableList<Pair<Double, Double>>) {
    if (el !is JsonArray) return
    val first = el.firstOrNull()
    if (first is JsonPrimitive && !first.isString) {
        val lon = el.getOrNull(0)?.jsonPrimitive?.doubleOrNull
        val lat = el.getOrNull(1)?.jsonPrimitive?.doubleOrNull
        if (lon != null && lat != null) out.add(lon to lat)
    } else {
        for (child in el) collectCoords(child, out)
    }
}

/** Parses `viewportHint` (single object or array) into a bbox [south, west, north, east]. */
private fun viewportHintBbox(el: JsonElement?): DoubleArray? {
    val hints: List<JsonElement> = when (el) {
        is JsonArray -> el.toList()
        is JsonObject -> listOf(el)
        else -> return null
    }
    for (hint in hints) {
        val obj = hint as? JsonObject ?: continue
        val center = obj["center"] as? JsonArray
        val rw = (obj["rotatedWidthMeters"] as? JsonPrimitive)?.doubleOrNull
        val rh = (obj["rotatedHeightMeters"] as? JsonPrimitive)?.doubleOrNull
        val lon = center?.getOrNull(0)?.jsonPrimitive?.doubleOrNull
        val lat = center?.getOrNull(1)?.jsonPrimitive?.doubleOrNull
        if (lon != null && lat != null && rw != null && rh != null) {
            val halfM = (max(rw, rh) * 0.65).coerceIn(2500.0, 25000.0)
            return bboxFromCenterMeters(lat, lon, halfM)
        }
    }
    return null
}

/** Square bbox around (lat, lon) with the given half side length in meters. */
private fun bboxFromCenterMeters(lat: Double, lon: Double, halfMeters: Double): DoubleArray {
    val dLat = halfMeters / METERS_PER_DEG_LAT
    val dLon = halfMeters / (METERS_PER_DEG_LAT * max(cos(Math.toRadians(lat)), 0.15))
    return doubleArrayOf(lat - dLat, lon - dLon, lat + dLat, lon + dLon)
}

/**
 * InputStream wrapper that refuses to read more than [maxBytes], so a
 * decompressed cloud response can never exhaust the heap.
 */
private class LimitedInputStream(
    private val delegate: InputStream,
    private val maxBytes: Long
) : InputStream() {
    private var read = 0L

    override fun read(): Int {
        if (read >= maxBytes) return -1
        val b = delegate.read()
        if (b >= 0) read++
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (read >= maxBytes) return -1
        val allowed = minOf(len.toLong(), maxBytes - read).toInt()
        val n = delegate.read(b, off, allowed)
        if (n > 0) read += n
        return n
    }

    override fun close() = delegate.close()
}

/**
 * Downloads the OpenSkiMap ski areas GeoJSON stream over HTTPS only (gzip
 * accepted, decompressed size limited to 35 MB) and parses it line by line.
 */
suspend fun fetchFromCloud(onProgress: (Int) -> Unit = {}): Result<List<SkiResort>> =
    withContext(Dispatchers.IO) {
        try {
            val connection = (URL(OPENSKIMAP_SKI_AREAS_URL).openConnection() as HttpsURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept-Encoding", "gzip")
                setRequestProperty("Accept", "application/geo+json, application/json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withContext Result.failure<List<SkiResort>>(
                        IOException("HTTP ${connection.responseCode} von $OPENSKIMAP_SKI_AREAS_URL")
                    )
                }
                val raw = connection.inputStream
                val stream = if (connection.contentEncoding.equals("gzip", ignoreCase = true)) {
                    GZIPInputStream(raw)
                } else {
                    raw
                }
                val bounded = LimitedInputStream(stream, MAX_DECOMPRESSED_BYTES)
                val reader = BufferedReader(InputStreamReader(bounded, Charsets.UTF_8))
                val resorts = parseOpenSkiMapGeoJsonStream(reader, onProgress)
                Result.success(resorts)
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
