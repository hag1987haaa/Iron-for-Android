package hag1987haaa.pebble.iron.domain.ski

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.util.SkiRunAnalyzer
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PisteLookupTest {

    private val sampleJson = """
        {"elements":[
          {"type":"way","id":11,"tags":{"piste:type":"downhill","piste:difficulty":"intermediate","name":"Blue Bird"},
           "geometry":[{"lat":46.0000,"lon":7.0000},{"lat":46.0200,"lon":7.0000}]},
          {"type":"way","id":22,"tags":{"aerialway":"chair_lift","name":"Summit Express"},
           "geometry":[{"lat":46.0000,"lon":7.0100},{"lat":46.0200,"lon":7.0100}]},
          {"type":"way","id":33,"tags":{"aerialway":"station"},
           "geometry":[{"lat":46.0,"lon":7.0},{"lat":46.0001,"lon":7.0001}]},
          {"type":"node","id":44,"tags":{"aerialway":"pylon"}}
        ]}
    """.trimIndent()

    @Test
    fun parsesPistesAndLiftsAndSkipsStations() {
        val ways = assertNotNull(OverpassSkiQuery.parse(sampleJson))
        assertEquals(2, ways.size)
        val piste = ways.first { it.kind == OsmSkiWayKind.PISTE }
        assertEquals("Blue Bird", piste.name)
        assertEquals(PisteDifficulty.INTERMEDIATE, piste.difficulty)
        val lift = ways.first { it.kind == OsmSkiWayKind.LIFT }
        assertEquals("chair_lift", lift.liftType)
        assertNull(OverpassSkiQuery.parse("not json"))
    }

    @Test
    fun refusesBoxesLargerThanAResort() {
        val near = listOf(pt(46.0, 7.0, 0), pt(46.05, 7.05, 1))
        assertNotNull(OverpassSkiQuery.boundingBox(near))
        val far = listOf(pt(46.0, 7.0, 0), pt(47.0, 7.0, 1))
        assertNull(OverpassSkiQuery.boundingBox(far))
    }

    @Test
    fun matchesRunToPisteLiftToLiftAndFlagsRideDown() {
        val ways = OverpassSkiQuery.parse(sampleJson)!!
        val route = mutableListOf<LocationPoint>()
        var t = 0
        var alt = 1500.0
        fun leg(lon: Double, fromLat: Double, toLat: Double, seconds: Int, dAlt: Double) {
            repeat(seconds) { i ->
                val lat = fromLat + (toLat - fromLat) * (i + 1) / seconds
                alt += dAlt / seconds
                route.add(LocationPoint(latitude = lat, longitude = lon, altitude = alt, timestamp = Instant.fromEpochMilliseconds(t++ * 1000L)))
            }
        }
        // Ride the chairlift up its line (lon 7.0100), ski the piste down (lon 7.0000),
        // ride up again, then take the same lift back down.
        leg(7.0100, 46.0, 46.02, 300, 300.0)
        leg(7.0000, 46.02, 46.0, 150, -300.0)
        leg(7.0100, 46.0, 46.02, 300, 300.0)
        leg(7.0100, 46.02, 46.0, 300, -300.0)

        val summary = SkiRunAnalyzer.analyze(route)
        assertEquals(2, summary.runCount)
        val enrichment = PisteMatcher.match(route, summary, ways)

        val firstRun = summary.runs[0]
        assertEquals("Blue Bird", enrichment.runPistes[firstRun.startIndex]?.name)
        assertEquals(setOf(summary.runs[1].startIndex), enrichment.rideDownRunStarts)
        assertTrue(enrichment.ascentLifts.values.all { it.name == "Summit Express" })
        assertEquals(2, enrichment.ascentLifts.size)

        val cleaned = summary.excludingRuns(enrichment.rideDownRunStarts)
        assertEquals(1, cleaned.runCount)
        assertEquals(3, cleaned.lifts.size)
        assertTrue(cleaned.totalLiftVerticalMeters > 500 && cleaned.totalLiftVerticalMeters < 650)
    }

    @Test
    fun distanceToPolyline() {
        val line = listOf(46.0 to 7.0, 46.01 to 7.0)
        val d = PisteMatcher.distanceToPolylineMeters(46.005, 7.0005, line)
        assertTrue(d in 35.0..42.0, "was $d")
    }

    private fun pt(lat: Double, lon: Double, s: Int) =
        LocationPoint(latitude = lat, longitude = lon, timestamp = Instant.fromEpochMilliseconds(s * 1000L))
}
