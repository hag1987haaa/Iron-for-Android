package hag1987haaa.pebble.iron.domain.ble

/**
 * Decodes Cycling Speed and Cadence Measurement (0x2A5B) notifications for ONE sensor.
 *
 * Each connected sensor needs its own decoder: the cumulative counters and event times
 * are per-device, so mixing two sensors through one decoder would produce garbage.
 * Many cheap sensors (e.g. switchable speed/cadence pods) report only wheel data or
 * only crank data, so a bike may have two sensors whose readings are merged by
 * [CscReadingMerger].
 */
class CscDecoder(wheelCircumferenceMm: Int = DEFAULT_WHEEL_CIRCUMFERENCE_MM) {

    data class Update(
        val hasWheel: Boolean,
        val hasCrank: Boolean,
        /** New cadence, or null when this packet did not change it. */
        val cadenceRpm: Int?,
        /** New wheel speed, or null when this packet did not change it. */
        val speedKmh: Double?,
        /** Distance since this decoder first saw wheel data, or null. */
        val distanceMeters: Double?,
    )

    var wheelCircumferenceMm: Int = wheelCircumferenceMm
        set(value) { if (value > 0) field = value }

    private var lastCrankRevolutions: Int? = null
    private var lastCrankEventTime: Int? = null // 1/1024 s
    private var lastCrankUpdateMs: Long = 0L

    private var lastWheelRevolutions: Long? = null
    private var lastWheelEventTime: Int? = null // 1/1024 s
    private var initialWheelRevolutions: Long? = null

    fun reset() {
        lastCrankRevolutions = null
        lastCrankEventTime = null
        lastWheelRevolutions = null
        lastWheelEventTime = null
    }

    fun decode(data: ByteArray, nowMs: Long): Update? {
        if (data.isEmpty()) return null
        var offset = 0
        val flags = data[offset++].toInt() and 0xFF
        val hasWheel = (flags and 0x01) != 0
        val hasCrank = (flags and 0x02) != 0

        var speed: Double? = null
        var distance: Double? = null
        var cadence: Int? = null
        var sawWheel = false
        var sawCrank = false

        if (hasWheel && data.size >= offset + 6) {
            val wheelRev = (data[offset].toLong() and 0xFF) or
                ((data[offset + 1].toLong() and 0xFF) shl 8) or
                ((data[offset + 2].toLong() and 0xFF) shl 16) or
                ((data[offset + 3].toLong() and 0xFF) shl 24)
            offset += 4
            val wheelTime = (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
            offset += 2
            sawWheel = true
            val result = wheel(wheelRev, wheelTime)
            speed = result.first
            distance = result.second
        }

        if (hasCrank && data.size >= offset + 4) {
            val crankRev = (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
            offset += 2
            val crankTime = (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
            sawCrank = true
            cadence = crank(crankRev, crankTime, nowMs)
        }

        return Update(sawWheel, sawCrank, cadence, speed, distance)
    }

    private fun crank(crankRev: Int, crankTime: Int, nowMs: Long): Int? {
        val prevRev = lastCrankRevolutions
        val prevTime = lastCrankEventTime
        var result: Int? = null

        if (prevRev != null && prevTime != null) {
            var diffRev = crankRev - prevRev
            if (diffRev < 0) diffRev += 65536
            var diffTime = crankTime - prevTime
            if (diffTime < 0) diffTime += 65536

            if (diffRev > 0 && diffTime > 0) {
                val timeSec = diffTime / 1024.0
                result = ((diffRev / timeSec) * 60.0).toInt().coerceIn(0, 250)
                lastCrankUpdateMs = nowMs
            } else if (diffRev == 0 && (nowMs - lastCrankUpdateMs > 3000)) {
                // Crank has not turned for 3 s: cadence is 0.
                result = 0
            }
        } else {
            lastCrankUpdateMs = nowMs
        }

        lastCrankRevolutions = crankRev
        lastCrankEventTime = crankTime
        return result
    }

    private fun wheel(wheelRev: Long, wheelTime: Int): Pair<Double?, Double?> {
        val prevRev = lastWheelRevolutions
        val prevTime = lastWheelEventTime
        if (initialWheelRevolutions == null) initialWheelRevolutions = wheelRev

        val wheelCircM = wheelCircumferenceMm / 1000.0
        val distM = (wheelRev - (initialWheelRevolutions ?: wheelRev)) * wheelCircM
        val distance = if (distM >= 0) distM else null

        var speed: Double? = null
        if (prevRev != null && prevTime != null) {
            var diffRev = wheelRev - prevRev
            if (diffRev < 0) diffRev += 0x100000000L
            var diffTime = wheelTime - prevTime
            if (diffTime < 0) diffTime += 65536

            if (diffRev > 0 && diffTime > 0) {
                val timeSec = diffTime / 1024.0
                speed = ((diffRev * wheelCircM) / timeSec * 3.6).coerceIn(0.0, 150.0)
            } else if (diffRev == 0L) {
                speed = 0.0
            }
        }

        lastWheelRevolutions = wheelRev
        lastWheelEventTime = wheelTime
        return speed to distance
    }

    companion object {
        const val DEFAULT_WHEEL_CIRCUMFERENCE_MM = 2105 // 700x25C
    }
}

/** What one connected speed/cadence sensor is currently reporting. */
data class CscDeviceReading(
    val address: String,
    val isConnected: Boolean = false,
    val isDataActive: Boolean = false,
    /** Set once the sensor has sent crank (cadence) data. */
    val providesCadence: Boolean = false,
    /** Set once the sensor has sent wheel (speed) data. */
    val providesSpeed: Boolean = false,
    val cadenceRpm: Int? = null,
    val speedKmh: Double? = null,
    val distanceMeters: Double? = null,
    val lastCrankMs: Long = 0L,
    val lastWheelMs: Long = 0L,
)

/** Combines several sensors (e.g. a separate speed pod and cadence pod) into one bike reading. */
object CscReadingMerger {
    data class Merged(
        val isConnected: Boolean,
        val isDataActive: Boolean,
        val cadenceRpm: Int?,
        val speedKmh: Double?,
        val distanceMeters: Double?,
    )

    fun merge(readings: Collection<CscDeviceReading>): Merged {
        val cadenceSource = readings
            .filter { it.isConnected && it.providesCadence }
            .maxByOrNull { it.lastCrankMs }
        val speedSource = readings
            .filter { it.isConnected && it.providesSpeed }
            .maxByOrNull { it.lastWheelMs }
        return Merged(
            isConnected = readings.any { it.isConnected },
            isDataActive = readings.any { it.isConnected && it.isDataActive },
            cadenceRpm = cadenceSource?.cadenceRpm,
            speedKmh = speedSource?.speedKmh,
            distanceMeters = speedSource?.distanceMeters,
        )
    }

    /** Most sensors you would put on one bike: one speed, one cadence, plus a spare combo. */
    const val MAX_SENSORS = 3

    /**
     * Which registered sensors to connect automatically: the pinned one first, then the
     * last one paired, then the rest in the order they were registered.
     */
    fun autoConnectAddresses(
        preferred: String?,
        lastUsed: String?,
        registeredEntries: List<String>,
    ): List<String> =
        (listOfNotNull(preferred, lastUsed) + registeredEntries.map { it.substringBefore("|") })
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_SENSORS)
}
