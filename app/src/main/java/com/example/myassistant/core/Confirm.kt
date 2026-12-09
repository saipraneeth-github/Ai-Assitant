package com.example.myassistant.core

object YesNo {
    private val yes = setOf(
        "yes", "yeah", "yep", "yup", "sure", "ok", "okay", "confirm", "go ahead",
        "yes please", "okay yes", "yes go ahead", "okay go ahead", "yes do it", "please do it",
        "do it", "send it", "send", "call", "call him", "call her", "go", "proceed",
        "haan", "haa", "yes yes", "ok ok", "okay okay",
    )
    private val yesLead = Regex("""^(?:yes|yeah|yep|yup|sure|ok|okay|confirm|definitely|absolutely|affirmative|send|call|proceed|haan)\b""")
    private val no = setOf("no", "nope", "nah", "cancel", "stop", "don't", "dont", "never mind")
    private val rejection = Regex("""\b(?:no|nope|nah|cancel|stop|don't|dont|do not|never mind)\b""")

    fun isYes(text: String): Boolean = text in yes || (yesLead.containsMatchIn(text) && !isNo(text))
    internal fun isNo(text: String): Boolean = rejection.containsMatchIn(text)
    internal fun isStandaloneReply(text: String): Boolean =
        text in yes || text in no || text in setOf("no thanks", "no thank you", "cancel that", "do not")
}

/** Executes an action only after a clear approval. An unclear reply gets one retry. */
class Confirm private constructor(
    private val onYes: suspend () -> AssistantResponse,
    private val onNo: AssistantResponse,
    private val allowClarification: Boolean,
) : PendingAction {
    constructor(
        onYes: suspend () -> AssistantResponse,
        onNo: AssistantResponse = AssistantResponse(Spoken.CANCELLED),
    ) : this(onYes, onNo, true)

    override suspend fun onReply(reply: Utterance): AssistantResponse = when {
        YesNo.isYes(reply.text) -> onYes()
        YesNo.isNo(reply.text) || !allowClarification -> onNo
        else -> AssistantResponse("Please say yes to confirm or no to cancel.",
            pending = Confirm(onYes, onNo, false))
    }
}
