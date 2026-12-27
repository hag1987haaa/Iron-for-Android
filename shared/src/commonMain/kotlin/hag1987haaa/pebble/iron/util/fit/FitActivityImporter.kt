package hag1987haaa.pebble.iron.util.fit

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.CalorieProfile
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.model.hasValidGpsRoute
import hag1987haaa.pebble.iron.util.HealthUtils
import kotlinx.datetime.Instant
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Turns a FIT activity file from a bike computer or watch (e.g. a Bryton Rider) into an
 * Iron [RunActivity], so rides recorded elsewhere get Iron's detail screen and go to
 * Health Connect like any other workout.
 */
object FitActivityImporter {

    // FIT global message numbers and field numbers used here (FIT SDK profile).
    private const val MSG_FILE_ID = 0
    private const val MSG_SPORT = 12
    private const val MSG_SESSION = 18
    private const val MSG_RECORD = 20
    private const val MSG_EVENT = 21

    private const val SEMICIRCLES_TO_DEGREES = 180.0 / 2147483648.0

    /** Manufacturer id of Bryton in the FIT profile. */
    const val MANUFACTURER_BRYTON = 267

    data class Summary(
        val sport: Int?,
        val subSport: Int?,
        val manufacturer: Int?,
        val startTime: Instant,
        val endTime: Instant,
        /** Moving (timer) time, pauses excluded. */
        val timerSeconds: Long,
        val distanceMeters: Double,
        val calories: Double?,
        val avgHeartRate: Double?,
        val maxHeartRate: Double?,
        val avgCadence: Double?,
        val maxCadence: Double?,
        val avgPower: Double?,
        val maxPower: Double?,
        val totalAscentMeters: Double?,
        val route: List<LocationPoint>,
    )

    sealed class ParseResult {
        data class Success(val summary: Summary) : ParseResult()
        data class Failure(val reason: Reason) : ParseResult()
    }

    enum class Reason { NOT_FIT, NO_ACTIVITY_DATA, CORRUPT }

    fun parse(bytes: ByteArray): ParseResult {
        if (!FitDecoder.isFit(bytes)) return ParseResult.Failure(Reason.NOT_FIT)
        val messages = try {
            FitDecoder.decode(bytes)
        } catch (e: FitDecoder.FitFormatException) {
            return ParseResult.Failure(Reason.CORRUPT)
        } catch (e: IndexOutOfBoundsException) {
            return ParseResult.Failure(Reason.CORRUPT)
        }
        return summarize(messages)?.let { ParseResult.Success(it) }
            ?: ParseResult.Failure(Reason.NO_ACTIVITY_DATA)
    }

