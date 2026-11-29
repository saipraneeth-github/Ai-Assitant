package com.example.myassistant.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import com.example.myassistant.voice.HeadsetTrigger

/**
 * Launcher activity. Compose draws the whole UI; the platform theme only styles the window
 * before Compose loads. The ViewModel reads the object graph from MyAssistantApp.container.
 *
 * External triggers (Quick Settings tile / home-screen widget) launch this activity with
 * [ACTION_ASSIST_TRIGGER]; we defer onTalk() to onResume so the mic starts only while visible (T-034).
 * The headset play/pause button is wired to a foreground MediaSession (T-035).
 */
class MainActivity : ComponentActivity() {

    private val viewModel: AssistantViewModel by viewModels()
    private lateinit var headsetTrigger: HeadsetTrigger
    private var pendingTrigger = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        headsetTrigger = HeadsetTrigger(this) { viewModel.onTalk() }
        setContent {
            MaterialTheme {
                AssistantScreen(viewModel)
            }
        }
        handleTrigger(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTrigger(intent)
    }

    private fun handleTrigger(intent: Intent?) {
        if (intent?.action == ACTION_ASSIST_TRIGGER) pendingTrigger = true
    }

    override fun onResume() {
        super.onResume()
        headsetTrigger.start()
        if (pendingTrigger) {
            pendingTrigger = false
            viewModel.onTalk()
        }
    }

    override fun onPause() {
        super.onPause()
        headsetTrigger.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        headsetTrigger.release()
    }

    companion object {
        const val ACTION_ASSIST_TRIGGER = "com.example.myassistant.action.ASSIST_TRIGGER"
    }
}
