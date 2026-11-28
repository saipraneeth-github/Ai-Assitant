package com.example.myassistant.core

object YesNo {
    private val yes = setOf("yes", "yeah", "yep", "yup", "sure", "ok", "okay", "confirm", "correct", "please")
    private val no = setOf("no", "nope", "nah", "cancel", "stop", "don't", "dont")

    fun isYes(text: String): Boolean {
        val words = text.split(" ")
        return words.any { it in yes } && words.none { it in no }
    }
}

/** Ask-then-act helper: "Call Mom?" → yes runs onYes, anything else cancels. */
class Confirm(
    private val onYes: suspend () -> AssistantResponse,
    private val onNo: AssistantResponse = AssistantResponse(Spoken.CANCELLED),
) : PendingAction {
    override suspend fun onReply(reply: Utterance): AssistantResponse =
        if (YesNo.isYes(reply.text)) onYes() else onNo
}
