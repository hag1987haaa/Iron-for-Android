package hag1987haaa.pebble.iron.ble

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.content.Context
import android.util.Log
import hag1987haaa.pebble.iron.domain.ble.BleCscManager
import hag1987haaa.pebble.iron.domain.ble.CscDecoder
import hag1987haaa.pebble.iron.domain.ble.CscDeviceReading
import hag1987haaa.pebble.iron.domain.ble.CscReadingMerger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import no.nordicsemi.android.ble.BleManager
import no.nordicsemi.android.ble.observer.ConnectionObserver
import java.util.UUID

/**
 * Speed & cadence sensors. Each sensor gets its own GATT connection and decoder, so a
 * separate speed pod and cadence pod work together; their readings are merged by
 * [CscReadingMerger] into the bike-level flows.
 */
class AndroidBleCscManager(private val context: Context) : BleCscManager {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val lock = Any()

    private val _cadenceRpm = MutableStateFlow<Int?>(null)
    override val cadenceRpm: StateFlow<Int?> = _cadenceRpm.asStateFlow()

    private val _wheelSpeedKmh = MutableStateFlow<Double?>(null)
    override val wheelSpeedKmh: StateFlow<Double?> = _wheelSpeedKmh.asStateFlow()

    private val _cumulativeDistanceMeters = MutableStateFlow<Double?>(null)
    override val cumulativeDistanceMeters: StateFlow<Double?> = _cumulativeDistanceMeters.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    override val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _isDataActive = MutableStateFlow(false)
    override val isDataActive: StateFlow<Boolean> = _isDataActive.asStateFlow()

    private val _deviceReadings = MutableStateFlow<Map<String, CscDeviceReading>>(emptyMap())
    override val deviceReadings: StateFlow<Map<String, CscDeviceReading>> = _deviceReadings.asStateFlow()

    private var wheelCircumferenceMm: Int = CscDecoder.DEFAULT_WHEEL_CIRCUMFERENCE_MM

    /** Every sensor we are connected or trying to connect to, by address. */
    private val links = LinkedHashMap<String, SensorLink>()

    private inner class SensorLink(val address: String) {
        val decoder = CscDecoder(wheelCircumferenceMm)
        var manager: CscBleManager? = null
        var connectJob: Job? = null
        var silenceJob: Job? = null
        var reading = CscDeviceReading(address)
    }

    override fun setWheelCircumferenceMm(mm: Int) {
        if (mm <= 0) return
        synchronized(lock) {
            wheelCircumferenceMm = mm
            links.values.forEach { it.decoder.wheelCircumferenceMm = mm }
        }
    }

    // --- Merged state ---

    private fun publish() {
        val readings = synchronized(lock) { links.mapValues { it.value.reading } }
        val merged = CscReadingMerger.merge(readings.values)
        _deviceReadings.value = readings
        _isConnected.value = merged.isConnected
        _isDataActive.value = merged.isDataActive
        _cadenceRpm.value = merged.cadenceRpm
        _wheelSpeedKmh.value = merged.speedKmh
        _cumulativeDistanceMeters.value = merged.distanceMeters
    }

    private fun updateLink(address: String, change: (CscDeviceReading) -> CscDeviceReading) {
        synchronized(lock) {
            val link = links[address] ?: return
            link.reading = change(link.reading)
        }
        publish()
    }

    // --- Per-sensor connection ---

    private fun createObserver(address: String) = object : ConnectionObserver {
        override fun onDeviceConnecting(device: BluetoothDevice) { Log.i("BleCSC", "Connecting $address") }
        override fun onDeviceConnected(device: BluetoothDevice) { Log.i("BleCSC", "Connected $address") }
        override fun onDeviceFailedToConnect(device: BluetoothDevice, reason: Int) {
            updateLink(address) { it.copy(isConnected = false, isDataActive = false) }
            if (reason == ConnectionObserver.REASON_NOT_SUPPORTED) {
                handleUnsupportedDevice(address)
                return
            }
            if (isWanted(address)) {
                Log.i("BleCSC", "Direct connect to $address failed (sensor might be OFF), waiting with autoConnect...")
                connectInternal(address, useAutoConnect = true)
            }
        }
        override fun onDeviceReady(device: BluetoothDevice) {
            Log.i("BleCSC", "Ready $address")
            updateLink(address) { it.copy(isConnected = true) }
        }
        override fun onDeviceDisconnecting(device: BluetoothDevice) {}
        override fun onDeviceDisconnected(device: BluetoothDevice, reason: Int) {
            synchronized(lock) { links[address]?.decoder?.reset() }
            updateLink(address) {
                it.copy(isConnected = false, isDataActive = false, cadenceRpm = null, speedKmh = null)
            }
            if (reason == ConnectionObserver.REASON_NOT_SUPPORTED) {
                handleUnsupportedDevice(address)
                return
            }
            if (reason != ConnectionObserver.REASON_SUCCESS && isWanted(address)) {
                connectInternal(address, useAutoConnect = true)
            }
        }
    }

    private fun isWanted(address: String) = synchronized(lock) { links.containsKey(address) }