    private fun summarize(messages: List<FitDecoder.Message>): Summary? {
        var manufacturer: Int? = null
        var sport: Int? = null
        var subSport: Int? = null
        val sessions = ArrayList<FitDecoder.Message>()
        val route = ArrayList<LocationPoint>()

        var timerRunning = true
        var segmentStartPending = false
        var lastRecordSec = Long.MIN_VALUE
        var lastRecordDistance: Double? = null
        var firstRecordDistance: Double? = null

        for (m in messages) {
            when (m.globalNumber) {
                MSG_FILE_ID -> if (manufacturer == null) manufacturer = m.int(1)
                MSG_SPORT -> {
                    if (sport == null) sport = m.int(0)
                    if (subSport == null) subSport = m.int(1)
                }
                MSG_SESSION -> sessions.add(m)
                MSG_EVENT -> if (m.int(0) == 0) { // timer event
                    when (m.int(1)) {
                        0 -> { // start
                            if (!timerRunning && route.isNotEmpty()) segmentStartPending = true
                            timerRunning = true
                        }
                        1, 4 -> timerRunning = false // stop, stop_all
                    }
                }
                MSG_RECORD -> {
                    if (!timerRunning) continue
                    val sec = m.unixSeconds() ?: continue
                    if (sec < lastRecordSec) continue // out of order: keep the route monotonic
                    lastRecordSec = sec
                    val lat = m.long(0)?.let { it * SEMICIRCLES_TO_DEGREES }
                    val lon = m.long(1)?.let { it * SEMICIRCLES_TO_DEGREES }
                    val altitude = (m.double(78) ?: m.double(2))?.let { it / 5.0 - 500.0 }
                    val speed = (m.double(73) ?: m.double(6))?.let { it / 1000.0 }
                    val hasPosition = lat != null && lon != null
                    m.double(5)?.let { d ->
                        val meters = d / 100.0
                        if (firstRecordDistance == null) firstRecordDistance = meters
                        lastRecordDistance = meters
                    }
                    route.add(
                        LocationPoint(
                            latitude = if (hasPosition) lat!! else 0.0,
                            longitude = if (hasPosition) lon!! else 0.0,
                            altitude = altitude,
                            speed = speed,
                            heartRate = m.int(3)?.takeIf { it in 25..240 },
                            cadence = m.int(4),
                            power = m.int(7)?.takeIf { it in 0..3000 },
                            // Without a GPS fix the speed came from a wheel sensor.
                            sensorSpeed = if (hasPosition) null else speed,
                            timestamp = Instant.fromEpochSeconds(sec),
                            isSegmentStart = segmentStartPending,
                        )
                    )
                    segmentStartPending = false
                }
            }
        }

        if (route.isEmpty() && sessions.isEmpty()) return null

        val firstSession = sessions.firstOrNull()
        if (sport == null) sport = firstSession?.int(5)
        if (subSport == null) subSport = firstSession?.int(6)

        val sessionStart = sessions.mapNotNull { it.unixSeconds(2) }.minOrNull()
        val startSec = listOfNotNull(sessionStart, route.firstOrNull()?.timestamp?.epochSeconds).minOrNull()
            ?: return null
        val sessionEnd = sessions.mapNotNull { s ->
            val start = s.unixSeconds(2) ?: return@mapNotNull null
            s.double(7)?.let { start + (it / 1000.0).toLong() }
        }.maxOrNull()
        val endSec = listOfNotNull(sessionEnd, route.lastOrNull()?.timestamp?.epochSeconds, startSec + 1).max()

        fun sumSessions(field: Int, scale: Double): Double? =
            sessions.mapNotNull { it.double(field) }.takeIf { it.isNotEmpty() }?.sum()?.div(scale)

        val timerSeconds = sumSessions(8, 1000.0)?.toLong()
            ?: movingSecondsFromRoute(route)
        val distance = sumSessions(9, 100.0)
            ?: lastRecordDistance?.let { it - (firstRecordDistance ?: 0.0) }
            ?: 0.0

        val hr = route.mapNotNull { it.heartRate }
        val cad = route.mapNotNull { it.cadence }.filter { it > 0 }
        val pwr = route.mapNotNull { it.power }

        return Summary(
            sport = sport,
            subSport = subSport,
            manufacturer = manufacturer,
            startTime = Instant.fromEpochSeconds(startSec),
            endTime = Instant.fromEpochSeconds(endSec),
            timerSeconds = timerSeconds.coerceAtLeast(0),
            distanceMeters = distance.coerceAtLeast(0.0),
            calories = sumSessions(11, 1.0)?.takeIf { it > 0 },
            avgHeartRate = firstSession?.double(16) ?: hr.takeIf { it.isNotEmpty() }?.average(),
            maxHeartRate = firstSession?.double(17) ?: hr.maxOrNull()?.toDouble(),
            avgCadence = firstSession?.double(18) ?: cad.takeIf { it.isNotEmpty() }?.average(),
            maxCadence = firstSession?.double(19) ?: cad.maxOrNull()?.toDouble(),
            avgPower = firstSession?.double(20) ?: pwr.takeIf { it.isNotEmpty() }?.average(),
            maxPower = firstSession?.double(21) ?: pwr.maxOrNull()?.toDouble(),
            totalAscentMeters = sumSessions(22, 1.0),
            route = route,
        )
    }

