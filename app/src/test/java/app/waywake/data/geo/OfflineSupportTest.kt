// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.geo

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.cos

/**
 * Pure-JVM unit tests for [OfflineTileMath] (Web-Mercator tile math) and the
 * offline coordinate helpers of [NominatimGeocoder]. No Android dependencies,
 * no network access required.
 */
class OfflineSupportTest {

    // ------------------------------------------------------------------
    // OfflineTileMath.latLonToTile
    // ------------------------------------------------------------------

    @Test
    fun latLonToTile_origin_zoom0_returnsSingleTile() {
        assertEquals(
            OfflineTileMath.TileCoord(0, 0, 0),
            OfflineTileMath.latLonToTile(0.0, 0.0, 0)
        )
    }

    @Test
    fun latLonToTile_origin_zoom1_returnsCenterTile() {
        // At zoom 1 the world is a 2x2 grid; (0,0) lies in the south-east tile.
        assertEquals(
            OfflineTileMath.TileCoord(1, 1, 1),
            OfflineTileMath.latLonToTile(0.0, 0.0, 1)
        )
    }

    @Test
    fun latLonToTile_munich_matchesReferenceSlippyTiles() {
        // Reference values from the OSM "Slippy Map" tile numbering.
        assertEquals(
            OfflineTileMath.TileCoord(11, 1089, 710),
            OfflineTileMath.latLonToTile(48.137, 11.576, 11)
        )
        assertEquals(
            OfflineTileMath.TileCoord(12, 2179, 1421),
            OfflineTileMath.latLonToTile(48.137, 11.576, 12)
        )
        assertEquals(
            OfflineTileMath.TileCoord(13, 4359, 2842),
            OfflineTileMath.latLonToTile(48.137, 11.576, 13)
        )
    }

    @Test
    fun latLonToTile_innsbruck_matchesReferenceSlippyTiles() {
        assertEquals(
            OfflineTileMath.TileCoord(12, 2177, 1436),
            OfflineTileMath.latLonToTile(47.269, 11.404, 12)
        )
        assertEquals(
            OfflineTileMath.TileCoord(13, 4355, 2872),
            OfflineTileMath.latLonToTile(47.269, 11.404, 13)
        )
    }

    @Test
    fun latLonToTile_northPole_clampedToMercatorLimit() {
        val pole = OfflineTileMath.latLonToTile(90.0, 11.576, 12)
        assertEquals(OfflineTileMath.TileCoord(12, 2179, 0), pole)
        // Anything beyond the Mercator limit must behave identically.
        assertEquals(
            OfflineTileMath.latLonToTile(OfflineTileMath.MAX_MERCATOR_LAT, 11.576, 12),
            pole
        )
        assertEquals(pole, OfflineTileMath.latLonToTile(100.0, 11.576, 12))
    }

    @Test
    fun latLonToTile_southPole_clampedToLastTileRow() {
        val pole = OfflineTileMath.latLonToTile(-90.0, 11.576, 12)
        val n = 1 shl 12
        assertEquals(n - 1, pole.y)
        assertEquals(OfflineTileMath.TileCoord(12, 2179, n - 1), pole)
        assertEquals(
            OfflineTileMath.latLonToTile(OfflineTileMath.MIN_MERCATOR_LAT, 11.576, 12),
            pole
        )
        assertEquals(pole, OfflineTileMath.latLonToTile(-100.0, 11.576, 12))
    }

    @Test
    fun latLonToTile_longitude180_clampedToLastColumn() {
        val n = 1 shl 3
        assertEquals(n - 1, OfflineTileMath.latLonToTile(0.0, 180.0, 3).x)
        assertEquals(n - 1, OfflineTileMath.latLonToTile(0.0, 540.0, 3).x)
        assertEquals(0, OfflineTileMath.latLonToTile(0.0, -180.0, 3).x)
        assertEquals(0, OfflineTileMath.latLonToTile(0.0, -540.0, 3).x)
    }

    @Test
    fun latLonToTile_outOfRangeZoom_clamped() {
        assertEquals(
            OfflineTileMath.TileCoord(0, 0, 0),
            OfflineTileMath.latLonToTile(48.0, 11.0, -5)
        )
        val tile = OfflineTileMath.latLonToTile(48.0, 11.0, 99)
        assertEquals(22, tile.zoom)
        val n = 1 shl 22
        assertTrue(tile.x in 0..(n - 1))
        assertTrue(tile.y in 0..(n - 1))
    }

