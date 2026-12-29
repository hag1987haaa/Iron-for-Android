package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import kotlinx.datetime.Instant
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkiRunAnalyzerTest {

    /** Builds a 1 Hz track by moving north/south and up/down in legs. */
    private class TrackBuilder(seed: Int = 7, private val altNoise: Double = 3.0) {
        private val rnd = Random(seed)
        private var lat = 46.0
        private val lon = 7.0
        private var alt = 1500.0
        private var tMs = 1_700_000_000_000L
        val points = mutableListOf<LocationPoint>()

        private fun emit() {
            val noisy = alt + (rnd.nextDouble() * 2 - 1) * altNoise
            points.add(
                LocationPoint(
                    latitude = lat, longitude = lon, altitude = noisy,
                    timestamp = Instant.fromEpochMilliseconds(tMs),
                )
            )
            tMs += 1000
        }

        /** Moves [seconds] at [groundSpeed] m/s with [verticalSpeed] m/s (negative = down). */
        fun leg(seconds: Int, groundSpeed: Double, verticalSpeed: Double, northward: Boolean = true): TrackBuilder {
            repeat(seconds) {
                val metersPerDegLat = 111_320.0
                lat += (if (northward) 1 else -1) * groundSpeed / metersPerDegLat
                alt += verticalSpeed
                emit()
            }
            return this
        }

        fun idle(seconds: Int): TrackBuilder = leg(seconds, 0.0, 0.0)
    }

    private fun approx(expected: Double, actual: Double, tolerance: Double, what: String) {
        assertTrue(abs(expected - actual) <= tolerance, "$what: expected $expected ± $tolerance, was $actual")
    }

    @Test
    fun splitsADayIntoRunsAndDiscardsLifts() {
        val track = TrackBuilder()
            .idle(30)
            .leg(300, groundSpeed = 4.0, verticalSpeed = 1.0)       // chairlift: +300 m over 1200 m
            .idle(60)                                                 // strapping in at the top
            .leg(150, groundSpeed = 10.0, verticalSpeed = -2.0, northward = false) // run 1: -300 m over 1500 m
            .idle(120)                                                // lift line
            .leg(250, groundSpeed = 4.0, verticalSpeed = 1.0)         // lift: +250 m
            .idle(30)
            .leg(100, groundSpeed = 12.0, verticalSpeed = -2.5, northward = false) // run 2: -250 m over 1200 m
            .idle(60)
            .points

        val summary = SkiRunAnalyzer.analyze(track)

        assertEquals(2, summary.runCount)
        assertEquals(2, summary.lifts.size)
        approx(300.0, summary.runs[0].verticalDropMeters, 15.0, "run 1 drop")
        approx(250.0, summary.runs[1].verticalDropMeters, 15.0, "run 2 drop")
        approx(550.0, summary.totalVerticalDropMeters, 25.0, "total drop")
        approx(1500.0, summary.runs[0].distanceMeters, 100.0, "run 1 distance")
        approx(1200.0, summary.runs[1].distanceMeters, 100.0, "run 2 distance")
        // Lift distance (2200 m) must not leak into the skied distance.
        approx(2700.0, summary.totalRunDistanceMeters, 150.0, "ski distance")
        // Idle time at the top and in the lift line is trimmed off the runs.
        approx(150.0, summary.runs[0].durationSeconds.toDouble(), 20.0, "run 1 duration")
        approx(12.0, summary.maxSpeedMps, 1.5, "max speed")
        assertEquals(1, summary.longestRun?.number)
        // atan(300/1500) ≈ 11.3°, atan(250/1200) ≈ 11.8°
        approx(11.3, summary.runs[0].avgSlopeDegrees, 1.5, "run 1 slope")
        assertTrue(summary.maxSlopeDegrees >= summary.avgSlopeDegrees)
        assertTrue(summary.maxSlopeDegrees < 25.0, "max slope implausible: ${summary.maxSlopeDegrees}")
        approx(550.0, summary.totalLiftVerticalMeters, 40.0, "lift vertical")
    }

    @Test
    fun shortUphillSkatingStaysInsideOneRun() {
        val track = TrackBuilder()
            .leg(200, 4.0, 1.0)
            .leg(60, 10.0, -2.0, northward = false)  // -120 m
            .leg(20, 3.0, 0.4, northward = false)    // +8 m of skating up a roller
            .leg(60, 10.0, -2.0, northward = false)  // -120 m
            .idle(60)
            .points

        val summary = SkiRunAnalyzer.analyze(track)
        assertEquals(1, summary.runCount)
        approx(232.0, summary.runs[0].verticalDropMeters, 20.0, "drop")
    }

    @Test
    fun slowWalkDownIsNotARun() {
        val track = TrackBuilder()
            .leg(120, 1.0, -0.5, northward = false) // -60 m at walking pace
            .points
        assertTrue(SkiRunAnalyzer.analyze(track).isEmpty)
    }

    @Test
    fun hikeUpIsAnAscentButNotALift() {
        val track = TrackBuilder()
            .leg(600, 0.8, 0.1)                     // +60 m hiking at 0.1 m/s vertical
            .leg(60, 10.0, -1.5, northward = false) // -90 m
            .points
        val summary = SkiRunAnalyzer.analyze(track)
        assertEquals(1, summary.runCount)
        assertEquals(1, summary.ascents.size)
        assertTrue(summary.lifts.isEmpty())
    }

    @Test
    fun completedRunCountWaitsForTheNextLift() {
        val onRun = TrackBuilder()
            .leg(200, 4.0, 1.0)
            .leg(100, 10.0, -2.0, northward = false)
            .points
        val summaryOnRun = SkiRunAnalyzer.analyze(onRun)
        assertEquals(1, summaryOnRun.runCount)
        assertEquals(0, SkiRunAnalyzer.completedRunCount(summaryOnRun))

        val onLift = TrackBuilder()
            .leg(200, 4.0, 1.0)
            .leg(100, 10.0, -2.0, northward = false)
            .idle(30)
            .leg(60, 4.0, 1.0)
            .points
        assertEquals(1, SkiRunAnalyzer.completedRunCount(SkiRunAnalyzer.analyze(onLift)))
    }

    @Test
    fun routesWithoutAltitudeGiveAnEmptySummary() {
        val pts = (0 until 100).map {
            LocationPoint(latitude = 46.0 + it * 1e-4, longitude = 7.0, timestamp = Instant.fromEpochMilliseconds(it * 1000L))
        }
        assertTrue(SkiRunAnalyzer.analyze(pts).isEmpty)
        assertTrue(SkiRunAnalyzer.analyze(emptyList()).isEmpty)
    }

    @Test
    fun currentSlopeWhileDescending() {
        val track = TrackBuilder(altNoise = 0.0)
            .leg(30, 10.0, -10.0 * sin(20.0 * PI / 180) / cos(20.0 * PI / 180), northward = false) // 20° pitch
            .points
        val slope = assertNotNull(SkiRunAnalyzer.currentSlopeDegrees(track))
        approx(20.0, slope, 1.0, "current slope")

        val climbing = TrackBuilder(altNoise = 0.0).leg(30, 4.0, 1.0).points
        assertNull(SkiRunAnalyzer.currentSlopeDegrees(climbing))
    }

    @Test
    fun noisyFullDayIsCountedRunForRun() {
        val b = TrackBuilder(seed = 42, altNoise = 8.0)
        repeat(20) {
            b.idle(90)                                   // lift line
            b.leg(420, 4.5, 0.9)                         // ~380 m chairlift, 7 minutes
            b.idle(20)
            b.leg(200, 9.0, -1.9, northward = false)     // ~380 m run
        }
        val track = b.points
        assertTrue(track.size > 14_000)
        val summary = SkiRunAnalyzer.analyze(track)
        assertEquals(20, summary.runCount)
        assertEquals(20, summary.lifts.size)
        approx(20 * 380.0, summary.totalVerticalDropMeters, 20 * 20.0, "day drop")
        approx(20 * 1800.0, summary.totalRunDistanceMeters, 20 * 120.0, "day ski distance")
    }

    @Test
    fun keepsASlowRunWithLongStops() {
        // A lesson-pace descent: 300 m down, but half the time spent standing around.
        val b = TrackBuilder().idle(20).leg(300, 4.0, 1.0).idle(30)
        repeat(6) {
            b.leg(60, 2.5, -0.85, northward = false)  // slow skiing, about 5.6 mph
            b.idle(90)                                 // waiting
        }
        b.idle(30).leg(300, 4.0, 1.0).idle(20)
        val summary = SkiRunAnalyzer.analyze(b.points)
        assertEquals(1, summary.runCount, "the slow run must count")
        approx(300.0, summary.runs[0].verticalDropMeters, 25.0, "slow run drop")
        assertEquals(2, summary.lifts.size)
    }

    @Test
    fun topSpeedIgnoresASingleGpsSpike() {
        val points = TrackBuilder().idle(20).leg(300, 4.0, 1.0).idle(30)
            .leg(150, 12.0, -2.0, northward = false).idle(30).points
            .map { it.copy(speed = if (it.altitude != null) 12.0 else null) }
            .toMutableList()
        // One glitched fix: the position jumps 150 m and the phone reports 45 m/s.
        val mid = points.size - 100
        points[mid] = points[mid].copy(latitude = points[mid].latitude + 150 / 111_320.0, speed = 45.0)
        val run = SkiRunAnalyzer.analyze(points).runs.single()
        assertTrue(run.maxSpeedMps < 14.0, "max speed ${run.maxSpeedMps} should ignore the spike")
    }
}
