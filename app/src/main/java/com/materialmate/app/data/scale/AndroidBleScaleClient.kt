package com.materialmate.app.data.scale

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import com.materialmate.app.domain.ScaleProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets

/**
 * Android BLE GATT implementation of [ScaleClient] with an integrated Demo Simulator.
 *
 * Permissions (`BLUETOOTH_SCAN` + `BLUETOOTH_CONNECT` on API 31+, `ACCESS_FINE_LOCATION` on API 24–30)
 * are checked lazily when the user explicitly initiates scanning or connecting.
 */
class AndroidBleScaleClient(
    context: Context
) : ScaleClient {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(ScaleLiveState())
    override val state: StateFlow<ScaleLiveState> = _state.asStateFlow()

    private var activeGatt: BluetoothGatt? = null
    private var commandCharacteristic: BluetoothGattCharacteristic? = null
    private var infoCharacteristic: BluetoothGattCharacteristic? = null
    private var scanTimeoutJob: Job? = null
    private var demoSettleJob: Job? = null
    private var activeScanCallback: ScanCallback? = null
    private var demoZeroOffset = 0
    private var demoRawGrams = 940
    private var demoCalFactor = 420.0
    private val foundByAddress = linkedMapOf<String, DiscoveredScale>()

    private fun adapterOrNull(): BluetoothAdapter? {
        val manager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return manager?.adapter
    }

    @SuppressLint("MissingPermission")
    override fun startScan(includeAllDevices: Boolean) {
        stopDemoModeInternal()
        val adapter = adapterOrNull()
        if (adapter == null) {
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.DISCONNECTED,
                    bluetoothAvailable = false,
                    bluetoothEnabled = false,
                    statusError = "当前设备不支持蓝牙低功耗 (BLE)，可使用演示模式体验"
                )
            }
            return
        }
        if (!adapter.isEnabled) {
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.DISCONNECTED,
                    bluetoothAvailable = true,
                    bluetoothEnabled = false,
                    statusError = "请先开启手机蓝牙后再扫描"
                )
            }
            return
        }
        val scanner = adapter.bluetoothLeScanner ?: run {
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.DISCONNECTED,
                    statusError = "无法启动 BLE 扫描器，请确认已授予蓝牙权限"
                )
            }
            return
        }

        stopScanInternal()
        disconnectGattOnly()
        foundByAddress.clear()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleScanResult(result, includeAllDevices)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { handleScanResult(it, includeAllDevices) }
            }

            override fun onScanFailed(errorCode: Int) {
                _state.update {
                    it.copy(
                        connection = ScaleConnectionState.DISCONNECTED,
                        statusError = "蓝牙扫描失败（错误码 $errorCode）"
                    )
                }
                activeScanCallback = null
            }
        }
        activeScanCallback = callback

        try {
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            val filters = if (includeAllDevices) {
                null
            } else {
                listOf(
                    ScanFilter.Builder()
                        .setServiceUuid(ParcelUuid(ScaleProtocol.SERVICE_UUID))
                        .build()
                )
            }
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.SCANNING,
                    discoveredDevices = emptyList(),
                    bluetoothAvailable = true,
                    bluetoothEnabled = true,
                    statusError = null
                )
            }
            scanner.startScan(filters, settings, callback)
            scanTimeoutJob = scope.launch {
                delay(SCAN_TIMEOUT_MS)
                stopScan()
            }
        } catch (error: SecurityException) {
            activeScanCallback = null
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.DISCONNECTED,
                    statusError = "缺少蓝牙扫描权限，请在系统设置中授权"
                )
            }
        } catch (error: Exception) {
            activeScanCallback = null
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.DISCONNECTED,
                    statusError = "启动扫描失败：${error.message ?: "请重试"}"
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleScanResult(result: ScanResult, includeAllDevices: Boolean) {
        val device = result.device ?: return
        val address = device.address ?: return
        val advertisedName = result.scanRecord?.deviceName ?: try {
            device.name
        } catch (_: SecurityException) {
            null
        }
        val cleanName = advertisedName?.trim().orEmpty()
        val hasService = result.scanRecord?.serviceUuids?.any { it.uuid == ScaleProtocol.SERVICE_UUID } == true
        val matchesScale = hasService || cleanName.startsWith(ScaleProtocol.DEVICE_NAME_PREFIX, ignoreCase = true)

        if (!includeAllDevices && !matchesScale) return
        if (cleanName.isEmpty() && !matchesScale) return

        val displayName = cleanName.ifEmpty { ScaleProtocol.DEVICE_NAME_PREFIX }
        foundByAddress[address] = DiscoveredScale(
            name = displayName,
            address = address,
            rssi = result.rssi,
            isMaterialMateScale = matchesScale
        )
        val sorted = foundByAddress.values.sortedWith(
            compareByDescending<DiscoveredScale> { it.isMaterialMateScale }
                .thenByDescending { it.rssi }
        )
        _state.update { it.copy(discoveredDevices = sorted) }
    }

    override fun stopScan() {
        stopScanInternal()
        _state.update { current ->
            if (current.connection == ScaleConnectionState.SCANNING) {
                current.copy(connection = ScaleConnectionState.DISCONNECTED)
            } else {
                current
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanInternal() {
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null
        val callback = activeScanCallback ?: return
        activeScanCallback = null
        try {
            adapterOrNull()?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: Exception) {
            // Safe cleanup if BT was turned off mid-scan
        }
    }

    @SuppressLint("MissingPermission")
    override fun connect(address: String, name: String) {
        stopScanInternal()
        stopDemoModeInternal()
        disconnectGattOnly()
        val adapter = adapterOrNull()
        if (adapter == null || !adapter.isEnabled) {
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.DISCONNECTED,
                    statusError = "蓝牙未开启或不可用"
                )
            }
            return
        }
        val device = try {
            adapter.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.DISCONNECTED,
                    statusError = "设备地址无效"
                )
            }
            return
        }

        _state.update {
            it.copy(
                connection = ScaleConnectionState.CONNECTING,
                deviceAddress = address,
                deviceName = name,
                grossGrams = null,
                stable = false,
                deviceInfo = null,
                statusError = null
            )
        }

        try {
            activeGatt = device.connectGatt(
                appContext,
                false,
                createGattCallback(address, name),
                BluetoothDevice.TRANSPORT_LE
            )
        } catch (_: SecurityException) {
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.DISCONNECTED,
                    statusError = "缺少蓝牙连接权限，请允许附近设备权限"
                )
            }
        } catch (error: Exception) {
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.DISCONNECTED,
                    statusError = "连接失败：${error.message ?: "请重试"}"
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createGattCallback(address: String, name: String) = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== activeGatt) return
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        gatt.discoverServices()
                    } else {
                        disconnectWithError("连接中断（状态 $status）")
                    }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    disconnectGattOnly()
                    _state.update { current ->
                        val err = if (current.connection == ScaleConnectionState.CONNECTING && status != BluetoothGatt.GATT_SUCCESS) {
                            "连接蓝牙称失败（状态 $status）"
                        } else {
                            current.statusError
                        }
                        current.copy(
                            connection = ScaleConnectionState.DISCONNECTED,
                            grossGrams = null,
                            stable = false,
                            deviceInfo = null,
                            statusError = err
                        )
                    }
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== activeGatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                disconnectWithError("服务发现失败（状态 $status）")
                return
            }
            val service = gatt.getService(ScaleProtocol.SERVICE_UUID)
            if (service == null) {
                disconnectWithError("未找到材小管蓝牙称服务，请确认固件版本")
                return
            }
            val weightChar = service.getCharacteristic(ScaleProtocol.WEIGHT_CHAR_UUID)
            commandCharacteristic = service.getCharacteristic(ScaleProtocol.COMMAND_CHAR_UUID)
            infoCharacteristic = service.getCharacteristic(ScaleProtocol.INFO_CHAR_UUID)

            if (weightChar == null) {
                disconnectWithError("设备缺少重量上报特征值")
                return
            }
            enableNotifications(gatt, weightChar)
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.CONNECTED,
                    deviceAddress = address,
                    deviceName = name,
                    statusError = null
                )
            }
            infoCharacteristic?.let { gatt.readCharacteristic(it) }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (gatt !== activeGatt) return
            handleIncomingValue(characteristic.uuid, value)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (gatt !== activeGatt) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                val bytes = readLegacyValue(characteristic) ?: return
                handleIncomingValue(characteristic.uuid, bytes)
            }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            if (gatt !== activeGatt || status != BluetoothGatt.GATT_SUCCESS) return
            handleIncomingValue(characteristic.uuid, value)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (gatt !== activeGatt || status != BluetoothGatt.GATT_SUCCESS) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                val bytes = readLegacyValue(characteristic) ?: return
                handleIncomingValue(characteristic.uuid, bytes)
            }
        }
    }

    private fun handleIncomingValue(uuid: java.util.UUID, value: ByteArray) {
        val text = String(value, StandardCharsets.UTF_8)
        when (uuid) {
            ScaleProtocol.WEIGHT_CHAR_UUID -> {
                val reading = ScaleProtocol.parseWeightPacket(text) ?: return
                _state.update {
                    it.copy(
                        grossGrams = reading.grossGrams,
                        stable = reading.stable,
                        lastUpdatedAtMs = System.currentTimeMillis()
                    )
                }
            }
            ScaleProtocol.INFO_CHAR_UUID -> {
                val info = ScaleProtocol.parseInfoPacket(text) ?: return
                _state.update { it.copy(deviceInfo = info) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        gatt.setCharacteristicNotification(characteristic, true)
        val descriptor = characteristic.getDescriptor(ScaleProtocol.CCCD_UUID) ?: return
        writeDescriptorCompat(gatt, descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
    }

    @SuppressLint("MissingPermission")
    private fun writeDescriptorCompat(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, value)
        } else {
            writeLegacyDescriptor(gatt, descriptor, value)
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun writeLegacyDescriptor(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ) {
        descriptor.value = value
        gatt.writeDescriptor(descriptor)
    }

    @Suppress("DEPRECATION")
    private fun readLegacyValue(characteristic: BluetoothGattCharacteristic): ByteArray? =
        characteristic.value

    @SuppressLint("MissingPermission")
    private fun writeCommand(command: String): Boolean {
        val gatt = activeGatt ?: return false
        val char = commandCharacteristic ?: return false
        val bytes = command.toByteArray(StandardCharsets.UTF_8)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(
                    char,
                    bytes,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ) == BluetoothStatusCodes.SUCCESS
            } else {
                writeLegacyCharacteristic(gatt, char, bytes)
            }
        } catch (_: SecurityException) {
            _state.update { it.copy(statusError = "缺少蓝牙写入权限") }
            false
        } catch (error: Exception) {
            _state.update { it.copy(statusError = "发送指令失败：${error.message ?: "请重试"}") }
            false
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun writeLegacyCharacteristic(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray
    ): Boolean {
        characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        characteristic.value = bytes
        return gatt.writeCharacteristic(characteristic)
    }

    private fun disconnectWithError(message: String) {
        disconnectGattOnly()
        _state.update {
            it.copy(
                connection = ScaleConnectionState.DISCONNECTED,
                grossGrams = null,
                stable = false,
                deviceInfo = null,
                statusError = message
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun disconnectGattOnly() {
        val gatt = activeGatt
        activeGatt = null
        commandCharacteristic = null
        infoCharacteristic = null
        if (gatt != null) {
            try {
                gatt.disconnect()
                gatt.close()
            } catch (_: Exception) {
                // Ignore close failures on torn-down adapters
            }
        }
    }

    override fun disconnect() {
        stopScanInternal()
        stopDemoModeInternal()
        disconnectGattOnly()
        _state.update {
            it.copy(
                connection = ScaleConnectionState.DISCONNECTED,
                grossGrams = null,
                stable = false,
                deviceInfo = null
            )
        }
    }

    override fun sendTare(): Boolean {
        if (_state.value.connection == ScaleConnectionState.DEMO) {
            demoZeroOffset = demoRawGrams
            emitDemoReading(0, settleDelayMs = 450L)
            updateDemoInfo()
            return true
        }
        return writeCommand(ScaleProtocol.tareCommand())
    }

    override fun sendCalibrate(knownGrams: Int): Boolean {
        if (knownGrams !in 1..5000) return false
        if (_state.value.connection == ScaleConnectionState.DEMO) {
            val delta = (demoRawGrams - demoZeroOffset).coerceAtLeast(1)
            demoCalFactor = ((demoCalFactor * delta) / knownGrams).coerceIn(10.0, 5000.0)
            demoRawGrams = demoZeroOffset + knownGrams
            emitDemoReading(knownGrams, settleDelayMs = 450L)
            updateDemoInfo()
            return true
        }
        return writeCommand(ScaleProtocol.calibrateCommand(knownGrams))
    }

    override fun sendResetCalibration(): Boolean {
        if (_state.value.connection == ScaleConnectionState.DEMO) {
            demoCalFactor = 420.0
            demoZeroOffset = 0
            demoRawGrams = 0
            emitDemoReading(0, settleDelayMs = 400L)
            updateDemoInfo()
            return true
        }
        return writeCommand(ScaleProtocol.resetCalCommand())
    }

    override fun startDemoMode(initialGrossGrams: Int) {
        stopScanInternal()
        disconnectGattOnly()
        demoZeroOffset = 0
        demoRawGrams = initialGrossGrams.coerceIn(0, 5000)
        demoCalFactor = 420.0
        _state.update {
            it.copy(
                connection = ScaleConnectionState.DEMO,
                deviceName = "MM-Scale-DEMO",
                deviceAddress = "DEMO",
                grossGrams = demoRawGrams,
                stable = false,
                lastUpdatedAtMs = System.currentTimeMillis(),
                deviceInfo = ScaleProtocol.ScaleDeviceInfo(
                    firmwareVersion = "1.0.0-demo",
                    calibrationFactor = demoCalFactor,
                    zeroOffset = 0L
                ),
                statusError = null
            )
        }
        emitDemoReading(demoRawGrams - demoZeroOffset, settleDelayMs = 550L)
    }

    override fun setDemoGrossGrams(grams: Int) {
        if (_state.value.connection != ScaleConnectionState.DEMO) return
        demoRawGrams = grams.coerceIn(0, 5000)
        emitDemoReading(demoRawGrams - demoZeroOffset, settleDelayMs = 520L)
    }

    private fun emitDemoReading(displayGrams: Int, settleDelayMs: Long) {
        demoSettleJob?.cancel()
        _state.update {
            it.copy(
                grossGrams = displayGrams,
                stable = false,
                lastUpdatedAtMs = System.currentTimeMillis()
            )
        }
        demoSettleJob = scope.launch {
            delay(settleDelayMs)
            if (_state.value.connection == ScaleConnectionState.DEMO) {
                _state.update {
                    it.copy(
                        grossGrams = displayGrams,
                        stable = true,
                        lastUpdatedAtMs = System.currentTimeMillis()
                    )
                }
            }
        }
    }

    private fun updateDemoInfo() {
        _state.update {
            it.copy(
                deviceInfo = ScaleProtocol.ScaleDeviceInfo(
                    firmwareVersion = "1.0.0-demo",
                    calibrationFactor = demoCalFactor,
                    zeroOffset = demoZeroOffset.toLong()
                )
            )
        }
    }

    private fun stopDemoModeInternal() {
        demoSettleJob?.cancel()
        demoSettleJob = null
    }

    override fun stopDemoMode() {
        stopDemoModeInternal()
        if (_state.value.connection == ScaleConnectionState.DEMO) {
            _state.update {
                it.copy(
                    connection = ScaleConnectionState.DISCONNECTED,
                    deviceName = null,
                    deviceAddress = null,
                    grossGrams = null,
                    stable = false,
                    deviceInfo = null
                )
            }
        }
    }

    override fun clearError() {
        _state.update { if (it.statusError == null) it else it.copy(statusError = null) }
    }

    companion object {
        private const val SCAN_TIMEOUT_MS = 12_000L
    }
}
