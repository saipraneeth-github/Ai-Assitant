package com.example.myassistant.ui

import com.example.myassistant.core.CaptureStage
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.myassistant.core.ApprovalPrompt
import com.example.myassistant.core.AssistantState
import com.example.myassistant.llm.PrivateLensEngine

/**
 * Full-duplex "Live Voice" overlay (On-Device Gemini Live).
 * The mascot reflects voice activity. Exit stays pinned while the content scrolls.
 */
@Composable
internal fun LiveVoiceOverlay(
    captureStage: CaptureStage = CaptureStage.READY,
    assistantName: String,
    state: AssistantState,
    voiceLevel: Float,
    liveTranscript: String,
    streamingResponse: String,
    bargeInTriggered: Boolean,
    lastResponse: String?,
    request: String = "",
    captureError: String? = null,
    approval: ApprovalPrompt? = null,
    onApproval: (Boolean) -> Unit = {},
    onInterrupt: () -> Unit,
    onEndLive: () -> Unit,
    tapToInterruptOnly: Boolean = false,
    onEditTranscript: (() -> Unit)? = null,
) {
    BackHandler { onEndLive() }
    val colors = MaterialTheme.colorScheme
    val statusHeadline = when {
        captureError != null -> "Voice input paused"
        state == AssistantState.LISTENING -> captureLabel(captureStage)
        bargeInTriggered -> "Interrupted"
        state == AssistantState.THINKING -> "Thinking on-device…"
        state == AssistantState.SPEAKING -> if (tapToInterruptOnly) "Speaking. Tap to interrupt." else "Speaking · Interrupt anytime"
        else -> "Live Voice ready"
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.background,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val compact = maxHeight < 600.dp || maxWidth < 360.dp
            val figureSize = if (compact) 132.dp else minOf(maxWidth * .76f, (maxHeight * .34f).coerceIn(176.dp, 312.dp))
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = if (compact) 12.dp else 24.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 20.dp, Alignment.CenterVertically),
                ) {
                    // Top bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (captureError != null) colors.error else colors.primary),
                            )
                            Text(
                                text = "$assistantName Live",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onBackground,
                            )
                        }
                        if (!compact) Surface(
                            shape = CircleShape,
                            color = colors.secondaryContainer,
                        ) {
                            Text(
                                text = if (tapToInterruptOnly) "Preview · On-device" else "Full-Duplex · On-Device",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSecondaryContainer,
                            )
                        }
                    }

                    // Center reactive animated voice figure + live transcript
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(figureSize).then(
                                if (state == AssistantState.SPEAKING) Modifier
                                    .semantics { contentDescription = "Interrupt assistant" }
                                    .clickable(role = Role.Button, onClick = onInterrupt)
                                else Modifier,
                            ),
                        ) {
                            AnimatedVoiceFigure(
                                state = state,
                                voiceLevel = voiceLevel,
                                bargeInTriggered = bargeInTriggered,
                                cue = androidx.compose.runtime.remember(state, request, captureError) {
                                    if (captureError == com.example.myassistant.core.Spoken.DIDNT_CATCH &&
                                        state != AssistantState.LISTENING) MascotCue.CONFUSED
                                    else mascotCue(state, request, captureError != null)
                                },
                                orbSize = figureSize,
                            )
                        }

                        Text(
                            text = statusHeadline,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (captureError != null) colors.error else colors.onBackground,
                            textAlign = TextAlign.Center,
                        )

                        val previewText = when {
                            captureError != null -> captureError
                            liveTranscript.isNotBlank() -> liveTranscript
                            streamingResponse.isNotBlank() -> streamingResponse
                            !lastResponse.isNullOrBlank() -> lastResponse
                            tapToInterruptOnly -> "Speak when listening. Tap to interrupt playback."
                            else -> "Speak naturally. You can interrupt me mid-sentence at any time."
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = if (captureError != null) colors.errorContainer else colors.surfaceContainerHigh,
                            border = BorderStroke(1.dp, colors.outlineVariant),
                        ) {
                            Text(
                                text = previewText,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (captureError != null) colors.onErrorContainer else colors.onSurface,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    if (approval != null) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = approval.preview,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurface,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = { onApproval(false) },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("Cancel")
                                    }
                                    Button(
                                        onClick = { onApproval(true) },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("Approve")
                                    }
                                }
                            }
                        }
                    }

                    if (onEditTranscript != null) {
                        OutlinedButton(onClick = onEditTranscript, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("End Live and edit transcript")
                        }
                    }

                }
                // Keep End Live reachable while the transcript or an approval scrolls.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state == AssistantState.SPEAKING) {
                        OutlinedButton(
                            onClick = onInterrupt,
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                            shape = CircleShape,
                        ) {
                            Text("Interrupt")
                        }
                    }
                    Button(
                        onClick = onEndLive,
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError,
                        ),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AssistantGlyph(AssistantIcon.STOP, Modifier.size(16.dp), colors.onError)
                            Text("End Live", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Modal picker for On-Device Multimodal "Private Lens" (Camera, Screenshot/Photo, PDF/Document).
 */
@Composable
internal fun PrivateLensDialog(
    onDismiss: () -> Unit,
    onPickCamera: (prompt: String, saveToSecondBrain: Boolean) -> Unit,
    onPickImage: (prompt: String, saveToSecondBrain: Boolean) -> Unit,
    onPickDocument: (prompt: String, saveToSecondBrain: Boolean) -> Unit,
) {
    var prompt by remember { mutableStateOf("") }
    var saveToSecondBrain by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistantGlyph(AssistantIcon.LENS, Modifier.size(20.dp), colors.primary)
                Text("Private Lens", fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Analyze photos, screenshots, or PDFs 100% on-device. Nothing is uploaded to the cloud.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it.take(300) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Question (optional)") },
                    placeholder = { Text("e.g. Translate Telugu sign, or extract total & date") },
                    singleLine = false,
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistChip(
                        onClick = { prompt = PrivateLensEngine.TRANSLATE_TO_ENGLISH_PROMPT },
                        label = { Text("Translate → English") },
                    )
                    AssistChip(
                        onClick = { prompt = PrivateLensEngine.TRANSLATE_TO_TELUGU_PROMPT },
                        label = { Text("Translate → Telugu") },
                    )
                    AssistChip(
                        onClick = { prompt = PrivateLensEngine.EXTRACT_TEXT_PROMPT },
                        label = { Text("Extract text") },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { saveToSecondBrain = !saveToSecondBrain }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = saveToSecondBrain,
                        onCheckedChange = { saveToSecondBrain = it },
                    )
                    Text(
                        text = "Also index in Second Brain (50 files max; no auto-delete)",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onPickCamera(prompt, saveToSecondBrain) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Take Photo (Camera)")
                    }
                    OutlinedButton(
                        onClick = { onPickImage(prompt, saveToSecondBrain) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Screenshot / Photo")
                    }
                    OutlinedButton(
                        onClick = { onPickDocument(prompt, saveToSecondBrain) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("PDF / Text Document")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
