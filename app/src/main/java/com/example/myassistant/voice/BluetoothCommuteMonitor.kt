package com.example.myassistant.voice

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Observes Bluetooth headset / car audio connection state via [AudioManager.registerAudioDeviceCallback]
 * so the UI can offer a one-tap Commute Mode prompt whenever Bluetooth audio connects.
 */
internal class BluetoothCommuteMonitor(context: Context) {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val _connectedDevice = MutableStateFlow<String?>(null)
    val connectedDevice: StateFlow<String?> = _connectedDevice.asStateFlow()

    private var registered = false

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refresh()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refresh()
        }
    }

    fun start() {
        if (registered || audioManager == null) return
        registered = true
        refresh()
        runCatching {
            audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        }
    }

    fun stop() {
        if (!registered || audioManager == null) return
        registered = false
        runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
    }

    private fun refresh() {
        val device = runCatching {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty().firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }.getOrNull()
        _connectedDevice.value = device?.let {
            it.productName?.toString()?.trim()?.takeIf { n -> n.isNotEmpty() } ?: "Bluetooth Audio"
        }
    }
}
