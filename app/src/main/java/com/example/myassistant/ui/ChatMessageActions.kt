package com.example.myassistant.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.LlmEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal fun alternativeQuestion(entries: List<TranscriptEntry>): String? {
    val reply = entries.lastOrNull() ?: return null
    if (reply.kind != TranscriptEntry.Kind.RESPONDED || reply.origin != AnswerOrigin.GEMMA ||
        reply.panel != null || reply.sources.isNotEmpty()
    ) return null
    val prompt = entries.getOrNull(entries.lastIndex - 1) ?: return null
    return prompt.text.takeIf {
        prompt.kind == TranscriptEntry.Kind.HEARD && it.isNotBlank() && it.length <= 2_000
    }
}

/** This path only has a local decoder: no tool executor, pending approvals, network or chat write. */
internal suspend fun localAlternative(engine: LlmEngine, question: String): String? = try {
    withTimeoutOrNull(80_000L) {
        if (!engine.isLoaded) engine.load()
        engine.generate(
            "Give a fresh, self-contained answer in the user's language. You cannot take actions, " +
                "access the web, or see other chats. Do not claim to have done so.\nQuestion: $question",
            maxTokens = 256,
        ).trim().takeIf { it.isNotEmpty() }
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

private fun copyText(context: Context, text: String) {
    try {
        val clip = ClipData.newPlainText("Message", text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        checkNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
        if (android.os.Build.VERSION.SDK_INT < 33) {
            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
        }
    } catch (_: RuntimeException) {
        Toast.makeText(context, "Couldn't copy this message.", Toast.LENGTH_SHORT).show()
    }
}

private fun shareText(context: Context, text: String) {
    try {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(intent, null))
    } catch (_: RuntimeException) {
        Toast.makeText(context, "Couldn't open sharing.", Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun MessageActions(
    entry: TranscriptEntry,
    onDraft: ((String) -> Unit)?,
    alternative: (suspend () -> String?)?,
) {
    val context = LocalContext.current
    var open by remember(entry) { mutableStateOf(false) }
    var comparing by remember(entry, alternative != null) { mutableStateOf(false) }
    Box {
        AssistantIconAction(AssistantIcon.MORE, "Message actions", onClick = { open = true })
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text("Copy text") }, onClick = {
                open = false
                copyText(context, entry.text)
            })
            if (onDraft != null) {
                DropdownMenuItem(text = { Text("Edit as new draft") }, onClick = {
                    open = false
                    onDraft(entry.text)
                })
            }
            if (alternative != null) {
                DropdownMenuItem(text = { Text("Regenerate locally") }, onClick = {
                    open = false
                    comparing = true
                })
            }
            DropdownMenuItem(text = { Text("Share text…") }, onClick = {
                open = false
                shareText(context, entry.text)
            })
        }
    }
    if (comparing && alternative != null) {
        var result by remember(entry) { mutableStateOf<String?>(null) }
        var done by remember(entry) { mutableStateOf(false) }
        LaunchedEffect(entry) {
            result = alternative()
            done = true
        }
        AlertDialog(
            onDismissRequest = { comparing = false },
            title = { Text("Local alternative") },
            text = {
                androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Last question only. Your saved answer stays unchanged.",
                        style = MaterialTheme.typography.labelSmall)
                    val answer = result
                    if (answer != null) FormattedAnswer(answer)
                    else Text(if (done) "Local model unavailable. Try again later." else "Generating…")
                }
            },
            confirmButton = {
                result?.let { text ->
                    TextButton(onClick = { copyText(context, text) }) { Text("Copy") }
                }
            },
            dismissButton = {
                TextButton(onClick = { comparing = false }) { Text(if (done) "Close" else "Cancel") }
            },
        )
    }
}
