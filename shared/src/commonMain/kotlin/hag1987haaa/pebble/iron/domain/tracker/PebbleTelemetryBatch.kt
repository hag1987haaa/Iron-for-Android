package hag1987haaa.pebble.iron.domain.tracker

data class PebbleTelemetrySample(
    val timestampSeconds: Long,
    val heartRate: Int?,
    val stepDelta: Int
)

data class PebbleTelemetryBatch(
    val version: Int,
    val flags: Int,
    val startTimestampSeconds: Long,
    val intervalSeconds: Int,
    val latestLiveHeartRate: Int?,
    val samples: List<PebbleTelemetrySample>
) {
    val hasMore: Boolean get() = (flags and FLAG_HAS_MORE) != 0
    val isLive: Boolean get() = (flags and FLAG_LIVE) != 0
    val isFromPersist: Boolean get() = (flags and FLAG_FROM_PERSIST) != 0

    companion object {
        const val VERSION = 1
        const val HEADER_SIZE = 8
        const val SAMPLE_SIZE = 2

        const val FLAG_HAS_MORE = 1 shl 0
        const val FLAG_LIVE = 1 shl 1
        const val FLAG_FROM_PERSIST = 1 shl 2
    }
}

object PebbleTelemetryBatchDecoder {
    fun decode(bytes: ByteArray): PebbleTelemetryBatch? {
        if (bytes.size < PebbleTelemetryBatch.HEADER_SIZE + PebbleTelemetryBatch.SAMPLE_SIZE) {
            return null
        }

        val version = bytes[0].toInt() and 0xFF
        if (version != PebbleTelemetryBatch.VERSION) {
            return null
        }

        val flags = bytes[1].toInt() and 0xFF
        val startTs = ((bytes[2].toLong() and 0xFFL)) or
            ((bytes[3].toLong() and 0xFFL) shl 8) or
            ((bytes[4].toLong() and 0xFFL) shl 16) or
            ((bytes[5].toLong() and 0xFFL) shl 24)
        val intervalSec = (bytes[6].toInt() and 0xFF).coerceAtLeast(1)
        val rawLatestHr = bytes[7].toInt() and 0xFF
        val latestLiveHr = if (rawLatestHr in 30..250) rawLatestHr else null

        val bodyBytes = bytes.size - PebbleTelemetryBatch.HEADER_SIZE
        val sampleCount = bodyBytes / PebbleTelemetryBatch.SAMPLE_SIZE
        if (sampleCount <= 0) return null

        val samples = ArrayList<PebbleTelemetrySample>(sampleCount)
        for (i in 0 until sampleCount) {
            val offset = PebbleTelemetryBatch.HEADER_SIZE + i * PebbleTelemetryBatch.SAMPLE_SIZE
            val rawHr = bytes[offset].toInt() and 0xFF
            val hr = if (rawHr in 30..250) rawHr else null
            val stepDelta = bytes[offset + 1].toInt() and 0xFF
            val ts = startTs + i.toLong() * intervalSec.toLong()
            samples.add(PebbleTelemetrySample(timestampSeconds = ts, heartRate = hr, stepDelta = stepDelta))
        }

        return PebbleTelemetryBatch(
            version = version,
            flags = flags,
            startTimestampSeconds = startTs,
            intervalSeconds = intervalSec,
            latestLiveHeartRate = latestLiveHr,
            samples = samples
        )
    }
}

data class PebbleOfflineSessionMeta(
    val version: Int,
    val sessionState: Int,
    val activityTypeId: Int,
    val flags: Int,
    val startEpochSeconds: Long,
    val endEpochSeconds: Long,
    val activeDurationSeconds: Long,
    val totalSteps: Int,
    val avgHeartRate: Int?,
    val maxHeartRate: Int?,
) {
    val isFinished: Boolean get() = sessionState == STATE_FINISHED
    val hasTelemetrySamples: Boolean get() = (flags and FLAG_HAS_TELEMETRY) != 0

    companion object {
        const val VERSION = 1
        const val PACKET_SIZE = 22
        const val STATE_ACTIVE = 1
        const val STATE_PAUSED = 2
        const val STATE_FINISHED = 3
        const val FLAG_HAS_TELEMETRY = 1 shl 0
    }
}

object PebbleOfflineSessionDecoder {
    private fun readUint32Le(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFFL)) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
    }

    fun decode(bytes: ByteArray): PebbleOfflineSessionMeta? {
        if (bytes.size < PebbleOfflineSessionMeta.PACKET_SIZE) return null
        val version = bytes[0].toInt() and 0xFF
        if (version != PebbleOfflineSessionMeta.VERSION) return null

        val sessionState = bytes[1].toInt() and 0xFF
        val activityTypeId = bytes[2].toInt() and 0xFF
        val flags = bytes[3].toInt() and 0xFF
        val startEpoch = readUint32Le(bytes, 4)
        val endEpoch = readUint32Le(bytes, 8)
        val activeDuration = readUint32Le(bytes, 12)
        val totalSteps = readUint32Le(bytes, 16).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        val rawAvgHr = bytes[20].toInt() and 0xFF
        val rawMaxHr = bytes[21].toInt() and 0xFF

        return PebbleOfflineSessionMeta(
            version = version,
            sessionState = sessionState,
            activityTypeId = activityTypeId,
            flags = flags,
            startEpochSeconds = startEpoch,
            endEpochSeconds = endEpoch,
            activeDurationSeconds = activeDuration,
            totalSteps = totalSteps,
            avgHeartRate = if (rawAvgHr in 30..250) rawAvgHr else null,
            maxHeartRate = if (rawMaxHr in 30..250) rawMaxHr else null,
        )
    }
}
