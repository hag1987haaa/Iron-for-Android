package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import kotlinx.datetime.Instant
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min

/** One downhill run: a sustained descent between two lift rides (or the start / end of the session). */
data class SkiRun(
    /** 1-based number, in the order the runs were skied. */
    val number: Int,
    /** First and last index of the run in the route it was found in. */
    val startIndex: Int,
    val endIndex: Int,
    val startTime: Instant,
    val endTime: Instant,
    val durationSeconds: Long,
    /** Horizontal distance skied. */
    val distanceMeters: Double,
    val verticalDropMeters: Double,
    val topAltitudeMeters: Double,
    val bottomAltitudeMeters: Double,
    val maxSpeedMps: Double,
    val avgSpeedMps: Double,
    /** Overall gradient of the run: atan(drop / distance). */
    val avgSlopeDegrees: Double,
    /** Steepest stretch of at least [SkiAnalyzerConfig.slopeWindowMeters] of travel. */
    val maxSlopeDegrees: Double,
    /** A point near the middle of the run, for matching it to a named piste. */
    val midLatitude: Double,
    val midLongitude: Double,
)

/** A sustained ascent: a lift ride (chairlift, gondola, drag lift) or, when slow, a hike up. */
data class SkiAscent(
    val startIndex: Int,
    val endIndex: Int,
    val startTime: Instant,
    val endTime: Instant,
    val durationSeconds: Long,
    val distanceMeters: Double,
    val verticalGainMeters: Double,
    /** True when it climbed fast enough to be a lift rather than someone walking up. */
    val isLift: Boolean,
    val midLatitude: Double,
    val midLongitude: Double,
)

data class SkiSessionSummary(
    val runs: List<SkiRun>,
    val ascents: List<SkiAscent>,
) {
    val lifts: List<SkiAscent> get() = ascents.filter { it.isLift }
    val runCount: Int get() = runs.size
    val totalVerticalDropMeters: Double get() = runs.sumOf { it.verticalDropMeters }
    val totalRunDistanceMeters: Double get() = runs.sumOf { it.distanceMeters }
    val totalRunSeconds: Long get() = runs.sumOf { it.durationSeconds }
    val totalLiftVerticalMeters: Double get() = lifts.sumOf { it.verticalGainMeters.coerceAtLeast(0.0) }
    val totalLiftSeconds: Long get() = lifts.sumOf { it.durationSeconds }
    val maxSpeedMps: Double get() = runs.maxOfOrNull { it.maxSpeedMps } ?: 0.0
    val avgRunSpeedMps: Double get() =
        if (totalRunSeconds > 0) totalRunDistanceMeters / totalRunSeconds else 0.0
    val longestRun: SkiRun? get() = runs.maxByOrNull { it.distanceMeters }
    val biggestDropRun: SkiRun? get() = runs.maxByOrNull { it.verticalDropMeters }
    val maxSlopeDegrees: Double get() = runs.maxOfOrNull { it.maxSlopeDegrees } ?: 0.0
    val avgSlopeDegrees: Double get() =
        if (totalRunDistanceMeters > 0) radiansToDegrees(atan(totalVerticalDropMeters / totalRunDistanceMeters)) else 0.0
    val isEmpty: Boolean get() = runs.isEmpty()

    /**
     * Drops the runs starting at [startIndices] (e.g. a gondola ride down found via OpenStreetMap),
     * turns them into lift rides, and renumbers the rest.
     */
    fun excludingRuns(startIndices: Set<Int>): SkiSessionSummary {
        if (startIndices.isEmpty()) return this
        val (removed, kept) = runs.partition { it.startIndex in startIndices }
        if (removed.isEmpty()) return this
        val rideDowns = removed.map {
            SkiAscent(
                startIndex = it.startIndex, endIndex = it.endIndex,
                startTime = it.startTime, endTime = it.endTime,
                durationSeconds = it.durationSeconds, distanceMeters = it.distanceMeters,
                verticalGainMeters = -it.verticalDropMeters, isLift = true,
                midLatitude = it.midLatitude, midLongitude = it.midLongitude,
            )
        }
        return SkiSessionSummary(
            runs = kept.mapIndexed { i, r -> r.copy(number = i + 1) },
            ascents = (ascents + rideDowns).sortedBy { it.startIndex },
        )
    }

    companion object {
        val EMPTY = SkiSessionSummary(emptyList(), emptyList())
    }
}

