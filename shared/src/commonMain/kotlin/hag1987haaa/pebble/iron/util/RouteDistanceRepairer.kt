package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import kotlin.math.abs

data class RouteRepairResult(
    val repairedRoute: List<LocationPoint>,
    val originalRouteDistanceMeters: Double,
    val repairedRouteDistanceMeters: Double,
    val targetDistanceMeters: Double,
    val appliedNoiseFloorMeters: Double,
)

/**
 * Repairs legacy workout routes recorded before route coordinates were aligned with the
 * distance anchor in RunTrackerEngine.
 *
 * Points are never deleted and coordinates are never zeroed; instead, sub-threshold jitter
 * and stationary drift points are anchored to the last accepted GPS coordinate while keeping
 * every 1Hz timestamp, heart rate, cadence, power, and altitude sample intact.
 */
object RouteDistanceRepairer {
    const val PAUSE_GAP_MS = 10_000L
    const val MIN_RECORDED_DISTANCE_METERS = 100.0
    const val MIN_DISCREPANCY_RATIO = 1.05
    const val ALT_DISCREPANCY_RATIO = 1.03
    const val ALT_DISCREPANCY_METERS = 100.0

    private const val MIN_NOISE_FLOOR_METERS = 2.0
    private const val MAX_NOISE_FLOOR_METERS = 15.0
    private const val COARSE_STEP_METERS = 0.5
    private const val FINE_STEP_METERS = 0.1
    private const val STATIONARY_SPEED_MPS = 0.35
    private const val MAX_STATIONARY_RADIUS_METERS = 10.0

    /**
     * Computes the cumulative GPS distance along [route], skipping pause/segment boundaries.
     */
    fun calculateRouteDistanceMeters(route: List<LocationPoint>): Double {
        var total = 0.0
        var prevValid: LocationPoint? = null
        for (pt in route) {
            if (!pt.hasValidGpsCoordinate()) continue
            val prev = prevValid
            if (prev != null) {
                val dtMs = pt.timestamp.toEpochMilliseconds() - prev.timestamp.toEpochMilliseconds()
                val isPauseBoundary = pt.isSegmentStart || dtMs >= PAUSE_GAP_MS
                if (!isPauseBoundary) {
                    val d = LocationUtils.calculateDistance(
                        prev.latitude,
                        prev.longitude,
                        pt.latitude,
                        pt.longitude,
                    )
                    if (d.isFinite() && d > 0.0) {
                        total += d
                    }
                }
            }
            prevValid = pt
        }
        return total
    }

    /**
     * Returns true when [route]'s point-to-point distance significantly exceeds the recorded
     * [recordedDistanceMeters], indicating unanchored GPS jitter in legacy recordings.
     */
    fun hasSignificantDiscrepancy(
        recordedDistanceMeters: Double,
        route: List<LocationPoint>,
    ): Boolean {
        if (!recordedDistanceMeters.isFinite() || recordedDistanceMeters < MIN_RECORDED_DISTANCE_METERS) {
            return false
        }
        val routeDist = calculateRouteDistanceMeters(route)
        if (routeDist <= recordedDistanceMeters) return false
        val diff = routeDist - recordedDistanceMeters
        return routeDist >= recordedDistanceMeters * MIN_DISCREPANCY_RATIO ||
            (diff >= ALT_DISCREPANCY_METERS && routeDist >= recordedDistanceMeters * ALT_DISCREPANCY_RATIO)
    }

