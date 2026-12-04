package com.example.myassistant.voice

import java.text.Normalizer
import org.json.JSONObject

internal class IndicVoiceText(vocab: JSONObject, private val language: String) {
    private val blank = vocab.getBoolean("add_blank")
    private val tokens = vocab.getJSONArray("symbols").let { symbols ->
        (0 until symbols.length()).associate { index -> symbols.getString(index) to index.toLong() }
    }

    init {
        require(vocab.getString("mode") == "chr")
        require(language != "en" || vocab.optString("en_mode") == "chr")
    }

    fun encode(text: String): List<LongArray> {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
            .replace('’', '\'').replace('“', '"').replace('”', '"')
        val spoken = NUMBER.replace(normalized) { match ->
            val digits = match.value.filter { it.isDigit() }.map { it.digitToInt() }
            digits.joinToString(" ", " ", " ") { digit -> DIGITS.getValue(language)[digit] }
        }
        return spoken.split(SENTENCE_END).flatMap { it.trim().chunked(MAX_CHARS) }.mapNotNull { chunk ->
            val ids = chunk.mapNotNull { char ->
                tokens[if (char.isWhitespace()) "c: " else "c:$char"]
            }
            if (ids.isEmpty()) null
            else if (!blank) ids.toLongArray()
            else LongArray(2 * ids.size + 1).also { padded ->
                ids.forEachIndexed { index, id -> padded[index * 2 + 1] = id }
            }
        }
    }

    private companion object {
        const val MAX_CHARS = 120
        val NUMBER = Regex("""\p{Nd}+(?:,\p{Nd}+)*""")
        val SENTENCE_END = Regex("""(?<=[.!?।])\s+|\n+""")
        // Read digits individually to preserve prices, times, and identifiers.
        val DIGITS = mapOf(
            "or" to "ଶୂନ ଏକ ଦୁଇ ତିନି ଚାରି ପାଞ୍ଚ ଛଅ ସାତ ଆଠ ନଅ".split(' '),
            "bn" to "শূন্য এক দুই তিন চার পাঁচ ছয় সাত আট নয়".split(' '),
            "hi" to "शून्य एक दो तीन चार पाँच छह सात आठ नौ".split(' '),
            "te" to "సున్నా ఒకటి రెండు మూడు నాలుగు ఐదు ఆరు ఏడు ఎనిమిది తొమ్మిది".split(' '),
            "ta" to "பூஜ்ஜியம் ஒன்று இரண்டு மூன்று நான்கு ஐந்து ஆறு ஏழு எட்டு ஒன்பது".split(' '),
            "kn" to "ಸೊನ್ನೆ ಒಂದು ಎರಡು ಮೂರು ನಾಲ್ಕು ಐದು ಆರು ಏಳು ಎಂಟು ಒಂಬತ್ತು".split(' '),
            "ml" to "പൂജ്യം ഒന്ന് രണ്ട് മൂന്ന് നാല് അഞ്ച് ആറ് ഏഴ് എട്ട് ഒൻപത്".split(' '),
            "en" to "zero one two three four five six seven eight nine".split(' '),
        )
    }
}