data class SkiAnalyzerConfig(
    /** Altitude is averaged over +/- this many seconds to suppress GPS altitude noise. */
    val smoothingHalfWindowSeconds: Double = 15.0,
    /** How far altitude must reverse before a descent is considered over (and vice versa). */
    val reversalThresholdMeters: Double = 15.0,
    val minRunDropMeters: Double = 30.0,
    val minRunDurationSeconds: Long = 20,
    /** Slower than this on average and it is a walk down, not a run. */
    val minRunAvgSpeedMps: Double = 1.5,
    /** Leading / trailing points slower than this (standing at the top, the lift line) are trimmed. */
    val idleSpeedMps: Double = 0.8,
    val speedHalfWindowSeconds: Double = 3.0,
    val minAscentGainMeters: Double = 30.0,
    /** Lifts climb at roughly 0.6–3 m/s vertically; people on foot well under 0.3 m/s. */
    val minLiftVerticalSpeedMps: Double = 0.3,
    val slopeWindowMeters: Double = 80.0,
    val maxPlausibleSlopeDegrees: Double = 60.0,
    /** Speeds above this are GPS glitches (about 144 km/h). */
    val maxPlausibleSpeedMps: Double = 40.0,
)

/**
 * Splits a skiing or snowboarding track into downhill runs and lift rides using altitude alone,
 * so it works offline and on any route recorded so far, live or saved.
 *
 * 1. Altitude is smoothed with a time-centred moving average (GPS altitude jitters by metres).
 * 2. A zig-zag pass with hysteresis finds the turning points: a descent only ends once altitude has
 *    climbed [SkiAnalyzerConfig.reversalThresholdMeters] above its lowest point, so short uphill
 *    skating or traverses stay inside the run.
 * 3. Each descent is trimmed of idle time at either end (waiting at the top, standing in the lift
 *    line) and kept as a run if it drops far enough, fast enough. Ascents are lift rides when they
 *    climb faster than anyone walks; either way they are left out of every run statistic.
 */
object SkiRunAnalyzer {

    fun isDownhillActivity(type: ActivityType): Boolean =
        type == ActivityType.DOWNHILL_SKIING || type == ActivityType.SNOWBOARDING

    /**
     * A route prepared for measuring: only points with a position and altitude, with time,
     * cumulative distance, smoothed altitude and local speed. Prepare once, measure many ranges.
     */
    class SkiTrack internal constructor(
        internal val route: List<LocationPoint>,
        internal val indices: List<Int>,
        internal val t: DoubleArray,
        internal val dist: DoubleArray,
        internal val smooth: DoubleArray,
        internal val speed: DoubleArray,
        /** Speed for top-speed stats: the phone's GPS speed where recorded, median-filtered against spikes. */
        internal val peakSpeed: DoubleArray,
        internal val config: SkiAnalyzerConfig,
    ) {
        val routeSize: Int get() = route.size
        val isUsable: Boolean get() = indices.size >= 3

        /** Track position of the first usable point at or after route index [routeIndex]. */
        internal fun kAtOrAfter(routeIndex: Int): Int {
            var lo = 0
            var hi = indices.size
            while (lo < hi) { val m = (lo + hi) / 2; if (indices[m] < routeIndex) lo = m + 1 else hi = m }
            return lo
        }

        /** Track position of the last usable point at or before route index [routeIndex]. */
        internal fun kAtOrBefore(routeIndex: Int): Int = kAtOrAfter(routeIndex + 1) - 1
    }

