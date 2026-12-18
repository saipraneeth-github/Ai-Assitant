package com.example.myassistant.ir

import android.content.Context
import android.hardware.ConsumerIrManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface IrHardware {
    val isSupported: Boolean
    val carrierRanges: List<IntRange>
    suspend fun transmit(signal: IrSignal): Result<IrWaveform>
}

class AndroidIrTransmitter(context: Context) : IrHardware {
    private val manager: ConsumerIrManager? =
        context.applicationContext.getSystemService(ConsumerIrManager::class.java)
    private val mutex = Mutex()

    override val isSupported: Boolean
        get() = runCatching { manager?.hasIrEmitter() == true }.getOrDefault(false)

    override val carrierRanges: List<IntRange>
        get() = runCatching {
            manager?.carrierFrequencies?.map { it.minFrequency..it.maxFrequency } ?: emptyList()
        }.getOrDefault(emptyList())

    override suspend fun transmit(signal: IrSignal): Result<IrWaveform> = withContext(Dispatchers.IO) {
        val mgr = manager
        if (mgr == null || !isSupported) {
            return@withContext Result.failure(IllegalStateException("This device does not have an IR emitter."))
        }
        mutex.withLock {
            runCatching {
                val encoded = IrEncoders.encode(signal)
                val ranges = carrierRanges
                val frequency = fitFrequency(encoded.frequencyHz, ranges)
                val halPattern = prepareForHal(encoded, signal.protocol)
                try {
                    mgr.transmit(frequency, halPattern)
                    encoded.copy(frequencyHz = frequency, patternUs = halPattern)
                } catch (firstErr: IllegalArgumentException) {
                    val fallbackFreq = fitFrequency(38_000, ranges)
                    if (fallbackFreq != frequency) {
                        mgr.transmit(fallbackFreq, halPattern)
                        encoded.copy(frequencyHz = fallbackFreq, patternUs = halPattern)
                    } else {
                        throw firstErr
                    }
                }
            }
        }
    }

    companion object {
        /**
         * Ensures the pattern sent to Android's `ConsumerIrManager` HAL always has an even number
         * of mark/space pairs and repeats single-shot standard frames twice so real receivers lock on.
         */
        internal fun prepareForHal(wave: IrWaveform, protocol: IrProtocol): IntArray {
            val base = wave.patternUs
            require(base.isNotEmpty() && base.all { it > 0 }) { "Invalid IR pulse sequence" }
            val totalUs = base.sumOf { it.toLong() }
            require(totalUs + base.size % 2 < IrEncoders.MAX_TOTAL_US) { "IR signal too long" }
            val evenBase = if (base.size % 2 != 0) {
                val pad = minOf(40_000L, IrEncoders.MAX_TOTAL_US - 1 - totalUs).toInt()
                base + pad
            } else {
                base
            }
            val singleShot = protocol in setOf(
                IrProtocol.NEC, IrProtocol.NECext, IrProtocol.NEC42,
                IrProtocol.Samsung32, IrProtocol.RC5, IrProtocol.RC6,
            )
            if (!singleShot || evenBase.size > 96 || evenBase.sumOf { it.toLong() } > 120_000L) {
                return evenBase
            }
            val withGap = evenBase.copyOf().also {
                if (it[it.lastIndex] < 35_000) it[it.lastIndex] = 40_000
            }
            return IntArray(withGap.size * 2) { i -> withGap[i % withGap.size] }
        }

        internal fun fitFrequency(desiredHz: Int, supportedRanges: List<IntRange>): Int {
            val validRanges = supportedRanges.filterNot { it.isEmpty() }
            if (validRanges.isEmpty()) return desiredHz
            if (validRanges.any { desiredHz in it }) return desiredHz
            var closest = validRanges.first().first
            var minDistance = kotlin.math.abs(desiredHz.toLong() - closest.toLong())
            for (range in validRanges) {
                val clamped = desiredHz.coerceIn(range.first, range.last)
                val dist = kotlin.math.abs(desiredHz.toLong() - clamped.toLong())
                if (dist < minDistance) {
                    minDistance = dist
                    closest = clamped
                }
            }
            return closest
        }
    }
}
