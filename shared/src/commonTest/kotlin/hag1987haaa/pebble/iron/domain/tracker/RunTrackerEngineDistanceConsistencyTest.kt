package hag1987haaa.pebble.iron.domain.tracker

import hag1987haaa.pebble.iron.domain.location.LocationTracker
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.util.LocationUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.math.cos
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class ControllableLocationTracker : LocationTracker {
    val flow = MutableSharedFlow<LocationPoint>(extraBufferCapacity = 256)
    override fun startTracking(): Flow<LocationPoint> = flow
    override fun stopTracking() {}
}

class RunTrackerEngineDistanceConsistencyTest {

    private val baseLat = 35.6812
    private val baseLon = 139.7671
    private val metersPerDegLat = 111_320.0
    private val metersPerDegLon = 111_320.0 * cos(baseLat * kotlin.math.PI / 180.0)

    private var activeScope: CoroutineScope? = null

    @AfterTest
    fun tearDown() {
        activeScope?.cancel()
        activeScope = null
        RunState.setStatus(RunStatus.IDLE)
        RunState.updateStats(RunStatistics())
    }

    private fun pointAt(
        northMeters: Double,
        eastMeters: Double,
        timestampMs: Long,
        accuracy: Double = 20.0,
        speed: Double = 5.5,
        heartRate: Int? = null,
    ): LocationPoint = LocationPoint(
        latitude = baseLat + northMeters / metersPerDegLat,
        longitude = baseLon + eastMeters / metersPerDegLon,
        altitude = 20.0,
        speed = speed,
        accuracy = accuracy,
        heartRate = heartRate,
        timestamp = Instant.fromEpochMilliseconds(timestampMs),
    )

    private fun sumRouteDistanceMeters(route: List<LocationPoint>): Double {
        var sum = 0.0
        for (i in 1 until route.size) {
            val prev = route[i - 1]
            val cur = route[i]
            if (cur.isSegmentStart) continue
            sum += LocationUtils.calculateDistance(
                prev.latitude,
                prev.longitude,
                cur.latitude,
                cur.longitude,
            )
        }
        return sum
    }

    private suspend fun waitUntil(timeoutMs: Long = 2_000L, predicate: () -> Boolean) {
        val deadline = Clock.System.now().toEpochMilliseconds() + timeoutMs
        while (!predicate() && Clock.System.now().toEpochMilliseconds() < deadline) {
            delay(10)
        }
    }

    @Test
    fun cyclingWithGpsJitterKeepsRouteDistanceAlignedWithTotalDistance() = runBlocking {
        val tracker = ControllableLocationTracker()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        activeScope = scope
        val engine = RunTrackerEngine(
            locationTracker = tracker,
            pebbleMessenger = FakePebbleMessenger(),
            appSettings = AppSettings(),
            scope = scope,
        )

        engine.setActivityType(ActivityType.CYCLING)
        engine.prepare()

        val t0 = Clock.System.now().toEpochMilliseconds()
        // Initial fix so engine enters READY
        tracker.flow.emit(pointAt(0.0, 0.0, t0 - 1_000L, accuracy = 18.0))
        waitUntil { engine.statistics.value.hasGpsFix }

        engine.start()
        waitUntil { engine.statistics.value.status == RunStatus.ACTIVE }

        // Simulate 40 seconds of ~20 km/h (5.5 m/s) cycling with lateral GPS jitter & varying accuracy
        // Noise floor at accuracy=20m is 7.0m, so many 1s fixes stay below floor until the next second.
        val sampleCount = 40
        for (sec in 0 until sampleCount) {
            val north = sec * 5.5
            val eastJitter = if (sec % 2 == 0) 3.0 else -3.0
            val acc = if (sec % 3 == 0) 24.0 else 16.0
            tracker.flow.emit(
                pointAt(
                    northMeters = north,
                    eastMeters = eastJitter,
                    timestampMs = t0 + sec * 1_000L,
                    accuracy = acc,
                    speed = 5.5,
                    heartRate = 140 + (sec % 5),
                )
            )
        }

        waitUntil { engine.statistics.value.route.size == sampleCount }

        val stats = engine.statistics.value
        val routeDistance = sumRouteDistanceMeters(stats.route)

        assertEquals(sampleCount, stats.route.size)
        assertTrue(stats.totalDistanceMeters > 150.0, "Expected realistic cycling distance, got ${stats.totalDistanceMeters}")
        assertEquals(
            stats.totalDistanceMeters,
            routeDistance,
            0.01,
            "Route point-to-point distance ($routeDistance) must match totalDistanceMeters (${stats.totalDistanceMeters})",
        )
        // Sensor telemetry on sub-threshold points is still preserved at 1Hz
        assertTrue(stats.route.all { it.heartRate != null })

        engine.discard()
    }

    @Test
    fun stationaryGpsDriftProducesZeroRouteDistanceAndZeroTotalDistance() = runBlocking {
        val tracker = ControllableLocationTracker()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        activeScope = scope
        val engine = RunTrackerEngine(
            locationTracker = tracker,
            pebbleMessenger = FakePebbleMessenger(),
            appSettings = AppSettings(),
            scope = scope,
        )

        engine.setActivityType(ActivityType.CYCLING)
        engine.prepare()

        val t0 = Clock.System.now().toEpochMilliseconds()
        tracker.flow.emit(pointAt(0.0, 0.0, t0 - 1_000L, accuracy = 8.0, speed = 0.0))
        waitUntil { engine.statistics.value.hasGpsFix }

        engine.start()
        waitUntil { engine.statistics.value.status == RunStatus.ACTIVE }

        // 15 seconds of stationary GPS drift within the stationary radius
        val driftSamples = 15
        for (sec in 0 until driftSamples) {
            val north = if (sec % 2 == 0) 2.5 else -2.5
            val east = if (sec % 3 == 0) 2.0 else -2.0
            tracker.flow.emit(
                pointAt(
                    northMeters = north,
                    eastMeters = east,
                    timestampMs = t0 + sec * 1_000L,
                    accuracy = 8.0,
                    speed = 0.1,
                )
            )
        }

        waitUntil { engine.statistics.value.route.size == driftSamples }

        val stats = engine.statistics.value
        val routeDistance = sumRouteDistanceMeters(stats.route)

        assertEquals(0.0, stats.totalDistanceMeters, 0.001)
        assertEquals(0.0, routeDistance, 0.001)

        engine.discard()
    }
}
