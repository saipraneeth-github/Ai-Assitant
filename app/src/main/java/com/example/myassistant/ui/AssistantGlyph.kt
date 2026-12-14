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

internal enum class AssistantIcon {
    MORE,
    MIC,
    STOP,
    SEND,
    HOME,
    HISTORY,
    SETTINGS,
    MODEL,
    WAVE,
    BACK,
    TRANSLATE,
    CHEVRON_RIGHT,
    CHEVRON_DOWN,
    EXTERNAL_LINK,
    EDIT,
    DELETE,
    REFRESH,
    KEYBOARD,
    CHECK,
    PLUS,
    SEARCH,
    REMOTE,
    LENS,
    LIVE,
}

@Composable
internal fun AssistantGlyph(
    icon: AssistantIcon,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
) {
    Canvas(modifier.size(20.dp)) {
        scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            val stroke = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (icon) {
                AssistantIcon.MORE -> {
                    for (x in 5..19 step 7) drawCircle(color, 1.8f, Offset(x.toFloat(), 12f))
                }
                AssistantIcon.MIC -> {
                    drawRoundRect(color, Offset(9f, 2f), Size(6f, 12.5f), CornerRadius(3f), style = stroke)
                    drawArc(color, 0f, 180f, false, Offset(5f, 5f), Size(14f, 13.5f), style = stroke)
                    drawLine(color, Offset(12f, 18.5f), Offset(12f, 22f), 1.8f, StrokeCap.Round)
                    drawLine(color, Offset(9f, 22f), Offset(15f, 22f), 1.8f, StrokeCap.Round)
                }
                AssistantIcon.STOP -> drawRoundRect(color, Offset(5.5f, 5.5f), Size(13f, 13f), CornerRadius(3f))
                AssistantIcon.SEND -> {
                    val arrow = Path().apply {
                        moveTo(6.5f, 11.5f)
                        lineTo(12f, 6f)
                        lineTo(17.5f, 11.5f)
                        moveTo(12f, 6f)
                        lineTo(12f, 18f)
                    }
                    drawPath(arrow, color, style = stroke)
                }
                AssistantIcon.HOME -> {
                    val spark = Path().apply {
                        moveTo(10f, 3f)
                        lineTo(12.4f, 9.6f)
                        lineTo(19f, 12f)
                        lineTo(12.4f, 14.4f)
                        lineTo(10f, 21f)
                        lineTo(7.6f, 14.4f)
                        lineTo(1f, 12f)
                        lineTo(7.6f, 9.6f)
                        close()
                    }
                    drawPath(spark, color, style = stroke)
                    drawLine(color, Offset(19f, 2.5f), Offset(19f, 7.5f), 1.7f, StrokeCap.Round)
                    drawLine(color, Offset(16.5f, 5f), Offset(21.5f, 5f), 1.7f, StrokeCap.Round)
                }
                AssistantIcon.HISTORY -> {
                    drawArc(color, 208f, 304f, false, Offset(4f, 3.5f), Size(17f, 17f), style = stroke)
                    val hands = Path().apply {
                        moveTo(3f, 4.5f)
                        lineTo(3f, 10f)
                        lineTo(8.5f, 10f)
                        moveTo(12.5f, 7.5f)
                        lineTo(12.5f, 12f)
                        lineTo(16f, 14.2f)
                    }
                    drawPath(hands, color, style = stroke)
                }
                AssistantIcon.SETTINGS -> {
                    for ((y, knob) in listOf(5.5f to 8f, 12f to 16f, 18.5f to 10f)) {
                        drawLine(color, Offset(3f, y), Offset(21f, y), 1.7f, StrokeCap.Round)
                        drawCircle(color, 2.3f, Offset(knob, y))
                    }
                }
                AssistantIcon.MODEL -> {
                    drawRoundRect(color, Offset(5.5f, 5.5f), Size(13f, 13f), CornerRadius(2.5f), style = stroke)
                    drawRoundRect(color, Offset(9.5f, 9.5f), Size(5f, 5f), CornerRadius(1f), style = stroke)
                    for (pin in listOf(8.5f, 12f, 15.5f)) {
                        drawLine(color, Offset(pin, 2.5f), Offset(pin, 5.5f), 1.6f, StrokeCap.Round)
                        drawLine(color, Offset(pin, 18.5f), Offset(pin, 21.5f), 1.6f, StrokeCap.Round)
                        drawLine(color, Offset(2.5f, pin), Offset(5.5f, pin), 1.6f, StrokeCap.Round)
                        drawLine(color, Offset(18.5f, pin), Offset(21.5f, pin), 1.6f, StrokeCap.Round)
                    }
                }
                AssistantIcon.WAVE -> listOf(6f, 13f, 8.5f, 16f, 7f).forEachIndexed { index, height ->
                    val x = 4f + index * 4f
                    drawLine(color, Offset(x, 12f - height / 2), Offset(x, 12f + height / 2), 2.0f, StrokeCap.Round)
                }
                AssistantIcon.BACK -> {
                    val path = Path().apply {
                        moveTo(14.5f, 5.5f)
                        lineTo(8f, 12f)
                        lineTo(14.5f, 18.5f)
                    }
                    drawPath(path, color, style = stroke)
                }
                AssistantIcon.TRANSLATE -> {
                    val top = Path().apply {
                        moveTo(4f, 9f)
                        lineTo(19f, 9f)
                        moveTo(15f, 5f)
                        lineTo(19f, 9f)
                        lineTo(15f, 13f)
                    }
                    val bottom = Path().apply {
                        moveTo(20f, 15f)
                        lineTo(5f, 15f)
                        moveTo(9f, 11f)
                        lineTo(5f, 15f)
                        lineTo(9f, 19f)
                    }
                    drawPath(top, color, style = stroke)
                    drawPath(bottom, color, style = stroke)
                }
                AssistantIcon.CHEVRON_RIGHT -> {
                    val path = Path().apply {
                        moveTo(9.5f, 6f)
                        lineTo(15.5f, 12f)
                        lineTo(9.5f, 18f)
                    }
                    drawPath(path, color, style = stroke)
                }
                AssistantIcon.CHEVRON_DOWN -> {
                    val path = Path().apply {
                        moveTo(6f, 9.5f)
                        lineTo(12f, 15.5f)
                        lineTo(18f, 9.5f)
                    }
                    drawPath(path, color, style = stroke)
                }
                AssistantIcon.EXTERNAL_LINK -> {
                    val path = Path().apply {
                        moveTo(14f, 4.5f)
                        lineTo(19.5f, 4.5f)
                        lineTo(19.5f, 10f)
                        moveTo(19.5f, 4.5f)
                        lineTo(11f, 13f)
                        moveTo(17.5f, 13.5f)
                        lineTo(17.5f, 18.5f)
                        lineTo(5.5f, 18.5f)
                        lineTo(5.5f, 6.5f)
                        lineTo(10.5f, 6.5f)
                    }
                    drawPath(path, color, style = stroke)
                }
                AssistantIcon.EDIT -> {
                    val path = Path().apply {
                        moveTo(4.5f, 19.5f)
                        lineTo(8.5f, 18.5f)
                        lineTo(18.5f, 8.5f)
                        lineTo(15.5f, 5.5f)
                        lineTo(5.5f, 15.5f)
                        close()
                    }
                    drawPath(path, color, style = stroke)
                }
                AssistantIcon.DELETE -> {
                    drawLine(color, Offset(4.5f, 6.5f), Offset(19.5f, 6.5f), 1.8f, StrokeCap.Round)
                    drawRoundRect(color, Offset(6.5f, 6.5f), Size(11f, 13.5f), CornerRadius(2f), style = stroke)
                    drawLine(color, Offset(9.5f, 4f), Offset(14.5f, 4f), 1.8f, StrokeCap.Round)
                    drawLine(color, Offset(10f, 10.5f), Offset(10f, 16.5f), 1.6f, StrokeCap.Round)
                    drawLine(color, Offset(14f, 10.5f), Offset(14f, 16.5f), 1.6f, StrokeCap.Round)
                }
                AssistantIcon.REFRESH -> {
                    drawArc(color, 35f, 290f, false, Offset(4.5f, 4.5f), Size(15f, 15f), style = stroke)
                    val tip = Path().apply {
                        moveTo(15.5f, 4.5f)
                        lineTo(19.5f, 4.5f)
                        lineTo(19.5f, 8.5f)
                    }
                    drawPath(tip, color, style = stroke)
                }
                AssistantIcon.KEYBOARD -> {
                    drawRoundRect(color, Offset(3f, 6f), Size(18f, 12f), CornerRadius(2.5f), style = stroke)
                    for (x in listOf(7f, 10.5f, 14f, 17f)) {
                        drawCircle(color, 1f, Offset(x, 10f))
                    }
                    drawLine(color, Offset(8f, 14.5f), Offset(16f, 14.5f), 1.8f, StrokeCap.Round)
                }
                AssistantIcon.CHECK -> {
                    val path = Path().apply {
                        moveTo(5.5f, 12.5f)
                        lineTo(10f, 17f)
                        lineTo(18.5f, 7.5f)
                    }
                    drawPath(path, color, style = stroke)
                }
                AssistantIcon.PLUS -> {
                    drawLine(color, Offset(12f, 5f), Offset(12f, 19f), 2.0f, StrokeCap.Round)
                    drawLine(color, Offset(5f, 12f), Offset(19f, 12f), 2.0f, StrokeCap.Round)
                }
                AssistantIcon.SEARCH -> {
                    drawCircle(color, 6.5f, Offset(10.5f, 10.5f), style = stroke)
                    drawLine(color, Offset(15.5f, 15.5f), Offset(20f, 20f), 1.9f, StrokeCap.Round)
                }
                AssistantIcon.REMOTE -> {
                    drawRoundRect(color, Offset(7f, 4f), Size(10f, 16f), CornerRadius(3f), style = stroke)
                    drawArc(color, 230f, 80f, false, Offset(8f, 0.5f), Size(8f, 4f), style = stroke)
                    drawCircle(color, 1.4f, Offset(12f, 9f))
                    drawLine(color, Offset(10f, 13.5f), Offset(14f, 13.5f), 1.6f, StrokeCap.Round)
                    drawLine(color, Offset(12f, 11.5f), Offset(12f, 15.5f), 1.6f, StrokeCap.Round)
                }
                AssistantIcon.LENS -> {
                    drawRoundRect(color, Offset(3.5f, 6.5f), Size(17f, 13f), CornerRadius(3f), style = stroke)
                    drawLine(color, Offset(8.5f, 6.5f), Offset(10f, 4f), 1.8f, StrokeCap.Round)
                    drawLine(color, Offset(10f, 4f), Offset(14f, 4f), 1.8f, StrokeCap.Round)
                    drawLine(color, Offset(14f, 4f), Offset(15.5f, 6.5f), 1.8f, StrokeCap.Round)
                    drawCircle(color, 3.4f, Offset(12f, 13f), style = stroke)
                }
                AssistantIcon.LIVE -> {
                    drawLine(color, Offset(4f, 10f), Offset(4f, 14f), 2.0f, StrokeCap.Round)
                    drawLine(color, Offset(8f, 6.5f), Offset(8f, 17.5f), 2.0f, StrokeCap.Round)
                    drawLine(color, Offset(12f, 4f), Offset(12f, 20f), 2.0f, StrokeCap.Round)
                    drawLine(color, Offset(16f, 7.5f), Offset(16f, 16.5f), 2.0f, StrokeCap.Round)
                    drawLine(color, Offset(20f, 10f), Offset(20f, 14f), 2.0f, StrokeCap.Round)
                }
            }
        }
    }
}
