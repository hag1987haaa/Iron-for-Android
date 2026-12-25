package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FitExporterTest {

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readUInt32LE(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)

    @Test
    fun exportsValidFitHeaderAndCrcForOutdoorClimbing() {
        val run = RunActivity(
            name = "Outdoor Climb",
            type = ActivityType.CLIMBING,
            startTime = Instant.parse("2026-04-10T08:00:00Z"),
            endTime = Instant.parse("2026-04-10T09:00:00Z"),
            distanceMeters = 450.0,
            durationSeconds = 3600L,
            calories = 420.0,
            avgHeartRate = 135.0,
            maxHeartRate = 165.0,
            elevationGain = 120.0,
            route = listOf(
                LocationPoint(
                    latitude = 35.6812,
                    longitude = 139.7671,
                    altitude = 100.0,
                    speed = 0.5,
                    heartRate = 130,
                    timestamp = Instant.parse("2026-04-10T08:00:05Z"),
                ),
                LocationPoint(
                    latitude = 35.6815,
                    longitude = 139.7674,
                    altitude = 115.0,
                    speed = 0.4,
                    heartRate = 142,
                    timestamp = Instant.parse("2026-04-10T08:00:10Z"),
                ),
            ),
        )

        val fit = FitExporter.export(run)
        assertTrue(fit.size > 16)

        // Header checks
        assertEquals(14, fit[0].toInt() and 0xFF)
        assertEquals(0x20, fit[1].toInt() and 0xFF)
        assertEquals('.'.code, fit[8].toInt() and 0xFF)
        assertEquals('F'.code, fit[9].toInt() and 0xFF)
        assertEquals('I'.code, fit[10].toInt() and 0xFF)
        assertEquals('T'.code, fit[11].toInt() and 0xFF)

        val dataSize = readUInt32LE(fit, 4).toInt()
        assertEquals(fit.size - 16, dataSize)

        val expectedHeaderCrc = FitExporter.computeCrc16(fit, 0, 12)
        assertEquals(expectedHeaderCrc, readUInt16LE(fit, 12))

        val expectedFileCrc = FitExporter.computeCrc16(fit, 14, 14 + dataSize)
        assertEquals(expectedFileCrc, readUInt16LE(fit, fit.size - 2))
    }

    @Test
    fun exportsValidFitFileForIndoorBoulderingWithoutGpsFields() {
        val run = RunActivity(
            name = "Gym Bouldering",
            type = ActivityType.BOULDERING,
            startTime = Instant.parse("2026-04-10T18:00:00Z"),
            endTime = Instant.parse("2026-04-10T19:00:00Z"),
            distanceMeters = 0.0,
            durationSeconds = 3600L,
            calories = 350.0,
            avgHeartRate = 128.0,
            maxHeartRate = 162.0,
            route = listOf(
                LocationPoint(latitude = 0.0, longitude = 0.0, heartRate = 125, timestamp = Instant.parse("2026-04-10T18:00:01Z")),
                LocationPoint(latitude = 0.0, longitude = 0.0, heartRate = 140, timestamp = Instant.parse("2026-04-10T18:00:02Z")),
            ),
        )

        val fit = FitExporter.export(run)
        val dataSize = readUInt32LE(fit, 4).toInt()
        assertEquals(fit.size - 16, dataSize)
        assertEquals(FitExporter.computeCrc16(fit, 14, 14 + dataSize), readUInt16LE(fit, fit.size - 2))

        // Verify FIT sport/sub_sport mapping for Climbing & Bouldering
        val climbingDef = WorkoutTypeRegistry.getDefinition(ActivityType.CLIMBING)
        val boulderingDef = WorkoutTypeRegistry.getDefinition(ActivityType.BOULDERING)
        assertEquals(31, climbingDef.fitSport)
        assertEquals(0, climbingDef.fitSubSport)
        assertEquals(true, climbingDef.usesGps)
        assertEquals(31, boulderingDef.fitSport)
        assertEquals(69, boulderingDef.fitSubSport)
        assertEquals(false, boulderingDef.usesGps)
    }

    private data class ParsedMessage(
        val globalNum: Int,
        val fields: Map<Int, Long>,
    )

    private fun parseFitMessages(fit: ByteArray): List<ParsedMessage> {
        val dataSize = readUInt32LE(fit, 4).toInt()
        val endOffset = 14 + dataSize
        val defs = mutableMapOf<Int, Pair<Int, List<Triple<Int, Int, Int>>>>()
        val messages = mutableListOf<ParsedMessage>()
        var pos = 14
        while (pos < endOffset) {
            val header = fit[pos++].toInt() and 0xFF
            val isDef = (header and 0x40) != 0
            val localNum = header and 0x0F
            if (isDef) {
                pos++ // reserved
                pos++ // architecture (0 = LE)
                val globalNum = readUInt16LE(fit, pos)
                pos += 2
                val numFields = fit[pos++].toInt() and 0xFF
                val fieldDefs = mutableListOf<Triple<Int, Int, Int>>()
                repeat(numFields) {
                    val fNum = fit[pos++].toInt() and 0xFF
                    val fSize = fit[pos++].toInt() and 0xFF
                    val fType = fit[pos++].toInt() and 0xFF
                    fieldDefs.add(Triple(fNum, fSize, fType))
                }
                defs[localNum] = globalNum to fieldDefs
            } else {
                val (globalNum, fieldDefs) = defs.getValue(localNum)
                val values = mutableMapOf<Int, Long>()
                for ((fNum, fSize, _) in fieldDefs) {
                    val v = when (fSize) {
                        1 -> (fit[pos].toInt() and 0xFF).toLong()
                        2 -> readUInt16LE(fit, pos).toLong()
                        4 -> readUInt32LE(fit, pos)
                        else -> 0L
                    }
                    values[fNum] = v
                    pos += fSize
                }
                messages.add(ParsedMessage(globalNum, values))
            }
        }
        return messages
    }

    @Test
    fun encodesRunningStepCadenceAsPerFootAndEmitsPauseTimerEvents() {
        val base = Instant.parse("2026-04-10T07:00:00Z")
        // 3 steps/sec = 180 spm two-foot -> 90 strides/min per-foot
        // Segment 1: 0s..10s (30 steps), pause 60s, Segment 2: 70s..80s (+30 steps)
        val route = listOf(
            LocationPoint(35.6800, 139.7600, steps = 0, heartRate = 140, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 0)),
            LocationPoint(35.6802, 139.7600, steps = 15, heartRate = 145, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 5)),
            LocationPoint(35.6804, 139.7600, steps = 30, heartRate = 150, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 10)),
            LocationPoint(35.6804, 139.7600, steps = 30, heartRate = 120, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 70), isSegmentStart = true),
            LocationPoint(35.6806, 139.7600, steps = 45, heartRate = 148, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 75)),
            LocationPoint(35.6808, 139.7600, steps = 60, heartRate = 152, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 80)),
        )
        val run = RunActivity(
            name = "Morning Run",
            type = ActivityType.RUNNING,
            startTime = base,
            endTime = Instant.fromEpochSeconds(base.epochSeconds + 80),
            distanceMeters = 100.0,
            durationSeconds = 20L,
            avgHeartRate = 145.0,
            maxHeartRate = 152.0,
            route = route,
        )

        val fit = FitExporter.export(run)
        val dataSize = readUInt32LE(fit, 4).toInt()
        assertEquals(FitExporter.computeCrc16(fit, 14, 14 + dataSize), readUInt16LE(fit, fit.size - 2))

        val msgs = parseFitMessages(fit)
        val events = msgs.filter { it.globalNum == 21 }
        // start(0s), pause stop_all(10s), resume start(70s), final stop_all(80s)
        assertEquals(4, events.size)
        assertEquals(0L, events[0].fields[1]) // start
        assertEquals(4L, events[1].fields[1]) // stop_all at pause
        assertEquals(FitExporter.toFitTimestamp(Instant.fromEpochSeconds(base.epochSeconds + 10)), events[1].fields[253])
        assertEquals(0L, events[2].fields[1]) // start at resume
        assertEquals(FitExporter.toFitTimestamp(Instant.fromEpochSeconds(base.epochSeconds + 70)), events[2].fields[253])
        assertEquals(4L, events[3].fields[1]) // final stop_all

        val records = msgs.filter { it.globalNum == 20 }
        assertEquals(6, records.size)
        // Index 2 (10s) and index 5 (80s) should have per-foot cadence = 90, fractional = 0
        assertEquals(90L, records[2].fields[4])
        assertEquals(0L, records[2].fields[53])
        assertEquals(90L, records[5].fields[4])
        assertEquals(0L, records[5].fields[53])
        // Segment start (index 3) must not cross pause boundary
        assertEquals(0xFFL, records[3].fields[4])

        val session = msgs.first { it.globalNum == 18 }
        assertEquals(90L, session.fields[18]) // avg_cadence per-foot
        assertEquals(90L, session.fields[19]) // max_cadence per-foot
        assertEquals(5000L, session.fields[14]) // avg_speed = 100m / 20s = 5.0 m/s -> 5000
    }

    @Test
    fun keepsCyclingCadenceUnchangedInRpm() {
        val base = Instant.parse("2026-04-10T09:00:00Z")
        val run = RunActivity(
            name = "Road Ride",
            type = ActivityType.CYCLING,
            startTime = base,
            endTime = Instant.fromEpochSeconds(base.epochSeconds + 10),
            distanceMeters = 100.0,
            durationSeconds = 10L,
            avgCadence = 92.0,
            maxCadence = 96.0,
            route = listOf(
                LocationPoint(35.6800, 139.7600, cadence = 90, timestamp = base),
                LocationPoint(35.6810, 139.7600, cadence = 96, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 10)),
            ),
        )

        val fit = FitExporter.export(run)
        val msgs = parseFitMessages(fit)
        val records = msgs.filter { it.globalNum == 20 }
        assertEquals(90L, records[0].fields[4])
        assertEquals(0L, records[0].fields[53])
        assertEquals(96L, records[1].fields[4])

        val session = msgs.first { it.globalNum == 18 }
        assertEquals(92L, session.fields[18])
        assertEquals(96L, session.fields[19])
    }

    /**
     * Independent bit-by-bit CRC-16/IBM (ARC, poly 0xA001, init 0x0000) reference implementation
     * to verify FitExporter.computeCrc16 against the official Garmin FIT specification.
     */
    private fun referenceBitwiseFitCrc16(bytes: ByteArray, start: Int = 0, endExclusive: Int = bytes.size): Int {
        var crc = 0
        for (i in start until endExclusive) {
            crc = crc xor (bytes[i].toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 1) != 0) {
                    (crc ushr 1) xor 0xA001
                } else {
                    crc ushr 1
                }
            }
        }
        return crc and 0xFFFF
    }

    @Test
    fun crc16MatchesStandardBitwiseIbmAcrossAllByteValuesAndFullFile() {
        val allBytes = ByteArray(256) { it.toByte() }
        assertEquals(referenceBitwiseFitCrc16(allBytes), FitExporter.computeCrc16(allBytes))

        val base = Instant.parse("2026-04-10T09:00:00Z")
        val run = RunActivity(
            name = "CRC Verification Run",
            type = ActivityType.RUNNING,
            startTime = base,
            endTime = Instant.fromEpochSeconds(base.epochSeconds + 30),
            distanceMeters = 150.0,
            durationSeconds = 30L,
            route = listOf(
                LocationPoint(35.6800, 139.7600, heartRate = 155, steps = 0, timestamp = base),
                LocationPoint(35.6813, 139.7600, heartRate = 160, steps = 90, timestamp = Instant.fromEpochSeconds(base.epochSeconds + 30)),
            ),
        )
        val fit = FitExporter.export(run)
        // Header CRC over bytes 0..11 must match reference CRC-16/IBM
        assertEquals(referenceBitwiseFitCrc16(fit, 0, 12), readUInt16LE(fit, 12))
        // Header + Header CRC (bytes 0..13) must reduce to 0x0000
        assertEquals(0, referenceBitwiseFitCrc16(fit, 0, 14))
        // File CRC over bytes 0..(size-3) must match trailing 2 bytes, and full file must reduce to 0x0000
        assertEquals(referenceBitwiseFitCrc16(fit, 0, fit.size - 2), readUInt16LE(fit, fit.size - 2))
        assertEquals(0, referenceBitwiseFitCrc16(fit, 0, fit.size))
    }
}
