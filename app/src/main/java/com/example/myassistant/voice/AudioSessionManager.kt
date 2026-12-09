package com.example.myassistant.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.myassistant.core.AudioSession
import com.example.myassistant.core.PermissionNeeded
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Routes the assistant's mic + spoken replies through a Bluetooth headset when one is connected
 * (T-033). Uses the API 31 communication-device API (verified 2026-11-28):
 *  - [AudioManager.getAvailableCommunicationDevices] / [AudioManager.setCommunicationDevice]
 *  - device types [AudioDeviceInfo.TYPE_BLUETOOTH_SCO] (classic) and TYPE_BLE_HEADSET (LE Audio).
 *
 * BLUETOOTH_CONNECT is requested lazily: only when a Bluetooth device is actually present and the
 * permission is missing. Without a headset, [prepare] does nothing and nothing breaks.
 */
class AudioSessionManager(private val context: Context) : AudioSession {

    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var savedMode: Int? = null
    private var routed = false

    override suspend fun prepare() {
        val device = findBluetoothDevice() ?: return   // no headset → use the phone as-is
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw PermissionNeeded(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (audio.mode == AudioManager.MODE_IN_CALL) return
        savedMode = audio.mode
        var activated = false
        try {
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            routed = audio.setCommunicationDevice(device)
            activated = routed && withTimeoutOrNull(900L) {
                while (audio.communicationDevice?.id != device.id) delay(50)
                true
            } == true
            Log.d(TAG, "route request accepted=$routed active=$activated type=${device.type}")
        } catch (_: SecurityException) {
            throw PermissionNeeded(Manifest.permission.BLUETOOTH_CONNECT)
        } catch (_: IllegalStateException) {
            Log.w(TAG, "Communication route unavailable")
        } finally {
            if (!activated) release()
        }
    }

    override fun release() {
        val mode = savedMode
        savedMode = null
        try {
            if (routed) {
                audio.clearCommunicationDevice()
                Log.d(TAG, "route released")
            }
        } catch (_: RuntimeException) {
            Log.w(TAG, "Communication route release failed")
        } finally {
            routed = false
            if (mode != null) try {
                if (audio.mode == AudioManager.MODE_IN_COMMUNICATION) audio.mode = mode
            } catch (_: RuntimeException) {
                Log.w(TAG, "Communication mode release failed")
            }
        }
    }

    private fun findBluetoothDevice(): AudioDeviceInfo? = try {
        val devices = audio.availableCommunicationDevices.filter {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
        devices.firstOrNull { it.id == audio.communicationDevice?.id }
            ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
            ?: devices.firstOrNull()
    } catch (e: SecurityException) {
        null
    }

    private companion object {
        const val TAG = "AssistantAudio"
    }
}
