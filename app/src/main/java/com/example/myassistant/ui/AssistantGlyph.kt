package com.example.myassistant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

internal enum class AssistantIcon { MIC, STOP, SEND, HOME, HISTORY, SETTINGS, MODEL, WAVE }

@Composable
internal fun AssistantGlyph(
    icon: AssistantIcon,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
) {
    Canvas(modifier.size(20.dp)) {
        scale(size.width / 24, size.height / 24, Offset.Zero) {
            val stroke = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (icon) {
                AssistantIcon.MIC -> {
                    drawRoundRect(color, Offset(9f, 2f), Size(6f, 13f), CornerRadius(3f), style = stroke)
                    drawArc(color, 0f, 180f, false, Offset(5f, 5f), Size(14f, 14f), style = stroke)
                    drawLine(color, Offset(12f, 19f), Offset(12f, 22f), 1.7f, StrokeCap.Round)
                }
                AssistantIcon.STOP -> drawRoundRect(color, Offset(5f, 5f), Size(14f, 14f), CornerRadius(2f))
                AssistantIcon.SEND -> {
                    drawCircle(color, 9f, Offset(12f, 12f), style = stroke)
                    val arrow = Path().apply { moveTo(8f, 12f); lineTo(12f, 8f); lineTo(16f, 12f); moveTo(12f, 8f); lineTo(12f, 16f) }
                    drawPath(arrow, color, style = stroke)
                }
                AssistantIcon.HOME -> {
                    val spark = Path().apply {
                        moveTo(10f, 3f); lineTo(12.5f, 9.5f); lineTo(19f, 12f); lineTo(12.5f, 14.5f)
                        lineTo(10f, 21f); lineTo(7.5f, 14.5f); lineTo(1f, 12f); lineTo(7.5f, 9.5f); close()
                    }
                    drawPath(spark, color, style = stroke)
                    drawLine(color, Offset(19f, 2f), Offset(19f, 8f), 1.7f, StrokeCap.Round)
                    drawLine(color, Offset(16f, 5f), Offset(22f, 5f), 1.7f, StrokeCap.Round)
                }
                AssistantIcon.HISTORY -> {
                    drawArc(color, 208f, 304f, false, Offset(4f, 3f), Size(17f, 17f), style = stroke)
                    val hands = Path().apply {
                        moveTo(3f, 4f); lineTo(3f, 10f); lineTo(9f, 10f)
                        moveTo(12.5f, 7f); lineTo(12.5f, 12f); lineTo(16f, 14f)
                    }
                    drawPath(hands, color, style = stroke)
                }
                AssistantIcon.SETTINGS -> {
                    for ((y, knob) in listOf(5f to 8f, 12f to 16f, 19f to 10f)) {
                        drawLine(color, Offset(3f, y), Offset(21f, y), 1.7f, StrokeCap.Round)
                        drawLine(color, Offset(knob, y - 2.7f), Offset(knob, y + 2.7f), 2f, StrokeCap.Round)
                    }
                }
                AssistantIcon.MODEL -> {
                    drawRoundRect(color, Offset(5f, 5f), Size(14f, 14f), CornerRadius(2f), style = stroke)
                    drawRect(color, Offset(9f, 9f), Size(6f, 6f), style = stroke)
                    for (pin in listOf(8f, 12f, 16f)) {
                        drawLine(color, Offset(pin, 2f), Offset(pin, 5f), 1.7f)
                        drawLine(color, Offset(pin, 19f), Offset(pin, 22f), 1.7f)
                        drawLine(color, Offset(2f, pin), Offset(5f, pin), 1.7f)
                        drawLine(color, Offset(19f, pin), Offset(22f, pin), 1.7f)
                    }
                }
                AssistantIcon.WAVE -> listOf(6f, 12f, 8f, 15f, 6f).forEachIndexed { index, height ->
                    val x = 4f + index * 4f
                    drawLine(color, Offset(x, 12f - height / 2), Offset(x, 12f + height / 2), 1.9f, StrokeCap.Round)
                }
            }
        }
    }
}
