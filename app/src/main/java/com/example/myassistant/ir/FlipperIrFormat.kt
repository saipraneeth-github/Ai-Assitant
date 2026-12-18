package com.example.myassistant.ir

/**
 * Parses and serializes Flipper Zero `Filetype: IR signals file` (`.ir`) documents.
 * Supports both `type: parsed` (NEC, NECext, NEC42, Samsung32, SIRC, SIRC15, SIRC20, RC5, RC6)
 * and `type: raw` (microsecond pulse streams).
 */
object FlipperIrFormat {

    fun parse(content: String): List<IrSignal> {
        val signals = mutableListOf<IrSignal>()
        var current = mutableMapOf<String, String>()

        fun flushBlock() {
            if (current.isEmpty()) return
            parseBlock(current)?.let { signals += it }
            current = mutableMapOf()
        }

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) {
                flushBlock()
                continue
            }
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            if (key == "filetype" || key == "version") continue
            if (key == "name" && current.containsKey("name")) {
                flushBlock()
            }
            current[key] = value
        }
        flushBlock()
        return signals
    }

    fun serialize(name: String, signals: List<IrSignal>): String = buildString {
        appendLine("Filetype: IR signals file")
        appendLine("Version: 1")
        appendLine("# Remote: ${name.replace(Regex("[\r\n]+"), " ").trim()}")
        for (signal in signals) {
            appendLine("#")
            appendLine("name: ${signal.name.replace(Regex("[\r\n:]+"), " ").trim().ifEmpty { "Button" }}")
            if (signal.protocol == IrProtocol.RAW) {
                appendLine("type: raw")
                appendLine("frequency: ${signal.frequency}")
                appendLine("duty_cycle: ${"%.6f".format(java.util.Locale.US, signal.dutyCycle)}")
                appendLine("data: ${signal.rawData.joinToString(" ")}")
            } else {
                appendLine("type: parsed")
                appendLine("protocol: ${signal.protocol.wireName}")
                appendLine("address: ${formatFlipperHex(signal.address)}")
                appendLine("command: ${formatFlipperHex(signal.command)}")
            }
        }
    }

    private fun parseBlock(fields: Map<String, String>): IrSignal? {
        val name = fields["name"]?.takeIf { it.isNotBlank() } ?: return null
        val type = fields["type"]?.lowercase() ?: return null
        return when (type) {
            "parsed" -> {
                val proto = IrProtocol.fromWireName(fields["protocol"].orEmpty()) ?: return null
                if (proto == IrProtocol.RAW) return null
                val addr = parseFlipperHex(fields["address"].orEmpty()) ?: return null
                val cmd = parseFlipperHex(fields["command"].orEmpty()) ?: return null
                IrSignal(name = name, protocol = proto, address = addr, command = cmd)
            }
            "raw" -> {
                val freq = (fields["frequency"] ?: "38000").toIntOrNull()?.takeIf { it in 15_000..60_000 } ?: return null
                val duty = (fields["duty_cycle"] ?: "0.33").toFloatOrNull()?.takeIf { it > 0f && it < 1f } ?: return null
                val rawTokens = fields["data"]?.trim()?.split(Regex("\\s+"), limit = IrEncoders.MAX_RAW_PULSES + 1) ?: return null
                if (rawTokens.size > IrEncoders.MAX_RAW_PULSES) return null
                val timings = IntArray(rawTokens.size) { i ->
                    rawTokens[i].toIntOrNull()?.takeIf { v -> v > 0 } ?: return null
                }
                if (timings.sumOf { it.toLong() } + timings.size % 2 >= IrEncoders.MAX_TOTAL_US) return null
                IrSignal(
                    name = name,
                    protocol = IrProtocol.RAW,
                    frequency = freq,
                    dutyCycle = duty,
                    rawData = timings,
                )
            }
            else -> null
        }
    }

    /** Parses Flipper space-separated little-endian bytes (`"07 00 00 00"` -> `0x07`) or plain hex (`0x07`). */
    internal fun parseFlipperHex(raw: String): Long? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        if (clean.startsWith("0x", ignoreCase = true)) return clean.substring(2).toLongOrNull(16)?.takeIf { it in 0L..0xffffffffL }
        val bytes = clean.split(Regex("\\s+"))
        if (bytes.size == 1) return bytes[0].toLongOrNull(16)?.takeIf { it in 0L..0xffffffffL }
        if (bytes.size > 4) return null
        var result = 0L
        for (i in bytes.indices) {
            val b = bytes[i].toLongOrNull(16)?.takeIf { it in 0..255L } ?: return null
            result = result or (b shl (i * 8))
        }
        return result
    }

    internal fun formatFlipperHex(value: Long): String = buildString {
        for (i in 0 until 4) {
            if (i > 0) append(' ')
            val b = ((value ushr (i * 8)) and 0xFFL).toInt()
            append(b.toString(16).uppercase().padStart(2, '0'))
        }
    }
}
