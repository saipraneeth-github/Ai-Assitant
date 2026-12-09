package com.example.myassistant.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.R
import com.example.myassistant.core.VoiceState
import com.example.myassistant.core.VoicePhase
import com.example.myassistant.ui.MainActivity
import com.example.myassistant.voice.OnnxWakeWord
import com.example.myassistant.voice.WakeWordAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Owns the wake recorder and serializes every app microphone and speech playback request. */
class VoiceForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitor: Job? = null
    private var wakeTurn: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            cancelActiveMicrophone()
            monitor?.cancel()
            monitor = null
            stopSelf()
            return START_NOT_STICKY
        }
        val valid = action == ACTION_START ||
            action == ACTION_CAPTURE ||
            action == ACTION_TRIGGER_HEADSET ||
            action == ACTION_TRIGGER_SYSTEM_ASSIST
        if (!valid) {
            if (monitor == null) stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, notification(action == ACTION_START || monitor != null), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            foregroundRunning.value = true
        } catch (_: SecurityException) {
            if (action == ACTION_START) {
                fail("Android couldn't start the microphone. Check microphone permission and try again.", "permission")
            } else if (monitor == null) {
                stopSelf()
            }
            return START_NOT_STICKY
        } catch (_: IllegalStateException) {
            if (action == ACTION_START) {
                fail("Android blocked background microphone start. Open the app and try again.", "fgs_blocked")
            } else if (monitor == null) {
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (action == ACTION_START && monitor == null) {
            monitor = scope.launch { monitorWakeWord() }
        }
        if (action == ACTION_TRIGGER_HEADSET || action == ACTION_TRIGGER_SYSTEM_ASSIST) {
            val container = (application as MyAssistantApp).container
            if (action == ACTION_TRIGGER_SYSTEM_ASSIST) container.orchestrator.onSystemAssist()
            else container.orchestrator.onTrigger()
        }
        return START_NOT_STICKY
    }

    private suspend fun monitorWakeWord() {
        val orchestrator = (application as MyAssistantApp).container.orchestrator
        var model: OnnxWakeWord? = null
        try {
            val detector = withContext(Dispatchers.IO) {
                OnnxWakeWord.open(filesDir.resolve(OnnxWakeWord.DIRECTORY)).also { model = it }
            }
            status.value = WakeStatus.Enabled
            Log.i(TAG, "wake=enabled state=${phase.value}")
            combine(phase, audioReserved, orchestrator.approval) { state, reserved, approval ->
                state == VoicePhase.IDLE_WAKEWORD && !reserved && approval == null
            }.collectLatest { idle ->
                if (!idle) return@collectLatest
                delay((wakeResumeAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                var consecutiveErrors = 0
                while (phase.value == VoicePhase.IDLE_WAKEWORD && !audioReserved.value && orchestrator.approval.value == null) {
                    val detected = try {
                        val hit = audioLock.withLock {
                            if (phase.value != VoicePhase.IDLE_WAKEWORD || audioReserved.value) return@withLock false
                            withContext(Dispatchers.IO) { listenForWakeWord(detector) }
                        }
                        consecutiveErrors = 0
                        hit
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: SecurityException) {
                        throw e
                    } catch (e: Exception) {
                        consecutiveErrors++
                        Log.w(TAG, "wake listen transient error #$consecutiveErrors (${e.javaClass.simpleName})")
                        if (consecutiveErrors >= 3) throw e
                        delay(1_500L)
                        continue
                    }
                    if (!detected) return@collectLatest
                    if (phase.value != VoicePhase.IDLE_WAKEWORD || audioReserved.value) return@collectLatest
                    wakeTurn = orchestrator.onWakeWord()
                    if (wakeTurn != null) {
                        Log.i(TAG, "wake=accepted")
                        return@collectLatest
                    }
                    delay(150)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            fail("Microphone permission is required for Hey Echo.", "permission")
        } catch (e: Exception) {
            fail("Hey Echo couldn't start. Check the model files and microphone access.", e.javaClass.simpleName)
        } catch (e: LinkageError) {
            fail("The offline wake-word engine is unavailable on this device.", e.javaClass.simpleName)
        } finally {
            model?.close()
        }
    }

    private suspend fun listenForWakeWord(model: OnnxWakeWord): Boolean {
        val engine = (application as MyAssistantApp).container.stt
        val capture = engine.audioCapture
        val audio = WakeWordAudio()
        var detected = false
        engine.stateMachine.transitionTo(VoiceState.WAKE_LISTENING, "wake_start")
        try {
            capture.captureFrames(
                "wake",
                WakeWordAudio.FRAME_SIZE,
                requestAudioFocus = false,
                useCommunicationSource = false,
            ) { frame ->
                val candidate = if (frame.gated) null else audio.accept(frame.samples)
                detected = candidate != null && model.matches(candidate)
                !detected
            }
        } finally {
            engine.stateMachine.transitionTo(VoiceState.IDLE, "wake_release")
        }
        return detected
    }

    private fun notification(wake: Boolean): Notification {
        val channel = if (wake) CHANNEL else CAPTURE_CHANNEL
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                channel,
                getString(if (wake) R.string.wake_word_title else R.string.voice_service_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(if (wake) R.string.wake_word_title else R.string.voice_service_title))
            .setContentText(getString(if (wake) R.string.wake_word_notification else R.string.voice_service_text))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(if (wake) R.string.wake_word_stop else R.string.voice_service_stop), stop).build())
            .build()
    }

    private fun fail(message: String, reason: String) {
        Log.i(TAG, "wake=error reason=$reason")
        status.value = WakeStatus.Error(message)
        stopSelf()
    }

    override fun onDestroy() {
        foregroundRunning.value = false
        wakeTurn?.cancel()
        scope.cancel()
        if (status.value !is WakeStatus.Error) status.value = WakeStatus.Off
        Log.i(TAG, "wake=disabled")
        super.onDestroy()
    }

    internal sealed interface WakeStatus {
        data object Off : WakeStatus
        data object Starting : WakeStatus
        data object Enabled : WakeStatus
        data class Error(val message: String) : WakeStatus
    }

    companion object {
        private const val TAG = "MyAssistant"
        private const val CHANNEL = "voice_wake_word"
        private const val CAPTURE_CHANNEL = "voice_capture_core"
        private const val NOTIFICATION_ID = 8902
        private const val ACTION_START = "com.example.myassistant.action.ENABLE_WAKE_WORD"
        private const val ACTION_STOP = "com.example.myassistant.action.DISABLE_WAKE_WORD"
        private const val ACTION_CAPTURE = "com.example.myassistant.action.START_VOICE_SERVICE"
        private const val ACTION_TRIGGER_HEADSET = "com.example.myassistant.action.TRIGGER_HEADSET"
        private const val ACTION_TRIGGER_SYSTEM_ASSIST = "com.example.myassistant.action.TRIGGER_SYSTEM_ASSIST"
        private val foregroundRunning = MutableStateFlow(false)
        private val status = MutableStateFlow<WakeStatus>(WakeStatus.Off)
        internal val wakeStatus = status.asStateFlow()
        private val phase = MutableStateFlow(VoicePhase.IDLE_WAKEWORD)
        private val audioLock = Mutex()
        private val audioReserved = MutableStateFlow(false)
        private var microphoneJob: Job? = null // Accessed on the main thread under the audio lock.
        private var reservations = 0
        private var wakeResumeAt = 0L

        internal suspend fun ensureStarted(context: Context) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) throw SecurityException("Microphone permission required")
            if (foregroundRunning.value) return
            ContextCompat.startForegroundService(
                context, Intent(context, VoiceForegroundService::class.java).setAction(ACTION_CAPTURE),
            )
            check(withTimeoutOrNull(2500L) { foregroundRunning.first { it } } == true) {
                "Microphone service failed to enter foreground"
            }
        }

        internal fun triggerAssist(context: Context, systemAssist: Boolean): Boolean {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) return false
            val action = if (systemAssist) ACTION_TRIGGER_SYSTEM_ASSIST else ACTION_TRIGGER_HEADSET
            return try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, VoiceForegroundService::class.java).setAction(action),
                )
                true
            } catch (_: RuntimeException) {
                false
            }
        }

        internal fun stopIfRunning(context: Context) {
            if (status.value == WakeStatus.Off || status.value is WakeStatus.Error) {
                foregroundRunning.value = false
                context.stopService(Intent(context, VoiceForegroundService::class.java))
            }
        }

        internal fun enable(context: Context) {
            if (status.value == WakeStatus.Enabled || status.value == WakeStatus.Starting) return
            if (!OnnxWakeWord.isInstalled(context.filesDir.resolve(OnnxWakeWord.DIRECTORY))) {
                status.value = WakeStatus.Error("Install the offline Hey Echo model to enable wake listening.")
                return
            }
            status.value = WakeStatus.Starting
            try {
                ContextCompat.startForegroundService(context, Intent(context, VoiceForegroundService::class.java).setAction(ACTION_START))
            } catch (_: RuntimeException) {
                status.value = WakeStatus.Error("Open Voice & language and allow microphone access to start Hey Echo.")
            }
        }

        internal fun disable(context: Context) {
            context.stopService(Intent(context, VoiceForegroundService::class.java))
        }

        internal fun transitionTo(next: VoicePhase) {
            val previous = phase.value
            if (previous == next) return
            if (!allowedTransition(previous, next)) {
                Log.w(TAG, "voice_state_unusual from=$previous to=$next")
            }
            phase.value = next
            Log.i(TAG, "voice_state from=$previous to=$next")
        }

        private fun allowedTransition(from: VoicePhase, to: VoicePhase): Boolean = when (from) {
            VoicePhase.IDLE_WAKEWORD -> to in setOf(VoicePhase.LISTENING_STT, VoicePhase.PROCESSING, VoicePhase.SPEAKING)
            VoicePhase.LISTENING_STT -> to in setOf(VoicePhase.PROCESSING, VoicePhase.SPEAKING, VoicePhase.IDLE_WAKEWORD)
            VoicePhase.PROCESSING -> to in setOf(VoicePhase.EXECUTING, VoicePhase.SPEAKING, VoicePhase.IDLE_WAKEWORD)
            VoicePhase.EXECUTING -> to in setOf(VoicePhase.SPEAKING, VoicePhase.LISTENING_STT, VoicePhase.IDLE_WAKEWORD)
            VoicePhase.SPEAKING -> to in setOf(VoicePhase.LISTENING_STT, VoicePhase.IDLE_WAKEWORD)
        }

        internal suspend fun <T> withMicrophone(block: suspend () -> T): T = withAudio("stt") {
            microphoneJob = currentCoroutineContext().job
            try {
                block()
            } finally {
                microphoneJob = null
            }
        }

        internal fun cancelActiveMicrophone() {
            microphoneJob?.cancel()
        }

        internal suspend fun <T> withPlayback(block: suspend () -> T): T = withAudio("speech", block)

        private suspend fun <T> withAudio(mode: String, block: suspend () -> T): T =
            withContext(Dispatchers.Main.immediate) {
                reservations++
                audioReserved.value = true
                try {
                    audioLock.withLock {
                        Log.i(TAG, "audio=acquired mode=$mode")
                        try {
                            block()
                        } finally {
                            if (mode == "speech") wakeResumeAt = SystemClock.elapsedRealtime() + 300
                            Log.i(TAG, "audio=released mode=$mode")
                        }
                    }
                } finally {
                    reservations--
                    audioReserved.value = reservations > 0
                }
            }

        internal fun newOfflineRecognizer(
            context: Context,
            allowOnlineFallback: Boolean = false,
        ): android.speech.SpeechRecognizer? = when {
            android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(context) ->
                android.speech.SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            allowOnlineFallback && android.speech.SpeechRecognizer.isRecognitionAvailable(context) ->
                android.speech.SpeechRecognizer.createSpeechRecognizer(context)
            else -> null
        }

    }
}
