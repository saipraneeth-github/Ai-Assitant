package com.example.myassistant.voice

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent

/**
 * Lets a wired/Bluetooth headset's play/pause, hook, or voice-assist button trigger the assistant
 * while active (T-035). Filters strictly for ACTION_DOWN with repeatCount == 0 and a 400ms
 * debounce so a single press never fires twice (ACTION_DOWN + ACTION_UP) and cancels itself.
 */
class HeadsetTrigger(context: Context, private val onTrigger: () -> Unit) {

    private val session = MediaSession(context, "MyAssistantHeadset")
    private var lastTriggerMs = 0L

    init {
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = triggerDebounced()
            override fun onPause() = triggerDebounced()
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                val event = if (Build.VERSION.SDK_INT >= 33) {
                    mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                } ?: return false

                val supported = event.keyCode == KeyEvent.KEYCODE_HEADSETHOOK ||
                    event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
                    event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY ||
                    event.keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE ||
                    event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST

                if (!supported) return false
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    triggerDebounced()
                }
                // Consume both DOWN and UP so Android doesn't also launch another media player.
                return true
            }
        })
    }

    private fun triggerDebounced() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTriggerMs < 400L) return
        lastTriggerMs = now
        onTrigger()
    }

    fun start() {
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PAUSED, 0L, 1.0f)
                .setActions(
                    PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE,
                )
                .build(),
        )
        session.isActive = true
    }

    fun stop() {
        session.isActive = false
    }

    fun release() {
        session.release()
    }
}
