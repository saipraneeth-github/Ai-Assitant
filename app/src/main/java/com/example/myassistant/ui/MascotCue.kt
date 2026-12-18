package com.example.myassistant.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.myassistant.core.AssistantState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Decorative hints only. Never execute a command or indicate successful execution.
internal enum class MascotCue { NONE, MAIL, SEARCH, MUSIC, CLOCK, RETRY, CONFUSED, CELEBRATE, NAVIGATE, DOCUMENT, BATTERY }

private val cueWord = Regex("""\b(e-?mails?|mail|gmail|inbox|thanks|thank you|celebrate|hooray|navigate|directions|route|map|documents?|pdf|private lens|search|find|look up|music|songs?|playlist|timers?|alarms?|remind(?:er[s]?)?)\b""", RegexOption.IGNORE_CASE)

internal fun mascotCue(state: AssistantState, request: String, error: Boolean = false): MascotCue {
    if (state == AssistantState.LISTENING) return MascotCue.NONE
    if (error) return MascotCue.RETRY
    if (state == AssistantState.IDLE) return MascotCue.NONE
    return when (cueWord.find(request.take(160))?.value?.lowercase()) {
        null -> MascotCue.NONE
        "thanks", "thank you", "celebrate", "hooray" -> MascotCue.CELEBRATE
        "navigate", "directions", "route", "map" -> MascotCue.NAVIGATE
        "document", "documents", "pdf", "private lens" -> MascotCue.DOCUMENT
        "music", "song", "songs", "playlist" -> MascotCue.MUSIC
        "search", "find", "look up" -> MascotCue.SEARCH
        "timer", "timers", "alarm", "alarms", "remind", "reminder", "reminders" -> MascotCue.CLOCK
        else -> MascotCue.MAIL
    }
}

internal fun DrawScope.drawCue(cue: MascotCue, center: Offset, unit: Float, phase: Float, ink: Color, gold: Color) {
    fun at(x: Float, y: Float) = center + Offset(x * unit, y * unit)
    fun line(start: Offset, end: Offset) = drawLine(gold, start, end, 1.7f * unit, StrokeCap.Round)
    val wave = sin(phase * 2f)
    drawCircle(ink, 11f * unit, center)
    when (cue) {
        MascotCue.MAIL -> {
            drawRoundRect(gold, at(-6.5f, -4f), Size(13f * unit, 9f * unit), CornerRadius(unit))
            val fold = at(0f, wave * 1.7f)
            drawLine(ink, at(-6.5f, -4f), fold, 1.3f * unit)
            drawLine(ink, at(6.5f, -4f), fold, 1.3f * unit)
        }
        MascotCue.SEARCH -> {
            val lens = at(-1.5f + 1.4f * wave, -1.5f)
            drawCircle(gold, 4f * unit, lens, style = Stroke(1.7f * unit))
            line(lens + Offset(3f, 3f) * unit, lens + Offset(6f, 6f) * unit)
        }
        MascotCue.MUSIC -> {
            for (i in -2..2) {
                val height = 4f + 2.5f * sin(phase * 3f + i)
                line(at(i * 2.7f, -height), at(i * 2.7f, height))
            }
        }
        MascotCue.CLOCK -> {
            drawCircle(gold, 6.7f * unit, center, style = Stroke(1.5f * unit))
            line(center, at(-3f, 0f))
            line(center, at(4.7f * sin(phase), -4.7f * cos(phase)))
        }
        MascotCue.RETRY -> {
            line(at(0f, -5f + wave), at(0f, 1f + wave))
            drawCircle(gold, 1.25f * unit, at(0f, 5f))
        }
        MascotCue.CELEBRATE -> {
            for (i in 0..5) {
                val angle = phase * 0.5f + i * PI.toFloat() / 3f
                val x = cos(angle)
                val y = sin(angle)
                line(at(x * 3f, y * 3f), at(x * (7f + wave), y * (7f + wave)))
            }
        }
        MascotCue.CONFUSED -> {
            drawArc(gold, 185f, 240f, false, at(-3f + wave, -6f), Size(6f * unit, 6f * unit), style = Stroke(1.7f * unit))
            line(at(1.4f + wave, -0.3f), at(0f, 2f))
            drawCircle(gold, 1.2f * unit, at(0f, 5f))
        }
        MascotCue.NAVIGATE -> {
            val tip = at(5f + wave, -5f - wave)
            line(at(-5f, 5f), tip)
            line(at(-2f, -5f), tip)
            line(at(5f, 2f), tip)
        }
        MascotCue.DOCUMENT -> {
            drawRoundRect(gold, at(-5f, -7f), Size(10f * unit, 14f * unit), CornerRadius(unit))
            for (i in -1..1) drawLine(ink, at(-3f, 3f * i), at(2f + wave, 3f * i), unit)
        }
        MascotCue.BATTERY -> {
            drawRoundRect(gold, at(-7f, -4f), Size(12f * unit, 8f * unit), CornerRadius(unit), style = Stroke(unit))
            line(at(7f, -1f), at(7f, 1f))
            drawRect(Color(0xFFFF865C), at(-5f, -2.5f), Size((2f + wave) * unit, 5f * unit))
        }
        MascotCue.NONE -> Unit
    }
}
