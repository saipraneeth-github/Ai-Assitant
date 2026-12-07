package com.example.myassistant.voice

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent

internal object HeadsetKeys {
    fun supports(code: Int) = code in supportedKeys

    /** Dedicated assistant buttons that should always invoke MyAssistant even during music playback. */
    fun isAssistantKey(code: Int) = code in assistantKeys

    private val assistantKeys = setOf(
        KeyEvent.KEYCODE_VOICE_ASSIST,
        KeyEvent.KEYCODE_ASSIST,
    )

    private val supportedKeys = assistantKeys + setOf(
        KeyEvent.KEYCODE_HEADSETHOOK,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
    )
    private var lastPress = -400L

    @Synchronized fun claim(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPress < 400L) return false
        lastPress = now
        Log.d("AssistantHeadset", "button accepted")
        return true
    }
}
