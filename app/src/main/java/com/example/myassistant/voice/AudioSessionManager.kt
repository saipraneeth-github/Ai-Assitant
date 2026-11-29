package com.example.myassistant.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.core.content.ContextCompat
import com.example.myassistant.core.AudioSession
import com.example.myassistant.core.PermissionNeeded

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

    override fun prepare() {
        val device = findBluetoothDevice() ?: return   // no headset → use the phone as-is
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw PermissionNeeded(Manifest.permission.BLUETOOTH_CONNECT)
        }
        savedMode = audio.mode
        try {
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            routed = audio.setCommunicationDevice(device)
        } catch (e: SecurityException) {
            // Some OEMs throw even after the check; fall back to the phone route.
            savedMode?.let { audio.mode = it }
            savedMode = null
            routed = false
        }
    }

    override fun release() {
        if (routed) {
            audio.clearCommunicationDevice()
            routed = false
        }
        savedMode?.let { audio.mode = it }
        savedMode = null
    }

    private fun findBluetoothDevice(): AudioDeviceInfo? = try {
        audio.availableCommunicationDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
    } catch (e: SecurityException) {
        null
    }
}