    fun prepare(route: List<LocationPoint>, config: SkiAnalyzerConfig = SkiAnalyzerConfig()): SkiTrack {
        val indices = route.indices.filter { i ->
            val p = route[i]
            val alt = p.altitude
            p.hasValidGpsCoordinate() && alt != null && alt.isFinite()
        }
        val n = indices.size
        val t = DoubleArray(n)
        val alt = DoubleArray(n)
        val dist = DoubleArray(n)
        if (n > 0) {
            val t0 = route[indices[0]].timestamp.toEpochMilliseconds()
            for (k in 0 until n) {
                val p = route[indices[k]]
                t[k] = (p.timestamp.toEpochMilliseconds() - t0) / 1000.0
                alt[k] = p.altitude!!
                if (k > 0) {
                    val prev = route[indices[k - 1]]
                    // Never count distance across a pause / resume boundary.
                    val step = if (p.isSegmentStart) 0.0 else LocationUtils.calculateDistance(
                        prev.latitude, prev.longitude, p.latitude, p.longitude,
                    )
                    dist[k] = dist[k - 1] + step
                }
            }
        }
        val smooth = if (n > 0) smoothAltitude(t, alt, config.smoothingHalfWindowSeconds) else DoubleArray(0)
        val speed = if (n > 0) localSpeed(t, dist, config.speedHalfWindowSeconds) else DoubleArray(0)
        return SkiTrack(route, indices, t, dist, smooth, speed, peakSpeed(route, indices, speed), config)
    }

    fun analyze(route: List<LocationPoint>, config: SkiAnalyzerConfig = SkiAnalyzerConfig()): SkiSessionSummary =
        analyze(prepare(route, config))

    fun analyze(track: SkiTrack): SkiSessionSummary {
        if (!track.isUsable) return SkiSessionSummary.EMPTY
        val smooth = track.smooth
        val pivots = findPivots(smooth, track.config.reversalThresholdMeters)

        val runs = mutableListOf<SkiRun>()
        val ascents = mutableListOf<SkiAscent>()
        for (p in 0 until pivots.size - 1) {
            val a = pivots[p]
            val b = pivots[p + 1]
            if (b <= a) continue
            if (smooth[a] > smooth[b]) {
                buildRun(a, b, track, runs.size + 1)?.let { runs.add(it) }
            } else {
                buildAscent(a, b, track)?.let { ascents.add(it) }
            }
        }
        return SkiSessionSummary(runs, ascents)
    }

    /**
     * The session as the user corrected it: runs exactly as listed in [edits], lift rides as
     * detected (minus any that overlap a user-defined run). Falls back to automatic detection
     * when there are no edits or they were made for a different version of the route.
     */
    fun analyzeWithEdits(route: List<LocationPoint>, edits: SkiRunEdits?, config: SkiAnalyzerConfig = SkiAnalyzerConfig()): SkiSessionSummary {
        val track = prepare(route, config)
        if (edits == null || !edits.appliesTo(route.size)) return analyze(track)
        if (!track.isUsable) return SkiSessionSummary.EMPTY
        val runs = edits.ranges().mapNotNull { (s, e) -> measureRange(track, s, e) }
            .sortedBy { it.startIndex }
            .mapIndexed { i, r -> r.copy(number = i + 1) }
        val ascents = analyze(track).ascents.filter { a ->
            runs.none { r -> a.startIndex <= r.endIndex && a.endIndex >= r.startIndex }
        }
        return SkiSessionSummary(runs, ascents)
    }

    /**
     * Stats for the route between [startIndex] and [endIndex] (inclusive route indices), taken
     * as one run without any of the detection thresholds. Null if the range has under two usable
     * points. Used for user-edited runs and for previews while editing.
     */
    fun measureRange(track: SkiTrack, startIndex: Int, endIndex: Int, number: Int = 0): SkiRun? {
        if (!track.isUsable || endIndex <= startIndex) return null
        val ks = track.kAtOrAfter(startIndex)
        val ke = track.kAtOrBefore(endIndex)
        if (ks < 0 || ke >= track.indices.size || ke <= ks) return null
        val smooth = track.smooth
        // Highest point before the lowest point: robust when the range starts on an idle plateau
        // or ends a little into the next lift line.
        var kMin = ks
        for (k in ks..ke) if (smooth[k] < smooth[kMin]) kMin = k
        var kMax = ks
        for (k in ks..kMin) if (smooth[k] > smooth[kMax]) kMax = k
        val top = smooth[kMax]
        val bottom = smooth[kMin]
        return measure(ks, ke, top, bottom, track, number)
    }

