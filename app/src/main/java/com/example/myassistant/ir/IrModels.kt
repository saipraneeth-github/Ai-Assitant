package com.example.myassistant.ir

enum class IrProtocol(val wireName: String, val defaultFrequencyHz: Int) {
    NEC("NEC", 38_000),
    NECext("NECext", 38_000),
    NEC42("NEC42", 38_000),
    Samsung32("Samsung32", 38_000),
    SIRC("SIRC", 40_000),
    SIRC15("SIRC15", 40_000),
    SIRC20("SIRC20", 40_000),
    RC5("RC5", 36_000),
    RC6("RC6", 36_000),
    RAW("RAW", 38_000);

    companion object {
        fun fromWireName(raw: String): IrProtocol? = entries.firstOrNull {
            it.wireName.equals(raw.trim(), ignoreCase = true)
        }
    }
}

data class IrSignal(
    val name: String,
    val protocol: IrProtocol,
    val address: Long = 0L,
    val command: Long = 0L,
    val frequency: Int = protocol.defaultFrequencyHz,
    val dutyCycle: Float = 0.33f,
    val rawData: IntArray = intArrayOf(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IrSignal) return false
        return name == other.name &&
            protocol == other.protocol &&
            address == other.address &&
            command == other.command &&
            frequency == other.frequency &&
            dutyCycle == other.dutyCycle &&
            rawData.contentEquals(other.rawData)
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + protocol.hashCode()
        result = 31 * result + address.hashCode()
        result = 31 * result + command.hashCode()
        result = 31 * result + frequency
        result = 31 * result + dutyCycle.hashCode()
        result = 31 * result + rawData.contentHashCode()
        return result
    }
}

data class IrWaveform(
    val frequencyHz: Int,
    val patternUs: IntArray,
) {
    val totalDurationUs: Long
        get() = patternUs.fold(0L) { acc, v -> acc + v }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IrWaveform) return false
        return frequencyHz == other.frequencyHz && patternUs.contentEquals(other.patternUs)
    }

    override fun hashCode(): Int = 31 * frequencyHz + patternUs.contentHashCode()
}

data class IrRemoteProfile(
    val id: String,
    val name: String,
    val category: String,
    val brand: String,
    val signals: List<IrSignal>,
)

data class IrSweepCandidate(
    val brand: String,
    val category: String,
    val profileId: String,
    val signal: IrSignal,
)
