// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.ski

import app.waywake.model.SkiLift
import app.waywake.model.SkiLiftType
import app.waywake.model.SkiResort
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

/**
 * Pure-JVM unit tests for [GlobalSkiCloudSync] (OpenSkiMap cloud sync:
 * line-by-line GeoJSON streaming parser, compact index JSON encode/decode,
 * ISO-2 country names). No Android dependencies and no network access.
 *
 * Contract reference (in-repo): `scripts/build_global_ski_index.py` builds
 * `app/src/main/assets/global_ski_resorts.json.gz` from the public
 * OpenSkiMap `ski_areas.geojson`. These tests mirror its semantics and the
 * real file's line format: one minified feature per line (geometry first,
 * `"type":"Feature"` last), lines containing only `,` as separators, plus
 * header/footer lines that must be ignored.
 *
 * Lift-count contract: the compact index stores only per-type lift COUNTS
 * ("g" = enclosed cabins: gondola / cable_car / mixed_lift / funitel /
 * funicular, "ch" = chair lifts). The parsers expose them as
 * [SkiResort.expectedEnclosedLifts] (`== g`) and [SkiResort.expectedChairLifts]
 * (`== ch`); [SkiResort.lifts] stays empty for cloud resorts. These tests
 * assert exactly that contract.
 *
 * Country contract: [SkiResort.country] carries the German display name
 * (consistent with `SkiResortCatalog` and the country filter chips in the UI).
 */
class GlobalSkiCloudSyncTest {

    // ------------------------------------------------------------------
    // Test helpers / fixtures
    // ------------------------------------------------------------------

    /** OSM aerialway types that count as enclosed cabins (wind & cold protection). */
    private val ENCLOSED_OSM_TYPES = setOf("funitel", "funicular", "gondola", "cable_car", "mixed_lift")

    /** Expected number of enclosed lifts for a raw OpenSkiMap `byType` map. */
    private fun expectedEnclosedLifts(byType: Map<String, Int>): Int =
        byType.filterKeys { it in ENCLOSED_OSM_TYPES }.values.sum()

    /** Expected number of chair lifts for a raw OpenSkiMap `byType` map. */
    private fun expectedChairLifts(byType: Map<String, Int>): Int = byType["chair_lift"] ?: 0

    private fun pointGeometry(lon: Double, lat: Double): String =
        "{\"coordinates\":[$lon,$lat],\"type\":\"Point\"}"

    /** Square polygon spanning lat 47.00..47.01 / lon 11.00..11.01 (GeoJSON order: [lon,lat]). */
    private val squarePolygon =
        "{\"coordinates\":[[[11.0,47.0],[11.01,47.0],[11.01,47.01],[11.0,47.01],[11.0,47.0]]],\"type\":\"Polygon\"}"

    /** Two disjoint squares: around (47.00..47.01, 11.00..11.01) and (47.50..47.51, 11.50..11.51). */
    private val twoSquareMultiPolygon =
        "{\"coordinates\":[" +
            "[[[11.0,47.0],[11.01,47.0],[11.01,47.01],[11.0,47.01],[11.0,47.0]]]," +
            "[[[11.5,47.5],[11.51,47.5],[11.51,47.51],[11.5,47.51],[11.5,47.5]]]" +
            "],\"type\":\"MultiPolygon\"}"

    /** Large viewport hint: center (lon 11.0, lat 47.0), 20 km x 20 km. */
    private val largeViewportHint =
        "{\"center\":[11.0,47.0],\"rotatedWidthMeters\":20000,\"rotatedHeightMeters\":20000}"

