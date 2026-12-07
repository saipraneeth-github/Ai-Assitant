package com.example.myassistant.voice

import android.view.KeyEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadsetKeysTest {
    @Test
    fun supports_standard_and_voice_assist_headset_keycodes() {
        assertTrue(HeadsetKeys.supports(KeyEvent.KEYCODE_HEADSETHOOK))
        assertTrue(HeadsetKeys.supports(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertTrue(HeadsetKeys.supports(KeyEvent.KEYCODE_MEDIA_PLAY))
        assertTrue(HeadsetKeys.supports(KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertTrue(HeadsetKeys.supports(KeyEvent.KEYCODE_VOICE_ASSIST))
        assertTrue(HeadsetKeys.supports(KeyEvent.KEYCODE_ASSIST))
        assertFalse(HeadsetKeys.supports(KeyEvent.KEYCODE_VOLUME_UP))
    }
}
