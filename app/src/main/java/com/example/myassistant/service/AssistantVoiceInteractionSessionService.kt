package com.example.myassistant.service

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.util.Log
import com.example.myassistant.ui.MainActivity

/**
 * Handles system-wide assistant invocations (gesture, power button, or Bluetooth headset assist)
 * by starting [MainActivity] when unlocked or routing directly through [VoiceForegroundService]
 * when locked/screen-off, then dismissing the overlay session immediately.
 */
class AssistantVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistantVoiceSession(this)
}

private class AssistantVoiceSession(context: Context) : VoiceInteractionSession(context) {
    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        setUiEnabled(false)
        super.onPrepareShow(args, showFlags)
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        Log.d("AssistantHeadset", "system assist session shown")
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        val lockedOrScreenOff = keyguard?.isKeyguardLocked == true || power?.isInteractive == false
        if (lockedOrScreenOff && VoiceForegroundService.triggerAssist(context, systemAssist = true)) {
            hide()
            return
        }
        val launch = MainActivity.createTriggerIntent(context).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            startAssistantActivity(launch)
        } catch (_: RuntimeException) {
            try {
                context.startActivity(launch)
            } catch (_: RuntimeException) {
                Log.w("AssistantHeadset", "Android rejected assistant activity; trying background FGS")
                VoiceForegroundService.triggerAssist(context, systemAssist = true)
            }
        }
        // Give Android's activity transition a brief window before dismissing the session overlay.
        Handler(Looper.getMainLooper()).postDelayed({ runCatching { hide() } }, 350L)
    }

    override fun onTaskFinished(intent: Intent?, taskId: Int) {
        hide()
    }
}
