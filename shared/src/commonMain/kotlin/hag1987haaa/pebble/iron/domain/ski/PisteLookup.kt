package hag1987haaa.pebble.iron.domain.ski

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import hag1987haaa.pebble.iron.util.SkiSessionSummary
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Difficulty as tagged in OpenStreetMap (`piste:difficulty`). */
enum class PisteDifficulty(val osmValue: String) {
    NOVICE("novice"),
    EASY("easy"),
    INTERMEDIATE("intermediate"),
    ADVANCED("advanced"),
    EXPERT("expert"),
    FREERIDE("freeride"),
    EXTREME("extreme");

    companion object {
        fun fromOsm(value: String?): PisteDifficulty? = entries.find { it.osmValue == value?.trim()?.lowercase() }
    }
}

enum class OsmSkiWayKind { PISTE, LIFT }

data class OsmSkiWay(
    val id: Long,
    val kind: OsmSkiWayKind,
    val name: String?,
    val difficulty: PisteDifficulty?,
    /** `aerialway=*` value for lifts, e.g. chair_lift, gondola, t-bar. */
    val liftType: String?,
    val geometry: List<Pair<Double, Double>>,
)

data class PisteInfo(val osmId: Long, val name: String?, val difficulty: PisteDifficulty?)

data class LiftInfo(val osmId: Long, val name: String?, val liftType: String?)

/**
 * What OpenStreetMap adds to a ski session: the piste each run followed, the lift each ascent
 * rode, and the "runs" that were really a gondola or chair ride down.
 */
data class SkiOsmEnrichment(
    /** Keyed by the run's [hag1987haaa.pebble.iron.util.SkiRun.startIndex], which survives renumbering. */
    val runPistes: Map<Int, PisteInfo> = emptyMap(),
    /** Keyed by the ascent's [hag1987haaa.pebble.iron.util.SkiAscent.startIndex]. */
    val ascentLifts: Map<Int, LiftInfo> = emptyMap(),
    /** Start indices of "runs" whose track follows a lift line and no piste: a ride down, not skiing. */
    val rideDownRunStarts: Set<Int> = emptySet(),
) {
    val isEmpty: Boolean get() = runPistes.isEmpty() && ascentLifts.isEmpty() && rideDownRunStarts.isEmpty()
}

interface PisteFetcher {
    /** Downhill pistes and lift lines within the box, or null if the lookup failed. */
    suspend fun fetchSkiWays(south: Double, west: Double, north: Double, east: Double): List<OsmSkiWay>?
}

object OverpassSkiQuery {
    /** Overpass is a shared, volunteer-run service: never ask it for more than a resort. */
    const val MAX_BOX_SPAN_DEGREES = 0.25
    private const val PADDING_DEGREES = 0.003

    private val LIFT_TYPES = setOf(
        "cable_car", "gondola", "mixed_lift", "chair_lift", "drag_lift",
        "t-bar", "j-bar", "platter", "rope_tow", "magic_carpet",
    )

    data class Box(val south: Double, val west: Double, val north: Double, val east: Double)

    /** The box around the given points, padded a little, or null when it would be too large. */
    fun boundingBox(points: List<LocationPoint>): Box? {
        val valid = points.filter { it.hasValidGpsCoordinate() }
        if (valid.isEmpty()) return null
        val s = valid.minOf { it.latitude } - PADDING_DEGREES
        val n = valid.maxOf { it.latitude } + PADDING_DEGREES
        val w = valid.minOf { it.longitude } - PADDING_DEGREES
        val e = valid.maxOf { it.longitude } + PADDING_DEGREES
        if (n - s > MAX_BOX_SPAN_DEGREES || e - w > MAX_BOX_SPAN_DEGREES) return null
        return Box(s, w, n, e)
    }

    fun buildQuery(box: Box): String {
        fun r(v: Double) = ((v * 100000.0).toLong() / 100000.0).toString()
        val bbox = "${r(box.south)},${r(box.west)},${r(box.north)},${r(box.east)}"
        return "[out:json][timeout:25];" +
            "(way[\"piste:type\"=\"downhill\"]($bbox);" +
            "way[\"aerialway\"]($bbox););" +
            "out tags geom;"
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    private data class Response(val elements: List<Element> = emptyList())

    @Serializable
    private data class Element(
        val type: String = "",
        val id: Long = 0,
        val tags: Map<String, String> = emptyMap(),
        val geometry: List<LatLon> = emptyList(),
    )

    @Serializable
    private data class LatLon(val lat: Double, val lon: Double)

    fun parse(rawJson: String): List<OsmSkiWay>? = try {
        json.decodeFromString<Response>(rawJson).elements.mapNotNull { el ->
            if (el.type != "way" || el.geometry.size < 2) return@mapNotNull null
            val geometry = el.geometry.map { it.lat to it.lon }
            val name = (el.tags["name"] ?: el.tags["piste:name"] ?: el.tags["piste:ref"] ?: el.tags["ref"])
                ?.trim()?.takeIf { it.isNotEmpty() }
            val aerialway = el.tags["aerialway"]
            when {
                el.tags["piste:type"] == "downhill" -> OsmSkiWay(
                    id = el.id,
                    kind = OsmSkiWayKind.PISTE,
                    name = name,
                    difficulty = PisteDifficulty.fromOsm(el.tags["piste:difficulty"]),
                    liftType = null,
                    geometry = geometry,
                )
                aerialway != null && aerialway in LIFT_TYPES -> OsmSkiWay(
                    id = el.id,
                    kind = OsmSkiWayKind.LIFT,
                    name = name,
                    difficulty = null,
                    liftType = aerialway,
                    geometry = geometry,
                )
                else -> null
            }
        }
    } catch (_: Exception) {
        null
    }
}

/** Matches runs and ascents to the nearest piste or lift line by sampling points along them. */
object PisteMatcher {
    private const val PISTE_MATCH_METERS = 35.0
    private const val LIFT_MATCH_METERS = 40.0
    private const val SAMPLES = 24
    /** Share of samples that must agree before a piste or lift is named. */
    private const val MIN_VOTE_SHARE = 0.35
    private const val RIDE_DOWN_LIFT_SHARE = 0.7
    private const val RIDE_DOWN_MAX_PISTE_SHARE = 0.25

