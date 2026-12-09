package com.example.myassistant.nlu

import java.io.File
import java.util.Locale

/**
 * Lightweight pure-Kotlin BERT / MiniLM / BGE WordPiece tokenizer for Phase 2 ONNX NLU.
 * Reads a standard HuggingFace `vocab.txt` (one token per line) and produces fixed-length
 * `input_ids`, `attention_mask`, and `token_type_ids` with zero external tokenizer dependencies.
 */
class WordPieceTokenizer(
    private val vocab: Map<String, Long>,
    private val maxLength: Int = 64,
) {
    data class Encoded(
        val inputIds: LongArray,
        val attentionMask: LongArray,
        val tokenTypeIds: LongArray,
    )

    private val clsId: Long = vocab["[CLS]"] ?: 101L
    private val sepId: Long = vocab["[SEP]"] ?: 102L
    private val unkId: Long = vocab["[UNK]"] ?: 100L

    fun encode(text: String): Encoded {
        val tokens = ArrayList<Long>(maxLength.coerceAtMost(32))
        tokens.add(clsId)

        val words = basicTokenize(text)
        for (word in words) {
            if (tokens.size >= maxLength - 1) break
            val pieces = wordPiece(word)
            for (id in pieces) {
                if (tokens.size >= maxLength - 1) break
                tokens.add(id)
            }
        }
        tokens.add(sepId)

        val len = tokens.size
        val inputIds = LongArray(len) { tokens[it] }
        val attentionMask = LongArray(len) { 1L }
        val tokenTypeIds = LongArray(len) { 0L }
        return Encoded(inputIds, attentionMask, tokenTypeIds)
    }

    private fun basicTokenize(text: String): List<String> {
        val lower = text.lowercase(Locale.ROOT).trim()
        if (lower.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        val current = StringBuilder()
        for (ch in lower) {
            when {
                ch.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        out.add(current.toString())
                        current.setLength(0)
                    }
                }
                ch.isLetterOrDigit() -> current.append(ch)
                else -> {
                    if (current.isNotEmpty()) {
                        out.add(current.toString())
                        current.setLength(0)
                    }
                    out.add(ch.toString())
                }
            }
        }
        if (current.isNotEmpty()) out.add(current.toString())
        return out
    }

    private fun wordPiece(word: String): List<Long> {
        if (word.length > 64) return listOf(unkId)
        vocab[word]?.let { return listOf(it) }

        val ids = ArrayList<Long>()
        var start = 0
        while (start < word.length) {
            var end = word.length
            var matched: Long? = null
            while (start < end) {
                val sub = if (start == 0) word.substring(start, end) else "##${word.substring(start, end)}"
                val id = vocab[sub]
                if (id != null) {
                    matched = id
                    break
                }
                end--
            }
            if (matched == null) return listOf(unkId)
            ids.add(matched)
            start = end
        }
        return ids
    }

    companion object {
        fun fromVocabFile(file: File, maxLength: Int = 64): WordPieceTokenizer? {
            if (!file.isFile || !file.canRead() || file.length() == 0L) return null
            val map = HashMap<String, Long>(32_768)
            var idx = 0L
            file.useLines(Charsets.UTF_8) { lines ->
                for (line in lines) {
                    val tok = line.trimEnd('\r', '\n')
                    if (tok.isNotEmpty()) map[tok] = idx
                    idx++
                }
            }
            return if (map.isEmpty()) null else WordPieceTokenizer(map, maxLength)
        }
    }
}
