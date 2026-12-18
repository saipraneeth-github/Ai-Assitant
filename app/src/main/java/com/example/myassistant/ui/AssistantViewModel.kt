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
import com.example.myassistant.data.MemoryEditResult
import com.example.myassistant.data.PersonalDocument
import com.example.myassistant.data.PersonalKnowledgeIndex
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.data.SavedChatSession
import com.example.myassistant.data.SettingsStore
import com.example.myassistant.ir.IrCatalog
import com.example.myassistant.ir.IrOpticalSample
import com.example.myassistant.ir.IrProbeButton
import com.example.myassistant.service.ReminderReceiver
import com.example.myassistant.service.ReminderScheduler
import com.example.myassistant.llm.GateL
import com.example.myassistant.llm.BackendTrial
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
import java.io.IOException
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
    val panel: com.example.myassistant.core.ResponsePanel? = null,
    val sessionOnly: Boolean = false,
) {
    enum class Kind { HEARD, RESPONDED }
}

data class UndoBanner(val actionId: Long, val message: String, val chatGeneration: Long)

data class HistoryEntry(val opType: String, val time: LocalTime, val outcome: String, val undone: Boolean)

/** One saved memory in the manager UI (T-083). [index] is the stable file-order id. */
data class MemoryEntry(val index: Int, val text: String)

