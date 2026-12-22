// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.ski

import app.waywake.model.SkiLiftType
import app.waywake.model.SkiResort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [OverpassSkiFetcher.parseOverpassJson] and
 * [OverpassSkiFetcher.buildQuery]. The parser is deliberately free of Android
 * dependencies so the whole orientation / filtering / dedup logic runs in JUnit.
 *
 * Fixture geometry: a lift running due north from (47.0000, 11.0000)
 * "bottom" to (47.0100, 11.0000) "top" (~1112 m apart).
 */
class OverpassSkiParserTest {

    private fun node(id: Long, lat: Double, lon: Double, tags: Map<String, String>? = null): String {
        val tagJson = tags?.let { t ->
            ",\"tags\":{" + t.entries.joinToString(",") { (k, v) -> "\"$k\":\"$v\"" } + "}"
        } ?: ""
        return "{\"type\":\"node\",\"id\":$id,\"lat\":$lat,\"lon\":$lon$tagJson}"
    }

    private fun way(id: Long, nodeIds: List<Long>, tags: Map<String, String>? = null): String {
        val nodes = nodeIds.joinToString(",", prefix = "[", postfix = "]")
        val tagJson = tags?.let { t ->
            ",\"tags\":{" + t.entries.joinToString(",") { (k, v) -> "\"$k\":\"$v\"" } + "}"
        } ?: ""
        return "{\"type\":\"way\",\"id\":$id,\"nodes\":$nodes$tagJson}"
    }

    private fun response(vararg elements: String): String =
        "{\"elements\":[${elements.joinToString(",")}]}"

    private val bottomNode = node(1, 47.0, 11.0)
    private val topNode = node(2, 47.01, 11.0)

    // ------------------------------------------------------------------
    // Direction / orientation
    // ------------------------------------------------------------------

    @Test
    fun standardDirection_firstNodeIsBottom_lastNodeIsTop() {
        val json = response(
            bottomNode,
            topNode,
            way(100, listOf(1, 2), mapOf("aerialway" to "gondola", "name" to "Gondel A"))
        )
        val lifts = OverpassSkiFetcher.parseOverpassJson(json)
        assertEquals(1, lifts.size)
        val lift = lifts.first()
        assertEquals("overpass-100", lift.id)
        assertEquals("Gondel A", lift.name)
        assertEquals(SkiLiftType.GONDOLA, lift.type)
        assertEquals(47.0, lift.bottomLat, 1e-9)
        assertEquals(11.0, lift.bottomLon, 1e-9)
        assertEquals(47.01, lift.topLat, 1e-9)
        assertEquals(11.0, lift.topLon, 1e-9)
    }

    @Test
    fun onewayMinusOne_swapsDirection() {
        val json = response(
            bottomNode,
            topNode,
            way(100, listOf(1, 2), mapOf("aerialway" to "gondola", "oneway" to "-1"))
        )
        val lift = OverpassSkiFetcher.parseOverpassJson(json).single()
        // first node is actually the top station when oneway=-1
        assertEquals(47.01, lift.bottomLat, 1e-9)
        assertEquals(47.0, lift.topLat, 1e-9)
    }

    @Test
    fun eleTags_correctReversedWayDirection() {
        val json = response(
            node(1, 47.0, 11.0, mapOf("ele" to "1800")),
            node(2, 47.01, 11.0, mapOf("ele" to "1000")),
            way(100, listOf(1, 2), mapOf("aerialway" to "gondola"))
        )
        val lift = OverpassSkiFetcher.parseOverpassJson(json).single()
        // bottomEle 1800 > topEle 1000 + 15 -> endpoints must be swapped
        assertEquals(47.01, lift.bottomLat, 1e-9)
        assertEquals(47.0, lift.topLat, 1e-9)
        assertEquals(1000.0, lift.bottomEleMeters!!, 1e-9)
        assertEquals(1800.0, lift.topEleMeters!!, 1e-9)
    }

    @Test
    fun eleDifferenceWithin15mMargin_doesNotSwap() {
        val json = response(
            node(1, 47.0, 11.0, mapOf("ele" to "1010")),
            node(2, 47.01, 11.0, mapOf("ele" to "1000")),
            way(100, listOf(1, 2), mapOf("aerialway" to "gondola"))
        )
        val lift = OverpassSkiFetcher.parseOverpassJson(json).single()
        // 1010 > 1000 + 15 is false -> keep the OSM way direction
        assertEquals(47.0, lift.bottomLat, 1e-9)
        assertEquals(47.01, lift.topLat, 1e-9)
        assertEquals(1010.0, lift.bottomEleMeters!!, 1e-9)
        assertEquals(1000.0, lift.topEleMeters!!, 1e-9)
    }

