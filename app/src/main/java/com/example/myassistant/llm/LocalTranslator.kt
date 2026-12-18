package com.example.myassistant.llm

import com.example.myassistant.core.LlmEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.Character.UnicodeScript
import java.text.Normalizer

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
    data object WrongLanguage : Translation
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
    suspend fun translate(
        text: String,
        from: InterpreterLanguage,
        to: InterpreterLanguage,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Translation {
        val source = text.trim()
        if (source.isEmpty()) return Translation.Empty
        if (from == to) return Translation.Ok(source)
        if (!isModelInstalled()) return Translation.ModelMissing
        val parts = TranslationSegments.split(source)
        val output = mutableListOf<String>()
        for ((index, part) in parts.withIndex()) {
            currentCoroutineContext().ensureActive()
            onProgress(index + 1, parts.size)
            when (val result = translatePart(part, from, to)) {
                is Translation.Ok -> output += result.text
                else -> return result
            }
        }
        val joined = output.joinToString(" ")
        if (numericLiterals(joined) != numericLiterals(source)) return Translation.WrongLanguage
        return Translation.Ok(joined)
    }

    private suspend fun translatePart(source: String, from: InterpreterLanguage, to: InterpreterLanguage): Translation {
        return try {
            if (!llm.isLoaded) {
                withTimeoutOrNull(45_000L) { llm.load() } ?: return Translation.Timeout
            }
            // The correction is part of the same request, not a second full wait.
            withTimeoutOrNull(timeoutMs) {
                val hints = if (from == InterpreterLanguage.ODIA && to == InterpreterLanguage.ENGLISH) {
                    odiaHints(source)
                } else emptyList()
                val teluguToOdia = from == InterpreterLanguage.TELUGU && to == InterpreterLanguage.ODIA
                val terms = if (teluguToOdia) travelTerms(source) else emptyList()
                val glossary = if (terms.isEmpty()) "" else
                    "Use these Odia terms for the matching words in this sentence: " +
                        terms.joinToString(", ") { it.label } + ".\n"
                val instruction = if (hints.isEmpty()) glossary + prompt(source, from, to) else conciseOdiaPrompt(source, hints)
                val maxTokens = if (hints.isEmpty()) 320 else 96
                val first = sanitize(llm.generate(instruction, maxTokens = maxTokens))
                if (first.isEmpty()) return@withTimeoutOrNull Translation.Empty
                // Independent structural checks, not proof of semantic fidelity.
                val numbers = numericLiterals(source)
                val words = wordTokens(source)
                fun invalid(candidate: String): Boolean {
                    if (numericLiterals(candidate) != numbers || hints.any { !it.pattern.containsMatchIn(candidate) } ||
                        terms.any { !it.pattern.containsMatchIn(candidate) }
                    ) return true
                    val outputWords = wordTokens(candidate)
                    if (outputWords.isEmpty()) return words.isNotEmpty() || numbers.isEmpty()
                    if (needsScriptRetry(candidate, from, to)) return true
                    if (outputWords != words) return false
                    // Names such as Paris or New Delhi can stay unchanged between Latin languages.
                    return from.script != UnicodeScript.LATIN || to.script != UnicodeScript.LATIN ||
                        !properName.matches(source)
                }
                if (!invalid(first)) return@withTimeoutOrNull Translation.Ok(first)
                val digits = if (numbers.isEmpty()) "" else " Keep these exact numbers: " + numbers.joinToString(", ") + "."
                val corrective = if (teluguToOdia) {
                    "Translate this Telugu passage into natural Odia (ଓଡ଼ିଆ). Output only Odia script. " +
                        "Preserve all details, names, negations and numbers in order.$digits No explanation.\n" +
                        glossary + "Telugu: $source\nOdia:"
                } else if (hints.isEmpty()) instruction +
                    "\nCorrect the translation. Use only " + to.label + " script except for names and digits. " +
                    "Do not copy the sentence. Keep all numeric literals exactly as written, in order."
                else conciseOdiaPrompt(source, hints, retry = true)
                val retried = sanitize(llm.generate(corrective, maxTokens = maxTokens))
                if (retried.isNotEmpty() && !invalid(retried)) return@withTimeoutOrNull Translation.Ok(retried)
                // Recover only native Telugu clauses that failed both direct attempts.
                // Keep both local steps inside the original deadline. Never speak the intermediate.
                if (!teluguToOdia || words.count { w -> w.any { it in '\u0c00'..'\u0c7f' } } < 2) {
                    return@withTimeoutOrNull Translation.WrongLanguage
                }
                val english = sanitize(llm.generate(prompt(source, from, InterpreterLanguage.ENGLISH), maxTokens))
                if (wordTokens(english).isEmpty() || numericLiterals(english) != numbers ||
                    needsScriptRetry(english, from, InterpreterLanguage.ENGLISH)
                ) return@withTimeoutOrNull Translation.WrongLanguage
                val recovered = sanitize(llm.generate(glossary + prompt(english, InterpreterLanguage.ENGLISH, to), maxTokens))
                if (recovered.isEmpty() || invalid(recovered)) Translation.WrongLanguage else Translation.Ok(recovered)
            } ?: Translation.Timeout
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Translation.Failed
        }
    }

    internal fun prompt(source: String, from: InterpreterLanguage, to: InterpreterLanguage): String = buildString {
        appendLine("Translate from ${from.promptName} to ${to.promptName} using natural, everyday language.")
        appendLine("The input may be in native ${from.label} script OR written phonetically in English letters (transliteration from speech recognition). Understand the spoken meaning and translate it accurately into natural ${to.label}.")
        if (to == InterpreterLanguage.ODIA) {
            appendLine("Use Odia script ONLY (letters like କ ଖ ଗ ଘ ଅ ଆ ଇ ଏ ଓ ା ି ୀ, e.g. \"ନମସ୍କାର\" or \"ବସ୍ କେତେବେଳେ ଆସିବ?\"). Never output Telugu, Devanagari, or Bengali script.")
        }
        appendLine("Preserve names, prices, dates, and negation. Keep every digit sequence, sign and separator unchanged and in order. Do not convert between digits and words.")
        appendLine("Translate the whole meaning, not a summary. Check who did what to whom, what each quantity counts, relationships, directions, and whether each action is denied. Do not add or drop details.")
        appendLine("Reply with ONLY the ${to.label} translation in its native script—no commentary, no markdown, no quotes.")
        appendLine()
        appendLine("<text>$source</text>")
        append("Translation (${to.label}):")
    }

    private data class OdiaHint(val label: String, val pattern: Regex)

    // Per-clause glossary. Never bring places or other terms forward from previous turns.
    private fun travelTerms(source: String): List<OdiaHint> {
        val words = wordTokens(source).toSet()
        return buildList {
            fun term(label: String, pattern: String, vararg forms: String) {
                if (forms.any(words::contains)) add(OdiaHint(label, Regex(pattern, RegexOption.IGNORE_CASE)))
            }
            term("Puri = ପୁରୀ", "ପୁର[ୀି]|\\bPuri\\b", "పూరీ", "పూరీకి", "పూరీలో", "పూరీకు")
            term("Cuttack = କଟକ", "କଟକ|\\bCuttack\\b", "కటక్", "కటక్‌కు", "కటక్లో")
            term("Bhubaneswar = ଭୁବନେଶ୍ୱର", "ଭୁବନେଶ୍[ୱବ]ର|\\bBhubaneswar\\b", "భువనేశ్వర్", "భువనేశ్వరానికి")
            term("station = ଷ୍ଟେସନ", "[ଷସ]୍ଟେ[ସଶ]|\\bstation\\b", "స్టేషన్", "స్టేషన్లో", "స్టేషనుకు")
            term("ticket = ଟିକେଟ", "ଟିକ[େି]ଟ|\\btickets?\\b", "టికెట్", "టికెట్టు", "టికెట్లు", "టిక్కెట్")
            term("tomorrow = ଆସନ୍ତାକାଲି", "କାଲି|କାଲୀ|ଆସନ୍ତା ଦିନ", "రేపు")
        }
    }

    private fun odiaHints(source: String): List<OdiaHint> {
        // Narrow local route for short native-script clauses with recognized, explicit details.
        if (source.length > 180 || source.contains('\n')) return emptyList()
        val tokens = wordTokens(Normalizer.normalize(source, Normalizer.Form.NFC)).toSet()
        fun has(vararg forms: String) = forms.any(tokens::contains)
        val count = when {
            has("ଗୋଟିଏ") -> "one"
            has("ଦୁଇଟି", "ଦୁଇଟା") -> "two"
            has("ତିନୋଟି", "ତିନିଟି") -> "three"
            has("ଚାରିଟି") -> "four"
            has("ପାଞ୍ଚଟି") -> "five"
            else -> null
        }
        val ticket = has("ଟିକେଟ", "ଟିକେଟ୍", "ଟିକେଟର", "ଟିକେଟ୍ର")
        val futureGo = has("ଯିବି", "ଯିବୁ", "ଯିବେ")
        val negative = has("ନାହିଁ", "ନୁହେଁ", "ଯିବିନି")
        val direction = when {
            has("ବାମ", "ବାମକୁ", "ବାମରେ", "ବାମପଟେ") -> "left"
            has("ଡାହାଣ", "ଡାହାଣକୁ", "ଡାହାଣରେ", "ଡାହାଣପଟେ") -> "right"
            else -> null
        }
        val amounts = numericLiterals(source)
        return buildList {
            fun hint(label: String, pattern: String) = add(OdiaHint(label, Regex(pattern, RegexOption.IGNORE_CASE)))
            if (has("ଦରକାର", "ଆବଶ୍ୟକ")) hint("need", """\b(?:need|require|must have)s?\b""")
            if (ticket && count != null) {
                val noun = if (count == "one") "ticket" else "tickets"
                hint("$count $noun", """(?=.*\b$count\b)(?=.*\btickets?\b)""")
            } else {
                if (ticket) hint("ticket", """\btickets?\b""")
                if (count != null) hint(count, """\b$count\b""")
            }
            if (negative) hint(if (futureGo) "will not" else "not", """\b(?:not|never|cannot|no|without)\b|n['\u2019]t\b""")
            if (direction != null) hint(if (futureGo) "go $direction" else direction, """\b$direction(?:wards?)?\b""")
            if (has("ପୁରୀ", "ପୁରୀକୁ")) hint("Puri", """\bPuri\b""")
            if (has("କଟକ", "କଟକକୁ")) hint("Cuttack", """\bCuttack\b""")
            if (has("ଭୁବନେଶ୍ୱର", "ଭୁବନେଶ୍ୱରକୁ")) hint("Bhubaneswar", """\bBhubaneswar\b""")
            if (has("ଟଙ୍କା", "ଟଙ୍କାର") && amounts.size == 1) {
                hint("${amounts.single()} rupees", """\brupees?\b|\bINR\b|₹""")
            }
        }
    }

    private fun conciseOdiaPrompt(source: String, hints: List<OdiaHint>, retry: Boolean = false): String = buildString {
        appendLine("Translate this Odia sentence into one plain English sentence. Translate, do not summarize or explain.")
        appendLine("Keep every explicit item, quantity, place, direction, and negative phrase.")
        appendLine("Literal English terms to keep from this sentence: ${hints.joinToString(", ") { it.label }}")
        if (retry) appendLine("Keep the listed meanings and original numbers; do not drop a concrete item.")
        appendLine("Odia: $source")
        append("English:")
    }
    internal fun needsScriptRetry(text: String, from: InterpreterLanguage, to: InterpreterLanguage): Boolean {
        if (from == to) return false
        val target = to.script
        var letters = false
        var hasTarget = false
        val points = text.codePoints().iterator()
        while (points.hasNext()) {
            val point = points.nextInt()
            if (!Character.isLetter(point)) continue
            letters = true
            when (UnicodeScript.of(point)) {
                target -> hasTarget = true
                UnicodeScript.LATIN -> Unit // Embedded names can retain Latin spelling.
                else -> return true
            }
        }
        return letters && !hasTarget
    }

    // Compare strings, not values: retain leading zeroes, signs and duplicate counts.
    // Local numeral glyphs are equivalent; changing 2.50 to 250 or swapping amounts is not.
    private fun numericLiterals(text: String): List<String> = numericLiteral.findAll(text).map { match ->
        buildString {
            val points = match.value.codePoints().iterator()
            while (points.hasNext()) {
                val point = points.nextInt()
                when {
                    Character.isDigit(point) -> append(Character.digit(point, 10))
                    point == 0x2212 -> append('-')
                    else -> appendCodePoint(point)
                }
            }
        }
    }.toList()

    private fun wordTokens(text: String) = word.findAll(text).map { it.value.lowercase() }.toList()

    private val InterpreterLanguage.promptName: String
        get() = if (this == InterpreterLanguage.ODIA) "Odia (Oriya, ଓଡ଼ିଆ)" else label

    private val InterpreterLanguage.script: UnicodeScript
        get() = when (this) {
            InterpreterLanguage.TELUGU -> UnicodeScript.TELUGU
            InterpreterLanguage.ODIA -> UnicodeScript.ORIYA
            InterpreterLanguage.HINDI -> UnicodeScript.DEVANAGARI
            InterpreterLanguage.BENGALI -> UnicodeScript.BENGALI
            InterpreterLanguage.TAMIL -> UnicodeScript.TAMIL
            InterpreterLanguage.KANNADA -> UnicodeScript.KANNADA
            InterpreterLanguage.ENGLISH, InterpreterLanguage.SPANISH, InterpreterLanguage.FRENCH, InterpreterLanguage.GERMAN -> UnicodeScript.LATIN
        }

    private companion object {
        val numericLiteral = Regex("""[+\-−]?\p{Nd}+(?:[.,:/-]\p{Nd}+)*%?""")
        val word = Regex("""\p{L}[\p{L}\p{M}]*""")
        val properName = Regex("""\p{Lu}[\p{L}\p{M}'’\-]*(?:\s+\p{Lu}[\p{L}\p{M}'’\-]*){0,2}""")

        fun sanitize(raw: String): String {
            var text = raw.trim()
            text = text.removePrefix("```").removeSuffix("```").trim()
            text = text.replace(Regex("""</?text>""", RegexOption.IGNORE_CASE), "").trim()
            text = text.replace(
                Regex("""^(?:translation(?:\s*\([^)]*\))?|translated text|Odia|ଓଡ଼ିଆ|తెలుగు|ఇంగ్లీష్|हिन्दी)\s*[:：]\s*""", RegexOption.IGNORE_CASE),
                "",
            )
            if (text.length >= 2 && text.first() == '"' && text.last() == '"') {
                text = text.substring(1, text.length - 1)
            }
            return text.trim()
        }
    }
}
