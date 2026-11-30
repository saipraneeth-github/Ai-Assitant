package com.example.myassistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AssistantEvent
import com.example.myassistant.core.AssistantMode
import com.example.myassistant.core.AssistantState
import com.example.myassistant.core.LlmException
import com.example.myassistant.core.Source
import com.example.myassistant.llm.ModelCatalog
import com.example.myassistant.llm.ModelInfo
import com.example.myassistant.voice.AndroidSttEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
) {
    enum class Kind { HEARD, RESPONDED }
}

class AssistantViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as MyAssistantApp).container

    val state: StateFlow<AssistantState> = container.orchestrator.state

    /** Current web mode, always shown in the UI (ARCHITECTURE §9). */
    val mode: StateFlow<AssistantMode> = container.settings.mode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AssistantMode.ONLINE)

    private val _transcript = MutableStateFlow<List<TranscriptEntry>>(emptyList())
    val transcript: StateFlow<List<TranscriptEntry>> = _transcript

    /** Non-null while the UI should request this permission (T-013). */
    private val _permissionRequest = MutableStateFlow<String?>(null)
    val permissionRequest: StateFlow<String?> = _permissionRequest

    val usingCloudRecognizer: Boolean
        get() = (container.stt as? AndroidSttEngine)?.usingCloudRecognizer ?: false

    /** Debug: side-load status of the known models (T-051). Refresh after `adb push`. */
    private val _modelStatus = MutableStateFlow<List<ModelStatus>>(emptyList())
    val modelStatus: StateFlow<List<ModelStatus>> = _modelStatus
    private val _modelRun = MutableStateFlow(ModelRun())
    val modelRun: StateFlow<ModelRun> = _modelRun
    private var modelJob: Job? = null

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
            message = if (llm.isLoaded) "Model is busy." else "Model released.",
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
                    is AssistantEvent.Responded ->
                        addEntry(
                            TranscriptEntry(
                                kind = TranscriptEntry.Kind.RESPONDED,
                                text = event.response.display,
                                keyPoints = event.response.keyPoints,
                                sources = event.response.sources,
                            ),
                        )
                    is AssistantEvent.PermissionNeeded ->
                        _permissionRequest.value = event.permission
                }
            }
        }
    }

    /** Talk button: starts a turn, or cancels the running one (toggle). */
    fun onTalk() = container.orchestrator.onTrigger()

    /** Mode chips (T-057): persist the web mode; the [mode] flow updates the UI. */
    fun setMode(mode: AssistantMode) {
        viewModelScope.launch { container.settings.setMode(mode) }
    }

    /** Called by the permission helper. After granting, automatically retry the turn (T-013). */
    fun onPermissionResult(granted: Boolean) {
        _permissionRequest.value = null
        if (granted) container.orchestrator.onTrigger()
    }

    private fun addEntry(entry: TranscriptEntry) {
        _transcript.value = (_transcript.value + entry).takeLast(100)
    }
}
