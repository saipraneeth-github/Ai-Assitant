package com.example.myassistant.ui

import com.example.myassistant.ir.IrDatabase
import com.example.myassistant.ir.IrDiscoveryProbe
import com.example.myassistant.ir.IrHardware
import com.example.myassistant.ir.IrOpticalResponse
import com.example.myassistant.ir.IrOpticalSample
import com.example.myassistant.ir.IrProbeButton
import com.example.myassistant.ir.IrRemoteProfile
import com.example.myassistant.ir.IrRemoteStore
import com.example.myassistant.ir.IrMacroStore
import com.example.myassistant.ir.IrMacroStep
import com.example.myassistant.ir.IrMacro
import com.example.myassistant.ir.IrSignal
import com.example.myassistant.ir.discoveryProbes
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
    private val catalogProfiles: suspend () -> List<IrRemoteProfile>,
    private val announceMatch: suspend (String) -> Unit,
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
    private var irMacroJob: Job? = null
    private var sweepRevision = 0
    private var lastSentProbe: IrDiscoveryProbe? = null
    private var matchedProbe: IrDiscoveryProbe? = null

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
        if (irMacroJob?.isActive == true || irSweepJob?.isActive == true) {
            _irStatusMessage.value = "Wait for the current IR action to finish."
            return
        }
        irMacroJob = scope.launch {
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

    fun startIrSweep(
        category: String,
        button: IrProbeButton,
        delayMs: Long,
        opticalSample: (() -> IrOpticalSample?)?,
    ) = runSweep(category, button, delayMs, opticalSample, singleStep = false)

    fun stepIrSweep(category: String, button: IrProbeButton) =
        runSweep(category, button, 0L, opticalSample = null, singleStep = true)

    private fun runSweep(
        category: String,
        button: IrProbeButton,
        delayMs: Long,
        opticalSample: (() -> IrOpticalSample?)?,
        singleStep: Boolean,
    ) {
        if (irSweepJob?.isActive == true || _irSweepState.value.saving) return
        if (!irSupported) {
            _irStatusMessage.value = "This phone has no IR blaster hardware."
            return
        }
        val previousIndex = _irSweepState.value.index
        resetIrSweep()
        val revision = sweepRevision
        _irSweepState.value = IrSweepUiState(running = true)
        irSweepJob = scope.launch {
            try {
                val profiles = _irSavedRemotes.value + catalogProfiles() + IrDatabase.builtInProfiles
                val probes = discoveryProbes(category, button, profiles)
                if (probes.isEmpty()) {
                    _irStatusMessage.value = "No ${button.label.lowercase()} codes in this category. Import a remote or try Power."
                    return@launch
                }
                val first = (previousIndex + 1) % probes.size
                val indices = if (singleStep) first..first else first until probes.size
                var sent = 0
                for (index in indices) {
                    val probe = probes[index]
                    lastSentProbe = null
                    _irSweepState.value = IrSweepUiState(
                        running = true,
                        index = index,
                        total = probes.size,
                        currentBrand = probe.profile.name,
                        currentSignalName = probe.signal.name,
                        currentProtocol = probe.signal.protocol.wireName,
                    )
                    val baseline = if (opticalSample != null) {
                        val sample = opticalSample()
                        if (sample == null) {
                            _irStatusMessage.value = "Camera signal unavailable. Restart with the preview visible or use manual detection."
                            return@launch
                        }
                        IrOpticalResponse(sample)
                    } else null
                    val result = irHardware.transmit(probe.signal)
                    currentCoroutineContext().ensureActive()
                    val wave = result.getOrNull()
                    if (wave == null) {
                        _irSweepState.value = _irSweepState.value.copy(lastTxInfo = "IR transmission failed.")
                        continue
                    }

                    sent++
                    lastSentProbe = probe
                    _irSweepState.value = _irSweepState.value.copy(
                        canMarkResponse = true,
                        lastTxInfo = "${wave.frequencyHz} Hz · ${wave.patternUs.size} pulses · ${wave.totalDurationUs / 1000} ms",
                    )
                    if (singleStep) return@launch
                    if (baseline == null || opticalSample == null) {
                        delay(delayMs.coerceIn(400L, 5_000L))
                        continue
                    }

                    val samples = delayMs.coerceIn(1_200L, 5_000L) / 100L
                    repeat(samples.toInt()) {
                        delay(100L)
                        val sample = opticalSample()
                        if (sample == null) {
                            _irStatusMessage.value = "Camera signal lost. The sweep stopped."
                            return@launch
                        }
                        if (baseline.observe(sample)) {
                            holdMatch(probe, optical = true)
                            return@launch
                        }
                    }
                }
                _irStatusMessage.value = if (sent == 0) {
                    "The phone could not send any candidates."
                } else {
                    "Sweep finished. Sent $sent/${probes.size} codes."
                }
            } finally {
                if (sweepRevision == revision) _irSweepState.value = _irSweepState.value.copy(running = false)
            }
        }
    }

    fun markIrResponse() {
        val probe = lastSentProbe ?: return
        if (matchedProbe != null) return
        stopIrSweep()
        holdMatch(probe, optical = false)
    }

    private fun holdMatch(probe: IrDiscoveryProbe, optical: Boolean) {
        matchedProbe = probe
        val prompt = if (optical) "The device appears to have responded. Do you want to add it?"
            else "This code matched. Do you want to add the device?"
        _irSweepState.value = _irSweepState.value.copy(
            running = false,
            canMarkResponse = false,
            matchPrompt = prompt,
            verificationButton = probe.verificationButton?.name,
        )
        scope.launch { announceMatch(prompt) }
    }

    fun testIrMatch() {
        val probe = matchedProbe ?: return
        val signal = probe.verificationButton ?: probe.signal
        transmitIrSignal(probe.profile.name, signal)
    }

    fun stopIrSweep() {
        sweepRevision++
        irSweepJob?.cancel()
        _irSweepState.value = _irSweepState.value.copy(running = false)
    }

    fun dismissIrMatch() {
        if (_irSweepState.value.saving) return
        lastSentProbe = null
        matchedProbe = null
        _irSweepState.value = _irSweepState.value.copy(matchPrompt = null, verificationButton = null)
    }

    fun resetIrSweep() {
        stopIrSweep()
        lastSentProbe = null
        matchedProbe = null
        _irSweepState.value = IrSweepUiState()
    }

    fun saveMatchedSweep(name: String, onSaved: (IrRemoteProfile) -> Unit) {
        val match = matchedProbe ?: return
        if (_irSweepState.value.saving) return
        val cleanName = name.trim().take(60)
        if (cleanName.isEmpty()) {
            _irStatusMessage.value = "Name the device before saving."
            return
        }
        _irSweepState.value = _irSweepState.value.copy(saving = true)
        scope.launch {
            try {
                val saved = irRemoteStore.save(match.profile.copy(id = UUID.randomUUID().toString(), name = cleanName))
                _irSavedRemotes.value = irRemoteStore.list()
                resetIrSweep()
                _irStatusMessage.value = "Saved \"$cleanName\" (${saved.signals.size} buttons)."
                onSaved(saved)
            } catch (_: IOException) {
                _irStatusMessage.value = "Could not save the remote. Check your available storage and try again."
            } finally {
                _irSweepState.value = _irSweepState.value.copy(saving = false)
            }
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
