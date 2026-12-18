package com.example.myassistant.ir

/**
 * Pure-Kotlin infrared protocol encoders producing microsecond mark/space sequences compatible
 * with Android's `ConsumerIrManager.transmit(carrierFrequency, pattern)`.
 */
object IrEncoders {

    internal const val MAX_RAW_PULSES = 1024
    internal const val MAX_TOTAL_US = 2_000_000L

    fun encode(signal: IrSignal): IrWaveform = when (signal.protocol) {
        IrProtocol.NEC -> encodeNec(signal.address, signal.command, extended = false, nec42 = false, freq = signal.frequency)
        IrProtocol.NECext -> encodeNec(signal.address, signal.command, extended = true, nec42 = false, freq = signal.frequency)
        IrProtocol.NEC42 -> encodeNec(signal.address, signal.command, extended = true, nec42 = true, freq = signal.frequency)
        IrProtocol.Samsung32 -> encodeSamsung32(signal.address, signal.command, freq = signal.frequency)
        IrProtocol.SIRC -> encodeSirc(signal.address, signal.command, bits = 12, freq = signal.frequency)
        IrProtocol.SIRC15 -> encodeSirc(signal.address, signal.command, bits = 15, freq = signal.frequency)
        IrProtocol.SIRC20 -> encodeSirc(signal.address, signal.command, bits = 20, freq = signal.frequency)
        IrProtocol.RC5 -> encodeRc5(signal.address, signal.command, freq = signal.frequency)
        IrProtocol.RC6 -> encodeRc6(signal.address, signal.command, freq = signal.frequency)
        IrProtocol.RAW -> encodeRaw(signal)
    }

    private fun encodeNec(address: Long, command: Long, extended: Boolean, nec42: Boolean, freq: Int): IrWaveform {
        val out = ArrayList<Int>(72)
        out += 9_000
        out += 4_500
        if (nec42) {
            // 13-bit address, 13-bit inverted address? Flipper NEC42 packs 42 bits: 13 addr + ~13 addr + 8 cmd + ~8 cmd
            val a = address and 0x1FFF
            val c = command and 0xFF
            appendLsbBits(out, a, 13, 560, 560, 1_690)
            appendLsbBits(out, a.inv(), 13, 560, 560, 1_690)
            appendLsbBits(out, c, 8, 560, 560, 1_690)
            appendLsbBits(out, c.inv(), 8, 560, 560, 1_690)
        } else if (extended) {
            appendLsbBits(out, address and 0xFFFF, 16, 560, 560, 1_690)
            val cmd16 = if (command > 0xFF) command and 0xFFFF else ((command and 0xFF) or (((command.inv()) and 0xFF) shl 8))
            appendLsbBits(out, cmd16, 16, 560, 560, 1_690)
        } else {
            val a = address and 0xFF
            val c = command and 0xFF
            appendLsbBits(out, a, 8, 560, 560, 1_690)
            appendLsbBits(out, a.inv(), 8, 560, 560, 1_690)
            appendLsbBits(out, c, 8, 560, 560, 1_690)
            appendLsbBits(out, c.inv(), 8, 560, 560, 1_690)
        }
        out += 560
        return IrWaveform(freq.takeIf { it > 0 } ?: 38_000, out.toIntArray())
    }

    private fun encodeSamsung32(address: Long, command: Long, freq: Int): IrWaveform {
        val out = ArrayList<Int>(72)
        out += 4_500
        out += 4_500
        val a = address and 0xFF
        val c = command and 0xFF
        appendLsbBits(out, a, 8, 560, 560, 1_690)
        appendLsbBits(out, a, 8, 560, 560, 1_690)
        appendLsbBits(out, c, 8, 560, 560, 1_690)
        appendLsbBits(out, c.inv(), 8, 560, 560, 1_690)
        out += 560
        return IrWaveform(freq.takeIf { it > 0 } ?: 38_000, out.toIntArray())
    }

    private fun encodeSirc(address: Long, command: Long, bits: Int, freq: Int): IrWaveform {
        val frame = ArrayList<Int>(bits * 2 + 4)
        frame += 2_400
        frame += 600
        // SIRC sends 7-bit command LSB-first followed by 5/8/13-bit address LSB-first.
        val payload = (command and 0x7F) or ((address and ((1L shl (bits - 7)) - 1L)) shl 7)
        for (i in 0 until bits) {
            val bitOne = ((payload ushr i) and 1L) == 1L
            frame += if (bitOne) 1_200 else 600
            frame += 600
        }
        // Sony devices typically require 2-3 consecutive frames spaced to ~45ms total period.
        val frameDuration = frame.sum()
        val gap = (45_000 - frameDuration).coerceAtLeast(10_000)
        val repeated = ArrayList<Int>(frame.size * 3)
        repeat(3) { idx ->
            repeated.addAll(frame.subList(0, frame.size - 1))
            repeated += if (idx < 2) gap else 600
        }
        return IrWaveform(freq.takeIf { it > 0 } ?: 40_000, repeated.toIntArray())
    }

