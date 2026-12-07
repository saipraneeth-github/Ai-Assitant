package com.example.myassistant.service

import android.Manifest
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.service.voice.VoiceInteractionService
import androidx.core.content.ContextCompat
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.SttResult
import com.example.myassistant.core.SttFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Keeps one or more due announcements alive while the app is in the background. */
class ReminderAnnouncementService : Service() {
    private data class Request(val startId: Int, val reminderId: Long, val triggerAt: Long, val voiceReply: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val requests = Channel<Request>(Channel.UNLIMITED)
    private var activeCount = 0
    private var latestStartId = 0

    override fun onCreate() {
        super.onCreate()
        val app = (application as MyAssistantApp).container
        scope.launch {
            for (request in requests) {
                try {
                    val reminder = app.database.reminderDao().byId(request.reminderId)
                    if (reminder?.fired == true && reminder.triggerAt == request.triggerAt) {
                        coroutineScope {
                            val playback = launch {
                                withTimeoutOrNull(30_000) {
                                    app.voicePlayback.speakReminder(ReminderReceiver.announcement(reminder, runCatching { app.settings.userDisplayName.first() }.getOrDefault("")))
                                }
                            }
                            val watch = launch {
                                app.database.reminderDao().observeById(reminder.id).first {
                                    it?.fired != true || it.triggerAt != reminder.triggerAt
                                }
                                playback.cancel()
                            }
                            try {
                                playback.join()
                            } finally {
                                watch.cancel()
                            }
                        }
                        if (request.voiceReply && canListenAsAssistant()) {
                            val conversation = ReminderReply(applicationContext, app.database, reminder)
                            var waitingForTime = false
                            var retried = false
                            for (attempt in 0 until 4) {
                                val current = app.database.reminderDao().byId(reminder.id)
                                if (current?.fired != true || current.triggerAt != reminder.triggerAt) break
                                val result = app.stt.listenForReminderReply(waitingForTime)
                                if (result is SttResult.Failure) {
                                    if (retried || result.reason !in setOf(SttFailure.NO_MATCH, SttFailure.BUSY, SttFailure.TIMEOUT)) break
                                    retried = true
                                    withTimeoutOrNull(8_000) {
                                        app.voicePlayback.speakReminder(
                                            if (waitingForTime) "Say the new time again." else "Say postpone or close again.",
                                        )
                                    }
                                    continue
                                }
                                if (result !is SttResult.Text) break
                                val response = conversation.answer(result.text)
                                withTimeoutOrNull(10_000) { app.voicePlayback.speakReminder(response.spoken) }
                                if (conversation.finished || response.pending == null) break
                                waitingForTime = true
                            }
                        }
                    }
                } finally {
                    activeCount = (activeCount - 1).coerceAtLeast(0)
                    if (activeCount == 0) stopSelfResult(latestStartId)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = ReminderReceiver.playbackNotification(this)
        val media = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        var voiceReply = canListenAsAssistant()
        if (voiceReply) {
            try {
                startForeground(8901, notification, media or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } catch (_: SecurityException) {
                voiceReply = false
            }
        }
        if (!voiceReply) startForeground(8901, notification, media)
        latestStartId = startId
        val id = intent?.getLongExtra(ReminderReceiver.EXTRA_ID, -1) ?: -1
        val time = intent?.getLongExtra(ReminderReceiver.EXTRA_TRIGGER_AT, -1) ?: -1
        if (id >= 1 && time >= 0) {
            activeCount++
            requests.trySend(Request(startId, id, time, voiceReply))
        } else if (activeCount == 0) {
            stopSelfResult(latestStartId)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun canListenAsAssistant(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            VoiceInteractionService.isActiveService(this, ComponentName(this, AssistantVoiceInteractionService::class.java))

    override fun onDestroy() {
        requests.close()
        scope.cancel()
        super.onDestroy()
    }
}
