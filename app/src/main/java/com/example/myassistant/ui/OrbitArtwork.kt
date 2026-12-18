package com.example.myassistant.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** All geometry uses a 100-unit square with light falling from the upper left.
 * Each canvas owns its brushes and reusable contour. Nothing is bitmap-backed.
 */
internal class OrbitArtwork(private val accent: Color) {
    private val ink = Color(0xFF131E4D)
    private val blue = Color(0xFF5069EB)
    private val white = Color.White
    private val shell = Brush.linearGradient(
        0f to white, .36f to Color(0xFFF3FCFF), .65f to Color(0xFFC6DAFF),
        .88f to Color(0xFF839BE0), 1f to Color(0xFFADB7FF), start = Offset(33f, 18f), end = Offset(57f, 67f),
    )
    private val visor = Brush.radialGradient(
        listOf(Color(0xFF344B90), Color(0xFF182655), Color(0xFF080F27)), Offset(34f, 23f), 39f,
    )
    private val rim = Brush.linearGradient(
        listOf(Color(0xFF8193DB), ink, Color(0xFF567BF6), Color(0xFF95F7FF)), Offset(37f, 26f), Offset(60f, 62f),
    )
    private val suit = Brush.linearGradient(
        listOf(Color(0xFF778DDA), white, Color(0xFFCEDEFF), Color(0xFF627DCC)), Offset(55f, 60f), Offset(61f, 84f),
    )
    private val plating = Brush.linearGradient(
        listOf(Color(0xFF92CFFF), Color(0xFF5166ED), Color(0xFF253883), ink), Offset(0f, 34f), Offset(0f, 54f),
    )
    private val air = Brush.radialGradient(
        listOf(accent.copy(alpha = .32f), Color(0xFF6F90FF).copy(alpha = .14f), Color(0x006F90FF)),
        center = Offset(50f, 49f), radius = 49f,
    )
    private val glint = Brush.verticalGradient(listOf(Color(0x55FFFFFF), Color(0x00FFFFFF)), 26f, 39f)
    private val eyeGlow = Brush.radialGradient(
        listOf(Color(0x7565F6FF), Color(0x0065F6FF)), center = Offset.Zero, radius = 10f,
    )
    private val fine = Stroke(.55f)
    private val edge = Stroke(.85f)
    private val mouthStroke = Stroke(1.65f, cap = StrokeCap.Round)
    private val smileEye = Stroke(2.8f, cap = StrokeCap.Round)
    private val line = Path()
    private val body = Path().apply {
        moveTo(34f, 65f)
        cubicTo(34f, 57f, 66f, 57f, 66f, 65f)
        cubicTo(65f, 77f, 59f, 84f, 50f, 84f)
        cubicTo(41f, 84f, 35f, 77f, 34f, 65f)
        close()
    }
    private val reflection = Path().apply {
        moveTo(27f, 40f)
        cubicTo(27f, 26f, 42f, 25f, 59f, 27.5f)
        cubicTo(44f, 29f, 44f, 36f, 27f, 40f)
        close()
    }
    private val star = Path().apply {
        moveTo(0f, -1f)
        quadraticTo(.12f, -.12f, .85f, 0f)
        quadraticTo(.12f, .12f, 0f, 1f)
        quadraticTo(-.12f, .12f, -.85f, 0f)
        quadraticTo(-.12f, -.12f, 0f, -1f)
        close()
    }

    private fun DrawScope.spark(x: Float, y: Float, radius: Float, color: Color) {
        withTransform({ translate(x, y); scale(radius, radius, Offset.Zero) }) { drawPath(star, color) }
    }

