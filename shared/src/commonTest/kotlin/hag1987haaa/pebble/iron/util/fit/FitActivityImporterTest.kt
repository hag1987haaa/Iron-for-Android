package hag1987haaa.pebble.iron.util.fit

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.CalorieProfile
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.util.FitExporter
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FitActivityImporterTest {

    private val profile = CalorieProfile(weightKg = 75f)
    private val start = Instant.parse("2026-12-20T15:00:00Z")
    private fun fitTs(i: Instant) = i.epochSeconds - FitDecoder.FIT_EPOCH_OFFSET_SECONDS

    /** Tiny FIT writer for hand-made test files. */
    private class FitBuilder {
        private val data = ArrayList<Byte>()
        fun byte(v: Int) { data.add(v.toByte()) }
        fun u16(v: Int, big: Boolean = false) {
            if (big) { byte(v shr 8); byte(v) } else { byte(v); byte(v shr 8) }
        }
        fun u32(v: Long, big: Boolean = false) {
            val b = (0 until 4).map { ((v shr (8 * it)) and 0xFF).toInt() }
            (if (big) b.reversed() else b).forEach { byte(it) }
        }
        /** fields: (number, size, baseType) */
        fun define(local: Int, global: Int, fields: List<Triple<Int, Int, Int>>, big: Boolean = false, devFieldSizes: List<Int> = emptyList()) {
            byte(0x40 or local or (if (devFieldSizes.isNotEmpty()) 0x20 else 0))
            byte(0); byte(if (big) 1 else 0); u16(global, big); byte(fields.size)
            fields.forEach { (n, s, t) -> byte(n); byte(s); byte(t) }
            if (devFieldSizes.isNotEmpty()) {
                byte(devFieldSizes.size)
                devFieldSizes.forEachIndexed { i, s -> byte(i); byte(s); byte(0) }
            }
        }
        fun dataHeader(local: Int) = byte(local)
        fun compressedHeader(local: Int, offset: Int) = byte(0x80 or (local shl 5) or (offset and 0x1F))
        fun build(truncateBy: Int = 0): ByteArray {
            val body = data.toByteArray()
            val header = ArrayList<Byte>()
            listOf(14, 0x20).forEach { header.add(it.toByte()) }
            header.add(0x08); header.add(0x08) // profile version
            val size = body.size.toLong()
            (0 until 4).forEach { header.add(((size shr (8 * it)) and 0xFF).toByte()) }
            ".FIT".forEach { header.add(it.code.toByte()) }
            header.add(0); header.add(0) // header CRC (not checked)
            return (header.toByteArray() + body + byteArrayOf(0, 0)).let { it.copyOf(it.size - truncateBy) }
        }
    }

    private fun rideFile(
        withPosition: Boolean = true,
        sport: Int = 2,
        subSport: Int = 0,
        pauseAfter: Int? = null,
        truncateBy: Int = 0,
    ): ByteArray {
        val b = FitBuilder()
        // file_id: type, manufacturer
        b.define(0, 0, listOf(Triple(0, 1, 0), Triple(1, 2, 0x84)))
        b.dataHeader(0); b.byte(4); b.u16(FitActivityImporter.MANUFACTURER_BRYTON)
        // record: timestamp, lat, lon, enhanced altitude, hr, cadence, distance, enhanced speed, power
        val fields = buildList {
            add(Triple(253, 4, 0x86))
            if (withPosition) { add(Triple(0, 4, 0x85)); add(Triple(1, 4, 0x85)) }
            add(Triple(78, 4, 0x86)); add(Triple(3, 1, 2)); add(Triple(4, 1, 2))
            add(Triple(5, 4, 0x86)); add(Triple(73, 4, 0x86)); add(Triple(7, 2, 0x84))
        }
        b.define(1, 20, fields)
        // event: timestamp, event, event_type
        b.define(2, 21, listOf(Triple(253, 4, 0x86), Triple(0, 1, 0), Triple(1, 1, 0)))
        var t = fitTs(start)
        for (i in 0 until 60) {
            if (pauseAfter != null && i == pauseAfter) {
                b.dataHeader(2); b.u32(t); b.byte(0); b.byte(4) // timer stop_all
                t += 120
                b.dataHeader(2); b.u32(t); b.byte(0); b.byte(0) // timer start
            }
            b.dataHeader(1); b.u32(t)
            if (withPosition) {
                b.u32(FitExporter.degreesToSemicircles(39.6 + i * 0.0001).toLong() and 0xFFFFFFFFL)
                b.u32(FitExporter.degreesToSemicircles(-105.9).toLong() and 0xFFFFFFFFL)
            }
            b.u32(((1600.0 + i * 0.5 + 500) * 5).toLong())
            b.byte(130 + i % 10); b.byte(85); b.u32((i * 800).toLong()); b.u32(8000); b.u16(180)
            t += 1
        }
        // session: start_time, sport, sub_sport, elapsed, timer, distance, calories, avg hr, max hr, ascent
        b.define(3, 18, listOf(
            Triple(2, 4, 0x86), Triple(5, 1, 0), Triple(6, 1, 0), Triple(7, 4, 0x86), Triple(8, 4, 0x86),
            Triple(9, 4, 0x86), Triple(11, 2, 0x84), Triple(16, 1, 2), Triple(17, 1, 2), Triple(22, 2, 0x84),
        ))
        b.dataHeader(3); b.u32(fitTs(start)); b.byte(sport); b.byte(subSport)
        b.u32(59_000); b.u32(59_000); b.u32(47_200); b.u16(55); b.byte(134); b.byte(139); b.u16(30)
        return b.build(truncateBy)
    }

    private fun parse(bytes: ByteArray) = assertIs<FitActivityImporter.ParseResult.Success>(FitActivityImporter.parse(bytes)).summary

    @Test
    fun readsABrytonStyleRide() {
        val s = parse(rideFile())
        assertEquals(FitActivityImporter.MANUFACTURER_BRYTON, s.manufacturer)
        assertEquals(60, s.route.size)
        assertEquals(start, s.startTime)
        assertEquals(59, s.timerSeconds)
        assertEquals(472.0, s.distanceMeters, 0.01)
        assertEquals(134.0, s.avgHeartRate)
        val p = s.route[10]
        assertEquals(39.601, p.latitude, 1e-6)
        assertEquals(-105.9, p.longitude, 1e-6)
        assertEquals(1605.0, p.altitude!!, 0.01)
        assertEquals(8.0, p.speed!!, 1e-9)
        assertEquals(85, p.cadence)
        assertEquals(180, p.power)
        assertNull(p.sensorSpeed)

        val run = FitActivityImporter.toRunActivity(s, profile)
        assertEquals(ActivityType.CYCLING, run.type)
        assertEquals(55.0, run.calories)
        assertEquals(30.0, run.elevationGain)
    }

    @Test
    fun indoorRideWithoutPositionBecomesIndoorCycling() {
        val s = parse(rideFile(withPosition = false))
        assertTrue(s.route.all { it.latitude == 0.0 && it.longitude == 0.0 })
        assertEquals(8.0, s.route[5].sensorSpeed!!, 1e-9)
        assertEquals(ActivityType.INDOOR_CYCLING, FitActivityImporter.toRunActivity(s, profile).type)
    }

    @Test
    fun mapsSportsAndSubSports() {
        assertEquals(ActivityType.MTB, FitActivityImporter.activityTypeFor(2, 8, hasGps = true))
        assertEquals(ActivityType.INDOOR_CYCLING, FitActivityImporter.activityTypeFor(2, 6, hasGps = false))
        assertEquals(ActivityType.TREADMILL, FitActivityImporter.activityTypeFor(1, 1, hasGps = false))
        assertEquals(ActivityType.TRAIL_RUNNING, FitActivityImporter.activityTypeFor(1, 3, hasGps = true))
        assertEquals(ActivityType.RUNNING, FitActivityImporter.activityTypeFor(1, 0, hasGps = true))
        assertEquals(ActivityType.HIKING, FitActivityImporter.activityTypeFor(17, null, hasGps = true))
        assertEquals(ActivityType.CYCLING, FitActivityImporter.activityTypeFor(null, null, hasGps = true))
        assertEquals(ActivityType.OTHER, FitActivityImporter.activityTypeFor(200, 0, hasGps = true))
        assertEquals(ActivityType.OTHER, FitActivityImporter.activityTypeFor(0, 0, hasGps = true)) // generic, never HR_ONLY
    }

    @Test
    fun timerPauseStartsANewSegment() {
        val s = parse(rideFile(pauseAfter = 30))
        assertEquals(60, s.route.size)
        assertTrue(s.route[30].isSegmentStart)
        assertEquals(1, s.route.count { it.isSegmentStart })
        assertEquals(120 + 1, s.route[30].timestamp.epochSeconds - s.route[29].timestamp.epochSeconds)
    }

    @Test
    fun truncatedFileKeepsCompleteRecords() {
        val s = parse(rideFile(truncateBy = 40))
        assertEquals(60, s.route.size) // session got cut, records are intact
        assertEquals(59, s.timerSeconds)
    }

    @Test
    fun compressedTimestampsBigEndianAndDeveloperFields() {
        val b = FitBuilder()
        b.define(0, 20, listOf(Triple(253, 4, 0x86), Triple(3, 1, 2)), big = true, devFieldSizes = listOf(2))
        val t0 = fitTs(start)
        b.dataHeader(0); b.u32(t0, big = true); b.byte(120); b.u16(0xBEEF, big = true)
        // compressed header record (no timestamp field in its definition)
        b.define(1, 20, listOf(Triple(3, 1, 2)))
        b.compressedHeader(1, ((t0 + 3) and 0x1F).toInt()); b.byte(125)
        val s = parse(b.build())
        assertEquals(listOf(120, 125), s.route.map { it.heartRate })
        assertEquals(3, s.route[1].timestamp.epochSeconds - s.route[0].timestamp.epochSeconds)
    }

    @Test
    fun rejectsNonFitData() {
        assertEquals(
            FitActivityImporter.ParseResult.Failure(FitActivityImporter.Reason.NOT_FIT),
            FitActivityImporter.parse("<gpx></gpx>".encodeToByteArray()),
        )
    }

    @Test
    fun roundTripsIronsOwnFitExport() {
        val route = (0 until 120).map { i ->
            LocationPoint(
                latitude = 39.5 + i * 0.0002, longitude = -106.0, altitude = 1700.0 + i,
                speed = 7.5, heartRate = 140, cadence = 88, power = 200,
                timestamp = Instant.fromEpochSeconds(start.epochSeconds + i),
            )
        }
        val original = RunActivity(
            type = ActivityType.CYCLING, startTime = start,
            endTime = Instant.fromEpochSeconds(start.epochSeconds + 119),
            distanceMeters = 2650.0, durationSeconds = 119, calories = 70.0,
            avgHeartRate = 140.0, maxHeartRate = 140.0, avgCadence = 88.0, avgPower = 200.0,
            elevationGain = 119.0, route = route,
        )
        val s = parse(FitExporter.export(original))
        val run = FitActivityImporter.toRunActivity(s, profile)
        assertEquals(ActivityType.CYCLING, run.type)
        assertEquals(120, run.route.size)
        assertEquals(2650.0, run.distanceMeters, 1.0)
        assertEquals(140, run.route[50].heartRate)
        assertEquals(39.51, run.route[50].latitude, 1e-5)
        assertEquals(1750.0, run.route[50].altitude!!, 0.5)
    }

    @Test
    fun overlapAndDuplicateDetection() {
        val imported = RunActivity(type = ActivityType.CYCLING, startTime = start,
            endTime = Instant.fromEpochSeconds(start.epochSeconds + 3600), durationSeconds = 3600, distanceMeters = 30000.0)
        val ironRide = imported.copy(id = 7, startTime = Instant.fromEpochSeconds(start.epochSeconds + 120),
            endTime = Instant.fromEpochSeconds(start.epochSeconds + 3500), distanceMeters = 29000.0)
        val morningRun = imported.copy(id = 8, startTime = Instant.fromEpochSeconds(start.epochSeconds - 7200),
            endTime = Instant.fromEpochSeconds(start.epochSeconds - 3600))
        assertEquals(listOf(ironRide), FitActivityImporter.findOverlapping(imported, listOf(ironRide, morningRun)))
        assertTrue(FitActivityImporter.isSameRide(imported, imported.copy(id = 9, distanceMeters = 30100.0)))
        assertTrue(!FitActivityImporter.isSameRide(imported, ironRide))
    }

    @Test
    fun fillsHeartRateGapsFromAnotherRecording() {
        val bike = (0 until 10).map { i ->
            LocationPoint(39.6, -105.9, heartRate = if (i < 5) 130 else null,
                timestamp = Instant.fromEpochSeconds(start.epochSeconds + i))
        }
        val pebble = (0 until 10 step 3).map { i ->
            LocationPoint(0.0, 0.0, heartRate = 150, timestamp = Instant.fromEpochSeconds(start.epochSeconds + i + 1))
        }
        val run = RunActivity(type = ActivityType.CYCLING, startTime = start, route = bike, avgHeartRate = 130.0)
        val other = RunActivity(type = ActivityType.CYCLING, startTime = start, route = pebble)
        val merged = FitActivityImporter.withHeartRateFrom(run, other)
        assertEquals(listOf(130, 130, 130, 130, 130, 150, 150, 150, 150, 150), merged.route.map { it.heartRate })
        assertEquals(140.0, merged.avgHeartRate)
        assertEquals(150.0, merged.maxHeartRate)
    }

    @Test
    fun heartRateOnlyRecordingsMergeAndAreConsumedWhenCovered() {
        fun sec(n: Long) = Instant.fromEpochSeconds(start.epochSeconds + n)
        val ride = RunActivity(type = ActivityType.CYCLING, startTime = start, endTime = sec(99),
            route = (0L until 100L).map { LocationPoint(39.6, -105.9, timestamp = sec(it)) })
        fun hr(id: Long, from: Long, to: Long) = RunActivity(id = id, type = ActivityType.HR_ONLY,
            startTime = sec(from), endTime = sec(to),
            route = (from..to).map { LocationPoint(0.0, 0.0, heartRate = 140, timestamp = sec(it)) })
        val wornForRide = hr(1, -10, 105)      // started a bit early: mostly covered
        val spansTwoRides = hr(2, 50, 400)     // covers this ride and the next one
        val walkBefore = hr(3, -600, -300).copy(type = ActivityType.WALKING)

        val merged = FitActivityImporter.mergeHeartRateOnly(ride, listOf(wornForRide, spansTwoRides, walkBefore))
        assertTrue(merged.run.route.all { it.heartRate == 140 })
        assertEquals(140.0, merged.run.avgHeartRate)
        assertEquals(listOf(1L), merged.consumed.map { it.id })

        val second = FitActivityImporter.mergeHeartRateOnly(ride, listOf(spansTwoRides))
        assertTrue(second.consumed.isEmpty())
        assertEquals(55, second.run.route.count { it.heartRate == 140 }) // 50..99, plus 45..49 within the 5 s match window
    }
}
