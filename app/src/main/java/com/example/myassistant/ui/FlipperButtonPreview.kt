package com.example.myassistant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.example.myassistant.ir.IrProtocol
import com.example.myassistant.ir.IrSignal
import com.example.myassistant.ir.previewTransmission

@Composable
internal fun FlipperButtonPreview(
    signals: List<IrSignal>,
    hasEmitter: Boolean,
    carrierRanges: List<IntRange>,
    onTest: (IrSignal) -> Unit,
) {
    var index by remember(signals) { mutableIntStateOf(0) }
    val signal = signals[index]
    val wave = remember(signal, carrierRanges) { previewTransmission(signal, carrierRanges) }
    val ink = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Button ${index + 1} of ${signals.size}", style = MaterialTheme.typography.labelMedium)
        Text(signal.name, style = MaterialTheme.typography.titleLarge)
        if (signals.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { if (index > 0) index-- }, enabled = index > 0) { Text("Previous") }
                OutlinedButton(onClick = { if (index < signals.lastIndex) index++ }, enabled = index < signals.lastIndex) { Text("Next") }
            }
        }
        val duration = wave.totalDurationUs
        Text("${signal.protocol.wireName} · ${wave.frequencyHz} Hz · ${duration / 1000} ms",
            style = MaterialTheme.typography.bodyMedium)
        Canvas(Modifier.fillMaxWidth().height(36.dp)) {
            val scale = size.width / duration.toFloat()
            var x = 0f
            wave.patternUs.forEachIndexed { i, us ->
                val width = us * scale
                if (i % 2 == 0) drawRect(ink, Offset(x, 0f), Size(width.coerceAtLeast(1f), size.height))
                x += width
            }
        }
        if (signal.protocol == IrProtocol.RAW) {
            Text("Android controls the carrier duty cycle. It may differ from the recording.",
                style = MaterialTheme.typography.bodySmall)
        }
        when {
            !hasEmitter -> Text("No IR emitter detected. You can still save this remote.")
            carrierRanges.isEmpty() -> Text("Carrier support is unknown on this device.")
            wave.frequencyHz != signal.frequency -> Text("Requested ${signal.frequency} Hz. This phone will try ${wave.frequencyHz} Hz.")
        }
        OutlinedButton(onClick = { onTest(signal) }, enabled = hasEmitter, modifier = Modifier.fillMaxWidth()) {
            Text("Test ${signal.name}")
        }
    }
}
