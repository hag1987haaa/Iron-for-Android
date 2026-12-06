package hag1987haaa.pebble.iron.domain.ble

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class BleUnsupportedDeviceEvent(
    val sensorType: BleSensorType,
    val address: String,
)

/**
 * Broadcasts when a registered BLE device is rejected via GATT REASON_NOT_SUPPORTED
 * so Settings UI can immediately drop it from the displayed list.
 */
object BleUnsupportedDeviceNotifier {
    private val _events = MutableSharedFlow<BleUnsupportedDeviceEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<BleUnsupportedDeviceEvent> = _events.asSharedFlow()

    fun notify(sensorType: BleSensorType, address: String) {
        _events.tryEmit(BleUnsupportedDeviceEvent(sensorType, address))
    }
}
