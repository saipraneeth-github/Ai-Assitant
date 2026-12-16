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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.myassistant.core.AssistantState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Cute animated mascot figure (warm retro-bot with flickering flame crest, blinking eyes,
 * animated speaking mouth, and glowing chest equalizer core) that reacts to
 * IDLE, LISTENING (live RMS), THINKING, and SPEAKING states.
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
        label = "mascot-level",
    )
    val transition = rememberInfiniteTransition(label = "mascot-loop")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "mascot-phase",
    )
    val breathe by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-breathe",
    )
    val auraColor by animateColorAsState(
        targetValue = when {
            bargeInTriggered -> speakingColor
            state == AssistantState.LISTENING -> primaryColor
            state == AssistantState.THINKING -> thinkingColor
            state == AssistantState.SPEAKING -> speakingColor
            else -> Color(0xFFF97316)
        },
        animationSpec = tween(250),
        label = "mascot-aura",
    )

    Box(
        modifier = modifier.size(orbSize),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val u = minOf(w, h) / 100f
            val cx = w / 2f
            val compactHeadOnly = minOf(w, h) < 52.dp.toPx()

            // Soft reactive ambient glow behind the character
            val haloRadius = when (state) {
                AssistantState.LISTENING -> u * (38f + smoothLevel * 12f)
                AssistantState.SPEAKING -> u * (40f + 4f * sin(phase * 3f))
                else -> u * (36f + breathe * 1.5f)
            }
            drawCircle(
                color = auraColor.copy(alpha = if (state == AssistantState.IDLE) 0.12f else 0.22f),
                radius = haloRadius,
                center = Offset(cx, h * 0.54f),
            )

            // Palette inspired by the warm retro-bot mascot
            val shellOuter = Color(0xFF9A2A0E)
            val shellHighlight = Color(0xFFEA580C)
            val faceCream = Color(0xFFFFE4C4)
            val bodyCream = Color(0xFFF5CFA0)
            val bodyShade = Color(0xFFD9A773)
            val darkInk = Color(0xFF1E1410)
            val cheekPink = Color(0xFFFCA5A5)
            val flameOuter = Color(0xFFEA580C)
            val flameMid = Color(0xFFF59E0B)
            val flameInner = Color(0xFFFEF08A)

            val bobY = when (state) {
                AssistantState.SPEAKING -> sin(phase * 3f) * u * 1.6f
                AssistantState.LISTENING -> -smoothLevel * u * 2.2f
                AssistantState.THINKING -> sin(phase * 1.5f) * u * 1.1f
                AssistantState.IDLE -> breathe * u * 1.1f
            }

            // Head geometry
            val headW = if (compactHeadOnly) u * 64f else u * 48f
            val headH = if (compactHeadOnly) u * 48f else u * 35f
            val headLeft = cx - headW / 2f
            val headTop = (if (compactHeadOnly) h * 0.34f else h * 0.30f) + bobY

            // Flickering flame crest on top of head
            val flameBoost = when (state) {
                AssistantState.SPEAKING -> 1.22f + 0.18f * sin(phase * 4f)
                AssistantState.LISTENING -> 1.08f + smoothLevel * 0.35f
                AssistantState.THINKING -> 0.85f
                AssistantState.IDLE -> 1.0f + 0.08f * sin(phase * 2f)
            }
            val sway = sin(phase * 2.5f) * u * 2.4f
            val flameBaseY = headTop + u * 1.5f
            val flameTipY = flameBaseY - u * (if (compactHeadOnly) 22f else 19f) * flameBoost

            val outerFlame = Path().apply {
                moveTo(cx - headW * 0.30f, flameBaseY)
                quadraticTo(cx - headW * 0.34f, flameBaseY - u * 9f, cx - headW * 0.16f, flameBaseY - u * 12f)
                quadraticTo(cx - headW * 0.06f + sway, flameTipY, cx + sway * 0.6f, flameTipY)
                quadraticTo(cx + headW * 0.12f + sway, flameBaseY - u * 11f, cx + headW * 0.24f, flameBaseY - u * 13f)
                quadraticTo(cx + headW * 0.36f, flameBaseY - u * 6f, cx + headW * 0.30f, flameBaseY)
                close()
            }
            drawPath(outerFlame, flameOuter)

            val innerFlame = Path().apply {
                moveTo(cx - headW * 0.17f, flameBaseY)
                quadraticTo(cx - headW * 0.15f, flameBaseY - u * 7f, cx + sway * 0.4f, flameTipY + u * 5.5f)
                quadraticTo(cx + headW * 0.16f, flameBaseY - u * 7f, cx + headW * 0.17f, flameBaseY)
                close()
            }
            drawPath(innerFlame, flameMid)
            drawCircle(
                color = flameInner,
                radius = u * 4.2f * flameBoost.coerceAtMost(1.25f),
                center = Offset(cx + sway * 0.2f, flameBaseY - u * 4.5f),
            )

            if (!compactHeadOnly) {
                val bodyTop = headTop + headH - u * 1.5f
                val bodyW = u * 28f
                val bodyH = u * 21f
                val bodyLeft = cx - bodyW / 2f

                // Legs
                val legW = u * 8.5f
                val legH = u * 8f
                val legTop = bodyTop + bodyH - u * 2f
                val leftLegBob = if (state == AssistantState.SPEAKING) maxOf(0f, sin(phase * 3f)) * u * 1.2f else 0f
                val rightLegBob = if (state == AssistantState.SPEAKING) maxOf(0f, -sin(phase * 3f)) * u * 1.2f else 0f
                drawRoundRect(
                    color = bodyShade,
                    topLeft = Offset(cx - bodyW * 0.38f, legTop - leftLegBob),
                    size = Size(legW, legH),
                    cornerRadius = CornerRadius(u * 2.5f, u * 2.5f),
                )
                drawRoundRect(
                    color = bodyShade,
                    topLeft = Offset(cx + bodyW * 0.38f - legW, legTop - rightLegBob),
                    size = Size(legW, legH),
                    cornerRadius = CornerRadius(u * 2.5f, u * 2.5f),
                )

                // Arms (gesture slightly while speaking or listening)
                val armW = u * 6.5f
                val armH = u * 13.5f
                val armSwing = when (state) {
                    AssistantState.SPEAKING -> sin(phase * 3.5f) * u * 2.6f
                    AssistantState.LISTENING -> -smoothLevel * u * 2.4f
                    else -> breathe * u * 0.6f
                }
                drawRoundRect(
                    color = bodyCream,
                    topLeft = Offset(bodyLeft - armW + u * 1.5f, bodyTop + u * 2.5f + armSwing),
                    size = Size(armW, armH),
                    cornerRadius = CornerRadius(u * 3f, u * 3f),
                )
                drawRoundRect(
                    color = bodyCream,
                    topLeft = Offset(bodyLeft + bodyW - u * 1.5f, bodyTop + u * 2.5f - armSwing),
                    size = Size(armW, armH),
                    cornerRadius = CornerRadius(u * 3f, u * 3f),
                )

                // Torso
                drawRoundRect(
                    color = bodyCream,
                    topLeft = Offset(bodyLeft, bodyTop),
                    size = Size(bodyW, bodyH),
                    cornerRadius = CornerRadius(u * 6f, u * 6f),
                )
                drawRoundRect(
                    color = darkInk.copy(alpha = 0.22f),
                    topLeft = Offset(bodyLeft, bodyTop),
                    size = Size(bodyW, bodyH),
                    cornerRadius = CornerRadius(u * 6f, u * 6f),
                    style = Stroke(width = u * 1.1f),
                )

                // Glowing chest core / equalizer grille
                val coreSize = u * 10.5f
                val coreLeft = cx - coreSize / 2f
                val coreTop = bodyTop + bodyH * 0.28f
                drawRoundRect(
                    color = darkInk,
                    topLeft = Offset(coreLeft, coreTop),
                    size = Size(coreSize, coreSize),
                    cornerRadius = CornerRadius(u * 3f, u * 3f),
                )
                val barCount = 3
                val barW = u * 1.8f
                val barStep = coreSize / (barCount + 1)
                for (i in 0 until barCount) {
                    val energy = when (state) {
                        AssistantState.SPEAKING -> 0.45f + 0.55f * ((sin(phase * 4f + i * 1.2f) + 1f) / 2f)
                        AssistantState.LISTENING -> 0.30f + 0.70f * smoothLevel
                        AssistantState.THINKING -> 0.35f + 0.35f * ((sin(phase * 2f + i) + 1f) / 2f)
                        AssistantState.IDLE -> 0.45f + 0.15f * breathe
                    }
                    val bh = (coreSize * 0.68f * energy).coerceAtLeast(u * 2f)
                    val bx = coreLeft + barStep * (i + 1) - barW / 2f
                    drawRoundRect(
                        color = if (state == AssistantState.LISTENING) primaryColor else Color(0xFFF97316),
                        topLeft = Offset(bx, coreTop + coreSize / 2f - bh / 2f),
                        size = Size(barW, bh),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                    )
                }
            }

            // Head 3D side-casing + outer bezel
            drawRoundRect(
                color = shellOuter,
                topLeft = Offset(headLeft - u * 3f, headTop),
                size = Size(headW + u * 3f, headH),
                cornerRadius = CornerRadius(u * 9f, u * 9f),
            )
            drawRoundRect(
                color = shellHighlight,
                topLeft = Offset(headLeft, headTop),
                size = Size(headW, headH),
                cornerRadius = CornerRadius(u * 8.5f, u * 8.5f),
            )

            // Inner cream screen face
            val bezel = u * 3.4f
            drawRoundRect(
                color = faceCream,
                topLeft = Offset(headLeft + bezel, headTop + bezel),
                size = Size(headW - bezel * 2f, headH - bezel * 2f),
                cornerRadius = CornerRadius(u * 6f, u * 6f),
            )

            // Rosy cheeks
            val faceCy = headTop + headH * 0.54f
            val cheekOffsetX = headW * 0.27f
            val cheekY = faceCy + headH * 0.13f
            drawCircle(
                color = cheekPink.copy(alpha = 0.72f),
                radius = headW * 0.068f,
                center = Offset(cx - cheekOffsetX, cheekY),
            )
            drawCircle(
                color = cheekPink.copy(alpha = 0.72f),
                radius = headW * 0.068f,
                center = Offset(cx + cheekOffsetX, cheekY),
            )

            // Eyes (blink periodically in IDLE, look around when THINKING)
            val blinkCycle = abs(sin(phase * 0.5f))
            val isBlinking = state == AssistantState.IDLE && blinkCycle > 0.985f
            val eyeOffsetX = headW * 0.17f
            val eyeY = faceCy - headH * 0.04f
            val eyeW = headW * 0.105f
            val eyeH = if (isBlinking) u * 1.4f else headH * 0.20f
            val lookDx = if (state == AssistantState.THINKING) sin(phase * 1.8f) * u * 1.8f else 0f
            val lookDy = if (state == AssistantState.THINKING) -u * 1.2f else 0f

            for (sign in listOf(-1f, 1f)) {
                val ex = cx + sign * eyeOffsetX + lookDx - eyeW / 2f
                val ey = eyeY + lookDy - eyeH / 2f
                drawRoundRect(
                    color = darkInk,
                    topLeft = Offset(ex, ey),
                    size = Size(eyeW, eyeH),
                    cornerRadius = CornerRadius(eyeW * 0.35f, eyeW * 0.35f),
                )
                if (!isBlinking) {
                    drawCircle(
                        color = Color.White,
                        radius = eyeW * 0.22f,
                        center = Offset(ex + eyeW * 0.32f, ey + eyeH * 0.28f),
                    )
                }
            }

            // Animated mouth
            val mouthY = faceCy + headH * 0.16f
            when (state) {
                AssistantState.SPEAKING -> {
                    val open = (sin(phase * 4.5f) + 1f) / 2f
                    val mw = headW * (0.12f + 0.05f * open)
                    val mh = headH * (0.06f + 0.11f * open)
                    drawRoundRect(
                        color = darkInk,
                        topLeft = Offset(cx - mw / 2f, mouthY - mh / 2f),
                        size = Size(mw, mh),
                        cornerRadius = CornerRadius(mh / 2f, mh / 2f),
                    )
                }
                AssistantState.LISTENING -> {
                    val r = headW * (0.045f + smoothLevel * 0.03f)
                    drawCircle(
                        color = darkInk,
                        radius = r,
                        center = Offset(cx, mouthY),
                    )
                }
                AssistantState.THINKING -> {
                    // Thinking dots floating beside/above head
                    val mw = headW * 0.09f
                    drawRoundRect(
                        color = darkInk,
                        topLeft = Offset(cx - mw / 2f, mouthY),
                        size = Size(mw, u * 1.5f),
                        cornerRadius = CornerRadius(u, u),
                    )
                    for (i in 0 until 3) {
                        val dy = sin(phase * 2.5f + i * 1.1f) * u * 1.8f
                        drawCircle(
                            color = thinkingColor,
                            radius = u * 2.1f,
                            center = Offset(cx + headW * 0.32f + i * u * 5.2f, headTop - u * 4f + dy),
                        )
                    }
                }
                AssistantState.IDLE -> {
                    val mw = headW * 0.13f
                    drawRoundRect(
                        color = darkInk,
                        topLeft = Offset(cx - mw / 2f, mouthY - u * 0.8f),
                        size = Size(mw, u * 1.8f),
                        cornerRadius = CornerRadius(u, u),
                    )
                }
            }
        }
    }
}