    @Test
    fun latLonToTile_allInputs_stayWithinTileBounds() {
        val coordinates = listOf(
            0.0 to 0.0,
            48.137 to 11.576,
            47.269 to 11.404,
            -33.8688 to 151.2093,
            85.0511 to -180.0,
            -85.0511 to 180.0,
            89.9 to 179.9,
            -89.9 to -179.9,
            90.0 to 540.0,
            -90.0 to -540.0
        )
        for ((lat, lon) in coordinates) {
            for (zoom in 0..22) {
                val tile = OfflineTileMath.latLonToTile(lat, lon, zoom)
                val n = 1 shl zoom
                assertEquals(zoom, tile.zoom)
                assertTrue("x=$tile.x out of range for z=$zoom lat=$lat lon=$lon", tile.x in 0..(n - 1))
                assertTrue("y=$tile.y out of range for z=$zoom lat=$lat lon=$lon", tile.y in 0..(n - 1))
            }
        }
    }

    // ------------------------------------------------------------------
    // OfflineTileMath.tilesForBounds
    // ------------------------------------------------------------------

    @Test
    fun tilesForBounds_smallArea_zoom11to13_highestZoomFirstAndValid() {
        val tiles = OfflineTileMath.tilesForBounds(
            48.127, 11.566, 48.147, 11.586, minZoom = 11, maxZoom = 13, maxTotalTiles = 250
        )
        assertTrue(tiles.isNotEmpty())
        assertTrue(tiles.size <= 250)
        assertEquals(13, tiles.first().zoom)
        assertEquals(11, tiles.last().zoom)
        tiles.zipWithNext().forEach { (a, b) -> assertTrue(a.zoom >= b.zoom) }
        for (tile in tiles) {
            assertTrue(tile.zoom in 11..13)
            val n = 1 shl tile.zoom
            assertTrue(tile.x in 0..(n - 1))
            assertTrue(tile.y in 0..(n - 1))
        }
    }

    @Test
    fun tilesForBounds_smallArea_containsCenterTileAtEveryZoom() {
        val tiles = OfflineTileMath.tilesForBounds(
            48.127, 11.566, 48.147, 11.586, minZoom = 11, maxZoom = 13, maxTotalTiles = 250
        )
        for (zoom in 11..13) {
            val center = OfflineTileMath.latLonToTile(48.137, 11.576, zoom)
            assertTrue("missing center tile at zoom $zoom", tiles.contains(center))
        }
    }

    @Test
    fun tilesForBounds_largeArea_hardCapIsEnforced() {
        val tiles = OfflineTileMath.tilesForBounds(
            46.5, 9.5, 49.0, 17.0, minZoom = 11, maxZoom = 13, maxTotalTiles = 10
        )
        assertEquals(10, tiles.size)
        // Highest zoom first: the cap is hit while still on zoom 13.
        assertTrue(tiles.all { it.zoom == 13 })
    }

    @Test
    fun tilesForBounds_zeroMaxTotalTiles_yieldsAtMostOneTile() {
        val tiles = OfflineTileMath.tilesForBounds(
            46.5, 9.5, 49.0, 17.0, minZoom = 11, maxZoom = 13, maxTotalTiles = 0
        )
        assertEquals(1, tiles.size)
    }

    @Test
    fun tilesForBounds_singlePointBox_returnsOneTilePerZoom() {
        val tiles = OfflineTileMath.tilesForBounds(
            48.0, 11.0, 48.0, 11.0, minZoom = 11, maxZoom = 13, maxTotalTiles = 250
        )
        assertEquals(3, tiles.size)
        assertEquals(listOf(13, 12, 11), tiles.map { it.zoom })
        tiles.forEach { tile ->
            assertEquals(OfflineTileMath.latLonToTile(48.0, 11.0, tile.zoom), tile)
        }
    }

    @Test
    fun tilesForBounds_invertedBbox_matchesNormalizedBbox() {
        val inverted = OfflineTileMath.tilesForBounds(
            48.147, 11.586, 48.127, 11.566, minZoom = 11, maxZoom = 13, maxTotalTiles = 250
        )
        val normalized = OfflineTileMath.tilesForBounds(
            48.127, 11.566, 48.147, 11.586, minZoom = 11, maxZoom = 13, maxTotalTiles = 250
        )
        assertEquals(normalized, inverted)
    }

    @Test
    fun tilesForBounds_minZoomAboveMaxZoom_clampedToMinZoom() {
        val tiles = OfflineTileMath.tilesForBounds(
            48.127, 11.566, 48.147, 11.586, minZoom = 13, maxZoom = 11, maxTotalTiles = 250
        )
        assertTrue(tiles.isNotEmpty())
        assertTrue(tiles.all { it.zoom == 13 })
    }

