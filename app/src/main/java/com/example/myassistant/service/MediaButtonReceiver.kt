package com.example.myassistant.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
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
        val supported = event.keyCode == KeyEvent.KEYCODE_HEADSETHOOK ||
            event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST
        if (!supported) return

        val launch = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_ASSIST_TRIGGER
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { context.startActivity(launch) }
    }
}
