package hag1987haaa.pebble.iron.domain.tracker

import hag1987haaa.pebble.iron.domain.location.LocationTracker
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PebbleTelemetryBatchTest {

    private fun buildWirePacket(
        flags: Int,
        startTs: Long,
        intervalSec: Int,
        latestHr: Int,
        samples: List<Pair<Int, Int>>
    ): ByteArray {
        val out = ByteArray(8 + samples.size * 2)
        out[0] = PebbleTelemetryBatch.VERSION.toByte()
        out[1] = flags.toByte()
        out[2] = (startTs and 0xFF).toByte()
        out[3] = ((startTs shr 8) and 0xFF).toByte()
        out[4] = ((startTs shr 16) and 0xFF).toByte()
        out[5] = ((startTs shr 24) and 0xFF).toByte()
        out[6] = intervalSec.toByte()
        out[7] = latestHr.toByte()
        samples.forEachIndexed { idx, (hr, steps) ->
            out[8 + idx * 2] = hr.toByte()
            out[8 + idx * 2 + 1] = steps.toByte()
        }
        return out
    }

    @Test
    fun testDecodeValidBatchAndFlags() {
        val startTs = 1732800000L
        val packet = buildWirePacket(
            flags = PebbleTelemetryBatch.FLAG_HAS_MORE or PebbleTelemetryBatch.FLAG_FROM_PERSIST,
            startTs = startTs,
            intervalSec = 2,
            latestHr = 152,
            samples = listOf(140 to 3, 0 to 2, 148 to 4)
        )

        val decoded = PebbleTelemetryBatchDecoder.decode(packet)
        assertNotNull(decoded)
        assertEquals(1, decoded.version)
        assertTrue(decoded.hasMore)
        assertFalse(decoded.isLive)
        assertTrue(decoded.isFromPersist)
        assertEquals(startTs, decoded.startTimestampSeconds)
        assertEquals(2, decoded.intervalSeconds)
        assertEquals(152, decoded.latestLiveHeartRate)
        assertEquals(3, decoded.samples.size)

        assertEquals(PebbleTelemetrySample(startTs, 140, 3), decoded.samples[0])
        assertEquals(PebbleTelemetrySample(startTs + 2, null, 2), decoded.samples[1])
        assertEquals(PebbleTelemetrySample(startTs + 4, 148, 4), decoded.samples[2])
    }

    @Test
    fun testDecodeRejectsMalformedOrWrongVersion() {
        assertNull(PebbleTelemetryBatchDecoder.decode(byteArrayOf()))
        assertNull(PebbleTelemetryBatchDecoder.decode(ByteArray(9))) // header + 1 byte < 10
        val wrongVersion = ByteArray(10).also { it[0] = 2 }
        assertNull(PebbleTelemetryBatchDecoder.decode(wrongVersion))
    }

    @Test
    fun testIngestBatchAccumulatesStepsIdempotentlyAndUpdatesLiveHr() {
        val engine = RunTrackerEngine(
            locationTracker = FakeLocationTracker(),
            pebbleMessenger = FakePebbleMessenger(),
            appSettings = AppSettings(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        )

        engine.setActivityType(ActivityType.TREADMILL)
        engine.prepare()
        engine.start()

        val baseTs = 1732800100L
        val batch = PebbleTelemetryBatch(
            version = 1,
            flags = PebbleTelemetryBatch.FLAG_HAS_MORE,
            startTimestampSeconds = baseTs,
            intervalSeconds = 1,
            latestLiveHeartRate = 165,
            samples = listOf(
                PebbleTelemetrySample(baseTs, 150, 2),
                PebbleTelemetrySample(baseTs + 1, 152, 3),
                PebbleTelemetrySample(baseTs + 2, 154, 2)
            )
        )

        engine.ingestPebbleTelemetryBatch(batch)
        assertEquals(7, engine.statistics.value.steps)
        assertEquals(165, engine.statistics.value.latestPebbleHeartRate)

        // Duplicate retry of the exact same batch must NOT double-count steps
        engine.ingestPebbleTelemetryBatch(batch)
        assertEquals(7, engine.statistics.value.steps)

        // Subsequent batch with newer timestamps adds only the new steps
        val nextBatch = PebbleTelemetryBatch(
            version = 1,
            flags = 0,
            startTimestampSeconds = baseTs + 3,
            intervalSeconds = 1,
            latestLiveHeartRate = 166,
            samples = listOf(
                PebbleTelemetrySample(baseTs + 3, 156, 4)
            )
        )
        engine.ingestPebbleTelemetryBatch(nextBatch)
        assertEquals(11, engine.statistics.value.steps)
        assertEquals(166, engine.statistics.value.latestPebbleHeartRate)

        engine.pause()
    }

    @Test
    fun testIngestBatchBackfillsRouteWithoutOverwritingBleHr() {
        val locationFlow = MutableSharedFlow<LocationPoint>(extraBufferCapacity = 16)
        val tracker = object : LocationTracker {
            override fun startTracking(): Flow<LocationPoint> = locationFlow
            override fun stopTracking() {}
        }
        val engine = RunTrackerEngine(
            locationTracker = tracker,
            pebbleMessenger = FakePebbleMessenger(),
            appSettings = AppSettings(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )

        engine.setActivityType(ActivityType.RUNNING)
        engine.prepare()

        val baseTs = kotlinx.datetime.Clock.System.now().epochSeconds
        // Fix GPS and start
        locationFlow.tryEmit(
            LocationPoint(35.6812, 139.7671, accuracy = 5.0, timestamp = Instant.fromEpochSeconds(baseTs))
        )
        engine.start()

        // Emit 3 GPS points: first has BLE HR (170), second & third have null HR (BT disconnected gap)
        locationFlow.tryEmit(
            LocationPoint(35.6813, 139.7672, accuracy = 5.0, heartRate = 170, timestamp = Instant.fromEpochSeconds(baseTs + 1))
        )
        locationFlow.tryEmit(
            LocationPoint(35.6814, 139.7673, accuracy = 5.0, heartRate = null, timestamp = Instant.fromEpochSeconds(baseTs + 2))
        )
        locationFlow.tryEmit(
            LocationPoint(35.6815, 139.7674, accuracy = 5.0, heartRate = null, timestamp = Instant.fromEpochSeconds(baseTs + 3))
        )

        // Downsampled 2s batch covering [baseTs+1 .. baseTs+4)
        val batch = PebbleTelemetryBatch(
            version = 1,
            flags = 0,
            startTimestampSeconds = baseTs + 1,
            intervalSeconds = 2,
            latestLiveHeartRate = 158,
            samples = listOf(
                PebbleTelemetrySample(baseTs + 1, 155, 5), // covers baseTs+1, baseTs+2
                PebbleTelemetrySample(baseTs + 3, 158, 6)  // covers baseTs+3, baseTs+4
            )
        )

        engine.ingestPebbleTelemetryBatch(batch)

        val route = engine.statistics.value.route
        assertEquals(3, route.size)
        // Existing BLE HR (170) must be preserved, NOT overwritten by Pebble HR (155)
        assertEquals(170, route[0].heartRate)
        // Missing HR gaps are backfilled by the 2s downsampled batch
        assertEquals(155, route[1].heartRate)
        assertEquals(158, route[2].heartRate)
        assertEquals(11, engine.statistics.value.steps)

        engine.pause()
    }

    @Test
    fun testIngestBatchInsertsGpsLessPointsForGpsLostGap() {
        val locationFlow = MutableSharedFlow<LocationPoint>(extraBufferCapacity = 16)
        val tracker = object : LocationTracker {
            override fun startTracking(): Flow<LocationPoint> = locationFlow
            override fun stopTracking() {}
        }
        val engine = RunTrackerEngine(
            locationTracker = tracker,
            pebbleMessenger = FakePebbleMessenger(),
            appSettings = AppSettings(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )

        engine.setActivityType(ActivityType.RUNNING)
        engine.prepare()

        val baseTs = kotlinx.datetime.Clock.System.now().epochSeconds
        locationFlow.tryEmit(
            LocationPoint(35.6812, 139.7671, accuracy = 5.0, timestamp = Instant.fromEpochSeconds(baseTs))
        )
        engine.start()

        // Emit GPS points at baseTs+1 and baseTs+20 (19-second GPS tunnel gap!)
        locationFlow.tryEmit(
            LocationPoint(35.6813, 139.7672, accuracy = 5.0, heartRate = 140, timestamp = Instant.fromEpochSeconds(baseTs + 1))
        )
        locationFlow.tryEmit(
            LocationPoint(35.6820, 139.7680, accuracy = 5.0, heartRate = 150, timestamp = Instant.fromEpochSeconds(baseTs + 20))
        )

        // Pebble buffered HR during the tunnel gap at baseTs+10 and baseTs+12
        val gapBatch = PebbleTelemetryBatch(
            version = 1,
            flags = 0,
            startTimestampSeconds = baseTs + 10,
            intervalSeconds = 2,
            latestLiveHeartRate = 150,
            samples = listOf(
                PebbleTelemetrySample(baseTs + 10, 145, 4),
                PebbleTelemetrySample(baseTs + 12, 148, 5)
            )
        )

        engine.ingestPebbleTelemetryBatch(gapBatch)

        val route = engine.statistics.value.route
        assertEquals(4, route.size)
        // Sorted chronologically: +1 (GPS), +10 (GPS-less HR), +12 (GPS-less HR), +20 (GPS)
        assertEquals(baseTs + 1, route[0].timestamp.epochSeconds)
        assertEquals(140, route[0].heartRate)
        assertEquals(baseTs + 10, route[1].timestamp.epochSeconds)
        assertEquals(0.0, route[1].latitude)
        assertEquals(145, route[1].heartRate)
        assertEquals(baseTs + 12, route[2].timestamp.epochSeconds)
        assertEquals(0.0, route[2].latitude)
        assertEquals(148, route[2].heartRate)
        assertEquals(baseTs + 20, route[3].timestamp.epochSeconds)
        assertEquals(150, route[3].heartRate)

        engine.pause()
    }

    @Test
    fun test60Minute36PacketFullBackfillConsistency() {
        val locationFlow = MutableSharedFlow<LocationPoint>(extraBufferCapacity = 4096)
        val tracker = object : LocationTracker {
            override fun startTracking(): Flow<LocationPoint> = locationFlow
            override fun stopTracking() {}
        }
        val engine = RunTrackerEngine(
            locationTracker = tracker,
            pebbleMessenger = FakePebbleMessenger(),
            appSettings = AppSettings(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )

        engine.setActivityType(ActivityType.RUNNING)
        engine.prepare()

        val baseTs = kotlinx.datetime.Clock.System.now().epochSeconds
        locationFlow.tryEmit(
            LocationPoint(35.6812, 139.7671, accuracy = 5.0, timestamp = Instant.fromEpochSeconds(baseTs))
        )
        engine.start()

        // Simulate 60 minutes (3600s) of GPS points with null HR (BT disconnected entire time)
        for (sec in 1..3600) {
            locationFlow.tryEmit(
                LocationPoint(
                    latitude = 35.6812 + sec * 0.00001,
                    longitude = 139.7671,
                    accuracy = 5.0,
                    heartRate = null,
                    timestamp = Instant.fromEpochSeconds(baseTs + sec)
                )
            )
        }
        assertEquals(3600, engine.statistics.value.route.size)

        // Simulate Pebble reconnecting and flushing 36 packets of 100 samples each
        for (pktIdx in 0 until 36) {
            val startSec = baseTs + 1 + pktIdx * 100
            val samples = (0 until 100).map { j ->
                PebbleTelemetrySample(
                    timestampSeconds = startSec + j,
                    heartRate = 140 + (j % 20),
                    stepDelta = 2
                )
            }
            val batch = PebbleTelemetryBatch(
                version = 1,
                flags = if (pktIdx < 35) PebbleTelemetryBatch.FLAG_HAS_MORE else 0,
                startTimestampSeconds = startSec,
                intervalSeconds = 1,
                latestLiveHeartRate = 159,
                samples = samples
            )
            engine.ingestPebbleTelemetryBatch(batch)
        }

        val stats = engine.statistics.value
        assertEquals(7200, stats.steps)
        assertEquals(3600, stats.route.size)
        assertTrue(stats.route.all { it.heartRate != null })
        assertEquals(159, stats.latestPebbleHeartRate)

        engine.pause()
    }

    @Test
    fun testClockSkewAndPost2038TimestampAndMalformedBytes() {
        // Post-2038 unsigned 32-bit timestamp (bit 31 set: 0x90000000 = 2415919104)
        val futureTs = 0x90000000L
        val packet = buildWirePacket(
            flags = PebbleTelemetryBatch.FLAG_FROM_PERSIST,
            startTs = futureTs,
            intervalSec = 4,
            latestHr = 255, // out of valid 30..250 -> null
            samples = listOf(255 to 255, 29 to 0, 120 to 10)
        )
        val decoded = PebbleTelemetryBatchDecoder.decode(packet)
        assertNotNull(decoded)
        assertEquals(futureTs, decoded.startTimestampSeconds)
        assertNull(decoded.latestLiveHeartRate)
        assertNull(decoded.samples[0].heartRate)
        assertEquals(255, decoded.samples[0].stepDelta)
        assertNull(decoded.samples[1].heartRate)
        assertEquals(120, decoded.samples[2].heartRate)

        // Odd trailing byte should still safely decode complete 2-byte samples without crashing
        val oddPacket = packet + byteArrayOf(0x7F)
        val oddDecoded = PebbleTelemetryBatchDecoder.decode(oddPacket)
        assertNotNull(oddDecoded)
        assertEquals(3, oddDecoded.samples.size)
    }

    @Test
    fun testBackfillAcceptedWhilePausedAndFinished() {
        val engine = RunTrackerEngine(
            locationTracker = FakeLocationTracker(),
            pebbleMessenger = FakePebbleMessenger(),
            appSettings = AppSettings(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )

        engine.setActivityType(ActivityType.TREADMILL)
        engine.prepare()
        engine.start()
        engine.pause()

        val baseTs = kotlinx.datetime.Clock.System.now().epochSeconds
        val pausedBatch = PebbleTelemetryBatch(
            version = 1,
            flags = 0,
            startTimestampSeconds = baseTs,
            intervalSeconds = 1,
            latestLiveHeartRate = 135,
            samples = listOf(PebbleTelemetrySample(baseTs, 135, 10))
        )
        engine.ingestPebbleTelemetryBatch(pausedBatch)
        assertEquals(10, engine.statistics.value.steps)

        engine.finish()
        val finishedBatch = PebbleTelemetryBatch(
            version = 1,
            flags = 0,
            startTimestampSeconds = baseTs + 1,
            intervalSeconds = 1,
            latestLiveHeartRate = 130,
            samples = listOf(
                PebbleTelemetrySample(baseTs + 1, 130, 5),     // within workout -> accepted
                PebbleTelemetrySample(baseTs + 120, 125, 50)   // 2 min after finish() -> must be ignored!
            )
        )
        engine.ingestPebbleTelemetryBatch(finishedBatch)
        assertEquals(15, engine.statistics.value.steps)
    }

    @Test
    fun testSplitCalculatorIgnoresGpsLessOfflineGapPoints() {
        val baseTs = 1700000000L
        // ~1.5 km run along latitude 35.68..35.6935 (~111m per 0.001 deg) with (0.0, 0.0) offline HR gap points interleaved
        val route = listOf(
            LocationPoint(35.6800, 139.7671, heartRate = 140, timestamp = Instant.fromEpochSeconds(baseTs)),
            LocationPoint(0.0, 0.0, heartRate = 145, timestamp = Instant.fromEpochSeconds(baseTs + 100)),
            LocationPoint(35.6850, 139.7671, heartRate = 150, timestamp = Instant.fromEpochSeconds(baseTs + 200)),
            LocationPoint(0.0, 0.0, heartRate = 155, timestamp = Instant.fromEpochSeconds(baseTs + 300)),
            LocationPoint(35.6900, 139.7671, heartRate = 160, timestamp = Instant.fromEpochSeconds(baseTs + 400)),
            LocationPoint(35.6935, 139.7671, heartRate = 165, timestamp = Instant.fromEpochSeconds(baseTs + 540))
        )

        val splits = hag1987haaa.pebble.iron.util.SplitCalculator.calculateSplits(route, isMetric = true)
        // Must NOT produce 14,000+ bogus splits from (0.0, 0.0) jumps! Should be 2 splits (1km + ~0.5km partial)
        assertEquals(2, splits.size)
        assertEquals(1000.0, splits[0].distanceMeters)
        assertTrue(splits[1].isLastPartial)
        assertTrue(splits[0].avgHeartRate != null && splits[0].avgHeartRate!! in 140.0..160.0)
    }

    @Test
    fun testOneWeekLaterAutoMergeIntoSavedWorkoutAndExporters() {
        val nowSec = 1764430000L
        val oneWeekAgoStart = nowSec - (7L * 86400L)
        val oneWeekAgoEnd = oneWeekAgoStart + 600L // 10-minute workout

        // Workout saved 1 week ago while BT was disconnected (no HR, no steps)
        val oldRun = hag1987haaa.pebble.iron.domain.model.RunActivity(
            id = 42L,
            name = "Last Week Run",
            type = ActivityType.RUNNING,
            startTime = Instant.fromEpochSeconds(oneWeekAgoStart),
            endTime = Instant.fromEpochSeconds(oneWeekAgoEnd),
            distanceMeters = 1600.0,
            durationSeconds = 600L,
            averagePaceSecondsPerKm = 375.0,
            calories = 100.0,
            steps = 0,
            avgHeartRate = null,
            maxHeartRate = null,
            route = listOf(
                LocationPoint(35.6800, 139.7671, heartRate = null, timestamp = Instant.fromEpochSeconds(oneWeekAgoStart + 10)),
                LocationPoint(35.6850, 139.7671, heartRate = null, timestamp = Instant.fromEpochSeconds(oneWeekAgoStart + 300)),
                LocationPoint(35.6944, 139.7671, heartRate = null, timestamp = Instant.fromEpochSeconds(oneWeekAgoStart + 590)),
            )
        )
        // A newer workout from today (must NOT be matched!)
        val todayRun = hag1987haaa.pebble.iron.domain.model.RunActivity(
            id = 99L,
            name = "Today Run",
            type = ActivityType.RUNNING,
            startTime = Instant.fromEpochSeconds(nowSec - 1800L),
            endTime = Instant.fromEpochSeconds(nowSec - 1200L),
            distanceMeters = 1000.0,
            durationSeconds = 600L,
            averagePaceSecondsPerKm = 600.0,
            route = emptyList(),
        )

        // 1 week later, Pebble flushes persisted chunks from last week's workout + extra post-finish samples
        val chunk1 = PebbleTelemetryBatch(
            version = 1,
            flags = 0x05, // HAS_MORE | FROM_PERSIST
            startTimestampSeconds = oneWeekAgoStart + 10,
            intervalSeconds = 2,
            latestLiveHeartRate = 155,
            samples = listOf(
                PebbleTelemetrySample(oneWeekAgoStart + 10, 142, 40),
                PebbleTelemetrySample(oneWeekAgoStart + 150, 152, 200), // GPS-gap HR point!
            )
        )
        val chunk2 = PebbleTelemetryBatch(
            version = 1,
            flags = 0x04, // FROM_PERSIST (final chunk, hasMore=false)
            startTimestampSeconds = oneWeekAgoStart + 300,
            intervalSeconds = 2,
            latestLiveHeartRate = 162,
            samples = listOf(
                PebbleTelemetrySample(oneWeekAgoStart + 300, 158, 350),
                PebbleTelemetrySample(oneWeekAgoStart + 590, 162, 410),
                PebbleTelemetrySample(oneWeekAgoEnd + 120, 110, 999), // 2 min after finish -> must be ignored!
            )
        )

        val matched = SavedRunTelemetryMerger.findMatchingRun(listOf(todayRun, oldRun), listOf(chunk1, chunk2))
        assertEquals(42L, matched?.id)

        val result = SavedRunTelemetryMerger.merge(oldRun, listOf(chunk1, chunk2))
        assertTrue(result.modified)
        assertEquals(1000, result.updatedRun.steps) // 40 + 200 + 350 + 410 (999 ignored!)
        assertEquals(162.0, result.updatedRun.maxHeartRate)
        assertTrue(result.updatedRun.avgHeartRate != null && result.updatedRun.avgHeartRate!! in 150.0..156.0)
        assertEquals(4, result.updatedRun.route.size) // 3 GPS + 1 GPS-less gap point

        // Idempotency check: re-merging the same batches must not double-count steps or add duplicate points
        val secondMerge = SavedRunTelemetryMerger.merge(result.updatedRun, listOf(chunk1, chunk2))
        assertFalse(secondMerge.modified)
        assertEquals(1000, secondMerge.updatedRun.steps)
        assertEquals(4, secondMerge.updatedRun.route.size)

        // Verify exporters & SplitCalculator all succeed cleanly on the merged workout
        val tcx = hag1987haaa.pebble.iron.util.TcxExporter.export(result.updatedRun)
        assertTrue(tcx.contains("<Value>152</Value>"))
        assertTrue(tcx.contains("<Value>162</Value>"))

        val gpx = hag1987haaa.pebble.iron.util.GpxExporter.export(result.updatedRun)
        assertTrue(gpx.contains("<gpxtpx:hr>142</gpxtpx:hr>"))
        assertFalse(gpx.contains("lat=\"0.0\""))

        val fit = hag1987haaa.pebble.iron.util.FitExporter.export(result.updatedRun)
        assertTrue(fit.size > 100)

        val splits = hag1987haaa.pebble.iron.util.SplitCalculator.calculateSplits(result.updatedRun.route, isMetric = true)
        assertEquals(2, splits.size)
    }

    @Test
    fun testDecodeOfflineSessionMetaValidAndMalformed() {
        fun putU32Le(buf: ByteArray, offset: Int, value: Long) {
            buf[offset] = (value and 0xFF).toByte()
            buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
            buf[offset + 2] = ((value shr 16) and 0xFF).toByte()
            buf[offset + 3] = ((value shr 24) and 0xFF).toByte()
        }

        val startSec = 1765000000L
        val endSec = startSec + 1800L
        val packet = ByteArray(PebbleOfflineSessionMeta.PACKET_SIZE)
        packet[0] = PebbleOfflineSessionMeta.VERSION.toByte()
        packet[1] = PebbleOfflineSessionMeta.STATE_FINISHED.toByte()
        packet[2] = 0 // RUNNING
        packet[3] = PebbleOfflineSessionMeta.FLAG_HAS_TELEMETRY.toByte()
        putU32Le(packet, 4, startSec)
        putU32Le(packet, 8, endSec)
        putU32Le(packet, 12, 1750L)
        putU32Le(packet, 16, 4200L)
        packet[20] = 148.toByte()
        packet[21] = 172.toByte()

        val decoded = PebbleOfflineSessionDecoder.decode(packet)
        assertNotNull(decoded)
        assertTrue(decoded.isFinished)
        assertTrue(decoded.hasTelemetrySamples)
        assertEquals(0, decoded.activityTypeId)
        assertEquals(startSec, decoded.startEpochSeconds)
        assertEquals(endSec, decoded.endEpochSeconds)
        assertEquals(1750L, decoded.activeDurationSeconds)
        assertEquals(4200, decoded.totalSteps)
        assertEquals(148, decoded.avgHeartRate)
        assertEquals(172, decoded.maxHeartRate)

        // Malformed / truncated / wrong version packets are rejected cleanly
        assertNull(PebbleOfflineSessionDecoder.decode(ByteArray(10)))
        val wrongVer = packet.copyOf().also { it[0] = 99 }
        assertNull(PebbleOfflineSessionDecoder.decode(wrongVer))
    }
}
