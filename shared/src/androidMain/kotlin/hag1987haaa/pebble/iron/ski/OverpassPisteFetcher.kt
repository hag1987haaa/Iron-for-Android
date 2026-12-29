package hag1987haaa.pebble.iron.ski

import hag1987haaa.pebble.iron.domain.ski.OsmSkiWay
import hag1987haaa.pebble.iron.domain.ski.OverpassSkiQuery
import hag1987haaa.pebble.iron.domain.ski.PisteFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Looks up ski pistes and lift lines from OpenStreetMap through the public Overpass API.
 * Only the bounding box of the session is sent. Results are cached in memory for the process,
 * so reopening a workout does not query the service again.
 */
class OverpassPisteFetcher(
    private val endpoint: String = "https://overpass-api.de/api/interpreter",
) : PisteFetcher {

    /** Small cache, oldest entry evicted first. Guarded by synchronized(cache). */
    private val cache = LinkedHashMap<String, List<OsmSkiWay>>()
    private val maxCacheEntries = 8

    override suspend fun fetchSkiWays(south: Double, west: Double, north: Double, east: Double): List<OsmSkiWay>? =
        withContext(Dispatchers.IO) {
            val box = OverpassSkiQuery.Box(south, west, north, east)
            val query = OverpassSkiQuery.buildQuery(box)
            synchronized(cache) { cache[query] }?.let { return@withContext it }

            var connection: HttpURLConnection? = null
            try {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
                    readTimeout = 30000
                    doOutput = true
                    setRequestProperty("User-Agent", "IronForPebble/Android")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }
                connection.outputStream.use {
                    it.write(("data=" + URLEncoder.encode(query, "UTF-8")).toByteArray())
                }
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val ways = OverpassSkiQuery.parse(body) ?: return@withContext null
                synchronized(cache) {
                    cache[query] = ways
                    while (cache.size > maxCacheEntries) cache.remove(cache.keys.first())
                }
                ways
            } catch (_: Exception) {
                null
            } finally {
                connection?.disconnect()
            }
        }
}
