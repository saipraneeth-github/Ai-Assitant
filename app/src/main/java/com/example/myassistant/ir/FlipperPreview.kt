package com.example.myassistant.ir

internal data class FlipperPreview(val signals: List<IrSignal>, val skipped: Int)

internal fun inspectFlipperCapture(source: String): FlipperPreview {
    val signals = FlipperIrFormat.parse(source)
    val buttons = source.lineSequence().count { it.substringBefore(':').trim().equals("name", ignoreCase = true) }
    return FlipperPreview(signals, (buttons - signals.size).coerceAtLeast(0))
}

internal fun previewTransmission(signal: IrSignal, ranges: List<IntRange>): IrWaveform {
    val wave = IrEncoders.encode(signal)
    return IrWaveform(
        AndroidIrTransmitter.fitFrequency(wave.frequencyHz, ranges),
        AndroidIrTransmitter.prepareForHal(wave, signal.protocol),
    )
}
