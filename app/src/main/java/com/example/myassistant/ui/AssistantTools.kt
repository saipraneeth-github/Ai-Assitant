package com.example.myassistant.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.Spoken

@Composable
internal fun AssistantTools(
    enabled: Boolean,
    onRemote: () -> Unit,
    onEngine: () -> Unit,
    onTranslate: () -> Unit,
    onVoice: () -> Unit,
    onLens: () -> Unit,
    onCommute: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Everyday tools", style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
        if (!enabled) Text("Finish your current request to use these tools.", color = colors.onSurfaceVariant)
        ToolRow("Live Voice", "Talk hands-free", AssistantIcon.LIVE, enabled, onVoice)
        ToolRow("Private Lens", "Ask about a photo or document", AssistantIcon.LENS, enabled, onLens)
        ToolRow("Translate", "Interpret a conversation", AssistantIcon.TRANSLATE, enabled, onTranslate)
        ToolRow("Commute", "Open driving controls", AssistantIcon.WAVE, enabled, onCommute)
        ToolRow("IR Lab", "Control appliances and manage remotes", AssistantIcon.REMOTE, enabled, onRemote)
        Text("Advanced", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
        ToolRow("Engine", "Models, speech and device tests", AssistantIcon.MODEL, true, onEngine)
    }
}

@Composable
private fun ToolRow(title: String, detail: String, icon: AssistantIcon, enabled: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = open, enabled = enabled, shape = RoundedCornerShape(18.dp), color = colors.surface) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AssistantGlyph(icon, Modifier.size(24.dp), if (enabled) colors.primary else colors.outline)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            AssistantGlyph(AssistantIcon.CHEVRON_RIGHT, Modifier.size(18.dp), colors.onSurfaceVariant)
        }
    }
}

/** Recovery controls apply only to the latest attempt. Preserve the original saved history. */
internal fun visibleChatEntries(entries: List<TranscriptEntry>, microphoneGranted: Boolean): List<TranscriptEntry> =
    entries.filterIndexed { index, entry ->
        voiceIssue(entry) == null ||
            (index == entries.lastIndex && !(microphoneGranted && entry.text == Spoken.NEED_MIC))
    }

internal fun voiceIssue(entry: TranscriptEntry): String? {
    if (entry.kind != TranscriptEntry.Kind.RESPONDED || entry.origin != AnswerOrigin.LOCAL ||
        entry.keyPoints.isNotEmpty() || entry.sources.isNotEmpty() || entry.lookupSuggestion != null
    ) return null
    return when (entry.text) {
        Spoken.STT_UNAVAILABLE -> "Voice unavailable"
        Spoken.NEED_MIC -> "Microphone access"
        Spoken.DIDNT_CATCH -> "Try speaking again"
        else -> null
    }
}

@Composable
internal fun VoiceIssueCard(title: String, message: String, actionable: Boolean, retry: () -> Unit, settings: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(18.dp), color = colors.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistantGlyph(AssistantIcon.MIC, Modifier.size(18.dp), colors.error)
                Text(title, style = MaterialTheme.typography.titleSmall, color = colors.error)
            }
            Text(message, style = MaterialTheme.typography.bodyLarge)
            if (actionable) {
                val context = LocalContext.current
                if (message == Spoken.DIDNT_CATCH) {
                    Text(
                        "Try speaking closer or type instead. If the mic stays silent, check Mic access in Android Quick Settings.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row {
                    TextButton(onClick = retry, modifier = Modifier.weight(1f)) { Text("Try again") }
                    if (message == Spoken.NEED_MIC) {
                        TextButton(onClick = {
                            // User-initiated only. Returning from Settings never starts a recording.
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            try {
                                context.startActivity(intent)
                            } catch (_: RuntimeException) {
                                Toast.makeText(
                                    context, "Open Android Settings > Apps > Jarvis > Permissions > Microphone.",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }, modifier = Modifier.weight(1f)) { Text("App settings") }
                    } else {
                        TextButton(onClick = settings, modifier = Modifier.weight(1f)) { Text("Voice settings") }
                    }
                }
            }
        }
    }
}