    /**
     * Builds one minified feature line in the real OpenSkiMap shape:
     * `{"geometry":...,"properties":{...},"type":"Feature"}`.
     */
    private fun featureLine(
        id: String,
        name: String?,
        status: String?,
        activities: List<String>?,
        byType: Map<String, Int>,
        geometryJson: String,
        iso2: String? = "AT",
        region: String? = "Tirol",
        countryEn: String? = "Austria",
        viewportHintJson: String? = null,
        countsAsObjects: Boolean = true
    ): String {
        val lifts = byType.entries.joinToString(",") { (type, count) ->
            if (countsAsObjects) "\"$type\":{\"count\":$count}" else "\"$type\":$count"
        }
        val places = if (iso2 == null) "" else {
            val countryJson = countryEn?.let { "\"$it\"" } ?: "null"
            val regionJson = region?.let { "\"$it\"" } ?: "null"
            ",\"places\":[{\"iso3166_1Alpha2\":\"$iso2\",\"localized\":{\"en\":{" +
                "\"country\":$countryJson,\"locality\":null,\"region\":$regionJson}}}]"
        }
        val hint = viewportHintJson?.let { ",\"viewportHint\":$it" } ?: ""
        val nameJson = name?.let { "\"$it\"" } ?: "null"
        val statusJson = status?.let { "\"$it\"" } ?: "null"
        val activitiesJson = activities?.joinToString(",", "[", "]") { "\"$it\"" } ?: "null"
        return buildString {
            append("{\"geometry\":").append(geometryJson)
            append(",\"properties\":{\"activities\":").append(activitiesJson)
            append(",\"id\":\"").append(id).append('"')
            append(",\"name\":").append(nameJson)
            append(places)
            append(",\"statistics\":{\"lifts\":{\"byType\":{").append(lifts).append("}}}")
            append(",\"status\":").append(statusJson)
            append(",\"type\":\"skiArea\"")
            append(hint)
            append("},\"type\":\"Feature\"}")
        }
    }

    /** A fully valid, include-worthy feature (operating, downhill, named, one gondola). */
    private fun validFeature(
        id: String,
        name: String = "Test Area $id",
        geometryJson: String = pointGeometry(11.0, 47.0),
        byType: Map<String, Int> = mapOf("gondola" to 1),
        viewportHintJson: String? = null
    ): String = featureLine(
        id = id, name = name, status = "operating", activities = listOf("downhill"),
        byType = byType, geometryJson = geometryJson, viewportHintJson = viewportHintJson
    )

    /**
     * Wraps feature lines in the real line-by-line stream format:
     * header line, one feature per line, `,`-only separator lines, footer `]}`.
     */
    private fun stream(vararg featureLines: String, trailingCommaLine: Boolean = false): BufferedReader {
        val sb = StringBuilder("{\"type\": \"FeatureCollection\", \"features\":[\n")
        featureLines.forEachIndexed { index, line ->
            sb.append(line).append('\n')
            if (index < featureLines.lastIndex || trailingCommaLine) sb.append(",\n")
        }
        sb.append("]}\n")
        return BufferedReader(StringReader(sb.toString()))
    }

    private fun parseStream(reader: BufferedReader): List<SkiResort> =
        parseOpenSkiMapGeoJsonStream(reader)

    private fun testResort(
        id: String,
        name: String,
        lifts: List<SkiLift>,
        expectedEnclosedLifts: Int = lifts.count { it.isEnclosed },
        expectedChairLifts: Int = lifts.count { it.type == SkiLiftType.CHAIR_LIFT }
    ): SkiResort = SkiResort(
        id = id, name = name, region = "Tirol", country = "Österreich",
        centerLat = 47.05, centerLon = 11.05,
        southLat = 47.0, westLon = 11.0, northLat = 47.1, eastLon = 11.1,
        lifts = lifts,
        expectedEnclosedLifts = expectedEnclosedLifts,
        expectedChairLifts = expectedChairLifts
    )

    private fun lift(id: String, type: SkiLiftType): SkiLift =
        SkiLift(id, "Lift $id", type, 47.0, 11.0, 47.01, 11.0)

    // ------------------------------------------------------------------
    // countryNameFromIso
    // ------------------------------------------------------------------

    @Test
    fun countryNameFromIso_knownIso2Codes_returnGermanNames() {
        assertEquals("Österreich", countryNameFromIso("AT"))
        assertEquals("Schweiz", countryNameFromIso("CH"))
        assertEquals("USA", countryNameFromIso("US"))
        assertEquals("Japan", countryNameFromIso("JP"))
        assertEquals("Deutschland", countryNameFromIso("DE"))
        assertEquals("Italien", countryNameFromIso("IT"))
        assertEquals("Frankreich", countryNameFromIso("FR"))
    }