    /**
     * Number of runs that are definitely over: every run except one still in progress at the end
     * of the track. Used to announce a finished run on the watch.
     */
    fun completedRunCount(summary: SkiSessionSummary): Int {
        val last = summary.runs.lastOrNull() ?: return 0
        val lastAscent = summary.ascents.lastOrNull()
        return if (lastAscent != null && lastAscent.startIndex >= last.endIndex) summary.runs.size
        else summary.runs.size - 1
    }

    private fun buildRun(a: Int, b: Int, track: SkiTrack, number: Int): SkiRun? {
        val config = track.config
        val speed = track.speed
        var start = a
        while (start < b && speed[start] < config.idleSpeedMps) start++
        var end = b
        while (end > start && speed[end] < config.idleSpeedMps) end--
        if (end <= start) return null

        // Measure the drop between the turning points rather than the trimmed ends: the turning
        // points sit on the idle plateaus at the top and bottom, where smoothing has not shaved
        // off the corners.
        val top = track.smooth[a]
        val bottom = track.smooth[b]
        val drop = top - bottom
        val duration = track.t[end] - track.t[start]
        val distance = track.dist[end] - track.dist[start]
        if (drop < config.minRunDropMeters) return null
        if (duration < config.minRunDurationSeconds) return null
        // Judge speed on moving time only: a slow run with long stops (a lesson, waiting for
        // friends) is still a run, while a walk or a ride down never gets going.
        var movingSeconds = 0.0
        for (k in start + 1..end) if (speed[k] >= config.idleSpeedMps) movingSeconds += track.t[k] - track.t[k - 1]
        val movingSpeed = if (movingSeconds > 0) distance / movingSeconds else 0.0
        if (movingSpeed < config.minRunAvgSpeedMps) return null
        return measure(start, end, top, bottom, track, number)
    }

    private fun measure(start: Int, end: Int, top: Double, bottom: Double, track: SkiTrack, number: Int): SkiRun {
        val config = track.config
        val route = track.route
        val indices = track.indices
        val drop = (top - bottom).coerceAtLeast(0.0)
        val duration = track.t[end] - track.t[start]
        val distance = track.dist[end] - track.dist[start]
        val avgSpeed = if (duration > 0) distance / duration else 0.0

        var maxSpeed = 0.0
        for (k in start..end) {
            val v = track.peakSpeed[k]
            if (v <= config.maxPlausibleSpeedMps && v > maxSpeed) maxSpeed = v
        }

        val avgSlope = if (distance > 0) radiansToDegrees(atan(drop / distance)) else 0.0
        val maxSlope = max(maxSlope(start, end, track.dist, track.smooth, config), avgSlope)

        val mid = route[indices[(start + end) / 2]]
        return SkiRun(
            number = number,
            startIndex = indices[start],
            endIndex = indices[end],
            startTime = route[indices[start]].timestamp,
            endTime = route[indices[end]].timestamp,
            durationSeconds = duration.toLong(),
            distanceMeters = distance,
            verticalDropMeters = drop,
            topAltitudeMeters = top,
            bottomAltitudeMeters = bottom,
            maxSpeedMps = maxSpeed,
            avgSpeedMps = avgSpeed,
            avgSlopeDegrees = avgSlope,
            maxSlopeDegrees = min(maxSlope, config.maxPlausibleSlopeDegrees),
            midLatitude = mid.latitude,
            midLongitude = mid.longitude,
        )
    }

