package com.example.myassistant.ui

import android.os.BatteryManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.myassistant.core.AssistantState
import kotlin.math.PI

/** One clock for both sizes. The animation values are read in the draw pass only. */
@Composable
internal fun AnimatedVoiceFigure(
    state: AssistantState,
    modifier: Modifier = Modifier,
    cue: MascotCue = MascotCue.NONE,
    voiceLevel: Float = 0f,
    bargeInTriggered: Boolean = false,
    orbSize: Dp = 180.dp,
) {
    val context = LocalContext.current
    val lowBattery = remember(context, state) {
        try {
            val battery = context.getSystemService(BatteryManager::class.java)
            (battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1) in 0..15
        } catch (_: RuntimeException) { false }
    }
    val reaction = if (lowBattery && cue == MascotCue.NONE && state != AssistantState.LISTENING)
        MascotCue.BATTERY else cue
    val paused = reaction == MascotCue.CONFUSED || reaction == MascotCue.RETRY
    val talking = !paused && !bargeInTriggered && state == AssistantState.SPEAKING
    val listening = !paused && state == AssistantState.LISTENING
    val thinking = !paused && state == AssistantState.THINKING
    val phase by rememberInfiniteTransition(label = "hover").animateFloat(
        initialValue = 0f, targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(12000, easing = LinearEasing)),
        label = "motion",
    )
    val listen by animateFloatAsState(if (listening) 1f else 0f, tween(270), label = "lean")
    val think by animateFloatAsState(if (thinking) 1f else 0f, tween(320), label = "gaze")
    val speak by animateFloatAsState(if (talking) 1f else 0f, tween(155), label = "speech")
    val concern by animateFloatAsState(if (paused) 1f else 0f, tween(320), label = "concern")
    val joy by animateFloatAsState(if (reaction == MascotCue.CELEBRATE) 1f else 0f, tween(260), label = "joy")
    val level by animateFloatAsState(
        if (listening && voiceLevel.isFinite()) voiceLevel.coerceIn(0f, 1f) else 0f,
        tween(90), label = "microphone",
    )
    val light by animateColorAsState(
        when {
            paused -> Color(0xFFFFB299)
            listening -> Color(0xFF63FFDA)
            thinking -> Color(0xFFC6ADFF)
            talking -> Color(0xFF81E9FF)
            else -> Color(0xFF78ECFF)
        }, tween(260), label = "visor light",
    )
    val palette = MaterialTheme.colorScheme
    val art = remember(palette.primary) { OrbitArtwork(palette.primary) }
    Canvas(modifier.size(orbSize)) {
        val compact = size.minDimension < 60.dp.toPx()
        val scale = size.minDimension / if (compact) 84f else 100f
        withTransform({
            translate(center.x - scale * 50f, center.y - scale * (if (compact) 41f else 50f))
            scale(scale, scale, Offset.Zero)
        }) {
            with(art) {
                drawFigure(phase, listen, think, speak, level, concern, joy, light, reaction, compact)
            }
        }
    }
}