    /**
     * Re-applies anchor-based noise floor filtering to [route] so that its cumulative distance
     * converges as closely as possible to [targetDistanceMeters] within a realistic noise floor
     * range ([MIN_NOISE_FLOOR_METERS]..[MAX_NOISE_FLOOR_METERS]).
     */
    fun repairRoute(
        route: List<LocationPoint>,
        targetDistanceMeters: Double,
    ): RouteRepairResult {
        val originalDist = calculateRouteDistanceMeters(route)
        if (route.size < 2 || !targetDistanceMeters.isFinite() || targetDistanceMeters <= 0.0) {
            return RouteRepairResult(
                repairedRoute = route,
                originalRouteDistanceMeters = originalDist,
                repairedRouteDistanceMeters = originalDist,
                targetDistanceMeters = targetDistanceMeters,
                appliedNoiseFloorMeters = 0.0,
            )
        }

        // Cumulative distance under discrete anchor stepping is not strictly monotonic in
        // noiseFloorMeters (e.g. skipping an in-phase point onto an opposite-jitter point),
        // so scan coarsely across the full range first, then refine around the best candidate.
        var bestFloor = MIN_NOISE_FLOOR_METERS
        var bestResult = applyAnchorFilter(route, MIN_NOISE_FLOOR_METERS)
        var bestError = abs(bestResult.second - targetDistanceMeters)

        var floor = MIN_NOISE_FLOOR_METERS + COARSE_STEP_METERS
        while (floor <= MAX_NOISE_FLOOR_METERS + 1e-6) {
            val candidate = applyAnchorFilter(route, floor)
            val err = abs(candidate.second - targetDistanceMeters)
            if (err < bestError) {
                bestError = err
                bestFloor = floor
                bestResult = candidate
            }
            floor += COARSE_STEP_METERS
        }

        val fineStart = (bestFloor - COARSE_STEP_METERS).coerceAtLeast(MIN_NOISE_FLOOR_METERS)
        val fineEnd = (bestFloor + COARSE_STEP_METERS).coerceAtMost(MAX_NOISE_FLOOR_METERS)
        var fineFloor = fineStart
        while (fineFloor <= fineEnd + 1e-6) {
            val candidate = applyAnchorFilter(route, fineFloor)
            val err = abs(candidate.second - targetDistanceMeters)
            if (err < bestError) {
                bestError = err
                bestFloor = fineFloor
                bestResult = candidate
            }
            fineFloor += FINE_STEP_METERS
        }

        return RouteRepairResult(
            repairedRoute = bestResult.first,
            originalRouteDistanceMeters = originalDist,
            repairedRouteDistanceMeters = bestResult.second,
            targetDistanceMeters = targetDistanceMeters,
            appliedNoiseFloorMeters = bestFloor,
        )
    }

    private fun applyAnchorFilter(
        route: List<LocationPoint>,
        noiseFloorMeters: Double,
    ): Pair<List<LocationPoint>, Double> {
        val result = ArrayList<LocationPoint>(route.size)
        var anchor: LocationPoint? = null
        var prevValidTimestampMs: Long? = null
        var totalDistance = 0.0

        for (pt in route) {
            if (!pt.hasValidGpsCoordinate()) {
                result.add(pt)
                continue
            }

            val ptMs = pt.timestamp.toEpochMilliseconds()
            val prevMs = prevValidTimestampMs
            val isPauseBoundary = pt.isSegmentStart || (prevMs != null && ptMs - prevMs >= PAUSE_GAP_MS)
            prevValidTimestampMs = ptMs

            val currentAnchor = anchor
            if (currentAnchor == null || isPauseBoundary) {
                anchor = pt
                result.add(pt)
                continue
            }

            val d = LocationUtils.calculateDistance(
                currentAnchor.latitude,
                currentAnchor.longitude,
                pt.latitude,
                pt.longitude,
            )

            val reportedSpeed = pt.speed?.takeIf { it.isFinite() && it >= 0.0 }
            val isStationaryDrift = reportedSpeed != null &&
                reportedSpeed < STATIONARY_SPEED_MPS &&
                d <= maxOf(noiseFloorMeters, MAX_STATIONARY_RADIUS_METERS)

            if (!isStationaryDrift && d.isFinite() && d >= noiseFloorMeters) {
                totalDistance += d
                anchor = pt
                result.add(pt)
            } else {
                result.add(
                    pt.copy(
                        latitude = currentAnchor.latitude,
                        longitude = currentAnchor.longitude,
                    )
                )
            }
        }

        return result to totalDistance
    }
}
