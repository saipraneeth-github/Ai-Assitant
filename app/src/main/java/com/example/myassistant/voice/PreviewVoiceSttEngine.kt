package com.example.myassistant.voice

import com.example.myassistant.core.LiveVoiceCapture
import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.SttEngine
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import com.example.myassistant.core.WakeCommandCapture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job

/** Selects one engine before capture; it never reopens the mic after an unsuccessful preview turn. */
internal class PreviewVoiceSttEngine(
    private val legacy: SttEngine,
    private val controller: VoiceTurnController,
    private val previewRequest: suspend () -> SpeechRequest?,
) : SttEngine {
    private class Active(val owner: Job) {
        val finish = CompletableDeferred<Unit>()
        var usesLegacy = false
    }

    private val lock = Any()
    private var active: Active? = null

    override suspend fun listen(): SttResult = listen({}, {})
    override suspend fun listen(onPartial: (String) -> Unit): SttResult = listen(onPartial, {})

    override suspend fun listen(onPartial: (String) -> Unit, onRmsChanged: (Float) -> Unit): SttResult =
        using { turn ->
            val context = currentCoroutineContext()
            val request = if (context[WakeCommandCapture.Key] == null) previewRequest() else null
            context.ensureActive()
            if (request == null) {
                if (!selectLegacy(turn)) SttResult.Failure(SttFailure.NO_MATCH)
                else legacy.listen(onPartial, onRmsChanged)
            } else {
                val mode = if (context[LiveVoiceCapture.Key] == null) VoiceCaptureMode.TAP else VoiceCaptureMode.LIVE
                controller.listen(mode, request, onPartial, onRmsChanged, finishSignal = turn.finish)
            }
        }

    override suspend fun listenForConfirmation(): SttResult = using { turn ->
        if (!selectLegacy(turn)) SttResult.Failure(SttFailure.NO_MATCH)
        else legacy.listenForConfirmation()
    }

    override fun finishListening() {
        synchronized(lock) {
            val turn = active ?: return
            turn.finish.complete(Unit)
            if (active === turn && turn.usesLegacy) legacy.finishListening()
        }
    }

    override fun cancel() {
        // Cancel this use's job, not whichever session a shared backend might own later.
        synchronized(lock) { active?.owner }?.cancel()
    }

    private fun selectLegacy(turn: Active): Boolean = synchronized(lock) {
        if (active !== turn || turn.finish.isCompleted) false else {
            turn.usesLegacy = true
            true
        }
    }

    private suspend fun using(run: suspend (Active) -> SttResult): SttResult = coroutineScope {
        val turn = Active(coroutineContext.job)
        synchronized(lock) {
            if (active != null) return@coroutineScope SttResult.Failure(SttFailure.BUSY)
            active = turn
        }
        try {
            run(turn)
        } finally {
            synchronized(lock) { if (active === turn) active = null }
        }
    }
}
