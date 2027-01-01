package com.materialmate.app.data.scale

import com.materialmate.app.domain.ScaleProtocol.ScaleDeviceInfo
import kotlinx.coroutines.flow.StateFlow

enum class ScaleConnectionState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED,
    DEMO
}

data class DiscoveredScale(
    val name: String,
    val address: String,
    val rssi: Int,
    val isMaterialMateScale: Boolean
)

data class ScaleLiveState(
    val connection: ScaleConnectionState = ScaleConnectionState.DISCONNECTED,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val grossGrams: Int? = null,
    val stable: Boolean = false,
    val lastUpdatedAtMs: Long = 0L,
    val deviceInfo: ScaleDeviceInfo? = null,
    val discoveredDevices: List<DiscoveredScale> = emptyList(),
    val bluetoothAvailable: Boolean = true,
    val bluetoothEnabled: Boolean = true,
    val statusError: String? = null
) {
    val isConnectedOrDemo: Boolean
        get() = connection == ScaleConnectionState.CONNECTED || connection == ScaleConnectionState.DEMO
}

interface ScaleClient {
    val state: StateFlow<ScaleLiveState>

    fun startScan(includeAllDevices: Boolean = false)
    fun stopScan()
    fun connect(address: String, name: String)
    fun disconnect()

    fun sendTare(): Boolean
    fun sendCalibrate(knownGrams: Int): Boolean
    fun sendResetCalibration(): Boolean

    fun startDemoMode(initialGrossGrams: Int = 940)
    fun setDemoGrossGrams(grams: Int)
    fun stopDemoMode()

    fun clearError()
}
