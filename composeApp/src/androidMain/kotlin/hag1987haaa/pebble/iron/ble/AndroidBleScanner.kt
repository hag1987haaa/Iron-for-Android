package hag1987haaa.pebble.iron.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.ParcelUuid
import android.util.Log
import hag1987haaa.pebble.iron.domain.ble.BleDevice
import hag1987haaa.pebble.iron.domain.ble.BleScanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import no.nordicsemi.android.support.v18.scanner.BluetoothLeScannerCompat
import no.nordicsemi.android.support.v18.scanner.ScanCallback
import no.nordicsemi.android.support.v18.scanner.ScanFilter
import no.nordicsemi.android.support.v18.scanner.ScanResult
import no.nordicsemi.android.support.v18.scanner.ScanSettings

class AndroidBleScanner(private val context: Context) : BleScanner {
    private val scanner = BluetoothLeScannerCompat.getScanner()
    
    private val _foundDevices = MutableStateFlow<List<BleDevice>>(emptyList())
    override val foundDevices: StateFlow<List<BleDevice>> = _foundDevices.asStateFlow()
    
    private val _isScanning = MutableStateFlow(false)
    override val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var scanAllNamedMode: Boolean = false

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            try {
                val device = result.device ?: return
                val uuids = result.scanRecord?.serviceUuids?.map { it.uuid.toString() } ?: emptyList()
                val devName = try {
                    device.name ?: result.scanRecord?.deviceName
                } catch (_: SecurityException) {
                    result.scanRecord?.deviceName
                }

                // In broad scan mode, skip completely anonymous beacons (no name and no fitness UUID)
                val hasFitnessUuid = uuids.any { u -> DEFAULT_FITNESS_SERVICE_UUIDS.any { it.equals(u, ignoreCase = true) } }
                if (scanAllNamedMode && devName.isNullOrBlank() && !hasFitnessUuid) {
                    return
                }

                val bleDevice = BleDevice(
                    name = devName,
                    address = device.address,
                    rssi = result.rssi,
                    serviceUuids = uuids
                )
                
                upsertFoundDevice(bleDevice)
            } catch (e: Exception) {
                Log.e("AndroidBleScanner", "Error processing scan result", e)
            }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.e("AndroidBleScanner", "Scan failed with error: $errorCode")
            _isScanning.value = false
        }
    }

    private fun upsertFoundDevice(incoming: BleDevice) {
        val currentList = _foundDevices.value
        val existingIndex = currentList.indexOfFirst { it.address.equals(incoming.address, ignoreCase = true) }
        if (existingIndex < 0) {
            _foundDevices.value = sortDevices(currentList + incoming)
            Log.d(
                "AndroidBleScanner",
                "Found device: ${incoming.name} (${incoming.address}), rssi=${incoming.rssi}, connected=${incoming.isConnectedToSystem}, uuids=${incoming.serviceUuids}"
            )
        } else {
            val existing = currentList[existingIndex]
            val mergedUuids = (existing.serviceUuids + incoming.serviceUuids).distinctBy { it.lowercase() }
            val mergedName = existing.name?.takeIf { it.isNotBlank() } ?: incoming.name
            val mergedConnected = existing.isConnectedToSystem || incoming.isConnectedToSystem
            val mergedRssi = if (incoming.rssi != 0) incoming.rssi else existing.rssi

            if (mergedUuids != existing.serviceUuids ||
                mergedName != existing.name ||
                mergedConnected != existing.isConnectedToSystem
            ) {
                val updatedList = currentList.toMutableList()
                updatedList[existingIndex] = existing.copy(
                    name = mergedName,
                    rssi = mergedRssi,
                    serviceUuids = mergedUuids,
                    isConnectedToSystem = mergedConnected
                )
                _foundDevices.value = sortDevices(updatedList)
            }
        }
    }

    private fun sortDevices(devices: List<BleDevice>): List<BleDevice> {
        return devices.sortedWith(
            compareByDescending<BleDevice> { it.isFitnessSensor }
                .thenByDescending { it.isConnectedToSystem }
                .thenByDescending { it.rssi }
        )
    }

    /**
     * スキャン開始時に、既にOSとGATT接続中またはペアリング済みのBLEデバイスを即座に候補へ追加する。
     * 他アプリやOSと接続中でアドバタイズを停止している心拍計等も検出できるようにするため。
     */
    @SuppressLint("MissingPermission")
    private fun seedKnownConnectedAndBondedDevices(serviceUuidsFilter: List<String>) {
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return
        val seeded = LinkedHashMap<String, BleDevice>()

        fun addCandidate(device: BluetoothDevice, isConnectedGatt: Boolean) {
            val address = device.address ?: return
            val name = try {
                device.name
            } catch (_: SecurityException) {
                null
            }
            val uuids = try {
                device.uuids?.map { it.uuid.toString() } ?: emptyList()
            } catch (_: SecurityException) {
                emptyList()
            }

            if (serviceUuidsFilter.isNotEmpty()) {
                val matchesFilter = uuids.any { u -> serviceUuidsFilter.any { it.equals(u, ignoreCase = true) } }
                if (!matchesFilter && !isConnectedGatt) return
            } else {
                val hasFitnessUuid = uuids.any { u -> DEFAULT_FITNESS_SERVICE_UUIDS.any { it.equals(u, ignoreCase = true) } }
                if (name.isNullOrBlank() && !hasFitnessUuid) return
            }

            val existing = seeded[address]
            seeded[address] = if (existing == null) {
                BleDevice(
                    name = name,
                    address = address,
                    rssi = if (isConnectedGatt) -50 else -80,
                    serviceUuids = uuids,
                    isConnectedToSystem = isConnectedGatt
                )
            } else {
                existing.copy(
                    name = existing.name ?: name,
                    serviceUuids = (existing.serviceUuids + uuids).distinctBy { it.lowercase() },
                    isConnectedToSystem = existing.isConnectedToSystem || isConnectedGatt,
                    rssi = if (isConnectedGatt) -50 else existing.rssi
                )
            }
        }

        try {
            bluetoothManager.getConnectedDevices(BluetoothProfile.GATT).forEach { device ->
                addCandidate(device, isConnectedGatt = true)
            }
        } catch (e: Exception) {
            Log.w("AndroidBleScanner", "Failed to query connected GATT devices", e)
        }

        try {
            bluetoothManager.adapter?.bondedDevices?.forEach { device ->
                val type = try {
                    device.type
                } catch (_: SecurityException) {
                    BluetoothDevice.DEVICE_TYPE_UNKNOWN
                }
                if (type == BluetoothDevice.DEVICE_TYPE_LE || type == BluetoothDevice.DEVICE_TYPE_DUAL) {
                    addCandidate(device, isConnectedGatt = false)
                }
            }
        } catch (e: Exception) {
            Log.w("AndroidBleScanner", "Failed to query bonded BLE devices", e)
        }

        if (seeded.isNotEmpty()) {
            _foundDevices.value = sortDevices(seeded.values.toList())
            Log.i("AndroidBleScanner", "Seeded ${seeded.size} connected/bonded BLE devices")
        }
    }

    override fun startScan() {
        scanAllNamedMode = false
        startScanInternal(DEFAULT_FITNESS_SERVICE_UUIDS)
    }

    override fun startScan(serviceUuid: String) {
        scanAllNamedMode = false
        startScanInternal(listOf(serviceUuid))
    }

    override fun startScan(serviceUuids: List<String>) {
        scanAllNamedMode = serviceUuids.isEmpty()
        startScanInternal(serviceUuids)
    }

    override fun startScanAll() {
        scanAllNamedMode = true
        startScanInternal(emptyList())
    }

    private fun startScanInternal(serviceUuids: List<String>) {
        if (_isScanning.value) {
            stopScan()
        }
        
        _foundDevices.value = emptyList()
        seedKnownConnectedAndBondedDevices(serviceUuids)
        
        val settings = ScanSettings.Builder()
            .setLegacy(false) // Receive both Legacy and Bluetooth 5.0+ Extended Advertising
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0)
            .setUseHardwareBatchingIfSupported(false)
            .build()
            
        val filters = mutableListOf<ScanFilter>()
        for (uuidStr in serviceUuids) {
            try {
                filters.add(ScanFilter.Builder().setServiceUuid(ParcelUuid.fromString(uuidStr)).build())
            } catch (e: Exception) {
                Log.w("AndroidBleScanner", "Invalid UUID string for scan filter: $uuidStr")
            }
        }

        try {
            scanner.startScan(filters, settings, scanCallback)
            _isScanning.value = true
            Log.i("AndroidBleScanner", "Scan started with ${filters.size} filters (scanAllNamedMode=$scanAllNamedMode)")
        } catch (e: Exception) {
            Log.e("AndroidBleScanner", "Failed to start scan", e)
        }
    }

    override fun stopScan() {
        if (!_isScanning.value) return
        try {
            scanner.stopScan(scanCallback)
        } catch (e: Exception) {
            Log.e("AndroidBleScanner", "Error stopping scan", e)
        }
        _isScanning.value = false
        Log.i("AndroidBleScanner", "Scan stopped")
    }

    companion object {
        val DEFAULT_FITNESS_SERVICE_UUIDS = listOf(
            "0000180d-0000-1000-8000-00805f9b34fb", // Heart Rate
            "00001816-0000-1000-8000-00805f9b34fb", // Cycling Speed and Cadence (CSC)
            "00001818-0000-1000-8000-00805f9b34fb", // Cycling Power
            "00001814-0000-1000-8000-00805f9b34fb"  // Running Speed and Cadence (RSC)
        )
    }
}