    fun match(route: List<LocationPoint>, summary: SkiSessionSummary, ways: List<OsmSkiWay>): SkiOsmEnrichment {
        if (ways.isEmpty() || summary.runs.isEmpty() && summary.ascents.isEmpty()) return SkiOsmEnrichment()
        val pistes = ways.filter { it.kind == OsmSkiWayKind.PISTE }
        val lifts = ways.filter { it.kind == OsmSkiWayKind.LIFT }

        val runPistes = mutableMapOf<Int, PisteInfo>()
        val rideDowns = mutableSetOf<Int>()
        for (run in summary.runs) {
            val samples = sample(route, run.startIndex, run.endIndex)
            if (samples.isEmpty()) continue
            val pisteVote = vote(samples, pistes, PISTE_MATCH_METERS)
            val liftVote = vote(samples, lifts, LIFT_MATCH_METERS)
            if (liftVote.share >= RIDE_DOWN_LIFT_SHARE && pisteVote.anyShare <= RIDE_DOWN_MAX_PISTE_SHARE) {
                rideDowns.add(run.startIndex)
                continue
            }
            pisteVote.winner?.takeIf { pisteVote.share >= MIN_VOTE_SHARE }?.let {
                runPistes[run.startIndex] = PisteInfo(it.id, it.name, it.difficulty)
            }
        }

        val ascentLifts = mutableMapOf<Int, LiftInfo>()
        for (ascent in summary.ascents) {
            val samples = sample(route, ascent.startIndex, ascent.endIndex)
            if (samples.isEmpty()) continue
            val liftVote = vote(samples, lifts, LIFT_MATCH_METERS)
            liftVote.winner?.takeIf { liftVote.share >= MIN_VOTE_SHARE }?.let {
                ascentLifts[ascent.startIndex] = LiftInfo(it.id, it.name, it.liftType)
            }
        }
        return SkiOsmEnrichment(runPistes, ascentLifts, rideDowns)
    }

    private class Vote(val winner: OsmSkiWay?, val share: Double, val anyShare: Double)

    private fun vote(samples: List<Pair<Double, Double>>, candidates: List<OsmSkiWay>, maxMeters: Double): Vote {
        if (candidates.isEmpty()) return Vote(null, 0.0, 0.0)
        val counts = mutableMapOf<Long, Int>()
        var anyHits = 0
        for ((lat, lon) in samples) {
            var best: OsmSkiWay? = null
            var bestDist = Double.MAX_VALUE
            for (way in candidates) {
                val d = distanceToPolylineMeters(lat, lon, way.geometry)
                if (d < bestDist) { bestDist = d; best = way }
            }
            if (best != null && bestDist <= maxMeters) {
                anyHits++
                counts[best.id] = (counts[best.id] ?: 0) + 1
            }
        }
        val top = counts.maxByOrNull { it.value } ?: return Vote(null, 0.0, anyHits.toDouble() / samples.size)
        return Vote(
            winner = candidates.first { it.id == top.key },
            share = top.value.toDouble() / samples.size,
            anyShare = anyHits.toDouble() / samples.size,
        )
    }

    private fun sample(route: List<LocationPoint>, start: Int, end: Int): List<Pair<Double, Double>> {
        if (end < start || start < 0 || end >= route.size) return emptyList()
        val count = min(SAMPLES, end - start + 1)
        return (0 until count).mapNotNull { k ->
            val idx = start + ((end - start).toLong() * k / max(1, count - 1)).toInt()
            route[idx].takeIf { it.hasValidGpsCoordinate() }?.let { it.latitude to it.longitude }
        }
    }

    /** Distance from a point to a polyline, on a local flat projection (fine at resort scale). */
    internal fun distanceToPolylineMeters(lat: Double, lon: Double, line: List<Pair<Double, Double>>): Double {
        val mPerDegLat = 111_320.0
        val mPerDegLon = 111_320.0 * cos(lat * PI / 180.0)
        var best = Double.MAX_VALUE
        for (i in 0 until line.size - 1) {
            val ax = (line[i].second - lon) * mPerDegLon
            val ay = (line[i].first - lat) * mPerDegLat
            val bx = (line[i + 1].second - lon) * mPerDegLon
            val by = (line[i + 1].first - lat) * mPerDegLat
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val tt = if (len2 > 0) ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0) else 0.0
            val px = ax + tt * dx
            val py = ay + tt * dy
            val d = sqrt(px * px + py * py)
            if (d < best) best = d
        }
        return best
    }
}
