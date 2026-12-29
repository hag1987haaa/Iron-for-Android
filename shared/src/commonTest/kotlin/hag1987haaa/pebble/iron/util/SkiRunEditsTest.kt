package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import kotlinx.datetime.Instant
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkiRunEditsTest {

    /** Lift up, ski down, repeated: a clean 1 Hz track with two runs. */
    private fun twoRunDay(): List<LocationPoint> {
        val pts = mutableListOf<LocationPoint>()
        var lat = 46.0
        var alt = 1500.0
        var t = 0L
        fun leg(seconds: Int, ground: Double, vertical: Double, north: Boolean) {
            repeat(seconds) {
                lat += (if (north) 1 else -1) * ground / 111_320.0
                alt += vertical
                pts.add(LocationPoint(latitude = lat, longitude = 7.0, altitude = alt, timestamp = Instant.fromEpochMilliseconds(t)))
                t += 1000
            }
        }
        leg(300, 4.0, 1.0, true)     // lift +300
        leg(20, 0.0, 0.0, true)
        leg(150, 10.0, -2.0, false)  // run -300
        leg(60, 0.0, 0.0, true)
        leg(300, 4.0, 1.0, true)     // lift +300
        leg(20, 0.0, 0.0, true)
        leg(150, 10.0, -2.0, false)  // run -300
        leg(30, 0.0, 0.0, true)
        return pts
    }

    private fun ok(r: SkiEditResult): SkiRunEdits = assertIs<SkiEditResult.Ok>(r).edits

    @Test
    fun roundTripsThroughJson() {
        val edits = SkiRunEdits(routeSize = 100, runs = listOf(listOf(10, 40), listOf(50, 90)))
        assertEquals(edits, SkiRunEditor.decode(SkiRunEditor.encode(edits)))
        assertNull(SkiRunEditor.decode("garbage"))
        assertNull(SkiRunEditor.decode(null))
    }

    @Test
    fun editsMatchAutoDetectionUntilChanged() {
        val route = twoRunDay()
        val auto = SkiRunAnalyzer.analyze(route)
        val edits = SkiRunEditor.fromSummary(auto, route.size)
        val edited = SkiRunAnalyzer.analyzeWithEdits(route, edits)
        assertEquals(auto.runCount, edited.runCount)
        auto.runs.zip(edited.runs).forEach { (a, e) ->
            assertEquals(a.startIndex, e.startIndex)
            assertEquals(a.endIndex, e.endIndex)
            assertTrue(abs(a.verticalDropMeters - e.verticalDropMeters) < 15.0)
        }
        assertEquals(auto.lifts.size, edited.lifts.size)
    }

    @Test
    fun mergeSplitDeleteAndAdd() {
        val route = twoRunDay()
        val auto = SkiRunAnalyzer.analyze(route)
        assertEquals(2, auto.runCount)
        val base = SkiRunEditor.fromSummary(auto, route.size)

        // Merge: one run spanning both, and the lift between them no longer listed.
        val merged = SkiRunAnalyzer.analyzeWithEdits(route, ok(SkiRunEditor.mergeWithNext(base, 0)))
        assertEquals(1, merged.runCount)
        assertEquals(auto.runs[0].startIndex, merged.runs[0].startIndex)
        assertEquals(auto.runs[1].endIndex, merged.runs[0].endIndex)
        assertTrue(merged.ascents.none { it.startIndex > merged.runs[0].startIndex && it.endIndex < merged.runs[0].endIndex })
        assertIs<SkiEditResult.Rejected>(SkiRunEditor.mergeWithNext(base, 1))

        // Split the first run in the middle: two runs whose drops add up to the original.
        val r0 = auto.runs[0]
        val mid = (r0.startIndex + r0.endIndex) / 2
        val split = SkiRunAnalyzer.analyzeWithEdits(route, ok(SkiRunEditor.split(base, 0, mid)))
        assertEquals(3, split.runCount)
        assertEquals(listOf(1, 2, 3), split.runs.map { it.number })
        val sum = split.runs[0].verticalDropMeters + split.runs[1].verticalDropMeters
        assertTrue(abs(sum - r0.verticalDropMeters) < 25.0, "split drops $sum vs ${r0.verticalDropMeters}")
        assertIs<SkiEditResult.Rejected>(SkiRunEditor.split(base, 0, r0.startIndex + 1))

        // Delete: "not a run".
        val deleted = SkiRunAnalyzer.analyzeWithEdits(route, ok(SkiRunEditor.delete(base, 1)))
        assertEquals(1, deleted.runCount)

        // Add back a run the detector "missed", and reject one that overlaps.
        val noSecond = ok(SkiRunEditor.delete(base, 1))
        val r1 = auto.runs[1]
        val readded = SkiRunAnalyzer.analyzeWithEdits(route, ok(SkiRunEditor.add(noSecond, r1.startIndex, r1.endIndex)))
        assertEquals(2, readded.runCount)
        assertEquals(
            SkiEditResult.Rejected(SkiEditError.OVERLAPS),
            SkiRunEditor.add(base, r0.startIndex + 10, r0.endIndex + 10),
        )
    }

    @Test
    fun adjustingBoundsChangesStatsButCannotOverlapNeighbours() {
        val route = twoRunDay()
        val auto = SkiRunAnalyzer.analyze(route)
        val base = SkiRunEditor.fromSummary(auto, route.size)
        val r0 = auto.runs[0]
        val shorter = SkiRunAnalyzer.analyzeWithEdits(
            route, ok(SkiRunEditor.setBounds(base, 0, r0.startIndex, r0.startIndex + (r0.endIndex - r0.startIndex) / 2)),
        )
        assertTrue(shorter.runs[0].verticalDropMeters < r0.verticalDropMeters * 0.7)
        assertEquals(
            SkiEditResult.Rejected(SkiEditError.OVERLAPS),
            SkiRunEditor.setBounds(base, 0, r0.startIndex, auto.runs[1].startIndex + 1),
        )
    }

    @Test
    fun editsForADifferentRouteAreIgnored() {
        val route = twoRunDay()
        val stale = SkiRunEdits(routeSize = route.size + 5, runs = listOf(listOf(0, 10)))
        assertEquals(SkiRunAnalyzer.analyze(route).runCount, SkiRunAnalyzer.analyzeWithEdits(route, stale).runCount)
    }
}