    /** Moving time when the file has no session summary: gaps over 10 s count as pauses. */
    private fun movingSecondsFromRoute(route: List<LocationPoint>): Long {
        var total = 0L
        for (i in 1 until route.size) {
            if (route[i].isSegmentStart) continue
            val dt = route[i].timestamp.epochSeconds - route[i - 1].timestamp.epochSeconds
            if (dt in 1..10) total += dt
        }
        return total
    }

    /**
     * Iron activity type for a FIT sport/sub-sport. Exact sub-sport matches win (indoor
     * cycling, MTB, treadmill, trail running), then the sport's generic type. Rides with no
     * position at all are treated as indoor. Unknown sports fall back to cycling, the usual
     * case for bike-computer files; the type can be changed on the detail screen.
     */
    fun activityTypeFor(sport: Int?, subSport: Int?, hasGps: Boolean): ActivityType {
        val defs = ActivityType.entries.filter { it != ActivityType.HR_ONLY }.map { it to WorkoutTypeRegistry.getDefinition(it) }
        val type = when {
            sport == null -> ActivityType.CYCLING
            else -> defs.firstOrNull { (_, d) -> d.fitSport == sport && subSport != null && subSport != 0 && d.fitSubSport == subSport }?.first
                ?: defs.firstOrNull { (_, d) -> d.fitSport == sport && d.fitSubSport == 0 }?.first
                ?: defs.firstOrNull { (_, d) -> d.fitSport == sport }?.first
                ?: ActivityType.OTHER
        }
        return if (!hasGps && type == ActivityType.CYCLING) ActivityType.INDOOR_CYCLING else type
    }

    fun toRunActivity(summary: Summary, profile: CalorieProfile): RunActivity {
        val hasGps = summary.route.hasValidGpsRoute()
        val type = activityTypeFor(summary.sport, summary.subSport, hasGps)
        val duration = summary.timerSeconds.takeIf { it > 0 }
            ?: (summary.endTime.epochSeconds - summary.startTime.epochSeconds)
        val calories = summary.calories ?: HealthUtils.calculateCalories(
            type = type,
            profile = profile,
            durationSeconds = duration,
            distanceMeters = summary.distanceMeters,
            elevationGainMeters = summary.totalAscentMeters ?: 0.0,
            avgHeartRate = summary.avgHeartRate,
        )
        return RunActivity(
            type = type,
            startTime = summary.startTime,
            endTime = summary.endTime,
            distanceMeters = summary.distanceMeters,
            durationSeconds = duration,
            averagePaceSecondsPerKm = if (summary.distanceMeters > 0) duration / (summary.distanceMeters / 1000.0) else 0.0,
            calories = calories,
            avgHeartRate = summary.avgHeartRate,
            maxHeartRate = summary.maxHeartRate,
            avgCadence = summary.avgCadence,
            maxCadence = summary.maxCadence,
            avgPower = summary.avgPower,
            maxPower = summary.maxPower,
            elevationGain = summary.totalAscentMeters,
            route = summary.route,
        ).withSanitizedTimestamps()
    }

    // --- Matching against workouts already in Iron ---

    private fun RunActivity.endOrStart(): Instant = endTime ?: Instant.fromEpochSeconds(startTime.epochSeconds + durationSeconds)

    /** Share of the shorter workout that the two overlap in time, 0..1. */
    fun overlapFraction(a: RunActivity, b: RunActivity): Double {
        val start = max(a.startTime.epochSeconds, b.startTime.epochSeconds)
        val end = min(a.endOrStart().epochSeconds, b.endOrStart().epochSeconds)
        if (end <= start) return 0.0
        val shorter = min(
            a.endOrStart().epochSeconds - a.startTime.epochSeconds,
            b.endOrStart().epochSeconds - b.startTime.epochSeconds,
        ).coerceAtLeast(1)
        return (end - start).toDouble() / shorter
    }

