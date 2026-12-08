package com.example.myassistant.ui

import com.example.myassistant.ir.IrDatabase
import com.example.myassistant.ir.IrHardware
import com.example.myassistant.ir.IrRemoteProfile
import com.example.myassistant.ir.IrRemoteStore
import com.example.myassistant.ir.IrMacroStore
import com.example.myassistant.ir.IrMacroStep
import com.example.myassistant.ir.IrMacro
import com.example.myassistant.ir.IrSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Owns Flipper-style IR blaster, universal sweep, and saved-remote UI state on behalf of
 * [AssistantViewModel]. Collects [openEvents] within [scope] so no singleton callback leaks.
 */
internal class IrRemoteController(
    private val irHardware: IrHardware,
    private val irRemoteStore: IrRemoteStore,
    private val irMacroStore: IrMacroStore,
    private val scope: CoroutineScope,
    openEvents: SharedFlow<String>,
) {
    val irSupported: Boolean get() = irHardware.isSupported
    val irCarrierRanges: List<IntRange> get() = irHardware.carrierRanges

    private val _irSavedRemotes = MutableStateFlow<List<IrRemoteProfile>>(emptyList())
    val irSavedRemotes: StateFlow<List<IrRemoteProfile>> = _irSavedRemotes

    private val _irMacros = MutableStateFlow<List<IrMacro>>(emptyList())
    val irMacros: StateFlow<List<IrMacro>> = _irMacros

    private val _irStatusMessage = MutableStateFlow<String?>(null)
    val irStatusMessage: StateFlow<String?> = _irStatusMessage

    private val _irSweepState = MutableStateFlow(IrSweepUiState())
    val irSweepState: StateFlow<IrSweepUiState> = _irSweepState

    private val _openIrRemoteEvent = MutableStateFlow<String?>(null)
    val openIrRemoteEvent: StateFlow<String?> = _openIrRemoteEvent

    private var irSweepJob: Job? = null

    init {
        scope.launch {
            openEvents.collect { event ->
                _openIrRemoteEvent.value = event
            }
        }
    }

    fun consumeOpenIrRemoteEvent() {
        _openIrRemoteEvent.value = null
    }

    fun clearIrStatus() {
        _irStatusMessage.value = null
    }

    fun notifyIrStatus(message: String) {
        _irStatusMessage.value = message
    }

    fun refreshIrRemotes() {
        scope.launch {
            _irSavedRemotes.value = irRemoteStore.list()
            _irMacros.value = irMacroStore.list()
        }
    }

    fun saveIrMacro(name: String, steps: List<IrMacroStep>) {
        if (name.isBlank() || steps.isEmpty()) return
        scope.launch {
            val saved = irMacroStore.save(IrMacro(id = "", name = name.trim(), steps = steps))
            _irMacros.value = irMacroStore.list()
            _irStatusMessage.value = "Saved IR macro \"${saved.name}\" (${saved.steps.size} steps)."
        }
    }

    fun deleteIrMacro(id: String) {
        scope.launch {
            irMacroStore.delete(id)
            _irMacros.value = irMacroStore.list()
        }
    }

    fun runIrMacro(macro: IrMacro) {
        if (!irHardware.isSupported) {
            _irStatusMessage.value = "No IR blaster hardware detected on this device."
            return
        }
        scope.launch {
            val allProfiles = irRemoteStore.list() + IrDatabase.builtInProfiles
            var sent = 0
            for ((idx, step) in macro.steps.withIndex()) {
                val profile = allProfiles.firstOrNull {
                    it.name.equals(step.profileQuery, ignoreCase = true) ||
                        it.category.equals(step.profileQuery, ignoreCase = true) ||
                        it.brand.equals(step.profileQuery, ignoreCase = true)
                }
                val normTarget = step.buttonName.lowercase().replace(Regex("[^a-z0-9]"), "")
                val signal = profile?.signals?.firstOrNull {
                    it.name.equals(step.buttonName, ignoreCase = true)
                } ?: profile?.signals?.firstOrNull {
                    it.name.lowercase().replace(Regex("[^a-z0-9]"), "") == normTarget
                } ?: profile?.signals?.firstOrNull {
                    normTarget.isNotEmpty() && it.name.lowercase().replace(Regex("[^a-z0-9]"), "").contains(normTarget)
                }
                if (signal != null && irHardware.transmit(signal).isSuccess) {
                    sent++
                }
                if (idx < macro.steps.lastIndex) delay(step.delayAfterMs.coerceIn(150L, 2_000L))
            }
            _irStatusMessage.value = "Macro \"${macro.name}\": sent $sent/${macro.steps.size} IR signals."
        }
    }

    fun transmitIrSignal(remoteName: String, signal: IrSignal) {
        scope.launch {
            irHardware.transmit(signal).fold(
                onSuccess = { wave ->
                    _irStatusMessage.value =
                        "TX $remoteName · ${signal.name} (${signal.protocol.wireName} @ ${wave.frequencyHz / 1000}kHz)"
                },
                onFailure = { err ->
                    _irStatusMessage.value = err.message ?: "IR transmit failed."
                },
            )
        }
    }

    fun startIrSweep(category: String, delayMs: Long) {
        val candidates = IrDatabase.sweepCandidates(category)
        if (candidates.isEmpty()) return
        if (!irHardware.isSupported) {
            _irStatusMessage.value = "No IR blaster hardware detected on this device."
            return
        }
        irSweepJob?.cancel()
        irSweepJob = scope.launch {
            var transmitted = 0
            for ((idx, candidate) in candidates.withIndex()) {
                _irSweepState.value = _irSweepState.value.copy(
                    running = true,
                    index = idx,
                    total = candidates.size,
                    currentBrand = candidate.brand,
                    currentSignalName = candidate.signal.name,
                    currentProtocol = candidate.signal.protocol.wireName,
                    lastMatchedProfileId = candidate.profileId,
                )
                irHardware.transmit(candidate.signal).fold(
                    onSuccess = { wave ->
                        transmitted++
                        _irSweepState.value = _irSweepState.value.copy(
                            lastTxInfo = "${wave.frequencyHz / 1000} kHz · ${wave.patternUs.size} pulses · TX #$transmitted",
                        )
                    },
                    onFailure = { err ->
                        val msg = err.message ?: "IR transmit error"
                        _irSweepState.value = _irSweepState.value.copy(lastTxInfo = "Skipped (${candidate.brand}): $msg")
                    },
                )
                delay(delayMs.coerceIn(250L, 2_000L))
            }
            _irSweepState.value = _irSweepState.value.copy(running = false)
            _irStatusMessage.value = "Sweep completed ($transmitted/${candidates.size} codes blasted)."
        }
    }

    fun universalBlastIr(category: String) {
        val candidates = IrDatabase.sweepCandidates(category)
        if (candidates.isEmpty()) return
        if (!irHardware.isSupported) {
            _irStatusMessage.value = "No IR blaster hardware detected on this device."
            return
        }
        irSweepJob?.cancel()
        irSweepJob = scope.launch {
            var transmitted = 0
            for ((idx, candidate) in candidates.withIndex()) {
                _irSweepState.value = _irSweepState.value.copy(
                    running = true,
                    index = idx,
                    total = candidates.size,
                    currentBrand = candidate.brand,
                    currentSignalName = candidate.signal.name,
                    currentProtocol = candidate.signal.protocol.wireName,
                    lastMatchedProfileId = candidate.profileId,
                )
                irHardware.transmit(candidate.signal).onSuccess { wave ->
                    transmitted++
                    _irSweepState.value = _irSweepState.value.copy(
                        lastTxInfo = "Rapid blast ${wave.frequencyHz / 1000} kHz · ${wave.patternUs.size} pulses",
                    )
                }
                delay(140L)
            }
            _irSweepState.value = _irSweepState.value.copy(running = false)
            _irStatusMessage.value = if (transmitted == 0 && candidates.isNotEmpty()) {
                "Universal blast could not transmit any $category codes."
            } else {
                "Universal blast fired $transmitted/${candidates.size} $category codes."
            }
        }
    }

    fun stepIrSweep(category: String) {
        if (!irHardware.isSupported) {
            _irStatusMessage.value = "This phone has no IR blaster hardware."
            return
        }
        val candidates = IrDatabase.sweepCandidates(category)
        if (candidates.isEmpty()) return
        val nextIndex = (_irSweepState.value.index + 1) % candidates.size
        val candidate = candidates[nextIndex]
        _irSweepState.value = IrSweepUiState(
            running = false,
            index = nextIndex,
            total = candidates.size,
            currentBrand = candidate.brand,
            currentSignalName = candidate.signal.name,
            currentProtocol = candidate.signal.protocol.wireName,
            lastMatchedProfileId = candidate.profileId,
        )
        scope.launch {
            irHardware.transmit(candidate.signal).fold(
                onSuccess = { wave ->
                    val info = "${wave.frequencyHz / 1000} kHz · ${wave.patternUs.size} pulses"
                    _irSweepState.value = _irSweepState.value.copy(lastTxInfo = info)
                    _irStatusMessage.value = "TX ${candidate.brand} · ${candidate.signal.name} ($info)"
                },
                onFailure = { err ->
                    _irStatusMessage.value = err.message ?: "IR transmit failed."
                },
            )
        }
    }

    fun stopIrSweep() {
        irSweepJob?.cancel()
        irSweepJob = null
        _irSweepState.value = _irSweepState.value.copy(running = false)
    }

    fun resetIrSweep() {
        irSweepJob?.cancel()
        irSweepJob = null
        _irSweepState.value = IrSweepUiState()
    }

    fun saveMatchedSweep(name: String, onSaved: (IrRemoteProfile) -> Unit) {
        val profileId = _irSweepState.value.lastMatchedProfileId ?: return
        val base = IrDatabase.profileById(profileId) ?: return
        val cleanName = name.trim().ifEmpty { base.name }
        scope.launch {
            val saved = irRemoteStore.save(base.copy(id = cleanName, name = cleanName))
            _irSavedRemotes.value = irRemoteStore.list()
            _irStatusMessage.value = "Saved \"$cleanName\" (${saved.signals.size} buttons)."
            onSaved(saved)
        }
    }

    fun saveIrProfile(profile: IrRemoteProfile) {
        scope.launch {
            val saved = irRemoteStore.save(profile)
            _irSavedRemotes.value = irRemoteStore.list()
            _irStatusMessage.value = "Saved \"${saved.name}\" to IR remotes."
        }
    }

    fun importFlipperIr(
        name: String,
        category: String,
        irText: String,
        onSaved: (IrRemoteProfile) -> Unit,
    ) {
        scope.launch {
            val saved = irRemoteStore.importFlipperIr(name, category, irText)
            if (saved == null) {
                _irStatusMessage.value = "No valid Flipper .ir signals found."
                return@launch
            }
            _irSavedRemotes.value = irRemoteStore.list()
            _irStatusMessage.value = "Imported \"${saved.name}\" (${saved.signals.size} signals)."
            onSaved(saved)
        }
    }

    fun deleteIrRemote(id: String) {
        scope.launch {
            irRemoteStore.delete(id)
            _irSavedRemotes.value = irRemoteStore.list()
        }
    }
}