    fun DrawScope.drawFigure(
        t: Float, listen: Float, think: Float, speak: Float, level: Float, concern: Float,
        joy: Float, light: Color, cue: MascotCue, compact: Boolean,
    ) {
        val hover = sin(4f * t)
        val beat = sin(16f * t)
        val lift = hover * 1.75f - level * 2.2f - joy * (2f + beat * 1.25f) + concern * 1.2f
        val tilt = 2f * sin(3f * t) - listen * 6f + think * 5f + concern * 9f + joy * beat * 4f
        if (!compact) {
            drawCircle(air, 49f, Offset(50f, 49f))
            val spread = 16f + lift
            drawOval(ink.copy(alpha = .095f), Offset(50f - spread, 91f), Size(spread * 2f, 4.2f))
            drawOval(accent.copy(alpha = .15f), Offset(40f, 91.5f), Size(20f, 2f))
            orbit(t, think, listen, level, speak, joy, light)
            translate(0f, hover * 1.1f) {
                drawPath(body, suit)
                drawPath(body, blue.copy(alpha = .55f), style = fine)
                drawCircle(ink, 5.1f, Offset(50f, 73.5f))
                drawCircle(light.copy(alpha = .25f), 4.2f, Offset(50f, 73.5f))
                spark(50f, 73.5f, 3.3f + .4f * hover + .55f * level, light)
                for (side in -1..1 step 2) {
                    // Anchor both hands to the torso. Voice energy belongs to the face and waveform.
                    val x = 50f + side * 21f
                    val y = 71f
                    rotate(-side * 22f, Offset(x, y)) {
                        drawOval(suit, Offset(x - 4.6f, y - 8.4f), Size(9.2f, 16.8f))
                        drawOval(blue.copy(alpha = .45f), Offset(x - 4.6f, y - 8.4f), Size(9.2f, 16.8f), style = fine)
                        drawOval(white.copy(alpha = .8f), Offset(x - 3f, y - 5.8f), Size(2f, 5f))
                    }
                }
            }
        }
        val zoom = 1f + listen * .045f + level * .022f
        withTransform({
            translate(0f, lift - listen * 1.4f)
            rotate(tilt, Offset(50f, 42f))
            scale(zoom, zoom, Offset(50f, 42f))
        }) {
            helmet(t, light, level, compact)
            val glance = think * sin(3f * t) * 4f + (1f - listen) * sin(t * 2f) * 1.2f
            translate(glance, -think * 2.6f + concern * .8f) {
                face(t, light, listen, speak, joy, concern, level)
            }
        }
        if (cue != MascotCue.NONE) {
            val center = if (compact) Offset(79f, 14f) else Offset(81f, 17f + sin(6f * t) * 1.7f)
            val unit = if (compact) 1.04f else .91f
            drawCircle(light, 11.9f * unit, center)
            drawCue(cue, center, unit, t * 6f, ink, light)
        }
    }

    private fun DrawScope.helmet(t: Float, light: Color, level: Float, compact: Boolean) {
        if (!compact) {
            val tip = Offset(50f + 2f * sin(4f * t - .65f), 10.8f)
            drawLine(blue, Offset(50f, 21f), tip, 1.7f)
            drawCircle(blue.copy(alpha = .16f), 5.6f, tip)
            drawCircle(blue, 3.5f, tip)
            drawCircle(light, 2.45f, tip)
            drawCircle(white, .95f, tip + Offset(-.75f, -.8f))
        }
        for (side in -1..1 step 2) {
            val x = 50f + side * (31.3f + level)
            drawRoundRect(plating, Offset(x - 5.4f, 33f), Size(10.8f, 20f), CornerRadius(5f))
            drawLine(light, Offset(x + side * 3.1f, 40f), Offset(x + side * 3.1f, 46f), 1.65f, StrokeCap.Round)
        }
        drawRoundRect(shell, Offset(18f, 17f), Size(64f, 48f), CornerRadius(22f, 21f))
        drawRoundRect(blue.copy(alpha = .46f), Offset(18f, 17f), Size(64f, 48f), CornerRadius(22f, 21f), style = fine)
        drawArc(white, 204f, 60f, false, Offset(20f, 18.7f), Size(44f, 41f), style = edge)
        drawRoundRect(rim, Offset(22f, 23.4f), Size(56f, 37.8f), CornerRadius(17f))
        drawRoundRect(visor, Offset(23.25f, 24.8f), Size(53.5f, 35f), CornerRadius(16f))
        drawPath(reflection, glint)
        drawOval(Color(0x339ADFFF), Offset(39f, 57.4f), Size(22f, 1.1f))
    }

