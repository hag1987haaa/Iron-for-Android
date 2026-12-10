package hag1987haaa.pebble.iron.pebble

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.domain.tracker.RunStatistics
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class PebbleMetricsFormatterTest {

    @Test
    fun currentSpeedPrioritizesActiveBleCscSensor() {
        val stats = RunStatistics(
            totalDistanceMeters = 1000.0,
            totalSeconds = 600L, // overall avg = 6.0 km/h
            isBleCscActive = true,
            currentSensorSpeedKmh = 28.44
        )
        assertEquals("28.4", PebbleMetricsFormatter.calculateCurrentSpeed(stats, isMetric = true, nowEpochSeconds = 1000L))
        // 28.44 / 1.609344 = 17.67... -> 17.7 mph
        assertEquals("17.7", PebbleMetricsFormatter.calculateCurrentSpeed(stats, isMetric = false, nowEpochSeconds = 1000L))
    }

    @Test
    fun currentSpeedUsesRecentGpsWindowAndIgnoresEarlierSlowSegment() {
        val baseEpoch = 1_700_000_000L
        // 1 degree latitude ~= 111,195 m -> 0.00009 deg ~= 10 m per second (36.0 km/h)
        val route = mutableListOf<LocationPoint>()
        // Earlier slow points (outside 10s window)
        route.add(LocationPoint(latitude = 35.0, longitude = 139.0, timestamp = Instant.fromEpochSeconds(baseEpoch - 60)))
        route.add(LocationPoint(latitude = 35.0, longitude = 139.0, timestamp = Instant.fromEpochSeconds(baseEpoch - 30)))
        // Recent 10s fast points: ~10 m/s = ~36.0 km/h
        for (sec in 0..10) {
            route.add(
                LocationPoint(
                    latitude = 35.0 + sec * 0.00009,
                    longitude = 139.0,
                    timestamp = Instant.fromEpochSeconds(baseEpoch + sec)
                )
            )
        }

        val stats = RunStatistics(
            totalDistanceMeters = 500.0,
            totalSeconds = 600L, // overall avg = 3.0 km/h
            route = route
        )

        val currentSpeed = PebbleMetricsFormatter.calculateCurrentSpeed(
            stats = stats,
            isMetric = true,
            windowSeconds = 10L,
            nowEpochSeconds = baseEpoch + 10L
        ).toDouble()

        assertEquals(36.0, currentSpeed, 0.5)
    }

    @Test
    fun currentSpeedReturnsZeroWhenGpsIsStaleOrSegmentRestarted() {
        val baseEpoch = 1_700_000_000L
        val route = listOf(
            LocationPoint(latitude = 35.0, longitude = 139.0, timestamp = Instant.fromEpochSeconds(baseEpoch)),
            LocationPoint(latitude = 35.0009, longitude = 139.0, timestamp = Instant.fromEpochSeconds(baseEpoch + 10))
        )
        val stats = RunStatistics(route = route)

        // Stale by 20s (> 10 + 5) -> 0.0
        assertEquals(
            "0.0",
            PebbleMetricsFormatter.calculateCurrentSpeed(stats, isMetric = true, windowSeconds = 10L, nowEpochSeconds = baseEpoch + 30L)
        )

        // Segment restart on last point -> should not bridge across pause
        val resumedRoute = listOf(
            LocationPoint(latitude = 35.0, longitude = 139.0, timestamp = Instant.fromEpochSeconds(baseEpoch)),
            LocationPoint(latitude = 35.0009, longitude = 139.0, timestamp = Instant.fromEpochSeconds(baseEpoch + 10), isSegmentStart = true)
        )
        assertEquals(
            "0.0",
            PebbleMetricsFormatter.calculateCurrentSpeed(RunStatistics(route = resumedRoute), isMetric = true, windowSeconds = 10L, nowEpochSeconds = baseEpoch + 10L)
        )
    }

    @Test
    fun typeId25FormatsOverallAverageSpeed() {
        val stats = RunStatistics(
            totalDistanceMeters = 10_000.0,
            totalSeconds = 1800L // 20.0 km/h
        )
        val metricSettings = AppSettings().apply { isMetric = true }
        val imperialSettings = AppSettings().apply { isMetric = false }

        assertEquals("25,AVG SPD,20.0,km/h", PebbleMetricsFormatter.generateMidPageString(25, stats, metricSettings))
        assertEquals("25,AVG SPD,12.4,mph", PebbleMetricsFormatter.generateMidPageString(25, stats, imperialSettings))
    }

    @Test
    fun windowedPaceDoesNotBridgeAcrossSegmentStart() {
        val baseEpoch = 1_700_000_000L
        // Before pause at 35.0; after resume, jumped ~1 km north (segment start), then rode 10s at ~20 km/h (5.56 m/s)
        val route = mutableListOf(
            LocationPoint(latitude = 35.0, longitude = 139.0, timestamp = Instant.fromEpochSeconds(baseEpoch - 20)),
        )
        val resumedBaseLat = 35.01
        // 20.0 km/h = 5.5555... m/s; Haversine at EARTH_RADIUS_METERS=6371000 gives ~111,194.93 m/deg
        val metersPerSecond = 20.0 / 3.6
        val degPerMeter = 180.0 / (kotlin.math.PI * 6_371_000.0)
        for (sec in 0..10) {
            route.add(
                LocationPoint(
                    latitude = resumedBaseLat + sec * metersPerSecond * degPerMeter,
                    longitude = 139.0,
                    timestamp = Instant.fromEpochSeconds(baseEpoch + sec),
                    isSegmentStart = sec == 0,
                )
            )
        }

        val pace = PebbleMetricsFormatter.calculateWindowedPace(
            stats = RunStatistics(route = route),
            windowSeconds = 30L,
            isMetric = true,
        )
        // 20.0 km/h ~= 3:00/km (must NOT include the 1 km pause jump, which would yield ~0:25/km)
        val parts = pace.split(":")
        val paceSeconds = parts[0].toInt() * 60 + parts[1].toInt()
        kotlin.test.assertTrue(paceSeconds in 179..181, "Expected ~3:00/km (180s), got $pace")
    }
}
