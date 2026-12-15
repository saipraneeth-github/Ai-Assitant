package com.example.myassistant.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.myassistant.AppContainer
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ActionLogEntity
import com.example.myassistant.data.LocalDocumentReader
import com.example.myassistant.data.NoteEntity
import com.example.myassistant.llm.InterpreterLanguage
import com.example.myassistant.llm.LocalTranslator
import com.example.myassistant.llm.Translation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class ShareAction(val label: String) {
    SUMMARIZE("Summarize"),
    SAVE_NOTE("Save Note"),
    TRANSLATE("Translate"),
}

private data class SharePayload(
    val text: String = "",
    val streamUri: Uri? = null,
    val mimeType: String? = null,
)

/**
 * Multi-action Android Share Sheet target for text/plain URLs, text files, and PDFs (Phase 4):
 * Summarize locally via PrivatePipeline, save directly to local Notes, or translate offline with Gemma.
 */
class ShareActivity : ComponentActivity() {
    private var payload by mutableStateOf(SharePayload())
    private val foregroundToken = Any()

    override fun onResume() {
        super.onResume()
        (application as MyAssistantApp).container.previewForeground.update(foregroundToken, true)
    }

    override fun onPause() {
        (application as MyAssistantApp).container.previewForeground.update(foregroundToken, false)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as MyAssistantApp).container
        payload = extractPayload(intent)
        setContent {
            MyAssistantTheme {
                ShareScreen(payload, container) { finish() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        payload = extractPayload(intent)
    }

    private fun extractPayload(intent: Intent?): SharePayload {
        if (intent == null) return SharePayload()
        val uri = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        return SharePayload(
            text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty(),
            streamUri = uri,
            mimeType = intent.type,
        )
    }
}

@Composable
private fun ShareScreen(payload: SharePayload, container: AppContainer, onClose: () -> Unit) {
    val context = LocalContext.current
    var selectedAction by remember(payload) { mutableStateOf(ShareAction.SUMMARIZE) }
    var targetLanguage by remember { mutableStateOf(InterpreterLanguage.TELUGU) }
    var documentTitle by remember(payload) { mutableStateOf<String?>(null) }
    var resolvedText by remember(payload) { mutableStateOf("") }
    var textReady by remember(payload) { mutableStateOf(false) }
    var savedNoteResponse by remember(payload) { mutableStateOf<AssistantResponse?>(null) }
    var response by remember(payload, selectedAction, targetLanguage) { mutableStateOf<AssistantResponse?>(null) }
    var pageApproval by remember(payload, selectedAction) { mutableStateOf<PendingAction?>(null) }
    var loadError by remember(payload) { mutableStateOf<String?>(null) }
    var actionError by remember(payload, selectedAction, targetLanguage) { mutableStateOf<String?>(null) }

    LaunchedEffect(payload) {
        textReady = false
        loadError = null
        val text = if (payload.streamUri != null) {
            val doc = try {
                LocalDocumentReader.read(context, payload.streamUri, payload.mimeType)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadError = "Unsupported or unreadable shared file."
                return@LaunchedEffect
            }
            documentTitle = doc?.title
            if (doc == null) {
                loadError = "Unsupported or unreadable shared file."
                return@LaunchedEffect
            }
            if (doc.text.isBlank()) {
                loadError = doc.note ?: "No extractable text found in ${doc.title}."
                return@LaunchedEffect
            }
            doc.text
        } else {
            payload.text
        }
        resolvedText = text
        textReady = true
    }

    LaunchedEffect(payload, textReady, selectedAction, targetLanguage) {
        if (!textReady) return@LaunchedEffect
        val text = resolvedText
        if (text.isBlank()) {
            actionError = "Nothing to process."
            return@LaunchedEffect
        }
        actionError = null
        try {
            response = when (selectedAction) {
                ShareAction.SUMMARIZE -> {
                    val url = if (payload.streamUri == null) extractCleanUrl(text) else null
                    if (url != null) container.offerSharedPage(url)
                    else container.privatePipeline.summarizeText(text)
                }
                ShareAction.SAVE_NOTE -> {
                    savedNoteResponse ?: run {
                        val clean = sharedNoteText(documentTitle, text)
                        withContext(Dispatchers.IO) {
                            val rowId = container.database.noteDao().insert(
                                NoteEntity(text = clean, createdAt = System.currentTimeMillis()),
                            )
                            container.database.actionLogDao().insert(
                                ActionLogEntity(
                                    opType = ActionLogEntity.OP_CREATE_NOTE,
                                    timestampMs = System.currentTimeMillis(),
                                    outcome = ActionLogEntity.OUTCOME_SUCCESS,
                                    targetTable = "notes",
                                    targetRowId = rowId,
                                    undone = false,
                                ),
                            )
                            container.personalKnowledgeIndex.invalidate()
                        }
                        val spoken = "Saved to your local Notes."
                        val display = "Saved to Notes:\n$clean"
                        AssistantResponse(spoken, display = display).also { savedNoteResponse = it }
                    }
                }
                ShareAction.TRANSLATE -> {
                    if (!canTranslateShare(text)) {
                        actionError = "Nothing translated. Share a shorter excerpt (up to $SHARE_TRANSLATION_LIMIT characters)."
                        return@LaunchedEffect
                    }
                    val translator = LocalTranslator(
                        llm = container.modelManager.llm,
                        isModelInstalled = { container.modelManager.isInstalled(container.modelManager.active) },
                    )
                    val sourceLang = detectSourceLanguage(text, targetLanguage)
                    when (val result = translator.translate(text, sourceLang, targetLanguage)) {
                        is Translation.Ok -> AssistantResponse(
                            spoken = result.text,
                            display = "${targetLanguage.label} (${targetLanguage.nativeLabel}):\n${result.text}",
                        )
                        Translation.ModelMissing -> AssistantResponse("Install the local Gemma model in the Model tab to translate offline.")
                        Translation.Timeout -> AssistantResponse("Local translation timed out. Try a shorter excerpt.")
                        else -> AssistantResponse("Couldn't translate that text locally.")
                    }
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            actionError = "Couldn't complete ${selectedAction.label.lowercase()} for that share."
        }
    }

    LaunchedEffect(payload, selectedAction, pageApproval) {
        val approval = pageApproval ?: return@LaunchedEffect
        try {
            response = approval.onReply(Utterance("yes"))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            actionError = "Couldn't complete the approved page lookup."
        } finally {
            pageApproval = null
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AssistantPageHeading(
                title = "Shared content",
                subtitle = documentTitle,
            )

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ShareAction.entries.forEach { action ->
                    FilterChip(
                        selected = selectedAction == action,
                        onClick = { selectedAction = action },
                        label = { Text(action.label) },
                    )
                }
            }

            if (selectedAction == ShareAction.TRANSLATE) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        InterpreterLanguage.TELUGU,
                        InterpreterLanguage.ODIA,
                        InterpreterLanguage.HINDI,
                        InterpreterLanguage.ENGLISH,
                    ).forEach { lang ->
                        FilterChip(
                            selected = targetLanguage == lang,
                            onClick = { targetLanguage = lang },
                            label = { Text(lang.nativeLabel) },
                        )
                    }
                }
            }

            val currentError = loadError ?: actionError
            val currentResponse = response
            when {
                currentError != null -> Text(currentError, color = MaterialTheme.colorScheme.error)
                currentResponse == null || pageApproval != null -> CircularProgressIndicator()
                else -> {
                    Text(currentResponse.display, style = MaterialTheme.typography.bodyLarge)
                    currentResponse.pending?.let { approval ->
                        Button(onClick = { if (pageApproval == null) pageApproval = approval }) { Text("Open and summarize") }
                    }
                    currentResponse.keyPoints.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    currentResponse.sources.forEach { Text(it.url, style = MaterialTheme.typography.bodySmall) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onClose) { Text("Done") }
                if (selectedAction != ShareAction.SAVE_NOTE && resolvedText.isNotBlank()) {
                    OutlinedButton(onClick = { selectedAction = ShareAction.SAVE_NOTE }) { Text("Save to Notes") }
                }
            }
        }
    }
}

private fun detectSourceLanguage(text: String, target: InterpreterLanguage): InterpreterLanguage {
    for (ch in text) {
        when (ch.code) {
            in 0x0C00..0x0C7F -> return InterpreterLanguage.TELUGU
            in 0x0B00..0x0B7F -> return InterpreterLanguage.ODIA
            in 0x0900..0x097F -> return InterpreterLanguage.HINDI
        }
    }
    return if (target == InterpreterLanguage.ENGLISH) InterpreterLanguage.TELUGU else InterpreterLanguage.ENGLISH
}

internal fun sharedNoteText(title: String?, text: String): String =
    title?.let { "[$it] " }.orEmpty() + text

private const val SHARE_TRANSLATION_LIMIT = 1_500
internal fun canTranslateShare(text: String): Boolean = text.length <= SHARE_TRANSLATION_LIMIT

internal fun extractCleanUrl(text: String): String? =
    Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
        .find(text)
        ?.value
        ?.let { candidate ->
            var end = candidate.length
            val openers = mapOf(')' to '(', ']' to '[', '}' to '{')
            val surplus = openers.mapValues { (closer, opener) ->
                candidate.count { it == closer } - candidate.count { it == opener }
            }.toMutableMap()
            while (end > 0) {
                val last = candidate[end - 1]
                if (last in openers) {
                    val extra = surplus.getValue(last)
                    if (extra <= 0) break
                    surplus[last] = extra - 1
                } else if (last !in ".,;:!?\"'") break
                end--
            }
            candidate.substring(0, end)
        }
        ?.takeIf { it.length > 8 }
