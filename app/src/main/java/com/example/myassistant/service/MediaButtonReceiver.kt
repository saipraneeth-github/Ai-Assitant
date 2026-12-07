package com.example.myassistant.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import com.example.myassistant.ui.MainActivity
import com.example.myassistant.voice.HeadsetKeys

/**
 * Receives Bluetooth / wired headset ACTION_MEDIA_BUTTON broadcasts and triggers
 * [VoiceForegroundService] via Android's media-button FGS exemption (falling back to
 * [MainActivity] only if foreground service start is rejected).
 */
class MediaButtonReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MEDIA_BUTTON) return
        val event = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        } ?: return

        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return
        if (!HeadsetKeys.supports(event.keyCode)) return
        val musicActive = context.getSystemService(AudioManager::class.java)?.isMusicActive == true
        if (musicActive && !HeadsetKeys.isAssistantKey(event.keyCode)) {
            Log.d("AssistantHeadset", "Ignoring media key=${event.keyCode} while music is active")
            return
        }
        if (!HeadsetKeys.claim()) return

        Log.d("AssistantHeadset", "MediaButtonReceiver key=${event.keyCode}")
        if (VoiceForegroundService.triggerAssist(context, systemAssist = false)) return

        val launch = MainActivity.createTriggerIntent(context)
        try {
            context.startActivity(launch)
        } catch (_: RuntimeException) {
            Log.w("AssistantHeadset", "Android rejected receiver launch")
        }
    }
}
