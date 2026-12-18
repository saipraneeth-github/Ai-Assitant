package com.example.myassistant.ui

import com.example.myassistant.core.AssistantEvent
import com.example.myassistant.data.ChatEdit
import com.example.myassistant.data.ChatHistoryFull
import com.example.myassistant.data.ChatHistoryStore
import com.example.myassistant.data.SavedChatMessage
import com.example.myassistant.data.SavedChatSession
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val CHAT_FULL =
    "Chat not saved: all 100 slots are protected. Free a slot in Memory, then send another message to save this chat."

/** App-owned transcript and saves. A screen may be destroyed while the app's turn finishes. */
internal class ChatTimeline(
    private val store: ChatHistoryStore,
    private val scope: CoroutineScope,
    private val interruptTurn: () -> Unit,
    private val clearContext: () -> Unit,
    private val hydrateContext: (List<Pair<String, String>>) -> Unit,
    private val invalidateIndex: () -> Unit = {},
) {
    private val writes = Mutex()
    private val _transcript = MutableStateFlow<List<TranscriptEntry>>(emptyList())
    val transcript = _transcript.asStateFlow()
    private val _sessions = MutableStateFlow<List<SavedChatSession>>(emptyList())
    val sessions = _sessions.asStateFlow()
    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId = _activeSessionId.asStateFlow()
    // An unsaved chat has no ID yet. Switching between two such chats must still invalidate its draft.
    private val _selectionGeneration = MutableStateFlow(0L)
    val selectionGeneration = _selectionGeneration.asStateFlow()
    private val _problem = MutableStateFlow<String?>(null)
    val problem = _problem.asStateFlow()
    private var selectionChanged = false

    init {
        scope.launch {
            writes.withLock {
                try {
                    val stored = store.loadSessions()
                    _sessions.value = stored
                    if (!selectionChanged) stored.firstOrNull { !it.archived }?.let(::restore)
                } catch (_: IOException) {
                    _problem.value = "Couldn't read saved chats."
                }
            }
        }
    }

    /** Start receiving before the orchestrator is returned to callers. Call once. */
    fun bind(events: SharedFlow<AssistantEvent>) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            events.collect { event ->
                when (event) {
                    is AssistantEvent.Heard -> append(TranscriptEntry(TranscriptEntry.Kind.HEARD, event.text))
                    is AssistantEvent.Responded -> {
                        val reply = event.response
                        append(TranscriptEntry(
                            kind = TranscriptEntry.Kind.RESPONDED,
                            text = reply.display,
                            keyPoints = reply.keyPoints,
                            sources = reply.sources,
                            lookupSuggestion = reply.lookupSuggestion,
                            origin = reply.origin,
                            panel = reply.panel,
                            sessionOnly = reply.sessionOnly,
                        ))
                    }
                    is AssistantEvent.PermissionNeeded -> Unit
                }
            }
        }
    }

    fun clearProblem() { _problem.value = null }

    fun startNew() {
        _selectionGeneration.value++
        selectionChanged = true
        interruptTurn()
        clearContext()
        _activeSessionId.value = null
        _transcript.value = emptyList()
    }

    fun open(sessionId: String) {
        val selected = _sessions.value.firstOrNull { it.id == sessionId } ?: return
        interruptTurn()
        restore(selected)
    }

    fun edit(sessionId: String, edit: ChatEdit) {
        write("Couldn't update that saved chat.") {
            _sessions.value = store.editSession(sessionId, edit)
            if (edit is ChatEdit.Archive && edit.archived && _activeSessionId.value == sessionId) {
                startNew()
            }
            invalidateIndex()
        }
    }

    fun delete(sessionId: String) {
        if (_activeSessionId.value == sessionId) startNew()
        write("Couldn't delete that saved chat.") {
            _sessions.value = store.deleteSession(sessionId)
            invalidateIndex()
            if (_activeSessionId.value == sessionId) startNew()
        }
    }

    fun clear() {
        startNew()
        write("Couldn't clear saved chats.") {
            store.clearAll()
            invalidateIndex()
            if (_sessions.value.any { it.id == _activeSessionId.value }) startNew()
            _sessions.value = emptyList()
        }
    }

    fun append(entry: TranscriptEntry) {
        selectionChanged = true
        val id = _activeSessionId.value ?: UUID.randomUUID().toString().also { _activeSessionId.value = it }
        val updated = (_transcript.value + entry).takeLast(2_000)
        _transcript.value = updated
        write("Couldn't save this chat to local storage.") {
            val saved = store.saveWithRetention(id, updated.filterNot { it.sessionOnly }.map { it.toSavedMessage() })
            _sessions.value = saved.sessions
            if (saved.replacedOldest) {
                _problem.value = "100-chat limit reached. The oldest chat that wasn't pinned or archived was replaced."
            } else if (_problem.value == CHAT_FULL) {
                _problem.value = null
            }
            invalidateIndex()
        }
    }

    private fun write(error: String, operation: suspend () -> Unit) {
        scope.launch {
            writes.withLock {
                try {
                    operation()
                } catch (_: ChatHistoryFull) {
                    _problem.value = CHAT_FULL
                } catch (_: IOException) {
                    _problem.value = error
                }
            }
        }
    }

    private fun restore(session: SavedChatSession) {
        _selectionGeneration.value++
        selectionChanged = true
        _activeSessionId.value = session.id
        val restored = session.messages.map { it.toTranscriptEntry() }
        _transcript.value = restored
        val turns = mutableListOf<Pair<String, String>>()
        var previousQuestion: String? = null
        for (entry in restored) {
            if (entry.kind == TranscriptEntry.Kind.HEARD) {
                previousQuestion = entry.text
            } else {
                previousQuestion?.let { turns.add(it to entry.text) }
                previousQuestion = null
            }
        }
        // Saved turns are context, never a source of repeatable commands from the previous chat.
        clearContext()
        hydrateContext(turns)
    }

    private fun TranscriptEntry.toSavedMessage() = SavedChatMessage(
        isUser = kind == TranscriptEntry.Kind.HEARD,
        text = text,
        timestampMs = timestampMs,
        origin = origin,
        panel = panel,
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
        panel = panel,
        timestampMs = timestampMs,
    )
}
