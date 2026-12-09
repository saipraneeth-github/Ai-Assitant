package com.example.myassistant.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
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
import com.example.myassistant.data.LocalDocumentReader
import com.example.myassistant.data.PersonalDocument
import com.example.myassistant.data.PersonalKnowledgeIndex
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.data.SavedChatMessage
import com.example.myassistant.data.SavedChatSession
import com.example.myassistant.data.SettingsStore
import com.example.myassistant.ir.IrCatalog
import com.example.myassistant.ir.IrOpticalSample
import com.example.myassistant.ir.IrProbeButton
import com.example.myassistant.service.ReminderReceiver
import com.example.myassistant.service.ReminderScheduler
import com.example.myassistant.llm.GateL
import com.example.myassistant.llm.GateLVerdict
import com.example.myassistant.llm.ModelCatalog
import com.example.myassistant.llm.ModelInfo
import com.example.myassistant.llm.LensResult
import com.example.myassistant.llm.MultimodalGate
import com.example.myassistant.llm.PrivateLensEngine
import com.example.myassistant.skills.ToolPermission
import com.example.myassistant.skills.ToolPolicyCatalog
import com.example.myassistant.service.DailyDigestScheduler
import com.example.myassistant.skills.ToolPolicyStore
import com.example.myassistant.voice.BluetoothCommuteMonitor
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import com.example.myassistant.skills.PatternSuggestion
import com.example.myassistant.skills.ActivityPatternsSkill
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
    val liveVoiceActive: StateFlow<Boolean> = container.orchestrator.liveVoiceActive
    val bargeInTriggered: StateFlow<Boolean> = container.orchestrator.bargeInTriggered
    val speechPreferences = container.settings.speechPreferences

    suspend fun offlineVoices(preferences: SpeechPreferences) = container.voicePlayback.offlineVoices(preferences.locale())

    suspend fun saveSpeechPreferences(preferences: SpeechPreferences) =
        container.settings.setSpeechPreferences(preferences)

    val assistantName: StateFlow<String> = container.settings.assistantName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsStore.DEFAULT_ASSISTANT_NAME)

    val userDisplayName: StateFlow<String> = container.settings.userDisplayName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val internetLookups: StateFlow<InternetLookups> = container.settings.internetLookups
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), InternetLookups.AUTO)

    val homeCity: StateFlow<String> = container.settings.homeCity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")
    val savedPlaces: StateFlow<Map<String, String>> = container.placesStore.places
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    val idleTimeoutMs: StateFlow<Long> = container.settings.idleTimeoutMs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsStore.DEFAULT_IDLE_TIMEOUT_MS)
    val unlockModelRam: StateFlow<Boolean> = container.settings.unlockModelRam
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val continuousVoiceChat: StateFlow<Boolean> = container.settings.continuousVoiceChat
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val dailyDigestEnabled: StateFlow<Boolean> = container.settings.dailyDigestEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val preferredMusicApp: StateFlow<String> = container.settings.preferredMusicApp
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    fun setAssistantName(name: String) {
        viewModelScope.launch { container.settings.setAssistantName(name) }
    }

    fun setUserDisplayName(name: String) {
        viewModelScope.launch { container.settings.setUserDisplayName(name) }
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
            } catch (e: CancellationException) {
                throw e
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
                container.personalKnowledgeIndex.invalidate()
                refreshMemory()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _memoryMessage.value = "I couldn't save that memory."
            }
        }
    }

    fun editMemory(index: Int, text: String) {
        viewModelScope.launch {
            val ok = try {
                container.personalMemoryStore.replaceAt(index, text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (ok) container.personalKnowledgeIndex.invalidate()
            else _memoryMessage.value = "I couldn't update that memory."
            refreshMemory()
        }
    }

    fun deleteMemory(index: Int) {
        viewModelScope.launch {
            try {
                container.personalMemoryStore.deleteAt(index)
                container.personalKnowledgeIndex.invalidate()
            } catch (e: CancellationException) {
                throw e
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
                container.personalKnowledgeIndex.invalidate()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _memoryMessage.value = "I couldn't clear your saved memory."
            }
            refreshMemory()
        }
    }

    fun dismissMemoryMessage() { _memoryMessage.value = null }

    // --- True Personal "Second Brain" (Hybrid Semantic RAG) -----------------------------------
    private val _secondBrainDocs = MutableStateFlow<List<PersonalDocument>>(emptyList())
    val secondBrainDocs: StateFlow<List<PersonalDocument>> = _secondBrainDocs
    private val _secondBrainStats = MutableStateFlow<PersonalKnowledgeIndex.IndexStats?>(null)
    val secondBrainStats: StateFlow<PersonalKnowledgeIndex.IndexStats?> = _secondBrainStats

    fun refreshSecondBrain() {
        viewModelScope.launch(Dispatchers.IO) {
            _secondBrainDocs.value = try {
                container.personalDocumentStore.all()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            _secondBrainStats.value = try {
                container.personalKnowledgeIndex.stats()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    fun importDocumentToSecondBrain(uri: Uri, mimeType: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val doc = LocalDocumentReader.read(getApplication(), uri, mimeType)
            if (doc == null || doc.text.isBlank()) {
                _memoryMessage.value = doc?.note ?: "Couldn't read text from that file. Use Private Lens for scanned PDFs."
                return@launch
            }
            val saved = container.personalDocumentStore.add(
                title = doc.title,
                sourceType = if (mimeType?.contains("pdf", ignoreCase = true) == true) "pdf" else "text",
                text = doc.text,
                pageCount = doc.pageCount,
            )
            if (saved != null) {
                container.personalKnowledgeIndex.invalidate()
                refreshSecondBrain()
                _memoryMessage.value = "Indexed \"${saved.title}\" into your Second Brain."
            } else {
                _memoryMessage.value = "Couldn't index that document."
            }
        }
    }

    fun deleteSecondBrainDocument(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (container.personalDocumentStore.delete(id)) {
                container.personalKnowledgeIndex.invalidate()
                refreshSecondBrain()
            }
        }
    }

    // --- On-Device Multimodal "Private Lens" (Camera, Screenshot & PDF Vision) ----------------
    private val _lensBusy = MutableStateFlow(false)
    val lensBusy: StateFlow<Boolean> = _lensBusy

    fun analyzeCameraBitmap(bitmap: Bitmap, prompt: String, saveToSecondBrain: Boolean) {
        if (_lensBusy.value) return
        val effectivePrompt = prompt.trim().ifBlank { PrivateLensEngine.DEFAULT_IMAGE_PROMPT }
        viewModelScope.launch {
            _lensBusy.value = true
            addEntry(TranscriptEntry(TranscriptEntry.Kind.HEARD, "[Private Lens · Camera] $effectivePrompt"))
            try {
                val file = withContext(Dispatchers.IO) {
                    PrivateLensEngine.saveBitmapToCache(bitmap, getApplication<Application>().cacheDir)
                }
                try {
                    val result = container.privateLens.analyzeImage(file, effectivePrompt, sourceTitle = "Camera capture")
                    handleLensResult(result, saveToSecondBrain, sourceType = "lens")
                } finally {
                    runCatching { file.delete() }
                }
            } finally {
                _lensBusy.value = false
            }
        }
    }

    fun analyzeImageUri(uri: Uri, prompt: String, saveToSecondBrain: Boolean) {
        if (_lensBusy.value) return
        val effectivePrompt = prompt.trim().ifBlank { PrivateLensEngine.DEFAULT_IMAGE_PROMPT }
        viewModelScope.launch {
            _lensBusy.value = true
            try {
                val copied = withContext(Dispatchers.IO) {
                    PrivateLensEngine.copyUriToImageCache(getApplication(), uri, getApplication<Application>().cacheDir)
                }
                if (copied == null) {
                    addEntry(TranscriptEntry(TranscriptEntry.Kind.RESPONDED, "I couldn't open that image."))
                    return@launch
                }
                val (file, title) = copied
                addEntry(TranscriptEntry(TranscriptEntry.Kind.HEARD, "[Private Lens · $title] $effectivePrompt"))
                try {
                    val result = container.privateLens.analyzeImage(file, effectivePrompt, sourceTitle = title)
                    handleLensResult(result, saveToSecondBrain, sourceType = "lens")
                } finally {
                    runCatching { file.delete() }
                }
            } finally {
                _lensBusy.value = false
            }
        }
    }

    fun analyzeDocumentUri(uri: Uri, mimeType: String?, prompt: String, saveToSecondBrain: Boolean) {
        if (_lensBusy.value) return
        val effectivePrompt = prompt.trim().ifBlank { PrivateLensEngine.DEFAULT_DOCUMENT_PROMPT }
        viewModelScope.launch {
            _lensBusy.value = true
            addEntry(TranscriptEntry(TranscriptEntry.Kind.HEARD, "[Private Lens · Document] $effectivePrompt"))
            try {
                val result = container.privateLens.analyzeDocument(getApplication(), uri, mimeType, effectivePrompt)
                handleLensResult(result, saveToSecondBrain, sourceType = "pdf")
            } finally {
                _lensBusy.value = false
            }
        }
    }

    private suspend fun handleLensResult(result: LensResult, saveToSecondBrain: Boolean, sourceType: String) {
        when (result) {
            is LensResult.Ok -> {
                var savedNote = ""
                if (saveToSecondBrain && result.extractedContext.isNotBlank()) {
                    val saved = container.personalDocumentStore.add(
                        title = result.sourceTitle,
                        sourceType = sourceType,
                        text = result.extractedContext,
                        pageCount = result.pageCount,
                    )
                    if (saved != null) {
                        container.personalKnowledgeIndex.invalidate()
                        refreshSecondBrain()
                        savedNote = " · Saved to Second Brain"
                    }
                }
                addEntry(
                    TranscriptEntry(
                        kind = TranscriptEntry.Kind.RESPONDED,
                        text = result.answer,
                        keyPoints = listOf("${result.mode.label}$savedNote"),
                        origin = AnswerOrigin.GEMMA,
                    ),
                )
            }
            is LensResult.ModelMissing -> addEntry(TranscriptEntry(TranscriptEntry.Kind.RESPONDED, result.message))
            is LensResult.VisionUnsupported -> addEntry(TranscriptEntry(TranscriptEntry.Kind.RESPONDED, result.message))
            is LensResult.Error -> addEntry(TranscriptEntry(TranscriptEntry.Kind.RESPONDED, result.message))
        }
    }

    // --- Flipper-style IR Blaster & Universal Sweep (delegated to IrRemoteController) --------
    private val irController = IrRemoteController(
        irHardware = container.irHardware,
        irRemoteStore = container.irRemoteStore,
        irMacroStore = container.irMacroStore,
        scope = viewModelScope,
        openEvents = container.openIrRemoteEvents,
        catalogProfiles = { withContext(Dispatchers.IO) { IrCatalog(app.assets).profiles() } },
        announceMatch = { prompt ->
            if (container.orchestrator.state.value == AssistantState.IDLE &&
                container.orchestrator.approval.value == null
            ) container.tts.speak(prompt)
        },
    )
    val irSupported: Boolean get() = irController.irSupported
    val irCarrierRanges: List<IntRange> get() = irController.irCarrierRanges
    val irSavedRemotes: StateFlow<List<com.example.myassistant.ir.IrRemoteProfile>> get() = irController.irSavedRemotes
    val irStatusMessage: StateFlow<String?> get() = irController.irStatusMessage
    val irSweepState: StateFlow<IrSweepUiState> get() = irController.irSweepState
    val openIrRemoteEvent: StateFlow<String?> get() = irController.openIrRemoteEvent

    fun consumeOpenIrRemoteEvent() {
        irController.consumeOpenIrRemoteEvent()
        container.clearOpenIrRemoteEvent()
    }
    fun clearIrStatus() = irController.clearIrStatus()
    fun notifyIrStatus(message: String) = irController.notifyIrStatus(message)
    fun refreshIrRemotes() = irController.refreshIrRemotes()
    fun transmitIrSignal(remoteName: String, signal: com.example.myassistant.ir.IrSignal) =
        irController.transmitIrSignal(remoteName, signal)
    internal fun startIrSweep(category: String, button: IrProbeButton, delayMs: Long, opticalSample: (() -> IrOpticalSample?)?) =
        irController.startIrSweep(category, button, delayMs, opticalSample)
    internal fun stepIrSweep(category: String, button: IrProbeButton) = irController.stepIrSweep(category, button)
    fun markIrResponse() = irController.markIrResponse()
    fun testIrMatch() = irController.testIrMatch()
    fun dismissIrMatch() = irController.dismissIrMatch()
    fun stopIrSweep() = irController.stopIrSweep()
    fun resetIrSweep() = irController.resetIrSweep()
    fun saveMatchedSweep(name: String, onSaved: (com.example.myassistant.ir.IrRemoteProfile) -> Unit) =
        irController.saveMatchedSweep(name, onSaved)
    fun saveIrProfile(profile: com.example.myassistant.ir.IrRemoteProfile) = irController.saveIrProfile(profile)
    fun importFlipperIr(
        name: String,
        category: String,
        irText: String,
        onSaved: (com.example.myassistant.ir.IrRemoteProfile) -> Unit,
    ) = irController.importFlipperIr(name, category, irText, onSaved)
    fun deleteIrRemote(id: String) = irController.deleteIrRemote(id)
    val irMacros: StateFlow<List<com.example.myassistant.ir.IrMacro>> get() = irController.irMacros
    fun saveIrMacro(name: String, steps: List<com.example.myassistant.ir.IrMacroStep>) = irController.saveIrMacro(name, steps)
    fun runIrMacro(macro: com.example.myassistant.ir.IrMacro) = irController.runIrMacro(macro)
    fun deleteIrMacro(id: String) = irController.deleteIrMacro(id)

    // --- Gate L multimodal feasibility probe (T-084, debug-only) ------------------------------
    private val _gateL = MutableStateFlow<GateLVerdict?>(null)
    val gateL: StateFlow<GateLVerdict?> = _gateL
    private val _gateLRunning = MutableStateFlow(false)
    val gateLRunning: StateFlow<Boolean> = _gateLRunning
    val gateLAvailable: Boolean get() = MultimodalGate.isAvailable()

    fun runGateL() {
        if (!gateLAvailable || _gateLRunning.value || _modelRun.value.running ||
            container.orchestrator.state.value != AssistantState.IDLE
        ) return
        viewModelScope.launch {
            _gateLRunning.value = true
            try {
                val manager = container.modelManager
                manager.unloadAndAwait()
                val outcome = MultimodalGate.probe(
                    manager.modelFile(manager.active),
                    getApplication<Application>().cacheDir,
                )
                _gateL.value = GateL.interpret(outcome)
            } catch (e: CancellationException) {
                throw e
            } catch (_: OutOfMemoryError) {
                _gateL.value = GateL.interpret(com.example.myassistant.llm.GateLOutcome.MODEL_ERROR)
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

    val reminders: StateFlow<List<ReminderEntity>> = container.database.reminderDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun deleteReminder(id: Long) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            ReminderScheduler.cancel(ctx, id)
            ReminderReceiver.clearAlert(ctx, id)
            container.database.reminderDao().delete(id)
        }
    }

    fun clearAllReminders() {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val dao = container.database.reminderDao()
            dao.all().forEach { reminder ->
                ReminderScheduler.cancel(ctx, reminder.id)
                ReminderReceiver.clearAlert(ctx, reminder.id)
            }
            dao.deleteAll()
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

    private val _undoBanner = MutableStateFlow<String?>(null)
    val undoBanner: StateFlow<String?> = _undoBanner

    private val _openCommuteModeEvent = MutableStateFlow(false)
    val openCommuteModeEvent: StateFlow<Boolean> = _openCommuteModeEvent

    fun consumeOpenCommuteModeEvent() {
        _openCommuteModeEvent.value = false
        container.clearOpenCommuteModeEvent()
    }

    private val _openInterpreterEvent = MutableStateFlow(false)
    val openInterpreterEvent: StateFlow<Boolean> = _openInterpreterEvent

    fun consumeOpenInterpreterEvent() {
        _openInterpreterEvent.value = false
        container.clearOpenInterpreterEvent()
    }

    private val bluetoothMonitor = BluetoothCommuteMonitor(app)
    val connectedBluetoothAudio: StateFlow<String?> = bluetoothMonitor.connectedDevice
    private val _btBannerDismissed = MutableStateFlow(false)
    val btBannerDismissed: StateFlow<Boolean> = _btBannerDismissed

    fun dismissBluetoothBanner() {
        _btBannerDismissed.value = true
    }

    override fun onCleared() {
        bluetoothMonitor.stop()
        super.onCleared()
    }
    private var undoBannerJob: Job? = null

    private val _patternSuggestion = MutableStateFlow<PatternSuggestion?>(null)
    internal val patternSuggestion: StateFlow<PatternSuggestion?> = _patternSuggestion

    fun dismissUndoBanner() {
        undoBannerJob?.cancel()
        _undoBanner.value = null
    }

    fun triggerQuickUndo() {
        dismissUndoBanner()
        onText("undo")
    }

    fun dismissPatternSuggestion() {
        _patternSuggestion.value = null
    }

    fun cycleInternetLookups() {
        val next = when (internetLookups.value) {
            InternetLookups.OFF -> InternetLookups.SEARCH_ONLY
            InternetLookups.SEARCH_ONLY -> InternetLookups.ASK_FIRST
            InternetLookups.ASK_FIRST -> InternetLookups.AUTO
            InternetLookups.AUTO -> InternetLookups.OFF
        }
        setInternetLookups(next)
    }

    private fun maybeShowUndoBanner(display: String) {
        val lower = display.lowercase()
        // Only show Undo banner for actions actually backed by action_log (Notes & Reminders),
        // never for list items ("added ..."), which would otherwise undo an unrelated note/reminder.
        val reversible = lower.startsWith("saved note") ||
            lower.startsWith("reminder set") ||
            lower.startsWith("i'll remind you") ||
            lower.startsWith("noted")
        if (!reversible) return
        undoBannerJob?.cancel()
        _undoBanner.value = display.lineSequence().firstOrNull()?.take(72) ?: "Saved locally"
        undoBannerJob = viewModelScope.launch {
            while (state.value != AssistantState.IDLE) delay(250L)
            delay(5_000L)
            _undoBanner.value = null
        }
    }

    init {
        refreshModelStatus()
        bluetoothMonitor.start()
        viewModelScope.launch {
            bluetoothMonitor.connectedDevice.collect { device ->
                if (device == null) _btBannerDismissed.value = false
            }
        }
        viewModelScope.launch {
            container.openCommuteModeEvents.collect {
                _openCommuteModeEvent.value = true
            }
        }
        viewModelScope.launch {
            container.openInterpreterEvents.collect {
                _openInterpreterEvent.value = true
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val logs = try {
                container.database.actionLogDao().latest(256)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            _patternSuggestion.value = ActivityPatternsSkill.detectSuggestions(logs).firstOrNull()
        }
        viewModelScope.launch {
            historyWrites.withLock {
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
                        maybeShowUndoBanner(response.display)
                    }
                    is AssistantEvent.PermissionNeeded ->
                        _permissionRequest.value = event.permission
                }
            }
        }
    }

    fun onTalk() = container.orchestrator.onTalk()

    fun startLiveVoice() = container.orchestrator.startLiveVoice()

    fun stopLiveVoice() = container.orchestrator.stopLiveVoice()

    fun onSystemAssist() = container.orchestrator.onSystemAssist()

    fun onFinishSpeaking() = container.orchestrator.onFinishSpeaking()

    fun onText(text: String) = container.orchestrator.onText(text)

    /** Cancels any pending prompt before running a dedicated quick-action tile command. */
    fun onQuickCommand(text: String) {
        container.orchestrator.cancel()
        container.orchestrator.onText(text)
    }

    fun onApproval(id: Long, approved: Boolean) = container.orchestrator.onApproval(id, approved)

    fun setInternetLookups(setting: InternetLookups) {
        viewModelScope.launch { container.settings.setInternetLookups(setting) }
    }

    fun setHomeCity(city: String) {
        viewModelScope.launch { container.settings.setHomeCity(city.trim()) }
    }

    fun savePlace(label: String, address: String) {
        viewModelScope.launch {
            if (address.isBlank()) container.placesStore.remove(label)
            else container.placesStore.save(label, address.trim())
            container.personalKnowledgeIndex.invalidate()
        }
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

    fun setDailyDigestEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settings.setDailyDigestEnabled(enabled)
            if (enabled) DailyDigestScheduler.schedule(getApplication())
            else DailyDigestScheduler.cancel(getApplication())
        }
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
                container.personalKnowledgeIndex.invalidate()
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
    val canMarkResponse: Boolean = false,
    val matchPrompt: String? = null,
    val verificationButton: String? = null,
    val saving: Boolean = false,
    val lastTxInfo: String = "",
)