    @Test
    fun countryNameFromIso_unknownCodeWithFallback_returnsFallback() {
        assertEquals("Atlantis", countryNameFromIso("XX", "Atlantis"))
    }

    @Test
    fun countryNameFromIso_nullCodeWithFallback_returnsFallback() {
        assertEquals("Weltweit", countryNameFromIso(null, "Weltweit"))
    }

    @Test
    fun countryNameFromIso_nullCodeAndNullFallback_returnsNonBlankName() {
        assertTrue(countryNameFromIso(null).isNotBlank())
        assertTrue(countryNameFromIso("XX").isNotBlank())
    }

    // ------------------------------------------------------------------
    // GeoJSON streaming: bounding boxes
    // ------------------------------------------------------------------

    @Test
    fun parseGeoJsonStream_polygonGeometry_bboxContainsPolygonWithSmallPadding() {
        val resorts = parseStream(stream(validFeature(id = "poly1", geometryJson = squarePolygon)))
        assertEquals(1, resorts.size)
        val r = resorts.first()
        assertTrue("southLat must be <= min polygon lat", r.southLat <= 47.0)
        assertTrue("northLat must be >= max polygon lat", r.northLat >= 47.01)
        assertTrue("westLon must be <= min polygon lon", r.westLon <= 11.0)
        assertTrue("eastLon must be >= max polygon lon", r.eastLon >= 11.01)
        val latSpan = r.northLat - r.southLat
        assertTrue("polygon bbox must stay tight, got lat span $latSpan", latSpan <= 0.035)
        assertEquals((r.southLat + r.northLat) / 2.0, r.centerLat, 1e-3)
        assertEquals((r.westLon + r.eastLon) / 2.0, r.centerLon, 1e-3)
    }

    @Test
    fun parseGeoJsonStream_multiPolygonGeometry_bboxSpansAllPolygonParts() {
        val resorts = parseStream(stream(validFeature(id = "multi1", geometryJson = twoSquareMultiPolygon)))
        val r = resorts.single()
        assertTrue(r.southLat <= 47.0)
        assertTrue(r.northLat >= 47.51)
        assertTrue(r.westLon <= 11.0)
        assertTrue(r.eastLon >= 11.51)
        val latSpan = r.northLat - r.southLat
        assertTrue("bbox must span both parts but stay tight, got lat span $latSpan", latSpan <= 0.6)
    }

    @Test
    fun parseGeoJsonStream_viewportHint_usedWhenGeometryIsOnlyAPoint() {
        val resorts = parseStream(stream(validFeature(
            id = "hint1", geometryJson = pointGeometry(11.0, 47.0), viewportHintJson = largeViewportHint
        )))
        val r = resorts.single()
        // Hint scale (~0.23 deg lat span) must win over the small point padding (~0.08 deg).
        val latSpan = r.northLat - r.southLat
        assertTrue("viewportHint bbox expected, got lat span $latSpan", latSpan > 0.15)
        assertTrue(r.southLat <= 47.0 && r.northLat >= 47.0)
        assertTrue(r.westLon <= 11.0 && r.eastLon >= 11.0)
        assertEquals(47.0, r.centerLat, 0.01)
        assertEquals(11.0, r.centerLon, 0.01)
    }

    @Test
    fun parseGeoJsonStream_pointGeometryWithoutHint_usesPointPadding() {
        val resorts = parseStream(stream(validFeature(id = "point1", geometryJson = pointGeometry(11.0, 47.0))))
        val r = resorts.single()
        val latSpan = r.northLat - r.southLat
        assertTrue("point bbox lat span expected around 0.08 deg, got $latSpan", latSpan in 0.05..0.12)
        assertTrue(r.southLat <= 47.0 && r.northLat >= 47.0)
        assertTrue(r.westLon <= 11.0 && r.eastLon >= 11.0)
        assertEquals(47.0, r.centerLat, 0.01)
        assertEquals(11.0, r.centerLon, 0.01)
    }