    private fun handleUnsupportedDevice(address: String) {
        Log.w("BleCSC", "Device $address does not support CSC Service (0x1816); closing and removing registration")
        disconnect(address)
        val settings = hag1987haaa.pebble.iron.KmpDependencies.appSettings
        settings.registeredBleCscDevices = settings.registeredBleCscDevices.filter { !it.startsWith(address) }
        if (settings.preferredBleCscAddress == address) settings.preferredBleCscAddress = null
        if (settings.bleCscDeviceAddress == address) {
            settings.bleCscDeviceAddress = null
            settings.bleCscDeviceName = null
        }
        settings.save()
        hag1987haaa.pebble.iron.domain.ble.BleUnsupportedDeviceNotifier.notify(
            hag1987haaa.pebble.iron.domain.ble.BleSensorType.CSC,
            address,
        )
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(
                context.applicationContext,
                context.getString(hag1987haaa.pebble.iron.R.string.ble_unsupported_device_removed),
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun handleIncomingData(address: String, data: ByteArray?) {
        if (data == null || data.isEmpty()) return
        val nowMs = System.currentTimeMillis()
        val update = synchronized(lock) { links[address]?.decoder?.decode(data, nowMs) } ?: return
        resetSilenceTimeout(address)
        updateLink(address) { r ->
            r.copy(
                isDataActive = true,
                providesCadence = r.providesCadence || update.hasCrank,
                providesSpeed = r.providesSpeed || update.hasWheel,
                cadenceRpm = update.cadenceRpm ?: r.cadenceRpm,
                speedKmh = update.speedKmh ?: r.speedKmh,
                distanceMeters = update.distanceMeters ?: r.distanceMeters,
                lastCrankMs = if (update.hasCrank) nowMs else r.lastCrankMs,
                lastWheelMs = if (update.hasWheel) nowMs else r.lastWheelMs,
            )
        }
    }

    private fun resetSilenceTimeout(address: String) {
        synchronized(lock) {
            val link = links[address] ?: return
            link.silenceJob?.cancel()
            link.silenceJob = scope.launch {
                delay(4000)
                // Sensors stop transmitting when the wheel or crank stops turning.
                Log.w("BleCSC", "Silence timeout on $address (sensor stopped)")
                updateLink(address) { r ->
                    if (!r.isDataActive) r
                    else r.copy(
                        isDataActive = false,
                        cadenceRpm = if (r.providesCadence) 0 else r.cadenceRpm,
                        speedKmh = if (r.providesSpeed) 0.0 else r.speedKmh,
                    )
                }
            }
        }
    }

    override fun connect(address: String) {
        val alreadyConnected = synchronized(lock) { links[address]?.reading?.isConnected == true }
        if (alreadyConnected) return
        connectInternal(address, useAutoConnect = false)
    }

    private fun connectInternal(address: String, useAutoConnect: Boolean) {
        synchronized(lock) {
            val link = links.getOrPut(address) { SensorLink(address) }
            link.connectJob?.cancel()
            link.connectJob = scope.launch { connectTask(link, useAutoConnect) }
        }
        publish()
    }

    private suspend fun connectTask(link: SensorLink, useAutoConnect: Boolean) {
        link.manager?.let { it.close(); delay(200) }

        val newManager = CscBleManager(context, link.address)
        newManager.connectionObserver = createObserver(link.address)
        synchronized(lock) {
            if (links[link.address] !== link) return // removed while we waited
            link.manager = newManager
        }

        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter
        if (adapter == null || !adapter.isEnabled) return

        try {
            if (android.bluetooth.BluetoothAdapter.checkBluetoothAddress(link.address)) {
                newManager.connect(adapter.getRemoteDevice(link.address))
                    .retry(5, 500)
                    .useAutoConnect(useAutoConnect)
                    .enqueue()
            } else {
                Log.w("BleCSC", "Invalid Bluetooth address: ${link.address}")
            }
        } catch (e: Exception) {
            Log.e("BleCSC", "Connect fail ${link.address}: ${e.message}")
        }
    }

    private fun shutDown(link: SensorLink) {
        link.connectJob?.cancel()
        link.silenceJob?.cancel()
        link.manager?.let { m ->
            m.disconnect().enqueue()
            m.close()
        }
        link.manager = null
    }

    override fun disconnect(address: String) {
        val link = synchronized(lock) { links.remove(address) } ?: return
        shutDown(link)
        publish()
    }

    override fun disconnect() {
        val all = synchronized(lock) { links.values.toList().also { links.clear() } }
        all.forEach { shutDown(it) }
        publish()
    }

    override fun close() {
        disconnect()
    }

    private inner class CscBleManager(context: Context, private val address: String) : BleManager(context) {
        private var cscCharacteristic: BluetoothGattCharacteristic? = null

        override fun getGattCallback(): BleManagerGattCallback = object : BleManagerGattCallback() {
            override fun isRequiredServiceSupported(gatt: BluetoothGatt): Boolean {
                val service = gatt.getService(CSC_SERVICE_UUID)
                cscCharacteristic = service?.getCharacteristic(CSC_MEASUREMENT_CHARACTERISTIC_UUID)
                return cscCharacteristic != null
            }

            override fun initialize() {
                setNotificationCallback(cscCharacteristic)
                    .with { _, data -> handleIncomingData(address, data.value) }
                enableNotifications(cscCharacteristic).enqueue()
            }

            override fun onServicesInvalidated() { cscCharacteristic = null }
        }
        override fun shouldClearCacheWhenDisconnected(): Boolean = true
    }

    companion object {
        val CSC_SERVICE_UUID: UUID = UUID.fromString("00001816-0000-1000-8000-00805f9b34fb")
        val CSC_MEASUREMENT_CHARACTERISTIC_UUID: UUID = UUID.fromString("00002a5b-0000-1000-8000-00805f9b34fb")
    }
}
