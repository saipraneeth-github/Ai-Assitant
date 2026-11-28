package com.example.myassistant.voice

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState

/**
 * Lets a wired/Bluetooth headset's play/pause (hook) button start a turn while the app is in the
 * foreground (T-035). A framework MediaSession is activated in onResume and deactivated in onPause,
 * so the button only routes here while MyAssistant is on screen.
 *
 * Background media-button routing would need a MediaButtonReceiver + foreground service and is out
 * of scope for v1 (see docs/PROGRESS.md). No audio is actually played by this session.
 */
class HeadsetTrigger(context: Context, private val onTrigger: () -> Unit) {

    private val session = MediaSession(context, "MyAssistantHeadset")

    init {
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = onTrigger()
            override fun onPause() = onTrigger()
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                onTrigger()
                return true
            }
        })
    }

    fun start() {
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PAUSED, 0L, 1.0f)
                .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE)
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
