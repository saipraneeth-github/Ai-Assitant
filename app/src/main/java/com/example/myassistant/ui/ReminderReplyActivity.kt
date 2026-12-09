package com.example.myassistant.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.SttResult
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.service.ReminderReceiver
import com.example.myassistant.service.ReminderReply
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A bounded reply session for one fired reminder. The microphone is used only while visible. */
class ReminderReplyActivity : ComponentActivity() {
    private val container get() = (application as MyAssistantApp).container
    private val dao get() = container.database.reminderDao()
    private var reminder by mutableStateOf<ReminderEntity?>(null)
    private var status by mutableStateOf("Loading reminder…")
    private var typed by mutableStateOf("")
    private var awaitingTime by mutableStateOf(false)
    private var conversation: ReminderReply? = null
    private var initial = true
    private var job: Job? = null
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) runReply { listen() }
        else status = "Microphone unavailable. Use the buttons or type a time."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MyAssistantTheme {
                Scaffold(topBar = { AssistantHeader("Reminder", ::finish) }) { padding ->
                    Column(
                        modifier = Modifier.padding(padding).padding(24.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        PrototypeCard {
                            reminder?.let { AssistantPageHeading(it.text) }
                            Text(status, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (reminder != null) {
                            Button(onClick = { runReply { listen(requestPermission = true) } }) {
                                Text("Speak reply")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(onClick = { runReply { reply("postpone") } }) { Text("Postpone") }
                                OutlinedButton(onClick = { runReply { reply("close") } }) { Text("Close") }
                            }
                            if (awaitingTime) {
                                OutlinedTextField(
                                    value = typed,
                                    onValueChange = { typed = it },
                                    label = { Text("New reminder time") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    onClick = { runReply { reply(typed) } },
                                    enabled = typed.isNotBlank(),
                                ) { Text("Confirm time") }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!initial) return
        initial = false
        runReply {
            val id = intent.getLongExtra(ReminderReceiver.EXTRA_ID, -1)
            val time = intent.getLongExtra(ReminderReceiver.EXTRA_TRIGGER_AT, -1)
            val row = dao.byId(id)?.takeIf { it.fired && it.triggerAt == time }
            if (row == null) {
                status = "This reminder has already been closed or moved."
                return@runReply
            }
            reminder = row
            conversation = ReminderReply(applicationContext, container.database, row)
            status = "Say postpone or close."
            if (intent.getBooleanExtra(ANNOUNCE, false)) {
                container.voicePlayback.speakReminder(ReminderReceiver.announcement(row))
            }
            listen()
        }
    }

    override fun onPause() {
        job?.cancel()
        container.stt.cancel()
        container.voicePlayback.stop()
        if (status == "Listening…") {
            status = if (awaitingTime) "Say or type the new time." else "Tap Speak reply, Postpone, or Close."
        }
        if (reminder == null) initial = true
        super.onPause()
    }

    private fun runReply(block: suspend () -> Unit) {
        val previous = job
        previous?.cancel()
        job = lifecycleScope.launch {
            previous?.join()
            block()
        }
    }

    private suspend fun listen(requestPermission: Boolean = false, followUps: Int = 2) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status = "Allow microphone access to reply by voice, or use the buttons."
            if (requestPermission) microphone.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        status = "Listening…"
        when (val result = container.stt.listenForReminderReply(awaitingTime)) {
            is SttResult.Text -> reply(result.text, followUps)
            is SttResult.Failure -> status = if (awaitingTime) "Say or type the new time."
                else "Tap Speak reply, Postpone, or Close."
        }
    }

    private suspend fun reply(text: String, followUps: Int = 2) {
        val session = conversation ?: return
        val response = session.answer(text)
        awaitingTime = response.pending != null
        status = response.display
        container.voicePlayback.speakReminder(response.spoken)
        if (session.finished) finish()
        else if (awaitingTime && followUps > 0) listen(followUps = followUps - 1)
    }

    companion object {
        private const val ANNOUNCE = "announce_reminder"

        internal fun intent(context: Context, reminder: ReminderEntity, announce: Boolean): Intent =
            Intent(context, ReminderReplyActivity::class.java).apply {
                putExtra(ReminderReceiver.EXTRA_ID, reminder.id)
                putExtra(ReminderReceiver.EXTRA_TRIGGER_AT, reminder.triggerAt)
                putExtra(ANNOUNCE, announce)
            }
    }
}
