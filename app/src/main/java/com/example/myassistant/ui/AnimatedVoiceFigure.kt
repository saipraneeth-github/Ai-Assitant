package com.example.myassistant.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.myassistant.core.AssistantState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Expressive animated voice avatar (ChatGPT-style morphing dots & soundwave figure)
 * that reacts to IDLE, LISTENING (live RMS), THINKING, and SPEAKING states.
 */
@Composable
internal fun AnimatedVoiceFigure(
    state: AssistantState,
    voiceLevel: Float = 0f,
    bargeInTriggered: Boolean = false,
    orbSize: Dp = 180.dp,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    thinkingColor: Color = MaterialTheme.colorScheme.secondary,
    speakingColor: Color = MaterialTheme.colorScheme.tertiary,
    dotColor: Color = MaterialTheme.colorScheme.onPrimary,
    modifier: Modifier = Modifier,
) {
    val smoothLevel by animateFloatAsState(
        targetValue = voiceLevel.coerceIn(0f, 1f),
        animationSpec = tween(80),
        label = "voice-figure-level",
    )
    val transition = rememberInfiniteTransition(label = "voice-figure-loop")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "voice-figure-phase",
    )
    val breathe by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "voice-figure-breathe",
    )
    val orbColor by animateColorAsState(
        targetValue = when {
            bargeInTriggered -> speakingColor
            state == AssistantState.LISTENING -> primaryColor
            state == AssistantState.THINKING -> thinkingColor
            state == AssistantState.SPEAKING -> speakingColor
            else -> primaryColor
        },
        animationSpec = tween(250),
        label = "voice-figure-color",
    )

    Box(
        modifier = modifier.size(orbSize),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val baseRadius = minOf(w, h) * 0.34f

            // Outer reactive halo
            val haloScale = when (state) {
                AssistantState.LISTENING -> breathe + smoothLevel * 0.38f
                AssistantState.SPEAKING -> breathe + 0.14f + 0.08f * sin(phase * 3f)
                AssistantState.THINKING -> breathe
                AssistantState.IDLE -> breathe
            }
            drawCircle(
                color = orbColor.copy(alpha = 0.16f),
                radius = baseRadius * 1.28f * haloScale,
                center = Offset(cx, cy),
            )

            // Second subtle ripple ring during speaking or active listening
            if (state == AssistantState.SPEAKING || (state == AssistantState.LISTENING && smoothLevel > 0.08f)) {
                val ripple = 1.08f + ((phase / (2f * PI.toFloat())) * 0.32f)
                val rippleAlpha = (1f - (phase / (2f * PI.toFloat()))) * 0.28f
                drawCircle(
                    color = orbColor.copy(alpha = rippleAlpha.coerceIn(0f, 0.3f)),
                    radius = baseRadius * ripple,
                    center = Offset(cx, cy),
                )
            }

            // Core gradient orb
            val coreScale = when (state) {
                AssistantState.LISTENING -> 1f + smoothLevel * 0.16f
                AssistantState.SPEAKING -> 1f + 0.05f * sin(phase * 3f)
                else -> 0.98f + 0.02f * breathe
            }
            val coreRadius = baseRadius * coreScale
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orbColor, orbColor.copy(alpha = 0.78f)),
                    center = Offset(cx, cy),
                    radius = coreRadius,
                ),
                radius = coreRadius,
                center = Offset(cx, cy),
            )

            // Expressive inner animated figure (dots / waveform)
            when (state) {
                AssistantState.IDLE -> {
                    val count = 4
                    val spacing = coreRadius * 0.36f
                    val startX = cx - spacing * (count - 1) / 2f
                    val dotR = (coreRadius * 0.11f).coerceAtLeast(3f)
                    for (i in 0 until count) {
                        val dy = sin(phase + i * 0.85f) * (coreRadius * 0.09f)
                        drawCircle(
                            color = dotColor.copy(alpha = 0.92f),
                            radius = dotR,
                            center = Offset(startX + i * spacing, cy + dy),
                        )
                    }
                }
                AssistantState.LISTENING -> {
                    val count = 5
                    val spacing = coreRadius * 0.31f
                    val startX = cx - spacing * (count - 1) / 2f
                    val dotWidth = (coreRadius * 0.14f).coerceAtLeast(4f)
                    val maxBarH = coreRadius * (0.48f + smoothLevel * 0.72f)
                    for (i in 0 until count) {
                        val weight = 1f - kotlin.math.abs(i - 2) * 0.18f
                        val wave = 0.38f + 0.62f * ((sin(phase * 2.5f + i * 1.1f) + 1f) / 2f)
                        val barH = (dotWidth + maxBarH * weight * (0.25f + smoothLevel * 0.75f) * wave)
                            .coerceIn(dotWidth, coreRadius * 1.15f)
                        drawRoundRect(
                            color = dotColor,
                            topLeft = Offset(startX + i * spacing - dotWidth / 2f, cy - barH / 2f),
                            size = Size(dotWidth, barH),
                            cornerRadius = CornerRadius(dotWidth / 2f, dotWidth / 2f),
                        )
                    }
                }
                AssistantState.THINKING -> {
                    val count = 4
                    val orbitR = coreRadius * 0.38f
                    val dotR = (coreRadius * 0.12f).coerceAtLeast(3.5f)
                    for (i in 0 until count) {
                        val angle = phase * 1.5f + (i * 2f * PI.toFloat() / count)
                        val px = cx + cos(angle) * orbitR
                        val py = cy + sin(angle) * orbitR
                        val pulseR = dotR * (0.8f + 0.3f * sin(phase * 2f + i))
                        drawCircle(
                            color = dotColor,
                            radius = pulseR,
                            center = Offset(px, py),
                        )
                    }
                }
                AssistantState.SPEAKING -> {
                    val count = 5
                    val spacing = coreRadius * 0.31f
                    val startX = cx - spacing * (count - 1) / 2f
                    val barW = (coreRadius * 0.15f).coerceAtLeast(4f)
                    for (i in 0 until count) {
                        val envelope = 1f - kotlin.math.abs(i - 2) * 0.16f
                        val osc = (sin(phase * 3.5f + i * 1.25f) + 1f) / 2f
                        val barH = (barW + coreRadius * 0.92f * envelope * (0.28f + 0.72f * osc))
                            .coerceIn(barW, coreRadius * 1.2f)
                        drawRoundRect(
                            color = dotColor,
                            topLeft = Offset(startX + i * spacing - barW / 2f, cy - barH / 2f),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                        )
                    }
                }
            }
        }
    }
}
