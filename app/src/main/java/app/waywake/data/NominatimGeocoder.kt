// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class SearchPlace(
    val displayName: String,
    val shortName: String,
    val latitude: Double,
    val longitude: Double
)

object NominatimGeocoder {

    private const val USER_AGENT = "WayWakeAndroid/4.0"
    private const val MAX_QUERY_LENGTH = 120
    private const val MAX_RESPONSE_BYTES = 256 * 1024
    private const val TIMEOUT_MS = 5_000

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
        if (trimmed.length < 2) return@withContext emptyList()

        var connection: HttpURLConnection? = null
        try {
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

            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext emptyList()
            val body = connection.inputStream.use { readBoundedUtf8(it) }
            val arr = JSONArray(body)
            buildList {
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
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun reverse(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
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
            candidate
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
