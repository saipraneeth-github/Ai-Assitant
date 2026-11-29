package com.example.myassistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AssistantEvent
import com.example.myassistant.core.AssistantMode
import com.example.myassistant.core.AssistantState
import com.example.myassistant.core.Source
import com.example.myassistant.voice.AndroidSttEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

    init {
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

    /** Called by the permission helper. After granting, automatically retry the turn (T-013). */
    fun onPermissionResult(granted: Boolean) {
        _permissionRequest.value = null
        if (granted) container.orchestrator.onTrigger()
    }

    private fun addEntry(entry: TranscriptEntry) {
        _transcript.value = (_transcript.value + entry).takeLast(100)
    }
}
