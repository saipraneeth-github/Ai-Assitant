package com.example.myassistant.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AssistantState
import com.example.myassistant.voice.HeadsetTrigger

/**
 * Launcher and Default Digital Assistant activity.
 * External triggers (Quick Settings tile, home-screen widget, Default Assistant gesture, and
 * Bluetooth headset ACTION_VOICE_COMMAND / ACTION_ASSIST / MediaButtonReceiver) launch this
 * activity and immediately start listening on resume.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: AssistantViewModel by viewModels()
    private lateinit var headsetTrigger: HeadsetTrigger
    private var pendingTrigger: String? = null
    private var resumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        headsetTrigger = HeadsetTrigger(this) { viewModel.onTalk() }
        setContent {
            MyAssistantTheme {
                AssistantScreen(viewModel)
            }
        }
        if (savedInstanceState == null) handleTrigger(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTrigger(intent)
    }

    private fun handleTrigger(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == ACTION_ASSIST_TRIGGER ||
            action == Intent.ACTION_ASSIST ||
            action == Intent.ACTION_VOICE_COMMAND
        ) {
            pendingTrigger = action
            intent.action = null
            dispatchTrigger()
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        headsetTrigger.start()
        val container = (application as MyAssistantApp).container
        container.openDueReminder = { reminder ->
            if (hasWindowFocus() && container.orchestrator.state.value == AssistantState.IDLE &&
                container.orchestrator.approval.value == null
            ) {
                startActivity(ReminderReplyActivity.intent(this, reminder, announce = true))
                true
            } else false
        }
        dispatchTrigger()
    }

    private fun dispatchTrigger() {
        if (!resumed) return
        val action = pendingTrigger ?: return
        pendingTrigger = null
        if (action == Intent.ACTION_ASSIST) viewModel.onSystemAssist() else viewModel.onTalk()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        (application as MyAssistantApp).container.setClipboardFocused(hasFocus)
    }

    override fun onPause() {
        resumed = false
        super.onPause()
        headsetTrigger.stop()
        val container = (application as MyAssistantApp).container
        container.openDueReminder = null
        container.setClipboardFocused(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        headsetTrigger.release()
    }

    companion object {
        const val ACTION_ASSIST_TRIGGER = "com.example.myassistant.action.ASSIST_TRIGGER"
    }
}