    @Test
    fun parseGeoJsonStream_polygonTakesPriorityOverViewportHint() {
        val resorts = parseStream(stream(validFeature(
            id = "prio1", geometryJson = squarePolygon, viewportHintJson = largeViewportHint
        )))
        val r = resorts.single()
        val latSpan = r.northLat - r.southLat
        assertTrue("polygon bbox (~0.02 deg) must win over hint bbox (~0.23 deg), got $latSpan", latSpan < 0.1)
        assertTrue(r.southLat <= 47.0 && r.northLat >= 47.01)
    }

    // ------------------------------------------------------------------
    // GeoJSON streaming: filtering
    // ------------------------------------------------------------------

    @Test
    fun parseGeoJsonStream_nonOperatingStatus_isExcluded() {
        val resorts = parseStream(stream(
            featureLine(id = "s1", name = "Proposed", status = "proposed", activities = listOf("downhill"),
                byType = mapOf("gondola" to 1), geometryJson = pointGeometry(11.0, 47.0)),
            featureLine(id = "s2", name = "Abandoned", status = "abandoned", activities = listOf("downhill"),
                byType = mapOf("gondola" to 1), geometryJson = pointGeometry(11.0, 47.0)),
            featureLine(id = "s3", name = "NoStatus", status = null, activities = listOf("downhill"),
                byType = mapOf("gondola" to 1), geometryJson = pointGeometry(11.0, 47.0)),
            validFeature(id = "s4", name = "Operating")
        ))
        assertEquals(1, resorts.size)
        assertEquals("Operating", resorts.first().name)
    }

    @Test
    fun parseGeoJsonStream_missingDownhillActivity_isExcluded() {
        val resorts = parseStream(stream(
            featureLine(id = "a1", name = "Nordic", status = "operating", activities = listOf("nordic"),
                byType = mapOf("gondola" to 1), geometryJson = pointGeometry(11.0, 47.0)),
            featureLine(id = "a2", name = "NoActivities", status = "operating", activities = null,
                byType = mapOf("gondola" to 1), geometryJson = pointGeometry(11.0, 47.0)),
            validFeature(id = "a3", name = "Downhill")
        ))
        assertEquals(1, resorts.size)
        assertEquals("Downhill", resorts.first().name)
    }

    @Test
    fun parseGeoJsonStream_blankOrMissingName_isExcluded() {
        val resorts = parseStream(stream(
            featureLine(id = "n1", name = "", status = "operating", activities = listOf("downhill"),
                byType = mapOf("gondola" to 1), geometryJson = pointGeometry(11.0, 47.0)),
            featureLine(id = "n2", name = "   ", status = "operating", activities = listOf("downhill"),
                byType = mapOf("gondola" to 1), geometryJson = pointGeometry(11.0, 47.0)),
            featureLine(id = "n3", name = null, status = "operating", activities = listOf("downhill"),
                byType = mapOf("gondola" to 1), geometryJson = pointGeometry(11.0, 47.0)),
            validFeature(id = "n4", name = "Named")
        ))
        assertEquals(1, resorts.size)
        assertEquals("Named", resorts.first().name)
    }

    @Test
    fun parseGeoJsonStream_onlyDragLifts_isExcluded() {
        val dragOnly = mapOf("drag_lift" to 2, "t-bar" to 1, "platter" to 1, "magic_carpet" to 3)
        assertEquals(0, expectedEnclosedLifts(dragOnly))
        assertEquals(0, expectedChairLifts(dragOnly))
        val resorts = parseStream(stream(
            featureLine(id = "d1", name = "Drag Only", status = "operating", activities = listOf("downhill"),
                byType = dragOnly, geometryJson = pointGeometry(11.0, 47.0)),
            validFeature(id = "d2", name = "With Gondola")
        ))
        assertEquals(1, resorts.size)
        assertEquals("With Gondola", resorts.first().name)
    }

    // ------------------------------------------------------------------
    // GeoJSON streaming: lift type counting
    // ------------------------------------------------------------------