    // ------------------------------------------------------------------
    // OfflineTileMath.boundsForRadius
    // ------------------------------------------------------------------

    @Test
    fun boundsForRadius_oneKm_southLessThanNorthWestLessThanEast() {
        val bounds = OfflineTileMath.boundsForRadius(47.0, 11.0, 1000.0)
        assertTrue(bounds[0] < bounds[2]) // south < north
        assertTrue(bounds[1] < bounds[3]) // west < east
        // Center stays symmetric around the requested point.
        assertEquals(47.0, (bounds[0] + bounds[2]) / 2.0, 1e-9)
        assertEquals(11.0, (bounds[1] + bounds[3]) / 2.0, 1e-9)
    }

    @Test
    fun boundsForRadius_oneKm_latitudeSpanIsPlausible() {
        val bounds = OfflineTileMath.boundsForRadius(47.0, 11.0, 1000.0)
        val metersPerDegreeLat = 111_320.0
        // Full north-south span should be the diameter (~2 km).
        assertEquals(2000.0, (bounds[2] - bounds[0]) * metersPerDegreeLat, 1.0)
        // Half span (center to edge) should be the radius (~1 km).
        assertEquals(1000.0, (bounds[2] - 47.0) * metersPerDegreeLat, 1.0)
        assertEquals(1000.0, (47.0 - bounds[0]) * metersPerDegreeLat, 1.0)
    }

    @Test
    fun boundsForRadius_oneKm_longitudeSpanIsPlausibleAtLatitude47() {
        val bounds = OfflineTileMath.boundsForRadius(47.0, 11.0, 1000.0)
        val metersPerDegreeLat = 111_320.0
        val cosLat = cos(Math.toRadians(47.0))
        // Longitude degrees shrink with cos(latitude): span in meters ~2 km.
        assertEquals(2000.0, (bounds[3] - bounds[1]) * metersPerDegreeLat * cosLat, 1.0)
        // ...and therefore the raw degree span is larger than the latitude span.
        assertTrue((bounds[3] - bounds[1]) > (bounds[2] - bounds[0]))
    }

    @Test
    fun boundsForRadius_zeroRadius_returnsDegenerateBox() {
        assertArrayEquals(
            doubleArrayOf(47.0, 11.0, 47.0, 11.0),
            OfflineTileMath.boundsForRadius(47.0, 11.0, 0.0),
            0.0
        )
    }

    @Test
    fun boundsForRadius_nearPole_clampedToValidRanges() {
        val bounds = OfflineTileMath.boundsForRadius(89.9, 170.0, 200_000.0)
        assertEquals(90.0, bounds[2], 0.0)   // north clamped
        assertEquals(180.0, bounds[3], 0.0)  // east clamped
        assertTrue(bounds[0] >= -90.0 && bounds[0] <= 90.0)
        assertTrue(bounds[1] >= -180.0 && bounds[1] <= 180.0)
        assertTrue(bounds[0] < bounds[2])
        assertTrue(bounds[1] < bounds[3])
    }

    // ------------------------------------------------------------------
    // NominatimGeocoder.parseCoordinatesQuery
    // ------------------------------------------------------------------

    @Test
    fun parseCoordinatesQuery_dotDecimalWithCommaSeparator_parses() {
        val result = NominatimGeocoder.parseCoordinatesQuery("47.1234, 11.5678")
        assertNotNull(result)
        assertEquals(47.1234, result!!.latitude, 1e-9)
        assertEquals(11.5678, result.longitude, 1e-9)
        assertEquals("47.1234, 11.5678", result.displayName)
        assertEquals(result.displayName, result.shortName)
        assertEquals(
            NominatimGeocoder.formatOfflineCoordLabel(47.1234, 11.5678),
            result.displayName
        )
    }

    @Test
    fun parseCoordinatesQuery_whitespaceSeparator_parses() {
        val result = NominatimGeocoder.parseCoordinatesQuery("47.1234 11.5678")
        assertNotNull(result)
        assertEquals(47.1234, result!!.latitude, 1e-9)
        assertEquals(11.5678, result.longitude, 1e-9)
    }

    @Test
    fun parseCoordinatesQuery_commaDecimalWithSemicolonSeparator_parses() {
        val result = NominatimGeocoder.parseCoordinatesQuery("47,1234; 11,5678")
        assertNotNull(result)
        assertEquals(47.1234, result!!.latitude, 1e-9)
        assertEquals(11.5678, result.longitude, 1e-9)
        assertEquals("47.1234, 11.5678", result.displayName)
    }

