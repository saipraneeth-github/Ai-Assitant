package com.example.myassistant.llm

import com.example.myassistant.core.LlmEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Languages supported natively by on-device Gemma—no Android language pack downloads required.
 */
enum class InterpreterLanguage(val tag: String, val label: String, val nativeLabel: String) {
    TELUGU("te-IN", "Telugu", "తెలుగు"),
    ENGLISH("en-IN", "English", "English"),
    HINDI("hi-IN", "Hindi", "हिन्दी"),
    TAMIL("ta-IN", "Tamil", "தமிழ்"),
    KANNADA("kn-IN", "Kannada", "ಕನ್ನಡ"),
    SPANISH("es-ES", "Spanish", "Español"),
    FRENCH("fr-FR", "French", "Français"),
    GERMAN("de-DE", "German", "Deutsch"),
}

/** A two-speaker conversation pair. */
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
 * Fully offline AI translation powered directly by on-device Gemma—no Android language packs
 * required. Handles both native script AND phonetic/Romanized speech (e.g. "ela unnavu" -> Telugu
 * to English) so even if Android STT captures speech phonetically, Gemma translates accurately.
 */
class LocalTranslator(
    private val llm: LlmEngine,
    private val isModelInstalled: () -> Boolean,
    private val timeoutMs: Long = 40_000L,
) {
    suspend fun translate(text: String, from: InterpreterLanguage, to: InterpreterLanguage): Translation {
        val source = text.trim()
        if (source.isEmpty()) return Translation.Empty
        if (from == to) return Translation.Ok(source)
        if (!isModelInstalled()) return Translation.ModelMissing
        return try {
            if (!llm.isLoaded) {
                withTimeoutOrNull(45_000L) { llm.load() } ?: return Translation.Timeout
            }
            val output = withTimeoutOrNull(timeoutMs) {
                llm.generate(prompt(source, from, to), maxTokens = 260)
            } ?: return Translation.Timeout
            val cleaned = sanitize(output)
            if (cleaned.isEmpty()) Translation.Empty else Translation.Ok(cleaned)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Translation.Failed
        }
    }

    internal fun prompt(source: String, from: InterpreterLanguage, to: InterpreterLanguage): String = """
        Translate from ${from.label} to ${to.label} using natural, everyday language.
        The input may be in native ${from.label} script OR written phonetically in English letters (transliteration from speech recognition). Understand the spoken meaning and translate it accurately into natural ${to.label}.
        Preserve names, prices, dates, and negation. Keep every number exact.
        Reply with ONLY the ${to.label} translation—no commentary, no markdown, no quotes.

        <text>$source</text>
        Translation (${to.label}):
    """.trimIndent()

    private companion object {
        fun sanitize(raw: String): String {
            var text = raw.trim()
            text = text.removePrefix("```").removeSuffix("```").trim()
            text = text.replace(Regex("""</?text>""", RegexOption.IGNORE_CASE), "").trim()
            text = text.replace(
                Regex("""^(?:translation(?:\s*\([^)]*\))?|translated text|తెలుగు|ఇంగ్లీష్|हिन्दी)\s*[:：]\s*""", RegexOption.IGNORE_CASE),
                "",
            )
            if (text.length >= 2 && text.first() == '"' && text.last() == '"') {
                text = text.substring(1, text.length - 1)
            }
            return text.trim()
        }
    }
}