    private fun buildAscent(a: Int, b: Int, track: SkiTrack): SkiAscent? {
        val route = track.route
        val indices = track.indices
        val t = track.t
        val dist = track.dist
        val smooth = track.smooth
        val speed = track.speed
        val config = track.config
        // Trim the lift line at the bottom and the wait after unloading at the top.
        var start = a
        while (start < b && speed[start] < config.idleSpeedMps) start++
        var end = b
        while (end > start && speed[end] < config.idleSpeedMps) end--
        if (end <= start) { start = a; end = b }

        val gain = smooth[end] - smooth[start]
        if (gain < config.minAscentGainMeters) return null
        val duration = t[end] - t[start]
        val verticalSpeed = if (duration > 0) gain / duration else 0.0
        val mid = route[indices[(start + end) / 2]]
        return SkiAscent(
            startIndex = indices[start],
            endIndex = indices[end],
            startTime = route[indices[start]].timestamp,
            endTime = route[indices[end]].timestamp,
            durationSeconds = duration.toLong(),
            distanceMeters = dist[end] - dist[start],
            verticalGainMeters = gain,
            isLift = verticalSpeed >= config.minLiftVerticalSpeedMps,
            midLatitude = mid.latitude,
            midLongitude = mid.longitude,
        )
    }

    /** Time-centred moving average of altitude over +/- [halfWindow] seconds, in O(n). */
    internal fun smoothAltitude(t: DoubleArray, alt: DoubleArray, halfWindow: Double): DoubleArray {
        val n = t.size
        val prefix = DoubleArray(n + 1)
        for (k in 0 until n) prefix[k + 1] = prefix[k] + alt[k]
        val out = DoubleArray(n)
        var lo = 0
        var hi = 0
        for (k in 0 until n) {
            while (t[lo] < t[k] - halfWindow) lo++
            if (hi < k) hi = k
            while (hi + 1 < n && t[hi + 1] <= t[k] + halfWindow) hi++
            out[k] = (prefix[hi + 1] - prefix[lo]) / (hi - lo + 1)
        }
        return out
    }

    /** Ground speed over +/- [halfWindow] seconds around each point, in O(n). */
    /**
     * Speed to take top speeds from. Speed derived from positions overshoots whenever a fix jumps,
     * so prefer the phone's own (Doppler) GPS speed when most points carry one; either way take the
     * median of three neighbours so a single bad sample cannot set the record.
     */
    internal fun peakSpeed(route: List<LocationPoint>, indices: List<Int>, local: DoubleArray): DoubleArray {
        val n = indices.size
        if (n == 0) return DoubleArray(0)
        val withSpeed = indices.count { route[it].speed?.let { v -> v.isFinite() && v >= 0 } == true }
        val useGps = withSpeed >= n * 0.8
        val raw = DoubleArray(n) { k ->
            val v = route[indices[k]].speed
            if (useGps && v != null && v.isFinite() && v >= 0) v else local[k]
        }
        return DoubleArray(n) { k ->
            if (k == 0 || k == n - 1) min(raw[k], raw[if (k == 0) min(1, n - 1) else k - 1])
            else {
                val a = raw[k - 1]; val b = raw[k]; val c = raw[k + 1]
                max(min(a, b), min(max(a, b), c))
            }
        }
    }

    internal fun localSpeed(t: DoubleArray, dist: DoubleArray, halfWindow: Double): DoubleArray {
        val n = t.size
        val out = DoubleArray(n)
        var lo = 0
        var hi = 0
        for (k in 0 until n) {
            while (t[lo] < t[k] - halfWindow) lo++
            if (hi < k) hi = k
            while (hi + 1 < n && t[hi + 1] <= t[k] + halfWindow) hi++
            // Widen a lone point so there is always an interval to measure over.
            var l = lo
            var h = hi
            if (l == h) { if (h + 1 < n) h++ else if (l > 0) l-- }
            val dt = t[h] - t[l]
            out[k] = if (dt > 0) (dist[h] - dist[l]) / dt else 0.0
        }
        return out
    }

