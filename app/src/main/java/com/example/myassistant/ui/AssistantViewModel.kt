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
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
        viewModelScope.launch {
            val remaining = container.chatHistoryStore.deleteSession(sessionId)
            _chatSessions.value = remaining
            if (_activeSessionId.value == sessionId) {
                container.resetConversationContext()
                _activeSessionId.value = null
                _transcript.value = emptyList()
            }
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            container.chatHistoryStore.clearAll()
            _chatSessions.value = emptyList()
            container.resetConversationContext()
            _activeSessionId.value = null
            _transcript.value = emptyList()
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
    val isModelLoaded: Boolean get() = container.modelManager.llm.isLoaded
    suspend fun appMemoryMiB(): Long = withContext(Dispatchers.IO) { Debug.getPss() / 1024L }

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
        val updated = (_transcript.value + entry).takeLast(100)
        _transcript.value = updated
        viewModelScope.launch {
            val saved = container.chatHistoryStore.upsertSession(
                sessionId = _activeSessionId.value,
                messages = updated.map { it.toSavedMessage() },
            )
            _activeSessionId.value = saved.id
            _chatSessions.value = container.chatHistoryStore.loadSessions()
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
