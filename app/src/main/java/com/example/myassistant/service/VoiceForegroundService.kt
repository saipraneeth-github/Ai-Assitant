package com.example.myassistant.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.IBinder
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.R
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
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
        if (intent?.action != ACTION_START) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (monitor != null) return START_NOT_STICKY
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (_: SecurityException) {
            fail("Android couldn't start the microphone. Check microphone permission and try again.", "permission")
            return START_NOT_STICKY
        }
        monitor = scope.launch { monitorWakeWord() }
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
                while (phase.value == VoicePhase.IDLE_WAKEWORD && !audioReserved.value && orchestrator.approval.value == null) {
                    val detected = audioLock.withLock {
                        if (phase.value != VoicePhase.IDLE_WAKEWORD || audioReserved.value) return@withLock false
                        withContext(Dispatchers.IO) { listenForWakeWord(detector) }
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

    private suspend fun listenForWakeWord(model: OnnxWakeWord): Boolean =
        withPcmRecorder(this, WakeWordAudio.SAMPLE_RATE, WakeWordAudio.FRAME_SIZE, "wake") { recorder ->
            val audio = WakeWordAudio()
            val frame = ShortArray(WakeWordAudio.FRAME_SIZE)
            var offset = 0
            var detected = false
            while (!detected) {
                currentCoroutineContext().ensureActive()
                val count = recorder.read(frame, offset, frame.size - offset, AudioRecord.READ_BLOCKING)
                check(count > 0) { "Microphone read failed" }
                offset += count
                if (offset < frame.size) continue
                offset = 0
                val candidate = audio.accept(frame) ?: continue
                currentCoroutineContext().ensureActive()
                detected = model.matches(candidate)
            }
            detected
        }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.wake_word_title), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.wake_word_title))
            .setContentText(getString(R.string.wake_word_notification))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.wake_word_stop), stop).build())
            .build()
    }

    private fun fail(message: String, reason: String) {
        Log.i(TAG, "wake=error reason=$reason")
        status.value = WakeStatus.Error(message)
        stopSelf()
    }

    override fun onDestroy() {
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
        private const val NOTIFICATION_ID = 8902
        private const val ACTION_START = "com.example.myassistant.action.ENABLE_WAKE_WORD"
        private const val ACTION_STOP = "com.example.myassistant.action.DISABLE_WAKE_WORD"
        private val status = MutableStateFlow<WakeStatus>(WakeStatus.Off)
        internal val wakeStatus = status.asStateFlow()
        private val phase = MutableStateFlow(VoicePhase.IDLE_WAKEWORD)
        private val audioLock = Mutex()
        private val audioReserved = MutableStateFlow(false)
        private var reservations = 0
        private var wakeResumeAt = 0L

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
            check(allowedTransition(previous, next)) { "Invalid voice transition: $previous to $next" }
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

        internal suspend fun <T> withMicrophone(block: suspend () -> T): T = withAudio("stt", block)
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

        internal fun newOfflineRecognizer(context: Context): SpeechRecognizer? =
            if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else null

        @SuppressLint("MissingPermission") // Checked immediately before opening the recorder.
        internal suspend fun <T> withPcmRecorder(
            context: Context,
            sampleRate: Int,
            frameSize: Int,
            mode: String,
            block: suspend (AudioRecord) -> T,
        ): T {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                throw SecurityException("Microphone permission is required")
            }
            val minBytes = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(minBytes > 0)
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBytes, frameSize * Short.SIZE_BYTES * 4),
            )
            try {
                check(recorder.state == AudioRecord.STATE_INITIALIZED)
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                Log.i(TAG, "pcm=started mode=$mode rate_hz=$sampleRate")
                return block(recorder)
            } finally {
                try {
                    if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
                } finally {
                    recorder.release()
                    Log.i(TAG, "pcm=released mode=$mode")
                }
            }
        }
    }
}