    @Test
    fun parseCoordinatesQuery_geoUri_parses() {
        val result = NominatimGeocoder.parseCoordinatesQuery("geo:47.1234,11.5678")
        assertNotNull(result)
        assertEquals(47.1234, result!!.latitude, 1e-9)
        assertEquals(11.5678, result.longitude, 1e-9)
        assertEquals("47.1234, 11.5678", result.displayName)
    }

    @Test
    fun parseCoordinatesQuery_geoUriWithSuffixes_parses() {
        val withQuery = NominatimGeocoder.parseCoordinatesQuery("geo:47.1234,11.5678?q=Marienplatz")
        assertNotNull(withQuery)
        assertEquals(47.1234, withQuery!!.latitude, 1e-9)
        assertEquals(11.5678, withQuery.longitude, 1e-9)

        val withLabel = NominatimGeocoder.parseCoordinatesQuery("geo:47.1234,11.5678(Marienplatz)")
        assertNotNull(withLabel)
        assertEquals(47.1234, withLabel!!.latitude, 1e-9)
        assertEquals(11.5678, withLabel.longitude, 1e-9)
    }

    @Test
    fun parseCoordinatesQuery_negativeCoordinates_parses() {
        val result = NominatimGeocoder.parseCoordinatesQuery("-33.8688, 151.2093")
        assertNotNull(result)
        assertEquals(-33.8688, result!!.latitude, 1e-9)
        assertEquals(151.2093, result.longitude, 1e-9)
        assertEquals("-33.8688, 151.2093", result.displayName)
    }

    @Test
    fun parseCoordinatesQuery_boundaryValues_accepted() {
        val northEast = NominatimGeocoder.parseCoordinatesQuery("90.0, 180.0")
        assertNotNull(northEast)
        assertEquals(90.0, northEast!!.latitude, 1e-9)
        assertEquals(180.0, northEast.longitude, 1e-9)

        val southWest = NominatimGeocoder.parseCoordinatesQuery("-90.0, -180.0")
        assertNotNull(southWest)
        assertEquals(-90.0, southWest!!.latitude, 1e-9)
        assertEquals(-180.0, southWest.longitude, 1e-9)
    }

    @Test
    fun parseCoordinatesQuery_latitudeOutOfRange_returnsNull() {
        assertNull(NominatimGeocoder.parseCoordinatesQuery("99.0, 11.0"))
        assertNull(NominatimGeocoder.parseCoordinatesQuery("-91.0, 11.0"))
    }

    @Test
    fun parseCoordinatesQuery_longitudeOutOfRange_returnsNull() {
        assertNull(NominatimGeocoder.parseCoordinatesQuery("47.0, 200.0"))
        assertNull(NominatimGeocoder.parseCoordinatesQuery("47.0, -181.0"))
    }

    @Test
    fun parseCoordinatesQuery_plainText_returnsNull() {
        assertNull(NominatimGeocoder.parseCoordinatesQuery("Hauptbahnhof"))
        assertNull(NominatimGeocoder.parseCoordinatesQuery("Marienplatz München"))
    }

    @Test
    fun parseCoordinatesQuery_emptyOrIncomplete_returnsNull() {
        assertNull(NominatimGeocoder.parseCoordinatesQuery(""))
        assertNull(NominatimGeocoder.parseCoordinatesQuery("   "))
        assertNull(NominatimGeocoder.parseCoordinatesQuery("47.1234"))
        assertNull(NominatimGeocoder.parseCoordinatesQuery("geo:"))
    }

    // ------------------------------------------------------------------
    // NominatimGeocoder.formatOfflineCoordLabel
    // ------------------------------------------------------------------

    @Test
    fun formatOfflineCoordLabel_exactFormat() {
        assertEquals(
            "47.1234, 11.5678",
            NominatimGeocoder.formatOfflineCoordLabel(47.1234, 11.5678)
        )
    }

    @Test
    fun formatOfflineCoordLabel_roundsToFourDecimals() {
        assertEquals(
            "48.1372, 11.5761",
            NominatimGeocoder.formatOfflineCoordLabel(48.137167, 11.576132)
        )
    }

    @Test
    fun formatOfflineCoordLabel_independentOfDefaultLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY) // would use ',' as decimal separator
            assertEquals(
                "47.1234, 11.5678",
                NominatimGeocoder.formatOfflineCoordLabel(47.1234, 11.5678)
            )
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun formatOfflineCoordLabel_negativeAndZero() {
        assertEquals(
            "-33.8688, 151.2093",
            NominatimGeocoder.formatOfflineCoordLabel(-33.8688, 151.2093)
        )
        assertEquals(
            "0.0000, 0.0000",
            NominatimGeocoder.formatOfflineCoordLabel(0.0, 0.0)
        )
    }
}
