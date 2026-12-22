// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.geo

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.cos
import kotlin.math.ln

/**
 * Pure-JVM tile math for Web-Mercator (OSM "Slippy Map") tiles.
 * Deliberately free of Android dependencies so unit tests can exercise it.
 */
object OfflineTileMath {

    data class TileCoord(val zoom: Int, val x: Int, val y: Int)

    const val MIN_MERCATOR_LAT = -85.0511
    const val MAX_MERCATOR_LAT = 85.0511
    private const val MAX_ZOOM = 22
    private const val METERS_PER_DEGREE_LAT = 111_320.0

    /** Converts lat/lon to the tile containing it, clamped to valid ranges. */
    fun latLonToTile(lat: Double, lon: Double, zoom: Int): TileCoord {
        val z = zoom.coerceIn(0, MAX_ZOOM)
        val n = 1 shl z
        val clampedLat = lat.coerceIn(MIN_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val clampedLon = lon.coerceIn(-180.0, 180.0)
        val x = (((clampedLon + 180.0) / 360.0) * n).toInt().coerceIn(0, n - 1)
        val latRad = Math.toRadians(clampedLat)
        val mercator = ln(Math.tan(latRad) + 1.0 / Math.cos(latRad))
        val y = (((1.0 - mercator / Math.PI) / 2.0) * n).toInt().coerceIn(0, n - 1)
        return TileCoord(z, x, y)
    }

    /**
     * Lists all tiles covering the given bounds for every zoom in
     * [minZoom]..[maxZoom], highest zoom (most detail) first. The result is
     * hard-capped at [maxTotalTiles] so we never hammer the OSM tile server.
     */
    fun tilesForBounds(
        south: Double,
        west: Double,
        north: Double,
        east: Double,
        minZoom: Int,
        maxZoom: Int,
        maxTotalTiles: Int = 250
    ): List<TileCoord> {
        val limit = maxTotalTiles.coerceAtLeast(1)
        val latSouth = minOf(south, north).coerceIn(MIN_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val latNorth = maxOf(south, north).coerceIn(MIN_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val lonWest = minOf(west, east).coerceIn(-180.0, 180.0)
        val lonEast = maxOf(west, east).coerceIn(-180.0, 180.0)
        val zMin = minZoom.coerceIn(0, MAX_ZOOM)
        val zMax = maxZoom.coerceIn(zMin, MAX_ZOOM)

        val result = ArrayList<TileCoord>()
        for (z in zMax downTo zMin) {
            val topLeft = latLonToTile(latNorth, lonWest, z)
            val bottomRight = latLonToTile(latSouth, lonEast, z)
            for (x in topLeft.x..bottomRight.x) {
                for (y in topLeft.y..bottomRight.y) {
                    if (result.size >= limit) return result
                    result.add(TileCoord(z, x, y))
                }
            }
        }
        return result
    }

    /**
     * Bounding box (south, west, north, east) around a center point.
     * Longitude degrees shrink with cos(latitude); clamped near the poles.
     */
    fun boundsForRadius(lat: Double, lon: Double, radiusMeters: Double): DoubleArray {
        val radius = radiusMeters.coerceAtLeast(0.0)
        val latDelta = radius / METERS_PER_DEGREE_LAT
        val cosLat = cos(Math.toRadians(lat.coerceIn(MIN_MERCATOR_LAT, MAX_MERCATOR_LAT)))
            .coerceAtLeast(0.01)
        val lonDelta = radius / (METERS_PER_DEGREE_LAT * cosLat)
        return doubleArrayOf(
            (lat - latDelta).coerceIn(-90.0, 90.0),
            (lon - lonDelta).coerceIn(-180.0, 180.0),
            (lat + latDelta).coerceIn(-90.0, 90.0),
            (lon + lonDelta).coerceIn(-180.0, 180.0)
        )
    }
}

/**
 * Android wrapper around the persistent osmdroid tile cache: cache size,
 * clearing and friendly sequential pre-download of OSM tiles for offline use.
 */
class OfflineMapManager(context: Context) {

    private val appContext = context.applicationContext

    /** Directory osmdroid reads its filesystem tile cache from. */
    fun tileCacheDir(): File {
        val configured = try {
            Configuration.getInstance().osmdroidTileCache
        } catch (_: Exception) {
            null
        }
        val dir = configured ?: File(appContext.filesDir, "osmdroid/tiles")
        dir.mkdirs()
        return dir
    }

    /** Recursive size of all cached tile files in bytes; 0 if unreadable. */
    fun getCacheSizeBytes(): Long = try {
        tileCacheDir()
            .walkTopDown()
            .filter { it.isFile }
            .map { it.length() }
            .sum()
    } catch (_: Exception) {
        0L
    }

    /** Deletes all cached tiles and recreates the empty cache directory. */
    fun clearTileCache(): Boolean = try {
        val dir = tileCacheDir()
        dir.listFiles()?.forEach { it.deleteRecursively() }
        dir.mkdirs()
        true
    } catch (_: Exception) {
        false
    }

    /**
     * Pre-downloads OSM tiles for the given bounds into osmdroid's file cache
     * so the area works fully offline afterwards.
     *
     * Tiles are fetched sequentially with a 250 ms delay between requests
     * (friendly to the OSM tile server; keep bounds small to respect the
     * OpenStreetMap Tile Usage Policy) and stored as
     * `Mapnik/<z>/<x>/<y>.png.tile` — the exact layout osmdroid's
     * [org.osmdroid.tileprovider.modules.MapTileFilesystemProvider] reads
     * natively (tileCache/<sourceName>/<z>/<x>/<y>.png.tile, MAPNIK source
     * name is "Mapnik"). Existing files are skipped.
     *
     * Returns [Result.success] with the number of available tiles (downloaded
     * + already existing). On network failure the loop stops cleanly and the
     * tiles collected so far are returned; if not a single tile was available
     * the failure is returned. Coroutine cancellation propagates normally.
     */
    suspend fun downloadArea(
        south: Double,
        west: Double,
        north: Double,
        east: Double,
        minZoom: Int = 11,
        maxZoom: Int = 14,
        maxTiles: Int = 200,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        val tiles = OfflineTileMath.tilesForBounds(
            south, west, north, east, minZoom, maxZoom, maxTiles
        )
        val total = tiles.size
        val cacheDir = tileCacheDir()
        var done = 0
        var failure: Exception? = null

        for (tile in tiles) {
            ensureActive() // structured cancellation propagates cleanly
            val target = File(cacheDir, "Mapnik/${tile.zoom}/${tile.x}/${tile.y}.png.tile")
            if (target.isFile && target.length() > 0L) {
                done++
                onProgress(done, total)
                continue
            }
            try {
                downloadTile(tile, target)
                done++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Offline or server error: stop cleanly, keep what we have.
                failure = e
                break
            }
            onProgress(done, total)
            delay(250L) // rate-limit: be a friendly OSM tile client
        }

        if (done == 0 && failure != null) Result.failure(failure)
        else Result.success(done)
    }

    /** Downloads a single tile over HTTPS into [target] (atomically). */
    private fun downloadTile(tile: OfflineTileMath.TileCoord, target: File) {
        target.parentFile?.mkdirs()
        val url = URL("https://tile.openstreetmap.org/${tile.zoom}/${tile.x}/${tile.y}.png")
        var connection: HttpURLConnection? = null
        try {
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP $code for tile ${tile.zoom}/${tile.x}/${tile.y}")
            }
            val tmp = File(target.parentFile, target.name + ".tmp")
            connection.inputStream.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (tmp.length() <= 0L) {
                tmp.delete()
                throw IOException("Empty tile response for ${tile.zoom}/${tile.x}/${tile.y}")
            }
            if (target.exists() && !target.delete()) {
                throw IOException("Cannot replace existing tile file $target")
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } finally {
            connection?.disconnect()
        }
    }

    private companion object {
        const val USER_AGENT = "WayWakeAndroid/4.2 (+https://github.com/badoderso/WayWake)"
    }
}
