package hag1987haaa.pebble.iron.pebble

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import hag1987haaa.pebble.iron.BuildConfig
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal class PebbleMapTileCache(private val context: Context) {

    private val tileCache = LruCache<String, Bitmap>(64)
    private val tileDiskCacheDir by lazy {
        File(context.filesDir, "carto_tiles").apply {
            if (!exists()) mkdirs()
        }
    }

    private fun getTileFile(zoom: Int, x: Int, y: Int): File {
        return File(tileDiskCacheDir, "carto_clean_${zoom}_${x}_${y}.png")
    }

    fun getTileBitmap(zoom: Int, x: Int, y: Int): Bitmap? {
        val tileKey = "$zoom/$x/$y"
        // 1. RAM Cache
        val memCached = synchronized(tileCache) { tileCache.get(tileKey) }
        if (memCached != null && !memCached.isRecycled) {
            return memCached
        }

        // 2. Disk Cache
        val diskFile = getTileFile(zoom, x, y)
        if (diskFile.exists() && diskFile.length() > 0L) {
            try {
                val loaded = BitmapFactory.decodeFile(diskFile.absolutePath)
                if (loaded != null) {
                    synchronized(tileCache) { tileCache.put(tileKey, loaded) }
                    return loaded
                }
            } catch (e: Exception) {
                Log.w("PebbleMapTileCache", "Failed to decode disk tile: ${diskFile.name}")
            }
        }

        // 3. Network Fetch
        return fetchAndSaveTile(zoom, x, y, tileKey, diskFile)
    }

    private fun fetchAndSaveTile(zoom: Int, x: Int, y: Int, tileKey: String, diskFile: File): Bitmap? {
        val cartoKey = BuildConfig.CARTO_API_KEY.trim()
        val tileUrl = if (cartoKey.isNotEmpty()) {
            "https://a.basemaps.cartocdn.com/rastertiles/voyager_nolabels/$zoom/$x/$y.png?key=$cartoKey"
        } else {
            "https://tile.openstreetmap.org/$zoom/$x/$y.png"
        }

        return try {
            val connection = URL(tileUrl).openConnection() as HttpURLConnection
            connection.setRequestProperty("User-Agent", "IronPebbleTracker/1.0 (Android; hag1987haaa.pebble.iron)")
            connection.connectTimeout = 4000
            connection.readTimeout = 4000
            if (connection.responseCode == 200) {
                val bytes = connection.inputStream.use { it.readBytes() }
                if (bytes.isNotEmpty()) {
                    try {
                        diskFile.outputStream().use { it.write(bytes) }
                    } catch (e: Exception) {
                        Log.w("PebbleMapTileCache", "Failed to write tile to disk: ${e.message}")
                    }
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bitmap != null) {
                        synchronized(tileCache) { tileCache.put(tileKey, bitmap) }
                    }
                    bitmap
                } else null
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e("PebbleMapTileCache", "Tile fetch failed ($zoom/$x/$y): ${e.message}")
            null
        }
    }

    private fun getRequiredTilesForCourse(
        points: List<LocationPoint>,
        zooms: List<Int> = listOf(15, 16)
    ): Set<Triple<Int, Int, Int>> {
        val tiles = mutableSetOf<Triple<Int, Int, Int>>()
        for (zoom in zooms) {
            val n = 1 shl zoom
            for (pt in points) {
                val lat = pt.latitude
                val lon = pt.longitude
                val xCenterWorld = ((lon + 180.0) / 360.0 * n) * 256.0
                val latRad = Math.toRadians(lat)
                val yCenterWorld = ((1.0 - Math.log(Math.tan(latRad) + 1.0 / Math.cos(latRad)) / Math.PI) / 2.0 * n) * 256.0
                val xtileCenter = Math.floor(xCenterWorld / 256.0).toInt()
                val ytileCenter = Math.floor(yCenterWorld / 256.0).toInt()

                for (dx in -1..1) {
                    for (dy in -1..1) {
                        tiles.add(Triple(zoom, xtileCenter + dx, ytileCenter + dy))
                    }
                }
            }
        }
        return tiles
    }

    fun isCourseCached(points: List<LocationPoint>): Boolean {
        if (points.isEmpty()) return false
        val requiredTiles = getRequiredTilesForCourse(points)
        if (requiredTiles.isEmpty()) return false
        val cachedCount = requiredTiles.count { (z, x, y) -> getTileFile(z, x, y).exists() }
        return cachedCount.toFloat() / requiredTiles.size >= 0.90f
    }

    suspend fun prefetchTilesForCourse(
        points: List<LocationPoint>,
        onProgress: ((downloaded: Int, total: Int) -> Unit)?
    ): Int = withContext(Dispatchers.IO) {
        if (points.isEmpty()) return@withContext 0
        val requiredTiles = getRequiredTilesForCourse(points)
        val total = requiredTiles.size
        var current = 0
        var newlyDownloaded = 0

        for ((z, x, y) in requiredTiles) {
            val file = getTileFile(z, x, y)
            val tileKey = "$z/$x/$y"
            if (!file.exists() || file.length() == 0L) {
                val bmp = fetchAndSaveTile(z, x, y, tileKey, file)
                if (bmp != null) {
                    newlyDownloaded++
                }
                delay(20L)
            }
            current++
            onProgress?.invoke(current, total)
        }
        Log.i("PebbleMapTileCache", "prefetchTilesForCourse: total=$total, newlyDownloaded=$newlyDownloaded")
        return@withContext newlyDownloaded
    }

    fun getCacheSizeBytes(): Long {
        return try {
            tileDiskCacheDir.listFiles()?.sumOf { it.length() } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    fun clearRamCache() {
        try {
            synchronized(tileCache) { tileCache.evictAll() }
        } catch (_: Exception) {}
    }

    fun clearDiskCache() {
        try {
            synchronized(tileCache) { tileCache.evictAll() }
            tileDiskCacheDir.listFiles()?.forEach { it.delete() }
            Log.i("PebbleMapTileCache", "clearDiskCache: Cleared all disk tile cache.")
        } catch (_: Exception) {}
    }
}
