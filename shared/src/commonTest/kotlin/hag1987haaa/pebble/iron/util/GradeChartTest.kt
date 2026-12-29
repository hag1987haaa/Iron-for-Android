package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import kotlinx.datetime.Instant
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GradeChartTest {

    /** A ride heading north at ~5 m per second, with altitude from [altAt] (metres along). */
    private fun ride(points: Int, altAt: (Double) -> Double?): List<LocationPoint> {
        val metersPerDegLat = 111_195.0
        return (0 until points).map { i ->
            val along = i * 5.0
            LocationPoint(
                latitude = 40.0 + along / metersPerDegLat,
                longitude = -105.0,
                altitude = altAt(along),
                timestamp = Instant.fromEpochSeconds(1_700_000_000L + i),
            )
        }
    }

    @Test
    fun steadyClimbReadsItsGrade() {
        // 6% climb for 2 km.
        val g = DetailChartCalculator.gradePercent(ride(400) { 1500.0 + it * 0.06 })!!
        val middle = g.subList(50, 350)
        assertTrue(middle.all { abs(it - 6f) < 0.3f }, "middle grades: ${middle.minOrNull()}..${middle.maxOrNull()}")
    }

    @Test
    fun altitudeJitterDoesNotLookLikeHills() {
        val rnd = Random(7)
        // Flat road, altitude jitters ±3 m.
        val g = DetailChartCalculator.gradePercent(ride(600) { 1600.0 + (rnd.nextDouble() - 0.5) * 6.0 })!!
        assertTrue(g.all { abs(it) < 4f }, "max |grade| ${g.maxOf { abs(it) }}")
    }

    @Test
    fun climbThenDescentChangesSign() {
        val g = DetailChartCalculator.gradePercent(ride(400) { if (it < 1000) 1500 + it * 0.05 else 1550 - (it - 1000) * 0.05 })!!
        assertTrue(g[100] > 4f)
        assertTrue(g[300] < -4f)
    }

    @Test
    fun noAltitudeMeansNoChart() {
        assertNull(DetailChartCalculator.gradePercent(ride(400) { null }))
    }

    @Test
    fun averagesBetweenBoundaries() {
        val avg = DetailChartCalculator.averageBetween(listOf(1f, 3f, 5f, 7f), listOf(0, 2, 4))
        assertEquals(listOf(2f, 6f), avg)
        assertEquals(listOf(0, 25, 50, 75, 100), DetailChartCalculator.evenBoundaries(100, 4))
    }
}