    @Test
    fun parseGeoJsonStream_enclosedLiftTypes_countAsEnclosedLifts() {
        val cases = linkedMapOf(
            "funitel" to 2,
            "funicular" to 1,
            "gondola" to 3,
            "cable_car" to 1,
            "mixed_lift" to 2
        )
        val lines = cases.map { (type, count) ->
            featureLine(
                id = "e-$type", name = "Area $type", status = "operating",
                activities = listOf("downhill"), byType = mapOf(type to count),
                geometryJson = pointGeometry(11.0, 47.0)
            )
        }
        val resorts = parseStream(stream(*lines.toTypedArray()))
        assertEquals(cases.size, resorts.size)
        for (r in resorts) {
            val type = r.name.removePrefix("Area ")
            val expected = cases.getValue(type)
            assertEquals("enclosed count for $type", expected, r.expectedEnclosedLifts)
            assertEquals("chair count for $type", 0, r.expectedChairLifts)
        }
    }

    @Test
    fun parseGeoJsonStream_allEnclosedTypesCombined_sumUpCorrectly() {
        val byType = mapOf(
            "funitel" to 1, "funicular" to 2, "gondola" to 3, "cable_car" to 4,
            "mixed_lift" to 5, "chair_lift" to 6, "drag_lift" to 7
        )
        val resorts = parseStream(stream(featureLine(
            id = "combo", name = "Combo", status = "operating", activities = listOf("downhill"),
            byType = byType, geometryJson = pointGeometry(11.0, 47.0)
        )))
        val r = resorts.single()
        assertEquals(expectedEnclosedLifts(byType), r.expectedEnclosedLifts)
        assertEquals(expectedChairLifts(byType), r.expectedChairLifts)
    }

    @Test
    fun parseGeoJsonStream_chairLiftOnly_countsAsChairLiftsAndStaysIncluded() {
        val byType = mapOf("chair_lift" to 4)
        val resorts = parseStream(stream(featureLine(
            id = "chair1", name = "Chair Area", status = "operating", activities = listOf("downhill"),
            byType = byType, geometryJson = pointGeometry(11.0, 47.0)
        )))
        val r = resorts.single()
        assertEquals(0, r.expectedEnclosedLifts)
        assertEquals(expectedChairLifts(byType), r.expectedChairLifts)
    }

    @Test
    fun parseGeoJsonStream_liftCountsAsPlainIntsAndObjects_areBothAccepted() {
        val resorts = parseStream(stream(
            featureLine(id = "f1", name = "ObjCounts", status = "operating", activities = listOf("downhill"),
                byType = mapOf("gondola" to 2, "chair_lift" to 3), geometryJson = pointGeometry(11.0, 47.0),
                countsAsObjects = true),
            featureLine(id = "f2", name = "IntCounts", status = "operating", activities = listOf("downhill"),
                byType = mapOf("gondola" to 2, "chair_lift" to 3), geometryJson = pointGeometry(11.0, 47.0),
                countsAsObjects = false)
        ))
        assertEquals(2, resorts.size)
        for (r in resorts) {
            assertEquals("enclosed count for ${r.name}", 2, r.expectedEnclosedLifts)
            assertEquals("chair count for ${r.name}", 3, r.expectedChairLifts)
        }
    }

    // ------------------------------------------------------------------
    // GeoJSON streaming: robustness & metadata
    // ------------------------------------------------------------------

    @Test
    fun parseGeoJsonStream_duplicateIds_keepsFirstOccurrence() {
        val resorts = parseStream(stream(
            validFeature(id = "dup1", name = "First"),
            validFeature(id = "dup1", name = "Second")
        ))
        assertEquals(1, resorts.size)
        assertEquals("First", resorts.first().name)
    }

    @Test
    fun parseGeoJsonStream_brokenLines_areSkippedWithoutException() {
        val good1 = validFeature(id = "b1", name = "Good One")
        val good2 = validFeature(id = "b2", name = "Good Two")
        val raw = buildString {
            append("{\"type\": \"FeatureCollection\", \"features\":[\n")
            append(good1).append("\n,\n")
            append("{\"geometry\":BROKEN,\"properties\":\n") // invalid JSON line
            append(",\n")
            append("this is not json at all\n")             // garbage line
            append(",\n")
            append(good2).append(",\n")                     // trailing comma at line end
            append("]}\n")
        }
        val resorts = parseStream(BufferedReader(StringReader(raw)))
        assertEquals(2, resorts.size)
        assertTrue(resorts.any { it.name == "Good One" })
        assertTrue(resorts.any { it.name == "Good Two" })
    }

