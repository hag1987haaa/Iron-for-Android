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
}
