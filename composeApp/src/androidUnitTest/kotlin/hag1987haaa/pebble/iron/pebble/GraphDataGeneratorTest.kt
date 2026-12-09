package hag1987haaa.pebble.iron.pebble

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.domain.tracker.RunStatistics
import hag1987haaa.pebble.iron.domain.tracker.RunStatus
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GraphDataGeneratorTest {

    @Test
    fun distanceBasedPaceGraphExcludesPauseDuration() {
        val base = 1_700_000_000L
        // 0.0009 deg lat ~= 100m. Move 100m in 20s, pause for 300s, then move 100m in 20s (total 200m in 40s active).
        val route = listOf(
            LocationPoint(latitude = 35.0000, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base)),
            LocationPoint(latitude = 35.0009, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 20)),
            // Resumed after 5-minute (300s) pause
            LocationPoint(latitude = 35.0009, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 320), isSegmentStart = true),
            LocationPoint(latitude = 35.0018, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 340)),
        )
        val stats = RunStatistics(
            startTime = Instant.fromEpochSeconds(base),
            totalDistanceMeters = 200.0,
            totalSeconds = 40L,
            status = RunStatus.ACTIVE,
            route = route,
        )
        val settings = AppSettings()

        val csv = GraphDataGenerator.generateUnifiedGraph(stats, typeId = 0, settings = settings)
        // Format: "0,PACE(/km),X:200m,MAX,MIN,<bucket0>,..."
        val values = csv.split(",").drop(5).map { it.toInt() }
        // Must be ~40s (NOT 340s which would include the 300s pause)
        assertTrue(values.first() in 38..42, "Expected ~40s active duration for 200m bucket, got $values (csv=$csv)")
    }

    @Test
    fun timeBasedGraphUsesActiveElapsedTimeAndPreservesPostPauseData() {
        val base = 1_700_000_000L
        // 60s active at HR 140, then 600s (10 min) pause, then 60s active at HR 160 -> total active = 120s (2 min)
        val route = listOf(
            LocationPoint(latitude = 35.0, longitude = 139.0, heartRate = 140, timestamp = Instant.fromEpochSeconds(base)),
            LocationPoint(latitude = 35.0, longitude = 139.0, heartRate = 140, timestamp = Instant.fromEpochSeconds(base + 60)),
            LocationPoint(latitude = 35.0, longitude = 139.0, heartRate = 160, timestamp = Instant.fromEpochSeconds(base + 660), isSegmentStart = true),
            LocationPoint(latitude = 35.0, longitude = 139.0, heartRate = 160, timestamp = Instant.fromEpochSeconds(base + 720)),
        )
        val stats = RunStatistics(
            startTime = Instant.fromEpochSeconds(base),
            totalDistanceMeters = 500.0,
            totalSeconds = 120L,
            heartRates = listOf(140, 160),
            status = RunStatus.ACTIVE,
            route = route,
        )
        val settings = AppSettings()

        val csv = GraphDataGenerator.generateUnifiedGraph(stats, typeId = 4, settings = settings)
        val values = csv.split(",").drop(5).map { it.toInt() }
        // Bucket 0 (0-1min active) = 140 bpm, Bucket 1 (1-2min active) = 160 bpm (NOT dropped by the 10-min pause)
        assertEquals(140, values[0], "First active minute should be 140 bpm (csv=$csv)")
        assertEquals(160, values[1], "Second active minute after 10m pause should be 160 bpm (csv=$csv)")
    }
}
