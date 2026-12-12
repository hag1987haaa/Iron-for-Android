package hag1987haaa.pebble.iron.domain.model

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class LocationPoint(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double? = null,
    val speed: Double? = null,
    val bearing: Double? = null,
    val accuracy: Double? = null,
    val heartRate: Int? = null,
    val steps: Int? = null,
    val cadence: Int? = null,
    val power: Int? = null,
    val sensorSpeed: Double? = null,
    val timestamp: Instant,
    val isSegmentStart: Boolean = false,
    val speedAccuracyMetersPerSecond: Double? = null,
    val bearingAccuracyDegrees: Double? = null,
    val verticalAccuracyMeters: Double? = null,
    @Transient val elapsedRealtimeNanos: Long? = null,
)

fun LocationPoint.hasValidGpsCoordinate(): Boolean =
    latitude.isFinite() && longitude.isFinite() &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
        (latitude != 0.0 || longitude != 0.0)

fun List<LocationPoint>.hasValidGpsRoute(): Boolean = any { it.hasValidGpsCoordinate() }

/**
 * GPS points whose times Health Connect accepts in an exercise route: each strictly later than the
 * one before, and strictly before [endTime]. Health Connect rejects the whole route otherwise, so
 * the odd offending point is dropped instead. Compared in milliseconds, the precision it stores.
 */
fun List<LocationPoint>.toHealthConnectRoutePoints(endTime: Instant): List<LocationPoint> {
    val endMs = endTime.toEpochMilliseconds()
    var prevMs = Long.MIN_VALUE
    return filter { pt ->
        val tMs = pt.timestamp.toEpochMilliseconds()
        val keep = pt.hasValidGpsCoordinate() && tMs > prevMs && tMs < endMs
        if (keep) prevMs = tMs
        keep
    }
}
