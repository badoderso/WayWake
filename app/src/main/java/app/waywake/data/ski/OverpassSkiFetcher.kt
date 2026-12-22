// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.ski

import app.waywake.model.SkiLift
import app.waywake.model.SkiLiftType
import app.waywake.model.SkiResort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fetches ski lifts (aerialway ways + stations) for a resort bounding box from
 * the public Overpass API (HTTPS only). The JSON parser is 100 % pure Kotlin /
 * pure JVM (kotlinx.serialization) so it runs directly in JUnit unit tests.
 */
object OverpassSkiFetcher {

    private const val USER_AGENT = "WayWakeAndroid/4.2 (+https://github.com/badoderso/WayWake)"
    private const val TIMEOUT_MS = 15_000
    const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val STATION_LOOKUP_RADIUS_METERS = 120.0
    private const val MIN_LIFT_LENGTH_METERS = 30.0
    private const val DUPLICATE_RADIUS_METERS = 40.0
    private const val ELE_SWAP_MARGIN_METERS = 15.0

    private val ENDPOINTS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter"
    )

    private val AERIALWAY_TYPES = setOf("gondola", "cable_car", "chair_lift", "mixed_lift", "funitel", "funicular")

    private val TOP_NAME_HINTS = listOf("bergstation", "gipfel", "summit", "top")
    private val BOTTOM_NAME_HINTS = listOf("talstation", "valley")

    @Serializable
    private data class OverpassElement(
        val type: String,
        val id: Long,
        val lat: Double? = null,
        val lon: Double? = null,
        val tags: Map<String, String>? = null,
        val nodes: List<Long>? = null
    )

    @Serializable
    private data class OverpassResponse(
        val elements: List<OverpassElement> = emptyList()
    )

    private class NodeInfo(
        val lat: Double,
        val lon: Double,
        val ele: Double?,
        val name: String?,
        val isStation: Boolean
    )

    /** Builds the Overpass QL query for the resort bounding box (south,west,north,east). */
    fun buildQuery(resort: SkiResort): String {
        val bbox = "${resort.southLat},${resort.westLon},${resort.northLat},${resort.eastLon}"
        return buildString {
            appendLine("[out:json][timeout:15];")
            appendLine("(")
            appendLine("  way[\"aerialway\"~\"^(gondola|cable_car|chair_lift|mixed_lift|funitel|funicular)$\"]($bbox);")
            appendLine("  node[\"aerialway\"=\"station\"]($bbox);")
            appendLine(");")
            appendLine("out body;")
            appendLine(">;")
            appendLine("out skel qt;")
        }
    }

    /**
     * Fetches lifts for [resort] from the primary Overpass endpoint, falling back
     * to the secondary endpoint. Runs on Dispatchers.IO and tries both endpoints.
     */
    suspend fun fetchLiftsForResort(resort: SkiResort): Result<List<SkiLift>> =
        withContext(Dispatchers.IO) {
            val query = buildQuery(resort)
            val errors = mutableListOf<String>()
            for (endpoint in ENDPOINTS) {
                try {
                    val lifts = fetchFromEndpoint(endpoint, query)
                    return@withContext Result.success(lifts)
                } catch (e: Exception) {
                    errors.add("$endpoint: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            Result.failure(IOException("Overpass-Abfrage fehlgeschlagen: ${errors.joinToString("; ")}"))
        }

    private fun fetchFromEndpoint(endpoint: String, query: String): List<SkiLift> {
        val url = URL("$endpoint?data=${URLEncoder.encode(query, "UTF-8")}")
        val connection = (url.openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode} von $endpoint")
            }
            val body = connection.inputStream.use { readBoundedUtf8(it, MAX_RESPONSE_BYTES) }
            return parseOverpassJson(body)
        } finally {
            connection.disconnect()
        }
    }

    /** Reads at most [maxBytes] from [stream] so oversized responses cannot OOM. */
    private fun readBoundedUtf8(stream: InputStream, maxBytes: Int): String {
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

    /**
     * Pure JVM parser: converts a raw Overpass JSON response into a deduplicated
     * list of [SkiLift]s with correctly oriented bottom/top stations.
     * Skips drag lifts (t-bar, platter, magic_carpet, ...) and broken entries.
     */
    fun parseOverpassJson(rawJson: String): List<SkiLift> {
        val json = Json { ignoreUnknownKeys = true }
        val response = json.decodeFromString<OverpassResponse>(rawJson)

        val nodes = HashMap<Long, NodeInfo>(response.elements.size)
        for (el in response.elements) {
            if (el.type != "node") continue
            val lat = el.lat ?: continue
            val lon = el.lon ?: continue
            if (!lat.isFinite() || !lon.isFinite()) continue
            nodes[el.id] = NodeInfo(
                lat = lat,
                lon = lon,
                ele = el.tags?.get("ele")?.toDoubleOrNull(),
                name = el.tags?.get("name"),
                isStation = el.tags?.get("aerialway") == "station"
            )
        }
        val stations = nodes.values.filter { it.isStation }

        val lifts = mutableListOf<SkiLift>()
        for (el in response.elements) {
            if (el.type != "way") continue
            val tags = el.tags ?: continue
            val aerialway = tags["aerialway"] ?: continue
            if (aerialway !in AERIALWAY_TYPES) continue // skip t-bar, platter, drag_lift, magic_carpet, ...
            val type = when (aerialway) {
                "gondola" -> SkiLiftType.GONDOLA
                // funitel & funicular are enclosed cabins too (isEnclosed == true)
                "cable_car", "funitel", "funicular" -> SkiLiftType.CABLE_CAR
                "mixed_lift" -> SkiLiftType.MIXED_LIFT
                else -> SkiLiftType.CHAIR_LIFT // chair_lift
            }
            val nodeIds = el.nodes
            if (nodeIds == null || nodeIds.size < 2) continue
            val firstNode = nodes[nodeIds.first()] ?: continue
            val lastNode = nodes[nodeIds.last()] ?: continue

            var bottom = firstNode
            var top = lastNode

            // oneway=-1 runs backwards: first node is actually the top station
            if (tags["oneway"] == "-1") {
                val tmp = bottom
                bottom = top
                top = tmp
            }

            var bottomEle = bottom.ele ?: nearestStation(bottom, stations)?.ele
            var topEle = top.ele ?: nearestStation(top, stations)?.ele

            if (bottomEle != null && topEle != null) {
                // Elevation decides: bottom must not be higher than top (+ margin)
                if (bottomEle > topEle + ELE_SWAP_MARGIN_METERS) {
                    val tmp = bottom
                    bottom = top
                    top = tmp
                    val tmpEle = bottomEle
                    bottomEle = topEle
                    topEle = tmpEle
                }
            } else {
                // No elevation data: fall back to station name hints
                val bottomName = (bottom.name ?: nearestStation(bottom, stations)?.name)?.lowercase()
                val topName = (top.name ?: nearestStation(top, stations)?.name)?.lowercase()
                val bottomLooksLikeTop = bottomName != null && TOP_NAME_HINTS.any { bottomName.contains(it) }
                val topLooksLikeBottom = topName != null && BOTTOM_NAME_HINTS.any { topName.contains(it) }
                if (bottomLooksLikeTop && topLooksLikeBottom) {
                    val tmp = bottom
                    bottom = top
                    top = tmp
                }
            }

            val lengthMeters = haversineMeters(bottom.lat, bottom.lon, top.lat, top.lon)
            if (lengthMeters < MIN_LIFT_LENGTH_METERS) continue

            val name = tags["name"]?.takeIf { it.isNotBlank() } ?: "Lift ${el.id}"
            val lift = SkiLift(
                id = "overpass-${el.id}",
                name = name,
                type = type,
                bottomLat = bottom.lat,
                bottomLon = bottom.lon,
                topLat = top.lat,
                topLon = top.lon,
                bottomEleMeters = bottomEle,
                topEleMeters = topEle
            )

            // Deduplicate: same id or same name with bottom station within 40 m
            val duplicate = lifts.any {
                it.id == lift.id ||
                    (it.name == lift.name &&
                        haversineMeters(it.bottomLat, it.bottomLon, lift.bottomLat, lift.bottomLon) < DUPLICATE_RADIUS_METERS)
            }
            if (!duplicate) lifts.add(lift)
        }
        return lifts
    }

    /** Nearest station node within [STATION_LOOKUP_RADIUS_METERS] of [node], or null. */
    private fun nearestStation(node: NodeInfo, stations: List<NodeInfo>): NodeInfo? {
        var best: NodeInfo? = null
        var bestDist = STATION_LOOKUP_RADIUS_METERS
        for (station in stations) {
            val d = haversineMeters(node.lat, node.lon, station.lat, station.lon)
            if (d < bestDist) {
                bestDist = d
                best = station
            }
        }
        return best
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
}
