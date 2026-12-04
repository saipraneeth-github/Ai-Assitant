package com.example.myassistant.llm

import com.example.myassistant.core.LlmEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Interpreter languages. Text uses Gemma, and microphone and playback availability depend on Android.
 */
enum class InterpreterLanguage(val tag: String, val label: String, val nativeLabel: String) {
    TELUGU("te-IN", "Telugu", "తెలుగు"),
    ENGLISH("en-IN", "English", "English"),
    ODIA("or-IN", "Odia", "ଓଡ଼ିଆ"),
    HINDI("hi-IN", "Hindi", "हिन्दी"),
    BENGALI("bn-IN", "Bengali", "বাংলা"),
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
 * Translates text locally with Gemma. Input can be in native script or transliterated.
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
        Translate from ${from.promptName} to ${to.promptName} using natural, everyday language.
        The input may be in native ${from.label} script OR written phonetically in English letters (transliteration from speech recognition). Understand the spoken meaning and translate it accurately into natural ${to.label}.
        Preserve names, prices, dates, and negation. Keep every number exact.
        Reply with ONLY the ${to.label} translation in its native script—no commentary, no markdown, no quotes.

        <text>$source</text>
        Translation (${to.label}):
    """.trimIndent()

    private val InterpreterLanguage.promptName: String
        get() = if (this == InterpreterLanguage.ODIA) "Odia (Oriya, ଓଡ଼ିଆ)" else label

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
