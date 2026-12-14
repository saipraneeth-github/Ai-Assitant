package com.example.myassistant.ui

import com.example.myassistant.llm.LensResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** Captured before opening the picker. Only the original selection may receive this input or result. */
internal class LensTurn(
    private val chat: ChatTimeline,
    val prompt: String,
    val saveToSecondBrain: Boolean,
) {
    // The session ID alone cannot distinguish two empty chats or a switch away and back.
    private val generation = chat.selectionGeneration.value
    val isCurrent: Boolean get() = chat.selectionGeneration.value == generation

    private suspend fun ensureCurrent() {
        currentCoroutineContext().ensureActive()
        if (!isCurrent) throw CancellationException("Chat selection changed")
    }

    /** Called on the same main dispatcher as chat selection, with no suspension before append. */
    suspend fun appendEntry(entry: TranscriptEntry) {
        ensureCurrent()
        chat.append(entry)
    }

    suspend fun run(
        analyze: suspend LensTurn.() -> LensResult,
        onSelectionLost: () -> Unit = {},
        deliver: suspend LensTurn.(LensResult) -> Unit,
    ): Unit = coroutineScope {
        ensureCurrent()
        val owner = currentCoroutineContext().job
        val selectionWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
            chat.selectionGeneration.first { it != generation }
            onSelectionLost()
            owner.cancel()
        }
        try {
            val result = analyze()
            // A blocking decoder may finish before the cancellation observer gets scheduled.
            ensureCurrent()
            deliver(result)
        } finally {
            selectionWatcher.cancel()
        }
    }
}

/** UI ownership ends on navigation even when a native call is still draining. */
internal class LensProgress {
    private var owner: LensTurn? = null
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    val isBusy: Boolean get() = owner?.isCurrent == true

    suspend fun run(
        turn: LensTurn,
        analyze: suspend LensTurn.() -> LensResult,
        deliver: suspend LensTurn.(LensResult) -> Unit,
    ) {
        if (isBusy || !turn.isCurrent) return
        owner = turn
        _busy.value = true
        fun release() {
            if (owner !== turn) return
            owner = null
            _busy.value = false
        }
        try {
            turn.run(analyze, ::release, deliver)
        } finally {
            release()
        }
    }
}
