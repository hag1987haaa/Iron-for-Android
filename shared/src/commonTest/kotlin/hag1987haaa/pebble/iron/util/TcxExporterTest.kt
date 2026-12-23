package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TcxExporterTest {

    @Test
    fun emitsRunCadencePerFootInTpxAndRespectsPauseBoundary() {
        val base = Instant.parse("2026-04-10T07:00:00Z")
        // 3 steps/sec = 180 spm two-foot -> 90 strides/min per-foot in <ns3:RunCadence>
        val run = RunActivity(
            name = "Morning Run",
            type = ActivityType.RUNNING,
            startTime = base,
            endTime = Instant.fromEpochSeconds(base.epochSeconds + 80),
            distanceMeters = 100.0,
            durationSeconds = 20L,
            route = listOf(
                LocationPoint(35.6800, 139.7600, steps = 0, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 0)),
                LocationPoint(35.6802, 139.7600, steps = 15, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 5)),
                LocationPoint(35.6804, 139.7600, steps = 30, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 10)),
                LocationPoint(35.6804, 139.7600, steps = 30, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 70), isSegmentStart = true),
                LocationPoint(35.6806, 139.7600, steps = 45, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 75)),
            ),
        )

        val tcx = TcxExporter.export(run)
        assertTrue(tcx.contains("<ns3:RunCadence>90</ns3:RunCadence>"))
        assertFalse(tcx.contains("<Cadence>"), "Running TCX must use <ns3:RunCadence>, not cycling <Cadence>")
    }

    @Test
    fun emitsCyclingCadenceAndSensorMaxSpeed() {
        val base = Instant.parse("2026-04-10T09:00:00Z")
        val run = RunActivity(
            name = "Indoor Ride",
            type = ActivityType.INDOOR_CYCLING,
            startTime = base,
            endTime = Instant.fromEpochSeconds(base.epochSeconds + 10),
            distanceMeters = 100.0,
            durationSeconds = 10L,
            avgCadence = 92.0,
            route = listOf(
                LocationPoint(0.0, 0.0, cadence = 90, sensorSpeed = 8.5, power = 210, timestamp = base),
                LocationPoint(0.0, 0.0, cadence = 95, sensorSpeed = 10.2, power = 240, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 10)),
            ),
        )

        val tcx = TcxExporter.export(run)
        assertTrue(tcx.contains("<MaximumSpeed>10.2</MaximumSpeed>"))
        assertTrue(tcx.contains("<Cadence>92</Cadence>"))
        assertTrue(tcx.contains("<Cadence>90</Cadence>"))
        assertTrue(tcx.contains("<Cadence>95</Cadence>"))
        assertTrue(tcx.contains("<ns3:Watts>240</ns3:Watts>"))
        assertFalse(tcx.contains("<ns3:RunCadence>"))
    }
}
