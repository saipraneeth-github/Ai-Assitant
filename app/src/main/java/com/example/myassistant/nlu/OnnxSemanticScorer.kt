package com.example.myassistant.nlu

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import java.io.Closeable
import java.io.File
import java.nio.LongBuffer
import kotlin.math.sqrt

/**
 * Embedding engine contract for Stage 1.5 [SemanticIntentBridge].
 * Implementations return L2-normalized dense sentence vectors.
 */
interface SemanticEmbeddingEngine {
    val isAvailable: Boolean
    val name: String
    fun embed(text: String): FloatArray?
}

/**
 * Phase 2 on-device neural sentence encoder backed by `ai.onnxruntime` (already bundled in APK).
 *
 * Looks for an int8/fp32 MiniLM or BGE ONNX pack in `files/nlu/`:
 * - `model_int8.onnx` or `model_quantized.onnx` or `model.onnx`
 * - `vocab.txt`
 *
 * If the pack is not installed on-device, [isAvailable] returns `false` and [SemanticIntentBridge]
 * falls back seamlessly to Phase 1 TF-IDF with zero memory overhead.
 */
class OnnxSemanticScorer(
    private val modelDir: File,
    private val maxLength: Int = 64,
) : SemanticEmbeddingEngine, Closeable {

    private val lock = Any()

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var tokenizer: WordPieceTokenizer? = null

    @Volatile
    private var failed = false

    override val name: String = "ONNX MiniLM/BGE"

    override val isAvailable: Boolean
        get() = !failed && resolveModelFile() != null && resolveVocabFile() != null

    override fun embed(text: String): FloatArray? {
        if (failed || text.isBlank()) return null
        val (ortSession, tok) = ensureLoaded() ?: return null
        val encoded = tok.encode(text)
        val seqLen = encoded.inputIds.size.toLong()
        val shape = longArrayOf(1L, seqLen)
        val env = OrtEnvironment.getEnvironment()

        return synchronized(lock) {
            if (session !== ortSession) return@synchronized null
            try {
                OnnxTensor.createTensor(env, LongBuffer.wrap(encoded.inputIds), shape).use { idsTensor ->
                    OnnxTensor.createTensor(env, LongBuffer.wrap(encoded.attentionMask), shape).use { maskTensor ->
                        val inputNames = ortSession.inputNames
                        val inputs = HashMap<String, OnnxTensor>(3)
                        inputs["input_ids"] = idsTensor
                        if ("attention_mask" in inputNames) {
                            inputs["attention_mask"] = maskTensor
                        }
                        if ("token_type_ids" in inputNames) {
                            OnnxTensor.createTensor(env, LongBuffer.wrap(encoded.tokenTypeIds), shape).use { typeTensor ->
                                inputs["token_type_ids"] = typeTensor
                                runAndPool(ortSession, inputs, encoded.attentionMask)
                            }
                        } else {
                            runAndPool(ortSession, inputs, encoded.attentionMask)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "ONNX semantic inference failed (${e.javaClass.simpleName})")
                null
            } catch (e: LinkageError) {
                Log.w(TAG, "ONNX runtime unavailable (${e.javaClass.simpleName})")
                failed = true
                null
            }
        }
    }

    private fun runAndPool(
        ortSession: OrtSession,
        inputs: Map<String, OnnxTensor>,
        attentionMask: LongArray,
    ): FloatArray? = ortSession.run(inputs).use { result ->
        if (result.size() == 0) return@use null
        val first = result.get(0) as? OnnxTensor ?: return@use null
        val infoShape = first.info.shape
        val raw = when (infoShape.size) {
            // [1, hiddenDim] already pooled (e.g. sentence_embedding output)
            2 -> {
                val dim = infoShape[1].toInt()
                val buf = first.floatBuffer
                FloatArray(dim) { buf.get(it) }
            }
            // [1, seqLen, hiddenDim] token embeddings -> masked mean pooling
            3 -> {
                val seq = infoShape[1].toInt()
                val dim = infoShape[2].toInt()
                val buf = first.floatBuffer
                val pooled = FloatArray(dim)
                var validTokens = 0f
                for (t in 0 until seq) {
                    if (t < attentionMask.size && attentionMask[t] == 0L) continue
                    validTokens += 1f
                    val offset = t * dim
                    for (d in 0 until dim) {
                        pooled[d] += buf.get(offset + d)
                    }
                }
                if (validTokens > 0f) {
                    for (d in 0 until dim) pooled[d] /= validTokens
                }
                pooled
            }
            else -> return@use null
        }
        l2Normalize(raw)
    }

    private fun ensureLoaded(): Pair<OrtSession, WordPieceTokenizer>? {
        val existingSession = session
        val existingTok = tokenizer
        if (existingSession != null && existingTok != null) return existingSession to existingTok

        return synchronized(lock) {
            val s = session
            val t = tokenizer
            if (s != null && t != null) return@synchronized s to t
            val modelFile = resolveModelFile() ?: return@synchronized null
            val vocabFile = resolveVocabFile() ?: return@synchronized null
            try {
                val loadedTok = WordPieceTokenizer.fromVocabFile(vocabFile, maxLength)
                    ?: run {
                        failed = true
                        return@synchronized null
                    }
                val env = OrtEnvironment.getEnvironment()
                val loadedSession = OrtSession.SessionOptions().use { opts ->
                    opts.setIntraOpNumThreads(2)
                    opts.setInterOpNumThreads(1)
                    env.createSession(modelFile.absolutePath, opts)
                }
                tokenizer = loadedTok
                session = loadedSession
                Log.i(TAG, "Loaded Phase 2 ONNX semantic encoder: ${modelFile.name}")
                loadedSession to loadedTok
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load ONNX semantic model (${e.javaClass.simpleName})")
                failed = true
                null
            } catch (e: LinkageError) {
                Log.w(TAG, "ONNX runtime linkage error (${e.javaClass.simpleName})")
                failed = true
                null
            }
        }
    }

    private fun resolveModelFile(): File? =
        MODEL_CANDIDATES.asSequence()
            .map { modelDir.resolve(it) }
            .firstOrNull { it.isFile && it.canRead() && it.length() > 0L }

    private fun resolveVocabFile(): File? =
        modelDir.resolve("vocab.txt").takeIf { it.isFile && it.canRead() && it.length() > 0L }

    override fun close() {
        synchronized(lock) {
            runCatching { session?.close() }
            session = null
            tokenizer = null
        }
    }

    private companion object {
        const val TAG = "OnnxSemanticScorer"
        val MODEL_CANDIDATES = listOf("model_int8.onnx", "model_quantized.onnx", "model.onnx")

        fun l2Normalize(vec: FloatArray): FloatArray {
            var sumSq = 0f
            for (v in vec) sumSq += v * v
            val norm = sqrt(sumSq)
            if (norm > 1e-8f) {
                for (i in vec.indices) vec[i] /= norm
            }
            return vec
        }
    }
}
