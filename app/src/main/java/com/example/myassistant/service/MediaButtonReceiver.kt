package com.example.myassistant.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.myassistant.voice.HeadsetKeys
import android.view.KeyEvent
import com.example.myassistant.ui.MainActivity

/**
 * Receives Bluetooth / wired headset ACTION_MEDIA_BUTTON broadcasts and wakes MainActivity with
 * [MainActivity.ACTION_ASSIST_TRIGGER] on a single ACTION_DOWN hook/play-pause/voice-assist press.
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
        if (!HeadsetKeys.supports(event.keyCode) || !HeadsetKeys.claim()) return

        val launch = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_ASSIST_TRIGGER
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        try {
            context.startActivity(launch)
        } catch (_: RuntimeException) {
            android.util.Log.w("AssistantHeadset", "Android rejected receiver launch")
        }
    }
}
