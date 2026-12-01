package com.example.myassistant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.myassistant.llm.InterpreterLanguage

/**
 * Dedicated two-speaker interpreter screen (T-079). Two large speaker buttons, a serialized
 * capture → translate → speak pipeline, Retry / Type instead / Stop / Clear controls, and banners
 * for missing offline voices or STT. Session-only: leaving stops audio; Clear discards all turns.
 */
@Composable
fun InterpreterScreen(viewModel: InterpreterViewModel = viewModel(), onBack: () -> Unit) {
    val session = viewModel.session
    val phase by session.phase.collectAsState()
    val turns by session.turns.collectAsState()
    val partial by session.partial.collectAsState()
    val message by session.message.collectAsState()
    val activeSpeaker by session.activeSpeaker.collectAsState()
    var showTypeDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val idle = phase == InterpreterSession.Phase.IDLE

    BackHandler { onBack() }
    DisposableEffect(Unit) {
        onDispose { session.stop() }
    }
    LaunchedEffect(turns.size) {
        if (turns.isNotEmpty()) listState.animateScrollToItem(turns.size - 1)
    }

    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Back") }
                Text(
                    "Interpreter",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                TextButton(onClick = { session.clear() }, enabled = turns.isNotEmpty()) { Text("Clear") }
            }

            if (!viewModel.modelInstalled) {
                Banner("Install the local model in Settings → Local model to translate offline.")
            }
            message?.let { Banner(it, onDismiss = session::dismissMessage) }

            // Language pair selector — one pair today; the session takes any LanguagePair.
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${session.pair.a.nativeLabel} ${session.pair.a.label}  ↔  " +
                            "${session.pair.b.nativeLabel} ${session.pair.b.label}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SpeakerButton(session.pair.a, idle, activeSpeaker, Modifier.weight(1f)) { session.startTurn(it) }
                SpeakerButton(session.pair.b, idle, activeSpeaker, Modifier.weight(1f)) { session.startTurn(it) }
            }

            Text(
                when (phase) {
                    InterpreterSession.Phase.IDLE -> "Tap a speaker button and talk. The mic never listens while the phone speaks."
                    InterpreterSession.Phase.LISTENING -> "Listening… ${partial}"
                    InterpreterSession.Phase.TRANSLATING -> "Translating…"
                    InterpreterSession.Phase.SPEAKING -> "Speaking… (microphone off)"
                },
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            LazyColumn(state = listState, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(turns) { turn ->
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "${turn.speaker.nativeLabel} ${turn.speaker.label}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(turn.source, fontSize = 14.sp)
                            HorizontalDivider()
                            Text(turn.translated, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { session.retry() }, enabled = idle, modifier = Modifier.weight(1f)) {
                    Text("Retry")
                }
                OutlinedButton(onClick = { showTypeDialog = true }, enabled = idle, modifier = Modifier.weight(1f)) {
                    Text("Type instead")
                }
                Button(onClick = { session.stop() }, enabled = !idle, modifier = Modifier.weight(1f)) {
                    Text("Stop")
                }
            }
            Text(
                "Private session: turns stay in memory and are discarded when you clear or leave.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showTypeDialog) {
        TypeInsteadDialog(
            pairA = session.pair.a,
            pairB = session.pair.b,
            onDismiss = { showTypeDialog = false },
            onSubmit = { language, text ->
                if (session.typeInstead(language, text)) showTypeDialog = false
            },
        )
    }
}

@Composable
private fun SpeakerButton(
    language: InterpreterLanguage,
    idle: Boolean,
    active: InterpreterLanguage?,
    modifier: Modifier = Modifier,
    onClick: (InterpreterLanguage) -> Unit,
) {
    Button(
        onClick = { onClick(language) },
        enabled = idle,
        modifier = modifier.height(96.dp),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(language.nativeLabel, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                if (active == language) "Active" else language.label,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun Banner(text: String, onDismiss: (() -> Unit)? = null) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, fontSize = 12.sp, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
            if (onDismiss != null) TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}

@Composable
private fun TypeInsteadDialog(
    pairA: InterpreterLanguage,
    pairB: InterpreterLanguage,
    onDismiss: () -> Unit,
    onSubmit: (InterpreterLanguage, String) -> Unit,
) {
    var speaker by remember { mutableStateOf(pairA) }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Type instead") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = speaker == pairA, onClick = { speaker = pairA }, label = { Text(pairA.label) })
                    FilterChip(selected = speaker == pairB, onClick = { speaker = pairB }, label = { Text(pairB.label) })
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(500) },
                    label = { Text("What ${speaker.label} speaker says") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(speaker, text) }, enabled = text.isNotBlank()) { Text("Translate") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
