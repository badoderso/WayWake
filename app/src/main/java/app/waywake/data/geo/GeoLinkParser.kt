// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.geo

import java.net.URLDecoder

/**
 * Pure-Kotlin parser for shared location links (geo: URIs, Google Maps,
 * OpenStreetMap, plain coordinate pairs). Deliberately uses NO Android
 * dependencies (no android.net.Uri) so JVM unit tests can exercise it.
 */
object GeoLinkParser {

    data class ParsedLocationLink(
        val latitude: Double?,
        val longitude: Double?,
        val label: String?,
        val searchQuery: String?
    )

    private const val MAX_INPUT_CHARS = 512
    private const val MAX_QUERY_CHARS = 120
    private const val MAX_LABEL_CHARS = 120

    private val REGEX_COORD_PAIR = Regex("""(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)""")
    private val REGEX_PLAIN_PAIR = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*$""")
    private val REGEX_AT_COORDS = Regex("""@(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")
    private val REGEX_LL_COORDS = Regex("""[?&]ll=(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")
    private val REGEX_Q_PARAM = Regex("""[?&](?:q|query)=([^&]*)""")
    private val REGEX_OSM_MAP = Regex("""#map=\d+/(-?\d+(?:\.\d+)?)/(-?\d+(?:\.\d+)?)""")
    private val REGEX_MLAT = Regex("""[?&]mlat=(-?\d+(?:\.\d+)?)""")
    private val REGEX_MLON = Regex("""[?&]mlon=(-?\d+(?:\.\d+)?)""")

    /**
     * Parses [rawText] into a [ParsedLocationLink].
     *
     * Returns null for blank input and for raw URLs (http/https) from which
     * no valid coordinates could be extracted. Non-URL text without
     * coordinates is returned as a search query.
     */
    fun parse(rawText: String?): ParsedLocationLink? {
        val trimmed = rawText?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        val input = trimmed.take(MAX_INPUT_CHARS)

        if (input.startsWith("geo:", ignoreCase = true)) {
            return parseGeoUri(input)
        }

        val looksLikeUrl = input.startsWith("http://", ignoreCase = true) ||
            input.startsWith("https://", ignoreCase = true)

        if (looksLikeUrl) {
            return parseGoogleMapsUrl(input) ?: parseOsmUrl(input)
        }

        val plainMatch = REGEX_PLAIN_PAIR.find(input)
        if (plainMatch != null) {
            val coords = validatedCoords(plainMatch.groupValues[1], plainMatch.groupValues[2])
            if (coords != null) {
                return ParsedLocationLink(coords.first, coords.second, null, null)
            }
        }

        // No coordinates and not a raw URL: treat the text as a search query.
        return ParsedLocationLink(null, null, null, input.take(MAX_QUERY_CHARS))
    }

    /** geo:LAT,LON?q=LABEL or geo:LAT,LON(LABEL) */
    private fun parseGeoUri(text: String): ParsedLocationLink? {
        val body = text.substring(4).trim()
        if (body.isEmpty()) return null

        val queryIndex = body.indexOf('?')
        val parenIndex = body.indexOf('(')
        val coordEnd = listOf(queryIndex, parenIndex)
            .filter { it >= 0 }
            .minOrNull() ?: body.length

        val coords = parseCoordinatePair(body.substring(0, coordEnd)) ?: return null

        var label: String? = null
        if (parenIndex >= 0) {
            val closeIndex = body.indexOf(')', parenIndex)
            val rawLabel = if (closeIndex > parenIndex) {
                body.substring(parenIndex + 1, closeIndex)
            } else {
                body.substring(parenIndex + 1)
            }
            label = decodeLabel(rawLabel)
        } else if (queryIndex >= 0) {
            val qParam = body.substring(queryIndex + 1)
                .split('&')
                .firstOrNull { it.startsWith("q=", ignoreCase = true) }
            if (qParam != null) {
                label = decodeLabel(qParam.substring(2))
            }
        }

        return ParsedLocationLink(coords.first, coords.second, label, null)
    }

    /** Google Maps URLs: @LAT,LON, ?q=LAT,LON, &q=LAT,LON or ll=LAT,LON */
    private fun parseGoogleMapsUrl(text: String): ParsedLocationLink? {
        val qMatch = REGEX_Q_PARAM.find(text)
        val qValue = qMatch?.groupValues?.get(1)

        var coords: Pair<Double, Double>? = null

        val atMatch = REGEX_AT_COORDS.find(text)
        if (atMatch != null) {
            coords = validatedCoords(atMatch.groupValues[1], atMatch.groupValues[2])
        }
        if (coords == null) {
            val llMatch = REGEX_LL_COORDS.find(text)
            if (llMatch != null) {
                coords = validatedCoords(llMatch.groupValues[1], llMatch.groupValues[2])
            }
        }
        if (coords == null && qValue != null) {
            coords = parseCoordinatePair(qValue) ?: parseCoordinatePair(urlDecode(qValue))
        }

        if (coords == null) return null

        // A non-coordinate q= value serves as the label (e.g. place name).
        val label = if (qValue != null && parseCoordinatePair(qValue) == null &&
            parseCoordinatePair(urlDecode(qValue)) == null
        ) {
            decodeLabel(qValue)
        } else {
            null
        }

        return ParsedLocationLink(coords.first, coords.second, label, null)
    }

    /** OpenStreetMap URLs: #map=Z/LAT/LON or mlat=LAT&mlon=LON */
    private fun parseOsmUrl(text: String): ParsedLocationLink? {
        val mapMatch = REGEX_OSM_MAP.find(text)
        if (mapMatch != null) {
            val coords = validatedCoords(mapMatch.groupValues[1], mapMatch.groupValues[2])
            if (coords != null) {
                return ParsedLocationLink(coords.first, coords.second, null, null)
            }
        }

        val mlatMatch = REGEX_MLAT.find(text)
        val mlonMatch = REGEX_MLON.find(text)
        if (mlatMatch != null && mlonMatch != null) {
            val coords = validatedCoords(mlatMatch.groupValues[1], mlonMatch.groupValues[1])
            if (coords != null) {
                return ParsedLocationLink(coords.first, coords.second, null, null)
            }
        }

        return null
    }

    private fun parseCoordinatePair(raw: String): Pair<Double, Double>? {
        val match = REGEX_COORD_PAIR.find(raw) ?: return null
        return validatedCoords(match.groupValues[1], match.groupValues[2])
    }

    private fun validatedCoords(latRaw: String, lonRaw: String): Pair<Double, Double>? {
        val lat = latRaw.toDoubleOrNull() ?: return null
        val lon = lonRaw.toDoubleOrNull() ?: return null
        if (!lat.isFinite() || !lon.isFinite()) return null
        if (lat !in -90.0..90.0) return null
        if (lon !in -180.0..180.0) return null
        if (lat == 0.0 && lon == 0.0) return null
        return lat to lon
    }

    private fun urlDecode(raw: String): String {
        return runCatching { decodeUrlComponent(raw) }.getOrDefault(raw)
    }

    private fun decodeLabel(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val decoded = urlDecode(trimmed).take(MAX_LABEL_CHARS)
        return decoded.ifBlank { null }
    }

    @Suppress("DEPRECATION")
    private fun decodeUrlComponent(raw: String): String {
        // String-charset overload is used instead of the Charset overload
        // because the latter only exists on API 33+.
        return URLDecoder.decode(raw, "UTF-8")
    }
}