    @Test
    fun onewayPlusConsistentEle_stayConsistent() {
        // oneway=-1 swaps once; the ele check then swaps back because the
        // raw direction contradicts the elevations.
        val json = response(
            node(1, 47.0, 11.0, mapOf("ele" to "1000")),
            node(2, 47.01, 11.0, mapOf("ele" to "1800")),
            way(100, listOf(1, 2), mapOf("aerialway" to "gondola", "oneway" to "-1"))
        )
        val lift = OverpassSkiFetcher.parseOverpassJson(json).single()
        assertEquals(47.0, lift.bottomLat, 1e-9)
        assertEquals(47.01, lift.topLat, 1e-9)
        assertEquals(1000.0, lift.bottomEleMeters!!, 1e-9)
        assertEquals(1800.0, lift.topEleMeters!!, 1e-9)
    }

    @Test
    fun stationNameHints_correctDirectionWithoutEle() {
        val json = response(
            node(1, 47.01, 11.0), // geographically the TOP endpoint, but listed first
            node(2, 47.0, 11.0),
            node(10, 47.01, 11.0, mapOf("aerialway" to "station", "name" to "Bergstation")),
            node(11, 47.0, 11.0, mapOf("aerialway" to "station", "name" to "Talstation")),
            way(100, listOf(1, 2), mapOf("aerialway" to "gondola"))
        )
        val lift = OverpassSkiFetcher.parseOverpassJson(json).single()
        assertEquals(47.0, lift.bottomLat, 1e-9)
        assertEquals(47.01, lift.topLat, 1e-9)
    }

    @Test
    fun stationEle_isUsedWhenWayNodeEleMissing() {
        val json = response(
            node(1, 47.0, 11.0),
            node(2, 47.01, 11.0),
            node(10, 47.0, 11.0, mapOf("aerialway" to "station", "ele" to "1000")),
            node(11, 47.01, 11.0, mapOf("aerialway" to "station", "ele" to "1800")),
            way(100, listOf(1, 2), mapOf("aerialway" to "cable_car"))
        )
        val lift = OverpassSkiFetcher.parseOverpassJson(json).single()
        assertEquals(SkiLiftType.CABLE_CAR, lift.type)
        assertEquals(1000.0, lift.bottomEleMeters!!, 1e-9)
        assertEquals(1800.0, lift.topEleMeters!!, 1e-9)
        assertEquals(47.0, lift.bottomLat, 1e-9) // no swap: 1000 < 1800 + 15
        assertEquals(47.01, lift.topLat, 1e-9)
    }

    // ------------------------------------------------------------------
    // Type mapping & filtering
    // ------------------------------------------------------------------

    @Test
    fun dragLifts_areFilteredOut() {
        val dragTypes = listOf("t-bar", "platter", "drag_lift", "magic_carpet", "goods")
        var wayId = 100L
        val ways = dragTypes.map { t -> way(wayId++, listOf(1, 2), mapOf("aerialway" to t)) }
        val json = response(bottomNode, topNode, *ways.toTypedArray())
        assertTrue(OverpassSkiFetcher.parseOverpassJson(json).isEmpty())
    }

    @Test
    fun aerialwayTypes_areMappedCorrectly() {
        val cases = listOf(
            "gondola" to SkiLiftType.GONDOLA,
            "cable_car" to SkiLiftType.CABLE_CAR,
            "mixed_lift" to SkiLiftType.MIXED_LIFT,
            "chair_lift" to SkiLiftType.CHAIR_LIFT
        )
        var nodeId = 1L
        var wayId = 100L
        val elements = mutableListOf<String>()
        val expected = mutableMapOf<String, SkiLiftType>()
        cases.forEachIndexed { index, (aerialway, type) ->
            val bLat = 47.0 + 0.02 * index // keep the ways far apart so dedup cannot merge them
            elements += node(nodeId, bLat, 11.0)
            elements += node(nodeId + 1, bLat + 0.01, 11.0)
            val name = "Lift $index"
            elements += way(wayId, listOf(nodeId, nodeId + 1), mapOf("aerialway" to aerialway, "name" to name))
            expected[name] = type
            nodeId += 2
            wayId++
        }
        val lifts = OverpassSkiFetcher.parseOverpassJson(response(*elements.toTypedArray()))
        assertEquals(4, lifts.size)
        for (l in lifts) {
            assertEquals("wrong type for ${l.name}", expected[l.name], l.type)
        }
    }

    @Test
    fun funitel_isMappedToCableCarAndCountsAsEnclosed() {
        val json = response(
            bottomNode,
            topNode,
            way(100, listOf(1, 2), mapOf("aerialway" to "funitel", "name" to "Funitel A"))
        )
        val lift = OverpassSkiFetcher.parseOverpassJson(json).single()
        assertEquals(SkiLiftType.CABLE_CAR, lift.type)
        assertTrue(lift.isEnclosed)
    }

