package hag1987haaa.pebble.iron.health

import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.metadata.Metadata
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.model.toHealthConnectRoutePoints
import kotlinx.datetime.Instant
import kotlinx.datetime.toJavaInstant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Builds real Health Connect records, so the library's own checks decide what is accepted. */
class HealthConnectRouteTest {

    private val startMs = Instant.parse("2026-01-01T10:00:00Z").toEpochMilliseconds()

    private fun at(seconds: Int) = Instant.fromEpochMilliseconds(startMs + seconds * 1000L)

    private fun point(seconds: Int, lat: Double = 10.0 + seconds * 0.0001) =
        LocationPoint(latitude = lat, longitude = 20.0, timestamp = at(seconds))

    private fun run(endSeconds: Int, vararg points: LocationPoint) = RunActivity(
        startTime = at(0),
        endTime = at(endSeconds),
        durationSeconds = endSeconds.toLong(),
        distanceMeters = 100.0,
        route = points.toList(),
    ).withSanitizedTimestamps()

    private fun session(run: RunActivity, points: List<LocationPoint>) = ExerciseSessionRecord(
        startTime = run.startTime.toJavaInstant(),
        startZoneOffset = ZoneOffset.UTC,
        endTime = run.endTime!!.toJavaInstant(),
        endZoneOffset = ZoneOffset.UTC,
        exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
        metadata = Metadata(),
        exerciseRoute = ExerciseRoute(
            points.map { ExerciseRoute.Location(it.timestamp.toJavaInstant(), it.latitude, it.longitude) }
        ),
    )

    private fun assertFixed(run: RunActivity, vararg keptSeconds: Int) {
        // Without the filter Health Connect refuses the route, which is the bug being covered.
        assertFailsWith<IllegalArgumentException> { session(run, run.route) }

        val kept = run.route.toHealthConnectRoutePoints(run.endTime!!)
        session(run, kept)
        assertEquals(keptSeconds.map { at(it) }, kept.map { it.timestamp })
    }

    @Test
    fun `route with a repeated timestamp is accepted`() =
        assertFixed(run(60, point(1), point(2), point(2, lat = 10.5), point(3)), 1, 2, 3)

    @Test
    fun `route with an out of order point is accepted`() =
        assertFixed(run(60, point(1), point(5), point(3), point(6)), 1, 5, 6)

    @Test
    fun `route whose last point is at the end of the workout is accepted`() =
        assertFixed(run(10, point(1), point(5), point(12)), 1, 5)

    @Test
    fun `a clean route keeps every point and points without GPS are skipped`() {
        val run = run(60, point(1), LocationPoint(0.0, 0.0, heartRate = 120, timestamp = at(2)), point(3))
        val kept = run.route.toHealthConnectRoutePoints(run.endTime!!)
        session(run, kept)
        assertEquals(listOf(at(1), at(3)), kept.map { it.timestamp })
    }
}
