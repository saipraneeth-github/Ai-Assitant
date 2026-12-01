package com.example.myassistant.llm

import com.example.myassistant.core.LlmEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Languages the interpreter can capture and speak. Add locales here as voices become available. */
enum class InterpreterLanguage(val tag: String, val label: String, val nativeLabel: String) {
    ENGLISH("en-IN", "English", "English"),
    TELUGU("te-IN", "Telugu", "తెలుగు"),
}

/** A two-speaker conversation pair. The selector can offer more pairs later without UI changes. */
data class LanguagePair(val a: InterpreterLanguage, val b: InterpreterLanguage) {
    fun other(language: InterpreterLanguage): InterpreterLanguage = if (language == a) b else a
}

sealed interface Translation {
    data class Ok(val text: String) : Translation
    data object Timeout : Translation
    data object Empty : Translation
    data object ModelMissing : Translation
    data object Failed : Translation
}

/**
 * Fully offline translation on the local model (T-079). A concise translation-only prompt that
 * preserves names, prices, dates, and negation; no commentary or markdown. Cancellation of the
 * calling coroutine stops generation; a watchdog timeout bounds a stuck engine. No cloud APIs.
 */
class LocalTranslator(
    private val llm: LlmEngine,
    private val isModelInstalled: () -> Boolean,
    private val timeoutMs: Long = 25_000L,
) {
    suspend fun translate(text: String, from: InterpreterLanguage, to: InterpreterLanguage): Translation {
        val source = text.trim()
        if (source.isEmpty()) return Translation.Empty
        if (from == to) return Translation.Ok(source)
        if (!isModelInstalled()) return Translation.ModelMissing
        return try {
            val output = withTimeoutOrNull(timeoutMs) { llm.generate(prompt(source, from, to), maxTokens = 300) }
                ?: return Translation.Timeout
            val cleaned = sanitize(output)
            if (cleaned.isEmpty()) Translation.Empty else Translation.Ok(cleaned)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Translation.Failed
        }
    }

    internal fun prompt(source: String, from: InterpreterLanguage, to: InterpreterLanguage): String = """
        Translate from ${from.label} to ${to.label}.
        Preserve names, prices, dates, and negation exactly. Do not add or remove facts.
        Output ONLY the translation: no commentary, no markdown, no quotes.

        <text>
        $source
        </text>
    """.trimIndent()

    private companion object {
        fun sanitize(raw: String): String {
            var text = raw.trim()
            text = text.removePrefix("```").removeSuffix("```").trim()
            text = text.replace(Regex("""^(?:translation|translated text|తెలుగు|ఇంగ్లీష్)\s*[:：]\s*""", RegexOption.IGNORE_CASE), "")
            if (text.length >= 2 && text.first() == '"' && text.last() == '"') text = text.substring(1, text.length - 1)
            return text.trim()
        }
    }
}
