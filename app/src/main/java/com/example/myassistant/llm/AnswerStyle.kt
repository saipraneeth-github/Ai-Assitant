package com.example.myassistant.llm

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Request-local settings. Unrelated model work (especially translation and tools) keeps its defaults. */
internal class AnswerStyle private constructor(
    val topK: Int, val topP: Double, val temperature: Double,
    val tokens: Int, val instruction: String,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<AnswerStyle> {
        val grounded = AnswerStyle(20, 0.85, 0.18, 256, "")
        val concise = AnswerStyle(32, 0.9, 0.35, 224,
            "Lead with the answer. Give one useful reason or example if helpful. Keep it to 1-3 short sentences.")
        val detailed = AnswerStyle(32, 0.9, 0.35, 512,
            "Start with the conclusion, then give the requested steps or explanation and a concrete example.")
        val creative = AnswerStyle(40, 0.95, 0.72, 448,
            "Write the requested content directly. Follow its tone, format and length. No introductory commentary.")
        private val detail = Regex("""(?i)\b(in detail|detailed|step[ -]by[ -]step|walk me through|elaborate|explain fully)\b""")
        fun forChat(question: String, writing: Boolean) = when {
            writing -> creative
            detail.containsMatchIn(question) -> detailed
            else -> concise
        }
    }
}