    @Test
    fun parseGeoJsonStream_trailingCommaLineBeforeFooter_isTolerated() {
        val resorts = parseStream(stream(
            validFeature(id = "t1", name = "T1"),
            validFeature(id = "t2", name = "T2"),
            trailingCommaLine = true
        ))
        assertEquals(2, resorts.size)
    }

    @Test
    fun parseGeoJsonStream_regionAndCountry_areTakenFromPlaces() {
        val resorts = parseStream(stream(
            featureLine(id = "c1", name = "Tirol Area", status = "operating", activities = listOf("downhill"),
                byType = mapOf("gondola" to 1), geometryJson = pointGeometry(11.0, 47.0),
                iso2 = "AT", region = "Tirol", countryEn = "Austria"),
            featureLine(id = "c2", name = "Unknown Area", status = "operating", activities = listOf("downhill"),
                byType = mapOf("gondola" to 1), geometryJson = pointGeometry(11.0, 47.0),
                iso2 = "XX", region = null, countryEn = "Atlantis")
        ))
        assertEquals(2, resorts.size)
        val tirol = resorts.first { it.name == "Tirol Area" }
        assertEquals("Tirol", tirol.region)
        assertEquals("Österreich", tirol.country)
        val unknown = resorts.first { it.name == "Unknown Area" }
        assertEquals("Atlantis", unknown.country)
    }

    // ------------------------------------------------------------------
    // Compact index JSON: decode
    // ------------------------------------------------------------------

    /** Mirrors the real bundled asset format (app/src/main/assets/global_ski_resorts.json.gz). */
    private val compactFixture =
        "{\"version\":1,\"generatedAt\":1797792858644,\"resorts\":[" +
            "{\"id\":\"osm-e7e3d13c4335\",\"n\":\"Dolomiti Superski\",\"r\":\"Bolzano/Bozen\"," +
            "\"cc\":\"IT\",\"c\":\"Italien\",\"bbox\":[46.23,11.3808,46.8627,12.4835]," +
            "\"center\":[46.5463,11.9322],\"g\":132,\"ch\":179,\"maxE\":3237}" +
            "]}"

    @Test
    fun parseCompactIndexJson_mapsAllCompactFieldsToSkiResort() {
        val resorts = parseCompactIndexJson(compactFixture)
        assertEquals(1, resorts.size)
        val r = resorts.first()
        assertEquals("osm-e7e3d13c4335", r.id)
        assertEquals("Dolomiti Superski", r.name)
        assertEquals("Bolzano/Bozen", r.region)
        assertEquals("Italien", r.country)
        assertEquals(46.5463, r.centerLat, 1e-9)
        assertEquals(11.9322, r.centerLon, 1e-9)
        assertEquals(46.23, r.southLat, 1e-9)
        assertEquals(11.3808, r.westLon, 1e-9)
        assertEquals(46.8627, r.northLat, 1e-9)
        assertEquals(12.4835, r.eastLon, 1e-9)
        assertEquals(132, r.expectedEnclosedLifts)
        assertEquals(179, r.expectedChairLifts)
    }

    @Test
    fun parseCompactIndexJson_emptyResortsArray_returnsEmptyList() {
        val resorts = parseCompactIndexJson(
            "{\"version\":1,\"generatedAt\":1,\"resorts\":[]}"
        )
        assertTrue(resorts.isEmpty())
    }

    @Test
    fun parseCompactIndexJson_missingOptionalFields_usesDefaults() {
        val json =
            "{\"version\":1,\"generatedAt\":1,\"resorts\":[" +
                "{\"id\":\"osm-min1\",\"n\":\"Minimal\",\"c\":\"Atlantis\"," +
                "\"bbox\":[1.0,2.0,3.0,4.0],\"center\":[2.0,3.0],\"g\":2}" +
                "]}"
        val r = parseCompactIndexJson(json).single()
        assertEquals("osm-min1", r.id)
        assertEquals("Minimal", r.name)
        assertEquals("Atlantis", r.country)
        assertEquals(2.0, r.centerLat, 1e-9)
        assertEquals(3.0, r.centerLon, 1e-9)
        assertEquals(1.0, r.southLat, 1e-9)
        assertEquals(2.0, r.westLon, 1e-9)
        assertEquals(3.0, r.northLat, 1e-9)
        assertEquals(4.0, r.eastLon, 1e-9)
        assertEquals(2, r.expectedEnclosedLifts)
        assertEquals(0, r.expectedChairLifts)
    }

