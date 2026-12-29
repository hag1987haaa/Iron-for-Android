package hag1987haaa.pebble.iron.domain.ble

import kotlinx.coroutines.flow.StateFlow

/**
 * Cycling speed and cadence sensors. Several can be connected at once (for example a
 * separate speed sensor and cadence sensor); the bike-level flows below merge them.
 */
interface BleCscManager {
    val cadenceRpm: StateFlow<Int?>
    val wheelSpeedKmh: StateFlow<Double?>
    val cumulativeDistanceMeters: StateFlow<Double?>
    val isConnected: StateFlow<Boolean>
    val isDataActive: StateFlow<Boolean>

    /** Per-sensor state, keyed by address. */
    val deviceReadings: StateFlow<Map<String, CscDeviceReading>>

    fun setWheelCircumferenceMm(mm: Int)

    /** Connects this sensor too, keeping any other sensor already connected. */
    fun connect(address: String)

    /** Disconnects and forgets one sensor. */
    fun disconnect(address: String)

    /** Disconnects every sensor. */
    fun disconnect()
    fun close()
}