    private fun encodeRc5(address: Long, command: Long, freq: Int): IrWaveform {
        val unit = 889
        // Standard 14-bit RC5: S1(1), S2(1, or inverted cmd bit 6), Toggle(0), 5-bit addr, 6-bit cmd.
        val s2 = if ((command and 0x40L) != 0L) 0L else 1L
        val bits = (1L shl 13) or (s2 shl 12) or (0L shl 11) or ((address and 0x1FL) shl 6) or (command and 0x3FL)
        val halfBits = ArrayList<Boolean>(28)
        for (i in 13 downTo 0) {
            val one = ((bits ushr i) and 1L) == 1L
            // RC5: bit 1 = space then mark; bit 0 = mark then space.
            halfBits += !one
            halfBits += one
        }
        return IrWaveform(freq.takeIf { it > 0 } ?: 36_000, coalesceManchester(halfBits, unit))
    }

    private fun encodeRc6(address: Long, command: Long, freq: Int): IrWaveform {
        val unit = 444
        val segments = ArrayList<Pair<Boolean, Int>>(48)
        // Leader: 6T mark, 2T space
        segments += true to (unit * 6)
        segments += false to (unit * 2)
        // Start bit (1), 3-bit mode (000)
        fun addManchesterBit(one: Boolean, halfUs: Int = unit) {
            // RC6: bit 1 = mark then space; bit 0 = space then mark.
            segments += one to halfUs
            segments += !one to halfUs
        }
        addManchesterBit(true)
        repeat(3) { addManchesterBit(false) }
        // Trailer bit (toggle = 0) has double duration (2T per half-bit)
        addManchesterBit(false, unit * 2)
        // 8-bit address + 8-bit command MSB-first
        val payload = ((address and 0xFFL) shl 8) or (command and 0xFFL)
        for (i in 15 downTo 0) {
            addManchesterBit(((payload ushr i) and 1L) == 1L)
        }
        return IrWaveform(freq.takeIf { it > 0 } ?: 36_000, coalesceSegments(segments))
    }

    private fun encodeRaw(signal: IrSignal): IrWaveform {
        require(signal.rawData.isNotEmpty()) { "RAW IR signal has no timing data" }
        require(signal.rawData.size <= MAX_RAW_PULSES) { "RAW IR signal exceeds $MAX_RAW_PULSES pulses" }
        var total = 0L
        val sanitized = IntArray(signal.rawData.size) { i ->
            val v = signal.rawData[i]
            require(v > 0) { "IR pulse durations must be positive (got $v)" }
            total += v
            v
        }
        require(total + sanitized.size % 2 < MAX_TOTAL_US) { "IR waveform must be shorter than 2 seconds" }
        require(signal.frequency in 15_000..60_000) { "Unsupported IR carrier frequency" }
        return IrWaveform(signal.frequency, sanitized)
    }

    private fun appendLsbBits(
        out: MutableList<Int>,
        value: Long,
        bitCount: Int,
        markUs: Int,
        zeroSpaceUs: Int,
        oneSpaceUs: Int,
    ) {
        for (i in 0 until bitCount) {
            out += markUs
            out += if (((value ushr i) and 1L) == 1L) oneSpaceUs else zeroSpaceUs
        }
    }

    private fun coalesceManchester(halfBits: List<Boolean>, unitUs: Int): IntArray =
        coalesceSegments(halfBits.map { it to unitUs })

    private fun coalesceSegments(segments: List<Pair<Boolean, Int>>): IntArray {
        val trimmed = segments.dropWhile { !it.first }
        if (trimmed.isEmpty()) return intArrayOf(889)
        val result = ArrayList<Int>(trimmed.size)
        var currentState = trimmed.first().first
        var currentUs = 0
        for ((state, us) in trimmed) {
            if (state == currentState) {
                currentUs += us
            } else {
                result += currentUs
                currentState = state
                currentUs = us
            }
        }
        // ConsumerIrManager patterns must end cleanly; trailing space is harmless or omit trailing space.
        if (currentState) result += currentUs else result += currentUs
        return result.toIntArray()
    }
}
