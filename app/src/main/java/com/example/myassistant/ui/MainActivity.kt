package com.example.myassistant.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AssistantState
import com.example.myassistant.service.AssistantVoiceInteractionService
import com.example.myassistant.voice.HeadsetTrigger
import java.io.File
import java.security.SecureRandom
import java.util.Base64

/**
 * Launcher and Default Digital Assistant activity.
 * Internal triggers (Quick Settings tile, home-screen widget, MediaButtonReceiver) authenticate
 * via a per-install private token, and system assist intents only auto-arm the mic when
 * MyAssistant is the active Default Digital Assistant.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: AssistantViewModel by viewModels()
    private lateinit var headsetTrigger: HeadsetTrigger
    private var pendingTrigger: String? = null
    private var resumed = false
    private val foregroundToken = Any()
    private val clipboardFocusProbe = { resumed && hasWindowFocus() }

    // Debug Preview only: identify loss of focus, activity teardown or a fresh process.
    // Never record intents, user input, audio or the platform's free-text exit description.
    private fun traceLifecycle(event: String) {
        if (com.example.myassistant.BuildConfig.DEBUG && packageName.endsWith(".englishqa")) {
            android.util.Log.d("PreviewLifecycle", "$event finishing=$isFinishing config=$isChangingConfigurations")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        traceLifecycle("create")
        enableEdgeToEdge()
        headsetTrigger = HeadsetTrigger(this) { viewModel.onTalk() }
        AppShortcuts.publish(this)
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
        when (action) {
            ACTION_OPEN_INTERPRETER -> {
                intent.action = null
                (application as MyAssistantApp).container.requestOpenInterpreter()
                return
            }
            ACTION_OPEN_LENS -> {
                intent.action = null
                viewModel.requestOpenLens()
                return
            }
            ACTION_OPEN_COMMUTE -> {
                intent.action = null
                (application as MyAssistantApp).container.requestOpenCommuteMode()
                return
            }
            ACTION_OPEN_IR -> {
                intent.action = null
                (application as MyAssistantApp).container.requestOpenIrRemote(null)
                return
            }
        }
        val authorized = when (action) {
            ACTION_ASSIST_TRIGGER -> isAuthorizedInternalTrigger(this, intent)
            Intent.ACTION_ASSIST,
            Intent.ACTION_VOICE_COMMAND,
            Intent.ACTION_SEARCH_LONG_PRESS,
            RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE ->
                VoiceInteractionService.isActiveService(
                    this,
                    ComponentName(this, AssistantVoiceInteractionService::class.java),
                )
            else -> false
        }
        if (authorized) {
            if (action == Intent.ACTION_VOICE_COMMAND ||
                action == Intent.ACTION_SEARCH_LONG_PRESS ||
                action == RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE ||
                action == Intent.ACTION_ASSIST
            ) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
            }
            pendingTrigger = action
            intent.action = null
            intent.removeExtra(EXTRA_TRIGGER_TOKEN)
            dispatchTrigger()
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        (application as MyAssistantApp).container.previewForeground.update(foregroundToken, true)
        traceLifecycle("resume")
        headsetTrigger.start()
        val container = (application as MyAssistantApp).container
        container.clipboardFocusProbe = clipboardFocusProbe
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
        traceLifecycle("focus=$hasFocus")
    }

    override fun onPause() {
        resumed = false
        (application as MyAssistantApp).container.previewForeground.update(foregroundToken, false)
        traceLifecycle("pause")
        super.onPause()
        headsetTrigger.stop()
        val container = (application as MyAssistantApp).container
        container.openDueReminder = null
        if (container.clipboardFocusProbe === clipboardFocusProbe) container.clipboardFocusProbe = null
    }

    override fun onDestroy() {
        traceLifecycle("destroy")
        super.onDestroy()
        headsetTrigger.release()
    }

    companion object {
        const val ACTION_ASSIST_TRIGGER = "com.example.myassistant.action.ASSIST_TRIGGER"
        const val ACTION_OPEN_INTERPRETER = "com.example.myassistant.action.OPEN_INTERPRETER"
        const val ACTION_OPEN_LENS = "com.example.myassistant.action.OPEN_LENS"
        const val ACTION_OPEN_COMMUTE = "com.example.myassistant.action.OPEN_COMMUTE"
        const val ACTION_OPEN_IR = "com.example.myassistant.action.OPEN_IR"
        private const val EXTRA_TRIGGER_TOKEN = "com.example.myassistant.extra.TRIGGER_TOKEN"
        private const val TOKEN_FILE = "internal_trigger.token"
        private val tokenLock = Any()

        @Volatile
        private var cachedToken: String? = null

        /** Builds an authenticated internal trigger intent for widgets, QS tiles, and receivers. */
        fun createTriggerIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_ASSIST_TRIGGER
                putExtra(EXTRA_TRIGGER_TOKEN, internalTriggerToken(context))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }

        private fun isAuthorizedInternalTrigger(context: Context, intent: Intent): Boolean {
            val supplied = intent.getStringExtra(EXTRA_TRIGGER_TOKEN) ?: return false
            val expected = internalTriggerToken(context)
            return supplied.length == expected.length &&
                java.security.MessageDigest.isEqual(
                    supplied.toByteArray(Charsets.UTF_8),
                    expected.toByteArray(Charsets.UTF_8),
                )
        }

        private fun internalTriggerToken(context: Context): String {
            cachedToken?.let { return it }
            return synchronized(tokenLock) {
                cachedToken?.let { return@synchronized it }
                val file = File(context.applicationContext.filesDir, TOKEN_FILE)
                val existing = runCatching { file.takeIf { it.isFile }?.readText(Charsets.UTF_8)?.trim() }
                    .getOrNull()
                    ?.takeIf { it.length >= 32 }
                val token = existing ?: ByteArray(24).let { bytes ->
                    SecureRandom().nextBytes(bytes)
                    Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
                }.also { generated ->
                    runCatching { file.writeText(generated, Charsets.UTF_8) }
                }
                cachedToken = token
                token
            }
        }
    }
}
