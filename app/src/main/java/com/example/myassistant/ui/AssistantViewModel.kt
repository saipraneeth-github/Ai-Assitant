package com.example.myassistant.ui

import android.app.Application
import android.os.Debug
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AssistantEvent
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.AssistantState
import com.example.myassistant.core.LlmException
import com.example.myassistant.core.Source
import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.data.SettingsStore
import com.example.myassistant.llm.ModelCatalog
import com.example.myassistant.llm.ModelInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import kotlin.time.TimeSource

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
) {
    enum class Kind { HEARD, RESPONDED }
}

data class HistoryEntry(val origin: AnswerOrigin, val time: LocalTime)

class AssistantViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as MyAssistantApp).container

    val state: StateFlow<AssistantState> = container.orchestrator.state
    val approval = container.orchestrator.approval
    val liveTranscript = container.orchestrator.liveTranscript
    val speechPreferences = container.settings.speechPreferences

    suspend fun offlineVoices(preferences: SpeechPreferences) = container.voicePlayback.offlineVoices(preferences.locale())

    suspend fun saveSpeechPreferences(preferences: SpeechPreferences) =
        container.settings.setSpeechPreferences(preferences)

    val internetLookups: StateFlow<InternetLookups> = container.settings.internetLookups
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), InternetLookups.OFF)
    val homeCity: StateFlow<String> = container.settings.homeCity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")
    val idleTimeoutMs: StateFlow<Long> = container.settings.idleTimeoutMs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsStore.DEFAULT_IDLE_TIMEOUT_MS)

    private val _transcript = MutableStateFlow<List<TranscriptEntry>>(emptyList())
    val transcript: StateFlow<List<TranscriptEntry>> = _transcript
    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history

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
            container.orchestrator.events.collect { event ->
                when (event) {
                    is AssistantEvent.Heard ->
                        addEntry(TranscriptEntry(TranscriptEntry.Kind.HEARD, event.text))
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
                        if (response.pending == null && response.needsPermission == null) {
                            _history.value = (listOf(HistoryEntry(response.origin, LocalTime.now())) + _history.value).take(50)
                        }
                    }
                    is AssistantEvent.PermissionNeeded ->
                        _permissionRequest.value = event.permission
                }
            }
        }
    }

    fun onTalk() = container.orchestrator.onTalk()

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

    /** Forward the result to the turn that requested the permission. */
    fun onPermissionResult(granted: Boolean) {
        val permission = _permissionRequest.value ?: return
        _permissionRequest.value = null
        container.orchestrator.onPermissionResult(permission, granted)
    }

    private fun addEntry(entry: TranscriptEntry) {
        _transcript.value = (_transcript.value + entry).takeLast(100)
    }
}