    private fun DrawScope.face(
        t: Float, light: Color, listen: Float, speak: Float, joy: Float, concern: Float, level: Float,
    ) {
        // Short, asymmetric blink windows within the twelve-second loop.
        val blink = maxOf(blinkAt(t, .71f), blinkAt(t, 2.42f), blinkAt(t, 2.6f), blinkAt(t, 4.85f))
        val open = (1f - blink) * (1f - joy)
        for (side in -1..1 step 2) {
            val x = 50f + side * 10.6f
            val y = 40f - listen * .7f + side * concern * 1.5f
            translate(x, y) {
                drawCircle(eyeGlow, 10f, Offset.Zero, alpha = .4f + open * .6f)
                val height = 1.7f + open * (9f + 1.4f * listen + level - concern * 2f)
                if (joy < .99f) {
                    drawRoundRect(light, Offset(-3.25f, -height / 2f), Size(6.5f, height), CornerRadius(3.25f), alpha = 1f - joy)
                    drawCircle(white, 1.2f * open, Offset(-1f, -height * .24f), alpha = open)
                }
                if (joy > .01f) {
                    line.reset()
                    line.moveTo(-3.7f, 1.4f)
                    line.quadraticTo(0f, -5f, 3.7f, 1.4f)
                    drawPath(line, light, alpha = joy, style = smileEye)
                }
            }
            drawOval(Color(0xFFFF98B5), Offset(x + side * 4.6f - 3.2f, 46.7f), Size(6.4f, 1.85f), alpha = .56f + .4f * joy)
        }
        val syllable = (.55f + .27f * sin(t * 41f) + .18f * cos(t * 29f)) * speak
        val width = 4.3f + joy * 1.1f - listen * 1.9f - syllable
        val curve = 4.4f + 1.1f * joy - concern * 7f - listen * 2.5f
        line.reset()
        line.moveTo(50f - width, 48f)
        line.quadraticTo(50f, 48f + curve, 50f + width, 48f)
        line.quadraticTo(50f, 48f + curve - syllable * 9f - listen * 3.2f, 50f - width, 48f)
        drawPath(line, light)
        drawPath(line, light, style = mouthStroke)
    }

    private fun DrawScope.orbit(t: Float, think: Float, listen: Float, level: Float, speak: Float, joy: Float, light: Color) {
        val focus = maxOf(think, listen, speak)
        rotate(-17f + 6f * sin(t * 2f), Offset(50f, 49f)) {
            val radius = 44f + 2f * level
            drawOval(accent.copy(alpha = .18f + .18f * focus), Offset(50f - radius, 29f), Size(2f * radius, 40f), style = fine)
            for (i in 0..2) {
                val a = 3f * t + i * 2.094395f
                val at = Offset(50f + radius * cos(a), 49f + 20f * sin(a))
                drawCircle(blue.copy(alpha = .15f), 3.4f, at)
                drawCircle(blue, 1.65f, at)
                drawCircle(light, 1.02f, at)
            }
        }
        spark(18f, 20f + sin(3f * t) * 2f, 3.1f + sin(6f * t) + joy * 1.4f, accent)
        spark(11f, 28f, 1.65f + .65f * cos(6f * t), blue)
        spark(84f, 73f + sin(t * 4f), 2.3f + .85f * cos(5f * t) + 1.45f * joy, accent)
        if (think > 0f) for (i in -1..1) {
            drawCircle(accent, 1.8f, Offset(30f + i * 5.5f, 10f + 1.65f * sin(t * 12f + i)), alpha = think)
        }
        if (listen + speak > 0f) for (side in -1..1 step 2) for (i in 0..2) {
            val x = 50f + side * (41f + i * 3.5f)
            val height = 1f + (.28f * listen + .72f * level + .82f * speak) *
                (3.5f + 3.2f * sin(28f * t - i * 1.4f))
            drawLine(accent, Offset(x, 47f - height), Offset(x, 47f + height),
                1.65f, StrokeCap.Round, alpha = (listen + speak).coerceAtMost(1f))
        }
    }

    private fun blinkAt(t: Float, instant: Float) = (1f - abs(t - instant) / .054f).coerceIn(0f, 1f)
}
