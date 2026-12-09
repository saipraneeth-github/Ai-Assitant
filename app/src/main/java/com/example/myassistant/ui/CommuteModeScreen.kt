package com.example.myassistant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myassistant.core.AssistantState

/**
 * High-contrast, minimal-glance Hands-Free Commute & Driving Mode screen (Phase 4).
 * Uses oversized touch targets and instant voice control for safe car / Bluetooth headset use.
 */
@Composable
internal fun CommuteModeScreen(
    viewModel: AssistantViewModel,
    onExit: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val liveTranscript by viewModel.liveTranscript.collectAsState()
    val transcript by viewModel.transcript.collectAsState()
    val voiceLevel by viewModel.voiceLevel.collectAsState()
    val streamingResponse by viewModel.streamingResponse.collectAsState()
    val approval by viewModel.approval.collectAsState()
    val colors = MaterialTheme.colorScheme

    val active = state != AssistantState.IDLE
    val smoothLevel by animateFloatAsState(
        targetValue = if (state == AssistantState.LISTENING) voiceLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(90),
        label = "commute-rms",
    )

    BackHandler { onExit() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070B12))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Commute", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                Text(
                    text = when {
                        state == AssistantState.LISTENING && liveTranscript.isNotBlank() -> "Listening… tap orb to send"
                        state == AssistantState.LISTENING -> "Listening…"
                        state == AssistantState.THINKING -> "Processing your task…"
                        state == AssistantState.SPEAKING -> "Speaking… tap orb to interrupt"
                        else -> "Tap the mic or use your headset"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (active) PrototypeEmerald else Color(0xFF94A3B8),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    onClick = viewModel::startLiveVoice,
                    shape = CircleShape,
                    color = PrototypeBlue.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, PrototypeBlue.copy(alpha = 0.65f)),
                ) {
                    Text(
                        text = "Live",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Surface(
                    onClick = onExit,
                    shape = CircleShape,
                    color = Color(0xFF1E293B),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                ) {
                    Text(
                        text = "Exit",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Center: Big readable last response / live transcript + Giant Voice Orb
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            val latestHeard = transcript.lastOrNull { it.kind == TranscriptEntry.Kind.HEARD }?.text.orEmpty()
            val latestEntry = transcript.lastOrNull { it.kind == TranscriptEntry.Kind.RESPONDED }
            val latestReply = latestEntry?.text.orEmpty()
            val displayLine = when {
                liveTranscript.isNotBlank() -> liveTranscript
                state == AssistantState.THINKING && streamingResponse.isNotBlank() -> streamingResponse
                state == AssistantState.THINKING && latestHeard.isNotBlank() -> "“$latestHeard”"
                approval != null -> approval?.preview.orEmpty()
                latestReply.isNotBlank() -> latestReply
                else -> "Tap the mic to navigate, read notifications, call, or play music."
            }
            Text(
                text = displayLine,
                fontSize = 20.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFFF1F5F9),
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            )
            if (liveTranscript.isBlank() && approval == null && latestEntry != null && latestEntry.keyPoints.isNotEmpty()) {
                Text(
                    text = latestEntry.keyPoints.joinToString(" · "),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = Color(0xFFCBD5E1),
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                )
            }

            approval?.let { prompt ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        onClick = { viewModel.onApproval(prompt.id, true) },
                        shape = RoundedCornerShape(18.dp),
                        color = PrototypeEmerald,
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("Approve", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF022C22))
                        }
                    }
                    Surface(
                        onClick = { viewModel.onApproval(prompt.id, false) },
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFF334155),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("Cancel", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }
            }

            Box(contentAlignment = Alignment.Center) {
                if (active) {
                    Box(
                        modifier = Modifier
                            .size(116.dp)
                            .scale(1.08f + smoothLevel * 0.35f)
                            .background(PrototypeEmerald.copy(alpha = 0.25f), CircleShape),
                    )
                }
                val canSubmitSpeech = state == AssistantState.LISTENING && liveTranscript.isNotBlank()
                Surface(
                    onClick = {
                        if (canSubmitSpeech) viewModel.onFinishSpeaking()
                        else viewModel.onTalk()
                    },
                    shape = CircleShape,
                    color = when {
                        canSubmitSpeech -> PrototypeEmerald
                        active -> colors.error
                        else -> PrototypeBlue
                    },
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .size(96.dp)
                        .semantics {
                            contentDescription = when {
                                canSubmitSpeech -> "Send spoken task"
                                active -> "Stop listening"
                                else -> "Tap to talk"
                            }
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AssistantGlyph(
                            icon = when {
                                canSubmitSpeech -> AssistantIcon.SEND
                                active -> AssistantIcon.STOP
                                else -> AssistantIcon.MIC
                            },
                            modifier = Modifier.size(38.dp),
                            color = Color.White,
                        )
                    }
                }
            }
        }

        // Bottom: 2x2 oversized eyes-free quick action tiles
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CommuteTile("Drive Home", "Navigation", PrototypeBlue, Modifier.weight(1f)) {
                    viewModel.onQuickCommand("drive home")
                }
                CommuteTile("Drive Work", "Navigation", PrototypeBlue, Modifier.weight(1f)) {
                    viewModel.onQuickCommand("start my commute")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CommuteTile("Notifications", "Read aloud", PrototypeAmber, Modifier.weight(1f)) {
                    viewModel.onQuickCommand("read my notifications")
                }
                CommuteTile("Play Music", "Media", PrototypeEmerald, Modifier.weight(1f)) {
                    viewModel.onQuickCommand("play music")
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun CommuteTile(
    title: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(74.dp),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF111827),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
            Text(subtitle, fontSize = 12.sp, color = accent, maxLines = 1)
        }
    }
}