    @Test
    fun funicular_isMappedToCableCarAndCountsAsEnclosed() {
        val json = response(
            bottomNode,
            topNode,
            way(100, listOf(1, 2), mapOf("aerialway" to "funicular", "name" to "Funicular B"))
        )
        val lift = OverpassSkiFetcher.parseOverpassJson(json).single()
        assertEquals(SkiLiftType.CABLE_CAR, lift.type)
        assertTrue(lift.isEnclosed)
    }

    // ------------------------------------------------------------------
    // Robustness
    // ------------------------------------------------------------------

    @Test
    fun emptyPayloads_returnEmptyList() {
        assertTrue(OverpassSkiFetcher.parseOverpassJson("{}").isEmpty())
        assertTrue(OverpassSkiFetcher.parseOverpassJson("{\"elements\":[]}").isEmpty())
    }

    @Test
    fun brokenElements_areSkippedWithoutException() {
        val json = response(
            bottomNode,
            topNode,
            "{\"type\":\"node\",\"id\":3}", // node without coordinates -> skipped
            way(50, emptyList(), mapOf("aerialway" to "gondola")), // empty node list -> skipped
            way(51, listOf(1), mapOf("aerialway" to "gondola")), // single node -> skipped
            way(52, listOf(98, 99), mapOf("aerialway" to "gondola")), // unknown node refs -> skipped
            way(53, listOf(1, 2)), // way without tags -> skipped
            "{\"type\":\"way\",\"id\":54,\"tags\":{\"aerialway\":\"gondola\"}}", // nodes missing -> skipped
            way(100, listOf(1, 2), mapOf("aerialway" to "gondola", "name" to "Gondel A"))
        )
        val lifts = OverpassSkiFetcher.parseOverpassJson(json)
        assertEquals(1, lifts.size)
        assertEquals("overpass-100", lifts.first().id)
    }

    @Test
    fun shortWaysBelow30m_areDiscarded() {
        val json = response(
            node(1, 47.0, 11.0),
            node(2, 47.0001, 11.0), // ~11 m from node 1
            node(3, 47.005, 11.0),
            node(4, 47.015, 11.0),
            way(100, listOf(1, 2), mapOf("aerialway" to "gondola", "name" to "Short")),
            way(200, listOf(3, 4), mapOf("aerialway" to "gondola", "name" to "Long"))
        )
        val lifts = OverpassSkiFetcher.parseOverpassJson(json)
        assertEquals(1, lifts.size)
        assertEquals("overpass-200", lifts.first().id)
        assertEquals("Long", lifts.first().name)
    }

    @Test
    fun duplicateWays_sameNameAndNearbyBottom_areMerged() {
        val json = response(
            node(1, 47.0, 11.0),
            node(2, 47.01, 11.0),
            node(3, 47.0002, 11.0), // ~22 m from node 1 (< 40 m dedup radius)
            node(4, 47.0102, 11.0),
            way(100, listOf(1, 2), mapOf("aerialway" to "gondola", "name" to "Gondel A")),
            way(101, listOf(3, 4), mapOf("aerialway" to "gondola", "name" to "Gondel A"))
        )
        val lifts = OverpassSkiFetcher.parseOverpassJson(json)
        assertEquals(1, lifts.size)
        assertEquals("overpass-100", lifts.first().id)
    }

    @Test
    fun missingWayName_fallsBackToLiftId() {
        val json = response(
            bottomNode,
            topNode,
            way(100, listOf(1, 2), mapOf("aerialway" to "gondola"))
        )
        assertEquals("Lift 100", OverpassSkiFetcher.parseOverpassJson(json).single().name)
    }

    // ------------------------------------------------------------------
    // Query building
    // ------------------------------------------------------------------

    @Test
    fun buildQuery_containsBoundingBoxAndAerialwayFilters() {
        val resort = SkiResort(
            id = "r1",
            name = "Test",
            region = "Tirol",
            country = "AT",
            centerLat = 47.005,
            centerLon = 11.0,
            southLat = 47.0,
            westLon = 11.0,
            northLat = 47.01,
            eastLon = 11.01
        )
        val query = OverpassSkiFetcher.buildQuery(resort)
        assertTrue(query.contains("(47.0,11.0,47.01,11.01)"))
        assertTrue(query.contains("aerialway"))
        assertTrue(query.contains("gondola"))
        assertTrue(query.contains("cable_car"))
        assertTrue(query.contains("chair_lift"))
        assertTrue(query.contains("mixed_lift"))
        assertTrue(query.contains("station"))
        assertTrue(query.contains("[out:json]"))
    }
}