    // ------------------------------------------------------------------
    // Compact index JSON: encode & roundtrip
    // ------------------------------------------------------------------

    @Test
    fun encodeCompactIndexJson_writesCompactSchemaWithLiftCounts() {
        val resort = testResort("osm-enc1", "Encoded Resort", listOf(
            lift("l1", SkiLiftType.GONDOLA),
            lift("l2", SkiLiftType.GONDOLA),
            lift("l3", SkiLiftType.CABLE_CAR),
            lift("l4", SkiLiftType.MIXED_LIFT),
            lift("l5", SkiLiftType.CHAIR_LIFT),
            lift("l6", SkiLiftType.CHAIR_LIFT)
        ))
        val encoded = encodeCompactIndexJson(listOf(resort), 1797792858644L)
        val root = Json.parseToJsonElement(encoded).jsonObject
        assertEquals(1, root.getValue("version").jsonPrimitive.int)
        assertEquals(1797792858644L, root.getValue("generatedAt").jsonPrimitive.long)
        val r = root.getValue("resorts").jsonArray.single().jsonObject
        assertEquals("osm-enc1", r.getValue("id").jsonPrimitive.content)
        assertEquals("Encoded Resort", r.getValue("n").jsonPrimitive.content)
        assertEquals("Tirol", r.getValue("r").jsonPrimitive.content)
        // 2x GONDOLA + CABLE_CAR + MIXED_LIFT are enclosed; 2x CHAIR_LIFT are chairs.
        assertEquals(4, r.getValue("g").jsonPrimitive.int)
        assertEquals(2, r.getValue("ch").jsonPrimitive.int)
        assertEquals(47.05, r.getValue("lat").jsonPrimitive.double, 1e-9)
        assertEquals(11.05, r.getValue("lon").jsonPrimitive.double, 1e-9)
        assertEquals(47.0, r.getValue("s").jsonPrimitive.double, 1e-9)
        assertEquals(11.0, r.getValue("w").jsonPrimitive.double, 1e-9)
        assertEquals(47.1, r.getValue("no").jsonPrimitive.double, 1e-9)
        assertEquals(11.1, r.getValue("e").jsonPrimitive.double, 1e-9)
    }

    @Test
    fun compactJson_encodeThenParse_preservesResortDataAndLiftCounts() {
        val originals = listOf(
            testResort("osm-rt1", "Roundtrip One", listOf(
                lift("a1", SkiLiftType.GONDOLA),
                lift("a2", SkiLiftType.CABLE_CAR),
                lift("a3", SkiLiftType.CHAIR_LIFT)
            )),
            testResort("osm-rt2", "Roundtrip Two", listOf(
                lift("b1", SkiLiftType.CHAIR_LIFT),
                lift("b2", SkiLiftType.CHAIR_LIFT)
            ))
        )
        val encoded = encodeCompactIndexJson(originals, 1797792858644L)
        val parsed = parseCompactIndexJson(encoded)
        assertEquals(originals.size, parsed.size)
        for (original in originals) {
            val restored = parsed.first { it.id == original.id }
            assertEquals(original.name, restored.name)
            assertEquals(original.region, restored.region)
            assertEquals(original.country, restored.country)
            assertEquals(original.centerLat, restored.centerLat, 1e-4)
            assertEquals(original.centerLon, restored.centerLon, 1e-4)
            assertEquals(original.southLat, restored.southLat, 1e-4)
            assertEquals(original.westLon, restored.westLon, 1e-4)
            assertEquals(original.northLat, restored.northLat, 1e-4)
            assertEquals(original.eastLon, restored.eastLon, 1e-4)
            assertEquals(original.expectedEnclosedLifts, restored.expectedEnclosedLifts)
            assertEquals(original.expectedChairLifts, restored.expectedChairLifts)
        }
    }
}
