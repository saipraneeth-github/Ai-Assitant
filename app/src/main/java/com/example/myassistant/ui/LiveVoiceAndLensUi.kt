package com.example.myassistant.ui

import com.example.myassistant.core.CaptureStage
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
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
 * Shows a reactive pulsing orb, live barge-in status, real-time transcript/reply preview,
 * tap-orb-to-interrupt, and a one-tap End Live control.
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
    approval: ApprovalPrompt? = null,
    onApproval: (Boolean) -> Unit = {},
    onInterrupt: () -> Unit,
    onEndLive: () -> Unit,
    tapToInterruptOnly: Boolean = false,
    onEditTranscript: (() -> Unit)? = null,
) {
    BackHandler { onEndLive() }
    val colors = MaterialTheme.colorScheme
    val smoothLevel by animateFloatAsState(
        targetValue = voiceLevel.coerceIn(0f, 1f),
        animationSpec = tween(80),
        label = "live-level",
    )
    val pulseTransition = rememberInfiniteTransition(label = "live-orb-pulse")
    val ambientPulse by pulseTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "live-ambient-scale",
    )
    val orbColor by animateColorAsState(
        targetValue = when {
            bargeInTriggered -> colors.tertiary
            state == AssistantState.LISTENING -> colors.primary
            state == AssistantState.THINKING -> colors.secondary
            state == AssistantState.SPEAKING -> colors.tertiary
            else -> colors.primary
        },
        animationSpec = tween(250),
        label = "live-orb-color",
    )
    val statusHeadline = when {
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(colors.primary),
                    )
                    Text(
                        text = "$assistantName Live",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onBackground,
                    )
                }
                Surface(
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

            // Center reactive orb + live transcript
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val outerScale = ambientPulse + smoothLevel * 0.42f
                val innerScale = 1.0f + smoothLevel * 0.22f
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(220.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(196.dp)
                            .scale(outerScale)
                            .clip(CircleShape)
                            .background(orbColor.copy(alpha = 0.16f)),
                    )
                    Box(
                        modifier = Modifier
                            .size(144.dp)
                            .scale(innerScale)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(orbColor, orbColor.copy(alpha = 0.72f)),
                                ),
                            )
                            .semantics {
                                contentDescription = if (state == AssistantState.SPEAKING) "Interrupt assistant" else "Live voice orb"
                            }
                            .clickable(role = Role.Button) {
                                if (state == AssistantState.SPEAKING) onInterrupt()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        AssistantGlyph(
                            icon = AssistantIcon.LIVE,
                            modifier = Modifier.size(48.dp),
                            color = colors.onPrimary,
                        )
                    }
                }

                Text(
                    text = statusHeadline,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground,
                    textAlign = TextAlign.Center,
                )

                val previewText = when {
                    liveTranscript.isNotBlank() -> liveTranscript
                    streamingResponse.isNotBlank() -> streamingResponse
                    !lastResponse.isNullOrBlank() -> lastResponse
                    tapToInterruptOnly -> "Speak when listening. Tap to interrupt playback."
                    else -> "Speak naturally. You can interrupt me mid-sentence at any time."
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = colors.surfaceContainerHigh,
                    border = BorderStroke(1.dp, colors.outlineVariant),
                ) {
                    Text(
                        text = previewText,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface,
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

            // Bottom controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state == AssistantState.SPEAKING) {
                    OutlinedButton(
                        onClick = onInterrupt,
                        modifier = Modifier.heightIn(min = 50.dp),
                        shape = CircleShape,
                    ) {
                        Text("Interrupt now")
                    }
                }
                Button(
                    onClick = onEndLive,
                    modifier = Modifier.heightIn(min = 50.dp),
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
