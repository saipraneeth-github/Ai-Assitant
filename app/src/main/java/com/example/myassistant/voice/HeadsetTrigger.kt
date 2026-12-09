package com.example.myassistant.voice

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import com.example.myassistant.service.MediaButtonReceiver
import com.example.myassistant.ui.MainActivity

/**
 * Lets a wired/Bluetooth headset's play/pause, hook, or voice-assist button trigger the assistant
 * while active (T-035). Registers [MediaButtonReceiver] so background presses also route through
 * Android's MediaButton FGS allowlist, and filters strictly for ACTION_DOWN with repeatCount == 0
 * plus a 400ms debounce so a single press never fires twice.
 */
class HeadsetTrigger(context: Context, private val onTrigger: () -> Unit) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val session = MediaSession(appContext, "MyAssistantHeadset")

    init {
        @Suppress("DEPRECATION")
        session.setFlags(
            MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS,
        )
        session.setSessionActivity(
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        session.setPlaybackToLocal(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        val mbrComponent = ComponentName(context, MediaButtonReceiver::class.java)
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { session.setMediaButtonBroadcastReceiver(mbrComponent) }
        } else {
            val pending = PendingIntent.getBroadcast(
                appContext,
                0,
                Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(mbrComponent),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            @Suppress("DEPRECATION")
            session.setMediaButtonReceiver(pending)
        }
        session.setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                val event = if (Build.VERSION.SDK_INT >= 33) {
                    mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                } ?: return false

                if (!HeadsetKeys.supports(event.keyCode)) return false
                val musicActive = audioManager?.isMusicActive == true
                if (musicActive && !HeadsetKeys.isAssistantKey(event.keyCode)) {
                    // Never steal play/pause/headset-hook events while another player is playing music.
                    return false
                }
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    triggerDebounced("key_${event.keyCode}")
                }
                return true
            }
        })
    }

    private fun triggerDebounced(source: String) {
        if (HeadsetKeys.claim()) {
            Log.d("AssistantHeadset", "HeadsetTrigger fired via $source")
            onTrigger()
        }
    }

    fun start() {
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PAUSED, 0L, 1.0f)
                .setActions(
                    PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_STOP,
                )
                .build(),
        )
        session.isActive = true
    }

    fun stop() {
        session.isActive = false
    }

    fun release() {
        session.isActive = false
        session.setCallback(null)
        session.release()
    }
}