internal fun MemoryEditResult.editMessage(): String? = when (this) {
    MemoryEditResult.SAVED -> null
    MemoryEditResult.DUPLICATE -> "This fact is already saved."
    MemoryEditResult.STALE -> "Saved facts changed. Review the refreshed list and try again."
    MemoryEditResult.INVALID -> "Enter a fact before saving."
}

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
    val transcriptCorrection = container.orchestrator.transcriptCorrection
    internal val captureError = container.orchestrator.captureError
    internal val captureStage = container.orchestrator.captureStage
    val voiceLevel: StateFlow<Float> = container.orchestrator.voiceLevel
    val streamingResponse: StateFlow<String> = container.orchestrator.streamingResponse
    val liveVoiceActive: StateFlow<Boolean> = container.orchestrator.liveVoiceActive
    val bargeInTriggered: StateFlow<Boolean> = container.orchestrator.bargeInTriggered
    val speechPreferences = container.settings.speechPreferences

    suspend fun offlineVoices(preferences: SpeechPreferences) = container.voicePlayback.offlineVoices(preferences.locale())

    suspend fun saveSpeechPreferences(preferences: SpeechPreferences) =
        container.settings.setSpeechPreferences(preferences)

    val assistantName: StateFlow<String> = container.settings.assistantName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), container.settings.defaultAssistantName)

    val userDisplayName: StateFlow<String> = container.settings.userDisplayName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val internetLookups: StateFlow<InternetLookups> = container.settings.internetLookups
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), InternetLookups.OFF)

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
    val showQuickActions: StateFlow<Boolean> = container.settings.showQuickActions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val digestCalendar = container.settings.digestCalendar
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    fun setDigestCalendar(enabled: Boolean) {
        viewModelScope.launch { container.settings.setDigestCalendar(enabled) }
    }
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
                val result = container.personalMemoryStore.addResult(clean)
                if (result == MemoryEditResult.SAVED) container.personalKnowledgeIndex.invalidate()
                _memoryMessage.value = result.editMessage()
                refreshMemory()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _memoryMessage.value = "I couldn't save that memory."
            }
        }
    }

    fun editMemory(entry: MemoryEntry, text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val result = try {
                container.personalMemoryStore.replaceAtResult(entry.index, text, expectedText = entry.text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _memoryMessage.value = "I couldn't update that memory."
                refreshMemory()
                return@launch
            }
            if (result == MemoryEditResult.SAVED) container.personalKnowledgeIndex.invalidate()
            _memoryMessage.value = result.editMessage()
            refreshMemory()
        }
    }

    fun deleteMemory(entry: MemoryEntry) {
        viewModelScope.launch {
            val ok = try {
                container.personalMemoryStore.deleteAt(entry.index, expectedText = entry.text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _memoryMessage.value = "I couldn't delete that memory."
                refreshMemory()
                return@launch
            }
            if (ok) {
                container.personalKnowledgeIndex.invalidate()
                _memoryMessage.value = null
            } else {
                _memoryMessage.value = "Saved facts changed. Review the refreshed list and try again."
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
            val saved = try {
                container.personalDocumentStore.add(
                    title = doc.title,
                    sourceType = if (mimeType?.contains("pdf", ignoreCase = true) == true) "pdf" else "text",
                    text = doc.text,
                    pageCount = doc.pageCount,
                )
            } catch (_: IOException) {
                _memoryMessage.value = "Couldn't save that document to local storage."
                return@launch
            }
            if (saved != null) {
                container.personalKnowledgeIndex.invalidate()
                refreshSecondBrain()
                _memoryMessage.value = "Indexed \"${saved.title}\" into your Second Brain."
            } else {
                _memoryMessage.value = "Not indexed. Check that the text is readable, at most 18,000 characters, and you have fewer than 50 saved documents."
            }
        }
    }

    fun deleteSecondBrainDocument(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (container.personalDocumentStore.delete(id)) {
                    container.personalKnowledgeIndex.invalidate()
                    refreshSecondBrain()
                }
            } catch (_: IOException) {
                _memoryMessage.value = "Couldn't delete that document from local storage."
            }
        }
    }

    // --- On-Device Multimodal "Private Lens" (Camera, Screenshot & PDF Vision) ----------------
    internal data class PendingLensIndex(
        val title: String,
        val sourceType: String,
        val text: String,
        val pageCount: Int,
    )

    private val lensProgress = LensProgress()
    val lensBusy: StateFlow<Boolean> = lensProgress.busy
    private val _lensProgressText = MutableStateFlow<String?>(null)
    val lensProgressText: StateFlow<String?> = _lensProgressText
    private val _indexableLensDoc = MutableStateFlow<PendingLensIndex?>(null)
    internal val indexableLensDoc: StateFlow<PendingLensIndex?> = _indexableLensDoc

    fun dismissIndexableLensDoc() {
        _indexableLensDoc.value = null
    }

    fun indexLastLensDocument() {
        val pending = _indexableLensDoc.value ?: return
        _indexableLensDoc.value = null
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    container.personalDocumentStore.add(
                        title = pending.title,
                        sourceType = pending.sourceType,
                        text = pending.text,
                        pageCount = pending.pageCount,
                    )
                } catch (_: IOException) {
                    null
                }
            }
            if (saved != null) {
                container.personalKnowledgeIndex.invalidate()
                refreshSecondBrain()
                chat.append(
                    TranscriptEntry(
                        TranscriptEntry.Kind.RESPONDED,
                        "Indexed \"${pending.title}\" into Second Brain.",
                    ),
                )
            }
        }
    }

    // In-memory only: survive rotation, but never attach a restored picker result to a new process.
    private var pendingLens: LensTurn? = null

    internal fun beginLensPick(prompt: String, save: Boolean): Boolean {
        if (lensProgress.isBusy || pendingLens != null) return false
        pendingLens = LensTurn(chat, prompt, save)
        return true
    }

    internal fun hasCurrentLensPick(): Boolean = pendingLens?.isCurrent == true

    internal fun takeLensPick(): LensTurn? {
        val turn = pendingLens
        pendingLens = null
        return turn?.takeIf { it.isCurrent }
    }

    private fun runLens(turn: LensTurn, sourceType: String, analyze: suspend LensTurn.() -> LensResult) {
        _indexableLensDoc.value = null
        _lensProgressText.value = null
        viewModelScope.launch {
            try {
                lensProgress.run(turn, analyze) { result -> handleLensResult(result, sourceType) }
            } finally {
                _lensProgressText.value = null
            }
        }
    }

    internal fun analyzeCameraBitmap(bitmap: Bitmap, turn: LensTurn) =
        runLens(turn, "lens") {
            val effectivePrompt = prompt.trim().ifBlank { PrivateLensEngine.DEFAULT_IMAGE_PROMPT }
            appendEntry(TranscriptEntry(TranscriptEntry.Kind.HEARD, "[Private Lens · Camera] $effectivePrompt"))
            PrivateLensEngine.withCachedImage(prepare = {
                PrivateLensEngine.saveBitmapToCache(bitmap, getApplication<Application>().cacheDir) to "Camera capture"
            }) { file, title ->
                container.privateLens.analyzeImage(file, effectivePrompt, sourceTitle = title)
            }
        }

    internal fun analyzeImageUri(uri: Uri, turn: LensTurn) =
        runLens(turn, "lens") {
            val effectivePrompt = prompt.trim().ifBlank { PrivateLensEngine.DEFAULT_IMAGE_PROMPT }
            PrivateLensEngine.withCachedImage(prepare = {
                PrivateLensEngine.copyUriToImageCache(getApplication(), uri, getApplication<Application>().cacheDir)
            }) { file, title ->
                appendEntry(TranscriptEntry(TranscriptEntry.Kind.HEARD, "[Private Lens · $title] $effectivePrompt"))
                container.privateLens.analyzeImage(file, effectivePrompt, sourceTitle = title)
            }
        }

    internal fun analyzeDocumentUri(uri: Uri, mimeType: String?, turn: LensTurn) =
        runLens(turn, "pdf") {
            val effectivePrompt = prompt.trim().ifBlank { PrivateLensEngine.DEFAULT_DOCUMENT_PROMPT }
            appendEntry(TranscriptEntry(TranscriptEntry.Kind.HEARD, "[Private Lens · Document] $effectivePrompt"))
            container.privateLens.analyzeDocument(
                context = getApplication(),
                uri = uri,
                mimeType = mimeType,
                prompt = effectivePrompt,
                onPageProgress = { current, total ->
                    _lensProgressText.value = if (total > 1) "Page $current of $total…" else null
                },
            )
        }

    private suspend fun LensTurn.handleLensResult(result: LensResult, sourceType: String) {
        when (result) {
            is LensResult.Ok -> {
                var savedNote = ""
                if (saveToSecondBrain && result.extractedContext.isNotBlank()) {
                    val saved = try {
                        container.personalDocumentStore.add(
                            title = result.sourceTitle,
                            sourceType = sourceType,
                            text = result.extractedContext,
                            pageCount = result.pageCount,
                        )
                    } catch (_: IOException) {
                        null
                    }
                    savedNote = if (saved != null) {
                        container.personalKnowledgeIndex.invalidate()
                        refreshSecondBrain()
                        " · Saved to Second Brain"
                    } else {
                        " · Not saved to Second Brain"
                    }
                } else if (!saveToSecondBrain && result.extractedContext.isNotBlank()) {
                    _indexableLensDoc.value = PendingLensIndex(
                        title = result.sourceTitle,
                        sourceType = sourceType,
                        text = result.extractedContext,
                        pageCount = result.pageCount,
                    )
                }
                appendEntry(
                    TranscriptEntry(
                        kind = TranscriptEntry.Kind.RESPONDED,
                        text = result.answer,
                        keyPoints = listOf("${result.mode.label}$savedNote"),
                        origin = if (result.usedModel) AnswerOrigin.GEMMA else AnswerOrigin.LOCAL,
                    ),
                )
            }
            is LensResult.ModelMissing -> appendEntry(TranscriptEntry(TranscriptEntry.Kind.RESPONDED, result.message))
            is LensResult.VisionUnsupported -> appendEntry(TranscriptEntry(TranscriptEntry.Kind.RESPONDED, result.message))
            is LensResult.Error -> appendEntry(TranscriptEntry(TranscriptEntry.Kind.RESPONDED, result.message))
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
                val outcome = manager.withVisionModel { modelFile ->
                    MultimodalGate.probe(modelFile, getApplication<Application>().cacheDir)
                }
                _gateL.value = if (outcome != null) {
                    GateL.interpret(outcome)
                } else {
                    GateL.interpret(com.example.myassistant.llm.GateLOutcome.MODEL_ERROR).copy(
                        headline = "Local model busy",
                        detail = "Wait for the current local response to finish and run Gate L again.",
                    )
                }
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

    // Chat persistence survives the Activity and this ViewModel.
    private val chat = container.chatTimeline
    val transcript: StateFlow<List<TranscriptEntry>> = chat.transcript
    val chatSessions: StateFlow<List<SavedChatSession>> = chat.sessions
    val activeSessionId: StateFlow<String?> = chat.activeSessionId
    val chatSelectionGeneration = chat.selectionGeneration
    val chatProblem = chat.problem
    fun dismissChatProblem() = chat.clearProblem()

    fun startNewChat() = chat.startNew()
    fun openChatSession(sessionId: String) = chat.open(sessionId)
    fun deleteChatSession(sessionId: String) = chat.delete(sessionId)

    internal fun editChatSession(sessionId: String, edit: com.example.myassistant.data.ChatEdit) =
        chat.edit(sessionId, edit)

    /** An alternative is a temporary, model-only preview. Never replay the skill or a pending approval. */
    internal suspend fun alternativeAnswer(question: String): String? {
        fun eligible() = state.value == AssistantState.IDLE && approval.value == null &&
            _permissionRequest.value == null && alternativeQuestion(chat.transcript.value) == question
        if (!eligible()) return null
        val session = chat.activeSessionId.value
        val result = localAlternative(container.modelManager.llm, question)
        return result.takeIf { eligible() && session == chat.activeSessionId.value }
    }
    fun clearChatHistory() = chat.clear()


    val reminders: StateFlow<List<ReminderEntity>> = container.database.reminderDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun deleteReminders(selected: List<ReminderEntity>) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val dao = container.database.reminderDao()
            for (row in selected) {
                if (dao.deleteUnchanged(row.id, row.triggerAt, row.fired, row.text) > 0) {
                    ReminderScheduler.cancel(ctx, row.id)
                    ReminderReceiver.clearAlert(ctx, row.id)
                }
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
            SharingStarted.WhileSubscribed(5000, replayExpirationMillis = 0),
            // Until Room supplies the actual policy, never offer automatic monitoring.
            emptyList(),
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

    private val benchmark = BenchmarkCoordinator()
    internal val trials: StateFlow<List<BackendTrial>> = benchmark.trials

    internal fun runBackendTrial() {
        if (modelJob?.isActive == true || _gateLRunning.value) return
        val manager = container.modelManager
        _modelRun.value = ModelRun(running = true, message = "Measuring selected backend...")
        modelJob = viewModelScope.launch {
            benchmark.measure(manager, _modelRun)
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
        modelJob = viewModelScope.launch {
            _modelRun.value = ModelRun(running = true, message = "Releasing model…")
            try {
                val released = container.modelManager.unloadAndAwait()
                _modelRun.value = ModelRun(message = when {
                    released -> "Model released."
                    container.modelManager.stopping -> "Model still stopping. Retry release or restart the app."
                    else -> "Finish the current turn first."
                })
            } finally {
                _modelRun.value = _modelRun.value.copy(running = false)
            }
        }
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

    private val _undoBanner = MutableStateFlow<UndoBanner?>(null)
    val undoBanner: StateFlow<UndoBanner?> = _undoBanner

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

    private val _openLensEvent = MutableStateFlow(false)
    val openLensEvent: StateFlow<Boolean> = _openLensEvent

    fun requestOpenLens() {
        _openLensEvent.value = true
    }

    fun consumeOpenLensEvent() {
        _openLensEvent.value = false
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

    fun triggerQuickUndo(banner: UndoBanner) {
        if (_undoBanner.value != banner || chat.selectionGeneration.value != banner.chatGeneration) return
        dismissUndoBanner()
        container.orchestrator.onQuickUndo(banner.actionId)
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

    private fun maybeShowUndoBanner(response: com.example.myassistant.core.AssistantResponse) {
        dismissUndoBanner()
        val id = response.undoActionId?.takeIf { it > 0 } ?: return
        _undoBanner.value = UndoBanner(id, response.display.lineSequence().first().take(72), chat.selectionGeneration.value)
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
            chat.selectionGeneration.collect { generation ->
                if (_undoBanner.value?.chatGeneration != generation) dismissUndoBanner()
            }
        }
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
            container.orchestrator.events.collect { event ->
                when (event) {
                    is AssistantEvent.Heard -> container.learnFromUserMessage(event.text)
                    is AssistantEvent.Responded -> maybeShowUndoBanner(event.response)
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

    fun beginTranscriptCorrection(id: Long) =
        if (_permissionRequest.value == null) container.orchestrator.beginTranscriptCorrection(id) else null

    fun submitTranscriptCorrection(id: Long, text: String): Boolean =
        _permissionRequest.value == null && container.orchestrator.submitTranscriptCorrection(id, text)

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

    fun setShowQuickActions(enabled: Boolean) {
        viewModelScope.launch { container.settings.setShowQuickActions(enabled) }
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
