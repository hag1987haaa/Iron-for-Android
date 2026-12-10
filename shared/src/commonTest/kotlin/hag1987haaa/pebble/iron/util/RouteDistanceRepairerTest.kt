package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import kotlinx.datetime.Instant
import kotlin.math.abs
import kotlin.math.cos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RouteDistanceRepairerTest {
    private val baseLat = 35.6812
    private val baseLon = 139.7671
    private val metersPerDegLat = 111_320.0
    private val metersPerDegLon = 111_320.0 * cos(baseLat * kotlin.math.PI / 180.0)

    private fun pt(
        northMeters: Double,
        eastMeters: Double,
        sec: Long,
        altitude: Double = 25.0,
        speed: Double? = 5.5,
        heartRate: Int? = 145,
        isSegmentStart: Boolean = false,
    ): LocationPoint = LocationPoint(
        latitude = baseLat + northMeters / metersPerDegLat,
        longitude = baseLon + eastMeters / metersPerDegLon,
        altitude = altitude,
        speed = speed,
        heartRate = heartRate,
        timestamp = Instant.fromEpochSeconds(1_700_000_000L + sec),
        isSegmentStart = isSegmentStart,
    )

    @Test
    fun cleanRouteDoesNotTriggerDiscrepancy() {
        // 100s at 5.5 m/s straight north = 550m
        val route = (0L..100L).map { sec -> pt(northMeters = sec * 5.5, eastMeters = 0.0, sec = sec) }
        val actualDist = RouteDistanceRepairer.calculateRouteDistanceMeters(route)

        assertFalse(RouteDistanceRepairer.hasSignificantDiscrepancy(actualDist, route))
        assertFalse(RouteDistanceRepairer.hasSignificantDiscrepancy(actualDist * 0.98, route))
    }

    @Test
    fun jitteredCyclingRouteTriggersDiscrepancyAndRepairsWithoutDroppingPointsOrTelemetry() {
        // True forward travel: 200s * 5.5 m/s = 1100m, plus +/-4m alternating lateral GPS jitter
        val route = (0L..200L).map { sec ->
            val eastJitter = if (sec % 2L == 0L) 4.0 else -4.0
            pt(
                northMeters = sec * 5.5,
                eastMeters = eastJitter,
                sec = sec,
                altitude = 20.0 + sec * 0.1,
                speed = 5.5,
                heartRate = 140 + (sec % 10).toInt(),
            )
        }
        val targetDist = 1100.0
        val rawDist = RouteDistanceRepairer.calculateRouteDistanceMeters(route)
        assertTrue(rawDist > targetDist * 1.4, "Expected inflated raw distance, got $rawDist")
        assertTrue(RouteDistanceRepairer.hasSignificantDiscrepancy(targetDist, route))

        val result = RouteDistanceRepairer.repairRoute(route, targetDist)

        // Point count and every non-coordinate telemetry field remain intact
        assertEquals(route.size, result.repairedRoute.size)
        for (i in route.indices) {
            assertEquals(route[i].timestamp, result.repairedRoute[i].timestamp)
            assertEquals(route[i].altitude, result.repairedRoute[i].altitude)
            assertEquals(route[i].heartRate, result.repairedRoute[i].heartRate)
            assertTrue(result.repairedRoute[i].latitude != 0.0 && result.repairedRoute[i].longitude != 0.0)
        }

        val verifiedDist = RouteDistanceRepairer.calculateRouteDistanceMeters(result.repairedRoute)
        assertEquals(result.repairedRouteDistanceMeters, verifiedDist, 0.01)
        assertTrue(
            abs(verifiedDist - targetDist) / targetDist < 0.03,
            "Repaired distance ($verifiedDist) should converge close to target ($targetDist)",
        )
        assertFalse(RouteDistanceRepairer.hasSignificantDiscrepancy(targetDist, result.repairedRoute))
    }

    @Test
    fun preservesPauseSegmentBoundariesAndGpsLessPoints() {
        val route = listOf(
            pt(0.0, 0.0, sec = 0),
            pt(5.5, 4.0, sec = 1),
            pt(11.0, -4.0, sec = 2),
            // GPS-less HR backfill point
            LocationPoint(
                latitude = 0.0,
                longitude = 0.0,
                heartRate = 135,
                timestamp = Instant.fromEpochSeconds(1_700_000_003L),
            ),
            // Resumed 60s later, 500m away (must not bridge distance across pause)
            pt(500.0, 0.0, sec = 63, isSegmentStart = true),
            pt(510.0, 0.0, sec = 64),
        )

        val result = RouteDistanceRepairer.repairRoute(route, targetDistanceMeters = 21.0)
        assertEquals(route.size, result.repairedRoute.size)
        assertEquals(0.0, result.repairedRoute[3].latitude)
        assertEquals(0.0, result.repairedRoute[3].longitude)
        assertEquals(135, result.repairedRoute[3].heartRate)
        assertTrue(result.repairedRoute[4].isSegmentStart)
        assertTrue(result.repairedRouteDistanceMeters < 50.0, "Pause jump must not be counted")
    }
}
