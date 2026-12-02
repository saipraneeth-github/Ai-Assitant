package com.example.myassistant.service

import android.service.voice.VoiceInteractionService

/**
 * Registers MyAssistant with Android's Default Digital Assistant role (Settings -> Default apps ->
 * Digital assistant app) so corner swipe, power-button long press, and Bluetooth headset
 * voice-assist triggers can invoke MyAssistant system-wide.
 */
class AssistantVoiceInteractionService : VoiceInteractionService() {
    override fun onLaunchVoiceAssistFromKeyguard() {
        showSession(null, 0)
    }
}
