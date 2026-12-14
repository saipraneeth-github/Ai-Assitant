package com.example.myassistant.core

import java.util.concurrent.atomic.AtomicBoolean

object YesNo {
    private val yes = setOf(
        "yes", "yeah", "yep", "yup", "sure", "ok", "okay", "confirm", "go ahead",
        "yes please", "okay yes", "yes go ahead", "okay go ahead", "yes do it", "please do it",
        "do it", "proceed", "definitely", "absolutely", "affirmative",
        "haan", "haa", "yes yes", "ok ok", "okay okay",
    )
    private val no = setOf("no", "nope", "nah", "cancel", "stop", "don't", "dont", "never mind")
    private val rejection = Regex("""\b(?:no|nope|nah|cancel|stop|don't|dont|do not|never mind)\b""")

    fun isYes(text: String): Boolean = text in yes
    internal fun isNo(text: String): Boolean = rejection.containsMatchIn(text)
    internal fun isStandaloneReply(text: String): Boolean =
        text in yes || text in no || text in setOf("no thanks", "no thank you", "cancel that", "do not")
}

/** Executes an action only after a clear approval. An unclear reply gets one retry. */
class Confirm private constructor(
    private val onYes: suspend () -> AssistantResponse,
    private val onNo: AssistantResponse,
    private val allowClarification: Boolean,
    private val routineReplyUsed: AtomicBoolean? = null,
    private val onRoutineStop: (suspend (AssistantResponse) -> AssistantResponse)? = null,
) : PendingAction {
    constructor(
        onYes: suspend () -> AssistantResponse,
        onNo: AssistantResponse = AssistantResponse(Spoken.CANCELLED),
    ) : this(onYes, onNo, true)

    /** Preserves the prompt type, cancellation response and single clarification retry. */
    internal fun guardExecution(run: suspend (suspend () -> AssistantResponse) -> AssistantResponse): Confirm =
        Confirm({ run(onYes) }, onNo, allowClarification, routineReplyUsed, onRoutineStop)

    /** Preserve the approval UI and deadline while consuming each routine decision just once. */
    internal fun forRoutineStep(stopped: suspend (AssistantResponse) -> AssistantResponse): Confirm =
        Confirm(onYes, onNo, allowClarification, AtomicBoolean(), stopped)

    override suspend fun onReply(reply: Utterance): AssistantResponse {
        if (routineReplyUsed?.getAndSet(true) == true) return AssistantResponse("That step is no longer waiting.")
        return when {
            YesNo.isYes(reply.text) -> onYes()
            YesNo.isNo(reply.text) || !allowClarification -> onRoutineStop?.invoke(onNo) ?: onNo
            else -> AssistantResponse("Please say yes to confirm or no to cancel.",
                pending = Confirm(onYes, onNo, false, routineReplyUsed?.let { AtomicBoolean() }, onRoutineStop))
        }
    }
}
