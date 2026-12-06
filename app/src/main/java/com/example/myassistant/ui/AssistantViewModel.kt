package com.example.myassistant.ui

import android.app.Application
import android.os.Debug
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantEvent
import com.example.myassistant.core.AssistantState
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.LlmException
import com.example.myassistant.core.Source
import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.data.SavedChatMessage
import com.example.myassistant.data.SavedChatSession
import com.example.myassistant.data.SettingsStore
import com.example.myassistant.llm.GateL
import com.example.myassistant.llm.GateLVerdict
import com.example.myassistant.llm.ModelCatalog
import com.example.myassistant.llm.ModelInfo
import com.example.myassistant.llm.MultimodalGate
import com.example.myassistant.skills.ToolPermission
import com.example.myassistant.skills.ToolPolicyCatalog
import com.example.myassistant.skills.ToolPolicyStore
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One line in the debug model-status list (T-051): "Model installed: yes/no". */
data class ModelStatus(val info: ModelInfo, val installed: Boolean)

data class ModelRun(
    val running: Boolean = false,
    val output: String = "",
    val loadMs: Long? = null,
    val firstChunkMs: Long? = null,
    val chunksPerSecond: Int? = null,
    val message: String? = null,
)

/** One line in the on-screen transcript. */
data class TranscriptEntry(
    val kind: Kind,
    val text: String,
    val keyPoints: List<String> = emptyList(),
    val sources: List<Source> = emptyList(),
    val lookupSuggestion: String? = null,
    val origin: AnswerOrigin = AnswerOrigin.LOCAL,
    val timestampMs: Long = System.currentTimeMillis(),
) {
    enum class Kind { HEARD, RESPONDED }
}

data class HistoryEntry(val opType: String, val time: LocalTime, val outcome: String, val undone: Boolean)

/** One saved memory in the manager UI (T-083). [index] is the stable file-order id. */
data class MemoryEntry(val index: Int, val text: String)

internal data class ToolPolicySetting(
    val name: String,
    val label: String,
    val policy: ToolPermission,
    val safetyFloor: Boolean,
)

class AssistantViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as MyAssistantApp).container

    val state: StateFlow<AssistantState> = container.orchestrator.state
    val approval = container.orchestrator.approval
    val liveTranscript = container.orchestrator.liveTranscript
    val voiceLevel: StateFlow<Float> = container.orchestrator.voiceLevel
    val streamingResponse: StateFlow<String> = container.orchestrator.streamingResponse
    val speechPreferences = container.settings.speechPreferences

    suspend fun offlineVoices(preferences: SpeechPreferences) = container.voicePlayback.offlineVoices(preferences.locale())

    suspend fun saveSpeechPreferences(preferences: SpeechPreferences) =
        container.settings.setSpeechPreferences(preferences)

    val assistantName: StateFlow<String> = container.settings.assistantName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsStore.DEFAULT_ASSISTANT_NAME)

    val internetLookups: StateFlow<InternetLookups> = container.settings.internetLookups
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), InternetLookups.AUTO)

    val homeCity: StateFlow<String> = container.settings.homeCity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")
    val idleTimeoutMs: StateFlow<Long> = container.settings.idleTimeoutMs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsStore.DEFAULT_IDLE_TIMEOUT_MS)
    val unlockModelRam: StateFlow<Boolean> = container.settings.unlockModelRam
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val continuousVoiceChat: StateFlow<Boolean> = container.settings.continuousVoiceChat
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val preferredMusicApp: StateFlow<String> = container.settings.preferredMusicApp
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    fun setAssistantName(name: String) {
        viewModelScope.launch { container.settings.setAssistantName(name) }
    }

    fun setPreferredMusicApp(app: String) {
        viewModelScope.launch { container.settings.setPreferredMusicApp(app) }
    }

    // --- Saved-memory manager (T-083) ---------------------------------------------------------
    private val _memoryEntries = MutableStateFlow<List<MemoryEntry>>(emptyList())
    val memoryEntries: StateFlow<List<MemoryEntry>> = _memoryEntries
    private val _memoryMessage = MutableStateFlow<String?>(null)
    val memoryMessage: StateFlow<String?> = _memoryMessage

    fun refreshMemory() {
        viewModelScope.launch {
            _memoryEntries.value = try {
                container.personalMemoryStore.all().mapIndexed { index, text -> MemoryEntry(index, text) }
            } catch (_: Exception) {
                _memoryMessage.value = "I couldn't read your saved memory."
                emptyList()
            }
        }
    }

    fun addMemory(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            try {
                container.personalMemoryStore.remember(clean)
                refreshMemory()
            } catch (_: Exception) {
                _memoryMessage.value = "I couldn't save that memory."
            }
        }
    }

    fun editMemory(index: Int, text: String) {
        viewModelScope.launch {
            val ok = try {
                container.personalMemoryStore.replaceAt(index, text)
            } catch (_: Exception) {
                false
            }
            if (!ok) _memoryMessage.value = "I couldn't update that memory."
            refreshMemory()
        }
    }

    fun deleteMemory(index: Int) {
        viewModelScope.launch {
            try {
                container.personalMemoryStore.deleteAt(index)
            } catch (_: Exception) {
                _memoryMessage.value = "I couldn't delete that memory."
            }
            refreshMemory()
        }
    }

    fun clearMemory() {
        viewModelScope.launch {
            try {
                container.personalMemoryStore.clear()
            } catch (_: Exception) {
                _memoryMessage.value = "I couldn't clear your saved memory."
            }
            refreshMemory()
        }
    }

    fun dismissMemoryMessage() { _memoryMessage.value = null }

    // --- Flipper-style IR Blaster & Universal Sweep ------------------------------------------
    val irSupported: Boolean get() = container.irHardware.isSupported
    val irCarrierRanges: List<IntRange> get() = container.irHardware.carrierRanges
    private val _irSavedRemotes = MutableStateFlow<List<com.example.myassistant.ir.IrRemoteProfile>>(emptyList())
    val irSavedRemotes: StateFlow<List<com.example.myassistant.ir.IrRemoteProfile>> = _irSavedRemotes
    private val _irStatusMessage = MutableStateFlow<String?>(null)
    val irStatusMessage: StateFlow<String?> = _irStatusMessage
    private val _irSweepState = MutableStateFlow(IrSweepUiState())
    val irSweepState: StateFlow<IrSweepUiState> = _irSweepState
    private val _openIrRemoteEvent = MutableStateFlow<String?>(null)
    val openIrRemoteEvent: StateFlow<String?> = _openIrRemoteEvent
    private var irSweepJob: Job? = null

    init {
        container.onOpenIrRemote = { sweepCategory ->
            _openIrRemoteEvent.value = sweepCategory ?: "__OPEN__"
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
        viewModelScope.launch {
            _irSavedRemotes.value = container.irRemoteStore.list()
        }
    }

    fun transmitIrSignal(remoteName: String, signal: com.example.myassistant.ir.IrSignal) {
        viewModelScope.launch {
            container.irHardware.transmit(signal).fold(
                onSuccess = { wave ->
                    _irStatusMessage.value = "TX $remoteName · ${signal.name} (${signal.protocol.wireName} @ ${wave.frequencyHz / 1000}kHz)"
                },
                onFailure = { err ->
                    _irStatusMessage.value = err.message ?: "IR transmit failed."
                },
            )
        }
    }

    fun startIrSweep(category: String, delayMs: Long) {
        val candidates = com.example.myassistant.ir.IrDatabase.sweepCandidates(category)
        if (candidates.isEmpty()) return
        if (!container.irHardware.isSupported) {
            _irStatusMessage.value = "No IR blaster hardware detected on this device."
            return
        }
        irSweepJob?.cancel()
        irSweepJob = viewModelScope.launch {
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
                val result = container.irHardware.transmit(candidate.signal)
                result.fold(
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
                kotlinx.coroutines.delay(delayMs.coerceIn(250L, 2_000L))
            }
            _irSweepState.value = _irSweepState.value.copy(running = false)
            _irStatusMessage.value = "Sweep completed ($transmitted/${candidates.size} codes blasted)."
        }
    }

    fun universalBlastIr(category: String) {
        val candidates = com.example.myassistant.ir.IrDatabase.sweepCandidates(category)
        if (candidates.isEmpty()) return
        if (!container.irHardware.isSupported) {
            _irStatusMessage.value = "No IR blaster hardware detected on this device."
            return
        }
        irSweepJob?.cancel()
        irSweepJob = viewModelScope.launch {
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
                val res = container.irHardware.transmit(candidate.signal)
                if (res.isSuccess) {
                    transmitted++
                    val wave = res.getOrThrow()
                    _irSweepState.value = _irSweepState.value.copy(
                        lastTxInfo = "Rapid blast ${wave.frequencyHz / 1000} kHz · ${wave.patternUs.size} pulses",
                    )
                }
                kotlinx.coroutines.delay(140L)
            }
            _irSweepState.value = _irSweepState.value.copy(running = false)
            _irStatusMessage.value = "Universal blast fired $transmitted/${candidates.size} $category codes."
        }
    }

    fun stepIrSweep(category: String) {
        val candidates = com.example.myassistant.ir.IrDatabase.sweepCandidates(category)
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
        viewModelScope.launch {
            container.irHardware.transmit(candidate.signal).fold(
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

    fun saveMatchedSweep(name: String, onSaved: (com.example.myassistant.ir.IrRemoteProfile) -> Unit) {
        val profileId = _irSweepState.value.lastMatchedProfileId ?: return
        val base = com.example.myassistant.ir.IrDatabase.profileById(profileId) ?: return
        val cleanName = name.trim().ifEmpty { base.name }
        viewModelScope.launch {
            val saved = container.irRemoteStore.save(
                base.copy(id = cleanName, name = cleanName),
            )
            _irSavedRemotes.value = container.irRemoteStore.list()
            _irStatusMessage.value = "Saved \"$cleanName\" (${saved.signals.size} buttons)."
            onSaved(saved)
        }
    }

    fun saveIrProfile(profile: com.example.myassistant.ir.IrRemoteProfile) {
        viewModelScope.launch {
            val saved = container.irRemoteStore.save(profile)
            _irSavedRemotes.value = container.irRemoteStore.list()
            _irStatusMessage.value = "Saved \"${saved.name}\" to IR remotes."
        }
    }

    fun importFlipperIr(
        name: String,
        category: String,
        irText: String,
        onSaved: (com.example.myassistant.ir.IrRemoteProfile) -> Unit,
    ) {
        viewModelScope.launch {
            val saved = container.irRemoteStore.importFlipperIr(name, category, irText)
            if (saved == null) {
                _irStatusMessage.value = "No valid Flipper .ir signals found."
                return@launch
            }
            _irSavedRemotes.value = container.irRemoteStore.list()
            _irStatusMessage.value = "Imported \"${saved.name}\" (${saved.signals.size} signals)."
            onSaved(saved)
        }
    }

    fun deleteIrRemote(id: String) {
        viewModelScope.launch {
            container.irRemoteStore.delete(id)
            _irSavedRemotes.value = container.irRemoteStore.list()
        }
    }

    // --- Gate L multimodal feasibility probe (T-084, debug-only) ------------------------------
    private val _gateL = MutableStateFlow<GateLVerdict?>(null)
    val gateL: StateFlow<GateLVerdict?> = _gateL
    private val _gateLRunning = MutableStateFlow(false)
    val gateLRunning: StateFlow<Boolean> = _gateLRunning
    val gateLAvailable: Boolean get() = MultimodalGate.isAvailable()

    fun runGateL() {
        if (!gateLAvailable || _gateLRunning.value) return
        viewModelScope.launch {
            _gateLRunning.value = true
            try {
                val manager = container.modelManager
                val outcome = MultimodalGate.probe(
                    manager.modelFile(manager.active),
                    getApplication<Application>().cacheDir,
                )
                _gateL.value = GateL.interpret(outcome)
            } catch (_: Exception) {
                _gateL.value = GateL.interpret(com.example.myassistant.llm.GateLOutcome.MODEL_ERROR)
            } finally {
                _gateLRunning.value = false
            }
        }
    }

    // --- Persistent multi-session chat history ------------------------------------------------
    private val _transcript = MutableStateFlow<List<TranscriptEntry>>(emptyList())
    val transcript: StateFlow<List<TranscriptEntry>> = _transcript

    private val _chatSessions = MutableStateFlow<List<SavedChatSession>>(emptyList())
    val chatSessions: StateFlow<List<SavedChatSession>> = _chatSessions

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId
    private val historyWrites = Mutex()

    fun startNewChat() {
        container.orchestrator.cancel()
        container.resetConversationContext()
        _activeSessionId.value = null
        _transcript.value = emptyList()
    }

    fun openChatSession(sessionId: String) {
        val session = _chatSessions.value.firstOrNull { it.id == sessionId } ?: return
        container.orchestrator.cancel()
        _activeSessionId.value = session.id
        val restored = session.messages.map { it.toTranscriptEntry() }
        _transcript.value = restored
        container.hydrateConversationContext(extractTurns(restored))
    }

    fun deleteChatSession(sessionId: String) {
        if (_activeSessionId.value == sessionId) startNewChat()
        viewModelScope.launch {
            historyWrites.withLock {
                _chatSessions.value = container.chatHistoryStore.deleteSession(sessionId)
                if (_activeSessionId.value == sessionId) startNewChat()
            }
        }
    }

    fun clearChatHistory() {
        startNewChat()
        viewModelScope.launch {
            historyWrites.withLock {
                container.chatHistoryStore.clearAll()
                if (_chatSessions.value.any { it.id == _activeSessionId.value }) startNewChat()
                _chatSessions.value = emptyList()
            }
        }
    }

    /** PII-free action history persisted in Room (T-081). */
    val history: StateFlow<List<HistoryEntry>> = container.database.actionLogDao().observeLatest(50)
        .map { rows ->
            rows.map { row ->
                HistoryEntry(
                    opType = row.opType,
                    time = LocalTime.ofInstant(Instant.ofEpochMilli(row.timestampMs), ZoneId.systemDefault()),
                    outcome = row.outcome,
                    undone = row.undone,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    internal val toolPolicies: StateFlow<List<ToolPolicySetting>> = container.toolPolicyStore.observeAll()
        .map { overrides ->
            val byName = overrides.associateBy { it.toolName }
            ToolPolicyCatalog.all.map { definition ->
                val saved = byName[definition.name]?.policy?.let(ToolPolicyStore::parse)
                val policy = ToolPolicyStore.clamp(definition.name, saved ?: definition.default)
                ToolPolicySetting(definition.name, definition.label, policy, definition.name in ToolPolicyStore.SAFETY_FLOOR)
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            ToolPolicyCatalog.all.map {
                ToolPolicySetting(it.name, it.label, it.default, it.name in ToolPolicyStore.SAFETY_FLOOR)
            },
        )

    /** Non-null while the UI should request this permission (T-013). */
    private val _permissionRequest = MutableStateFlow<String?>(null)
    val permissionRequest: StateFlow<String?> = _permissionRequest

    /** Debug: side-load status of the known models (T-051). Refresh after `adb push`. */
    private val _modelStatus = MutableStateFlow<List<ModelStatus>>(emptyList())
    val modelStatus: StateFlow<List<ModelStatus>> = _modelStatus
    private val _modelRun = MutableStateFlow(ModelRun())
    val modelRun: StateFlow<ModelRun> = _modelRun
    private var modelJob: Job? = null
    val activeModelId: String get() = container.modelManager.active.id
    val isModelLoaded: Boolean get() = container.modelManager.llm.isLoaded
    suspend fun appMemoryMiB(): Long = withContext(Dispatchers.IO) { Debug.getPss() / 1024L }
    fun deviceTotalRamMiB(): Long {
        val am = getApplication<Application>().getSystemService(android.app.ActivityManager::class.java) ?: return 8_192L
        val info = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return (info.totalMem / (1024L * 1024L)).coerceAtLeast(1_024L)
    }

    fun switchModel(info: ModelInfo) {
        if (modelJob?.isActive == true) return
        runCatching {
            container.modelManager.switchTo(info)
            refreshModelStatus()
            _modelRun.value = _modelRun.value.copy(message = "Selected ${info.fileName}.")
        }.onFailure { err ->
            _modelRun.value = _modelRun.value.copy(message = err.message ?: "Busy generating; wait before switching.")
        }
    }

    fun loadActiveModel() {
        if (modelJob?.isActive == true) return
        modelJob = viewModelScope.launch {
            _modelRun.value = _modelRun.value.copy(running = true, message = "Loading ${container.modelManager.active.fileName} into RAM…")
            try {
                val start = TimeSource.Monotonic.markNow()
                container.modelManager.llm.load()
                val elapsed = start.elapsedNow().inWholeMilliseconds
                _modelRun.value = _modelRun.value.copy(
                    loadMs = elapsed,
                    message = "Model loaded in ${elapsed}ms (RAM unlocked: ${unlockModelRam.value}).",
                )
            } catch (e: LlmException) {
                _modelRun.value = _modelRun.value.copy(message = e.message)
            } finally {
                _modelRun.value = _modelRun.value.copy(running = false)
            }
        }
    }

    fun generateDebug(prompt: String) {
        if (modelJob?.isActive == true || prompt.isBlank()) return
        _modelRun.value = ModelRun(running = true)
        modelJob = viewModelScope.launch {
            val llm = container.modelManager.llm
            try {
                val loadStart = TimeSource.Monotonic.markNow()
                llm.load()
                _modelRun.value = _modelRun.value.copy(loadMs = loadStart.elapsedNow().inWholeMilliseconds)
                val generationStart = TimeSource.Monotonic.markNow()
                var chunks = 0
                llm.generateStream(prompt).collect { delta ->
                    val elapsed = generationStart.elapsedNow().inWholeMilliseconds
                    val latest = _modelRun.value
                    val first = latest.firstChunkMs ?: elapsed
                    chunks++
                    _modelRun.value = latest.copy(
                        output = latest.output + delta,
                        firstChunkMs = first,
                        chunksPerSecond = if (elapsed > first) {
                            ((chunks - 1) * 1000L / (elapsed - first)).toInt()
                        } else {
                            null
                        },
                    )
                }
            } catch (e: LlmException) {
                _modelRun.value = _modelRun.value.copy(message = e.message)
            } finally {
                _modelRun.value = _modelRun.value.copy(running = false)
            }
        }
    }

    fun cancelDebugGeneration() {
        modelJob?.cancel()
    }

    fun unloadDebugModel() {
        if (modelJob?.isActive == true) return
        val llm = container.modelManager.llm
        llm.unload()
        _modelRun.value = _modelRun.value.copy(
            message = if (llm.isLoaded) "Model release requested." else "Model released.",
        )
    }

    /** Where to `adb push` model files; shown on the debug section. */
    val modelsDirPath: String = container.modelManager.modelsDir.absolutePath

    fun refreshModelStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            _modelStatus.value = ModelCatalog.all.map {
                ModelStatus(it, container.modelManager.isInstalled(it))
            }
        }
    }

    init {
        refreshModelStatus()
        viewModelScope.launch {
            val sessions = container.chatHistoryStore.loadSessions()
            _chatSessions.value = sessions
            sessions.firstOrNull()?.let { latest ->
                if (_transcript.value.isEmpty()) {
                    _activeSessionId.value = latest.id
                    val restored = latest.messages.map { it.toTranscriptEntry() }
                    _transcript.value = restored
                    container.hydrateConversationContext(extractTurns(restored))
                }
            }
        }
        viewModelScope.launch {
            container.orchestrator.events.collect { event ->
                when (event) {
                    is AssistantEvent.Heard -> {
                        addEntry(TranscriptEntry(TranscriptEntry.Kind.HEARD, event.text))
                        // Passively extract durable personal facts/preferences into files/memory.md.
                        container.learnFromUserMessage(event.text)
                    }
                    is AssistantEvent.Responded -> {
                        val response = event.response
                        addEntry(
                            TranscriptEntry(
                                kind = TranscriptEntry.Kind.RESPONDED,
                                text = event.response.display,
                                keyPoints = event.response.keyPoints,
                                sources = event.response.sources,
                                lookupSuggestion = event.response.lookupSuggestion,
                                origin = response.origin,
                            ),
                        )
                    }
                    is AssistantEvent.PermissionNeeded ->
                        _permissionRequest.value = event.permission
                }
            }
        }
    }

    fun onTalk() = container.orchestrator.onTalk()

    fun onSystemAssist() = container.orchestrator.onSystemAssist()

    fun onFinishSpeaking() = container.orchestrator.onFinishSpeaking()

    fun onText(text: String) = container.orchestrator.onText(text)

    fun onApproval(id: Long, approved: Boolean) = container.orchestrator.onApproval(id, approved)

    fun setInternetLookups(setting: InternetLookups) {
        viewModelScope.launch { container.settings.setInternetLookups(setting) }
    }

    fun setHomeCity(city: String) {
        viewModelScope.launch { container.settings.setHomeCity(city.trim()) }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch { container.settings.setSpeechRate(rate) }
    }

    fun setIdleTimeoutMs(timeoutMs: Long) {
        viewModelScope.launch { container.settings.setIdleTimeoutMs(timeoutMs) }
    }

    fun setUnlockModelRam(unlocked: Boolean) {
        viewModelScope.launch { container.settings.setUnlockModelRam(unlocked) }
    }

    fun setContinuousVoiceChat(enabled: Boolean) {
        viewModelScope.launch { container.settings.setContinuousVoiceChat(enabled) }
    }

    internal fun setToolPolicy(name: String, policy: ToolPermission) {
        viewModelScope.launch { container.toolPolicyStore.set(name, policy) }
    }

    /** Forward the result to the turn that requested the permission. */
    fun onPermissionResult(granted: Boolean) {
        val permission = _permissionRequest.value ?: return
        _permissionRequest.value = null
        container.orchestrator.onPermissionResult(permission, granted)
    }

    private fun addEntry(entry: TranscriptEntry) {
        val sessionId = _activeSessionId.value ?: UUID.randomUUID().toString().also {
            _activeSessionId.value = it
        }
        val updated = (_transcript.value + entry).takeLast(2_000)
        _transcript.value = updated
        viewModelScope.launch {
            historyWrites.withLock {
                container.chatHistoryStore.upsertSession(sessionId, updated.map { it.toSavedMessage() })
                _chatSessions.value = container.chatHistoryStore.loadSessions()
            }
        }
    }

    private fun TranscriptEntry.toSavedMessage() = SavedChatMessage(
        isUser = kind == TranscriptEntry.Kind.HEARD,
        text = text,
        timestampMs = timestampMs,
        origin = origin,
        keyPoints = keyPoints,
        sources = sources,
        lookupSuggestion = lookupSuggestion,
    )

    private fun SavedChatMessage.toTranscriptEntry() = TranscriptEntry(
        kind = if (isUser) TranscriptEntry.Kind.HEARD else TranscriptEntry.Kind.RESPONDED,
        text = text,
        keyPoints = keyPoints,
        sources = sources,
        lookupSuggestion = lookupSuggestion,
        origin = origin,
        timestampMs = timestampMs,
    )

    private fun extractTurns(entries: List<TranscriptEntry>): List<Pair<String, String>> {
        val turns = mutableListOf<Pair<String, String>>()
        var pendingUser: String? = null
        for (entry in entries) {
            if (entry.kind == TranscriptEntry.Kind.HEARD) {
                pendingUser = entry.text
            } else if (pendingUser != null) {
                turns.add(pendingUser to entry.text)
                pendingUser = null
            }
        }
        return turns
    }
}

data class IrSweepUiState(
    val running: Boolean = false,
    val index: Int = -1,
    val total: Int = 0,
    val currentBrand: String = "",
    val currentSignalName: String = "",
    val currentProtocol: String = "",
    val lastMatchedProfileId: String? = null,
    val lastTxInfo: String = "",
)