    /** The same file imported before: same start (±60 s) and distance (±2%). */
    fun isSameRide(imported: RunActivity, existing: RunActivity): Boolean {
        if (abs(imported.startTime.epochSeconds - existing.startTime.epochSeconds) > 60) return false
        val d = max(imported.distanceMeters, existing.distanceMeters)
        return d < 1.0 || abs(imported.distanceMeters - existing.distanceMeters) / d <= 0.02
    }

    data class HeartRateMerge(
        /** The imported ride with heart-rate gaps filled. */
        val run: RunActivity,
        /** Heart Rate Only recordings used up by this ride; safe to delete. */
        val consumed: List<RunActivity>,
    )

    /**
     * Merges Heart Rate Only recordings ([ActivityType.HR_ONLY], full details with route) into
     * [imported] without asking. A recording is reported as consumed only when the ride covers at
     * least [consumeCoverage] of it, so one that spans two bike-computer files can fill both.
     */
    fun mergeHeartRateOnly(imported: RunActivity, recordings: List<RunActivity>, consumeCoverage: Double = 0.8): HeartRateMerge {
        var run = imported
        val consumed = mutableListOf<RunActivity>()
        for (rec in recordings.filter { it.type == ActivityType.HR_ONLY }.sortedBy { it.startTime }) {
            val start = max(imported.startTime.epochSeconds, rec.startTime.epochSeconds)
            val end = min(imported.endOrStart().epochSeconds, rec.endOrStart().epochSeconds)
            if (end <= start) continue
            run = withHeartRateFrom(run, rec)
            val recLength = (rec.endOrStart().epochSeconds - rec.startTime.epochSeconds).coerceAtLeast(1)
            if ((end - start).toDouble() / recLength >= consumeCoverage) consumed += rec
        }
        return HeartRateMerge(run, consumed)
    }

    /** Workouts in Iron that cover mostly the same time as [imported]. */
    fun findOverlapping(imported: RunActivity, existing: List<RunActivity>): List<RunActivity> =
        existing.filter { it.id != imported.id && overlapFraction(imported, it) >= 0.5 }

    /**
     * Fills heart-rate gaps in [route] from another recording of the same workout (e.g. the
     * Pebble heart rate Iron recorded while the bike computer recorded the ride), using the
     * nearest sample within [maxOffsetSeconds]. Points that already have a heart rate keep it.
     */
    fun fillHeartRateGaps(route: List<LocationPoint>, source: List<LocationPoint>, maxOffsetSeconds: Long = 5): List<LocationPoint> {
        val samples = source.filter { it.heartRate != null }.sortedBy { it.timestamp }
        if (samples.isEmpty()) return route
        val times = LongArray(samples.size) { samples[it].timestamp.epochSeconds }
        return route.map { p ->
            if (p.heartRate != null) return@map p
            val t = p.timestamp.epochSeconds
            var idx = times.binarySearch(t)
            if (idx < 0) idx = -idx - 1
            val candidates = listOfNotNull(idx.takeIf { it < times.size }, (idx - 1).takeIf { it >= 0 })
            val best = candidates.minByOrNull { abs(times[it] - t) } ?: return@map p
            if (abs(times[best] - t) <= maxOffsetSeconds) p.copy(heartRate = samples[best].heartRate) else p
        }
    }

    /** [run] with its heart rate gaps filled from [other], and heart-rate totals refreshed. */
    fun withHeartRateFrom(run: RunActivity, other: RunActivity): RunActivity {
        val filled = fillHeartRateGaps(run.route, other.route)
        val before = run.route.count { it.heartRate != null }
        val hr = filled.mapNotNull { it.heartRate }
        if (hr.size == before || hr.isEmpty()) return run
        return run.copy(
            route = filled,
            avgHeartRate = hr.average(),
            maxHeartRate = hr.max().toDouble(),
        )
    }
}
