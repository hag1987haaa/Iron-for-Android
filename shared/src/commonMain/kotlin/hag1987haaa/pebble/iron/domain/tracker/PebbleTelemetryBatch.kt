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