    /** Turning points of the smoothed altitude, ignoring reversals smaller than [threshold]. */
    internal fun findPivots(s: DoubleArray, threshold: Double): List<Int> {
        val n = s.size
        val pivots = mutableListOf(0)
        var trend = 0 // -1 descending, +1 ascending, 0 not yet known
        var hi = 0
        var lo = 0
        var ext = 0
        for (k in 1 until n) {
            when (trend) {
                0 -> {
                    if (s[k] > s[hi]) hi = k
                    if (s[k] < s[lo]) lo = k
                    if (s[hi] - s[k] >= threshold) {
                        if (hi != pivots.last()) pivots.add(hi)
                        trend = -1; ext = k
                    } else if (s[k] - s[lo] >= threshold) {
                        if (lo != pivots.last()) pivots.add(lo)
                        trend = 1; ext = k
                    }
                }
                -1 -> {
                    if (s[k] < s[ext]) ext = k
                    else if (s[k] - s[ext] >= threshold) {
                        pivots.add(ext); trend = 1; ext = k
                    }
                }
                else -> {
                    if (s[k] > s[ext]) ext = k
                    else if (s[ext] - s[k] >= threshold) {
                        pivots.add(ext); trend = -1; ext = k
                    }
                }
            }
        }
        // The open segment at the end runs to the extreme reached so far, then to the last point.
        if (trend != 0 && ext != pivots.last()) pivots.add(ext)
        if (pivots.last() != n - 1) pivots.add(n - 1)
        return pivots
    }

    /** Steepest descent over any stretch of at least [SkiAnalyzerConfig.slopeWindowMeters] of travel. */
    private fun maxSlope(start: Int, end: Int, dist: DoubleArray, smooth: DoubleArray, config: SkiAnalyzerConfig): Double {
        var best = 0.0
        var j = start
        for (i in start..end) {
            if (j < i) j = i
            while (j < end && dist[j] - dist[i] < config.slopeWindowMeters) j++
            val run = dist[j] - dist[i]
            if (run < config.slopeWindowMeters) break
            val drop = smooth[i] - smooth[j]
            if (drop > 0) {
                val deg = radiansToDegrees(atan(drop / run))
                if (deg > best) best = deg
            }
        }
        return best
    }

    /**
     * Current gradient in degrees over the last [windowMeters] of travel; null while not descending
     * or when there is not enough recent track. Altitudes at both ends are averaged over a few
     * points, since single GPS altitude samples are too noisy to compare.
     */
    fun currentSlopeDegrees(route: List<LocationPoint>, windowMeters: Double = 60.0, maxLookbackPoints: Int = 600): Double? {
        val recent = mutableListOf<LocationPoint>()
        val stop = max(0, route.size - maxLookbackPoints)
        for (i in route.size - 1 downTo stop) {
            val p = route[i]
            if (!p.hasValidGpsCoordinate() || p.altitude?.isFinite() != true) continue
            recent.add(p)
            if (p.isSegmentStart) break
        }
        if (recent.size < 6) return null
        // Distance travelled back from the newest point. Altitudes are averaged over three points
        // centred on index 1 and on index k, so the run is measured between those same centres.
        val cum = DoubleArray(recent.size)
        for (k in 1 until recent.size) {
            val a = recent[k - 1]
            val b = recent[k]
            cum[k] = cum[k - 1] + LocationUtils.calculateDistance(a.latitude, a.longitude, b.latitude, b.longitude)
        }
        for (k in 2 until recent.size - 1) {
            val run = cum[k] - cum[1]
            if (run >= windowMeters) {
                val nowAlt = (recent[0].altitude!! + recent[1].altitude!! + recent[2].altitude!!) / 3.0
                val thenAlt = (recent[k - 1].altitude!! + recent[k].altitude!! + recent[k + 1].altitude!!) / 3.0
                val drop = thenAlt - nowAlt
                if (drop <= 0) return null
                return min(radiansToDegrees(atan(drop / run)), 60.0)
            }
        }
        return null
    }
}

private fun radiansToDegrees(radians: Double): Double = radians * 180.0 / PI
