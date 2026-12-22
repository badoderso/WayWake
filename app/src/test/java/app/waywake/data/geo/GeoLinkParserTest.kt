// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [GeoLinkParser]. Covers geo: URIs, Google Maps
 * URLs, OpenStreetMap URLs, plain coordinate pairs, search queries and
 * rejection of invalid input. No Android dependencies required.
 */
class GeoLinkParserTest {

    @Test
    fun parse_geoUriWithQueryLabel_extractsCoordsAndLabel() {
        val result = GeoLinkParser.parse("geo:48.137154,11.576124?q=Hauptbahnhof")
        assertNotNull(result)
        assertEquals(48.137154, result!!.latitude!!, 0.000001)
        assertEquals(11.576124, result.longitude!!, 0.000001)
        assertEquals("Hauptbahnhof", result.label)
        assertNull(result.searchQuery)
    }

    @Test
    fun parse_geoUriWithParenthesesLabel_extractsCoordsAndLabel() {
        val result = GeoLinkParser.parse("geo:48.137,11.576(Marienplatz)")
        assertNotNull(result)
        assertEquals(48.137, result!!.latitude!!, 0.000001)
        assertEquals(11.576, result.longitude!!, 0.000001)
        assertEquals("Marienplatz", result.label)
        assertNull(result.searchQuery)
    }

    @Test
    fun parse_googleMapsAtUrl_extractsCoords() {
        val result = GeoLinkParser.parse("https://www.google.com/maps/@48.13715,11.57612,16z")
        assertNotNull(result)
        assertEquals(48.13715, result!!.latitude!!, 0.000001)
        assertEquals(11.57612, result.longitude!!, 0.000001)
        assertNull(result.label)
        assertNull(result.searchQuery)
    }

    @Test
    fun parse_googleMapsSearchQueryParam_extractsCoords() {
        // Standard Google Maps search/share URL with query= parameter
        val result = GeoLinkParser.parse("https://www.google.com/maps/search/?api=1&query=48.13715,11.57612")
        assertNotNull("Google Maps query= URL must yield coordinates", result)
        assertEquals(48.13715, result!!.latitude!!, 0.000001)
        assertEquals(11.57612, result.longitude!!, 0.000001)
    }

    @Test
    fun parse_googleMapsSearchQParam_extractsCoords() {
        val result = GeoLinkParser.parse("https://www.google.com/maps/search/?api=1&q=48.13715,11.57612")
        assertNotNull(result)
        assertEquals(48.13715, result!!.latitude!!, 0.000001)
        assertEquals(11.57612, result.longitude!!, 0.000001)
        // A coordinate q= value is not a label
        assertNull(result!!.label)
        assertNull(result.searchQuery)
    }

    @Test
    fun parse_openStreetMapUrl_extractsCoords() {
        val result = GeoLinkParser.parse("https://www.openstreetmap.org/#map=16/48.13715/11.57612")
        assertNotNull(result)
        assertEquals(48.13715, result!!.latitude!!, 0.000001)
        assertEquals(11.57612, result.longitude!!, 0.000001)
        assertNull(result.label)
        assertNull(result.searchQuery)
    }

    @Test
    fun parse_plainCoordinatePair_extractsCoords() {
        val result = GeoLinkParser.parse("48.13715, 11.57612")
        assertNotNull(result)
        assertEquals(48.13715, result!!.latitude!!, 0.000001)
        assertEquals(11.57612, result.longitude!!, 0.000001)
        assertNull(result.label)
        assertNull(result.searchQuery)
    }

    @Test
    fun parse_plainTextWithoutCoords_becomesSearchQuery() {
        val result = GeoLinkParser.parse("München Hauptbahnhof")
        assertNotNull(result)
        assertNull(result!!.latitude)
        assertNull(result.longitude)
        assertNull(result.label)
        assertEquals("München Hauptbahnhof", result.searchQuery)
    }

    @Test
    fun parse_rejectsNullBlankAndEmptyInput() {
        assertNull(GeoLinkParser.parse(null))
        assertNull(GeoLinkParser.parse(""))
        assertNull(GeoLinkParser.parse("   "))
    }

    @Test
    fun parse_rejectsZeroZeroCoordinates() {
        assertNull(GeoLinkParser.parse("geo:0.0,0.0"))
        assertNull(GeoLinkParser.parse("geo:0.0,0.0?q=Null Island"))
        assertNull(GeoLinkParser.parse("https://www.google.com/maps/@0.0,0.0,16z"))
        assertNull(GeoLinkParser.parse("https://www.openstreetmap.org/#map=16/0.0/0.0"))
        // Plain "0.0, 0.0" is non-URL text and therefore degrades to a search
        // query instead of returning null - but it must never yield coordinates.
        val plain = GeoLinkParser.parse("0.0, 0.0")
        assertTrue(plain == null || (plain.latitude == null && plain.longitude == null))
    }

    @Test
    fun parse_rejectsOutOfRangeCoordinates() {
        assertNull(GeoLinkParser.parse("geo:99.0,11.0"))
        assertNull(GeoLinkParser.parse("geo:48.137,999.0"))
        assertNull(GeoLinkParser.parse("geo:-91.0,11.0"))
        assertNull(GeoLinkParser.parse("https://www.google.com/maps/@99.0,11.0,16z"))
        assertNull(GeoLinkParser.parse("https://www.openstreetmap.org/#map=16/99.0/11.0"))
        // Same degradation rule as for 0.0/0.0: plain text never yields invalid coords.
        val plain = GeoLinkParser.parse("99.0, 11.0")
        assertTrue(plain == null || (plain.latitude == null && plain.longitude == null))
    }
}
