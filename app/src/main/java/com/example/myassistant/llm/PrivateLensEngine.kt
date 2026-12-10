package com.example.myassistant.llm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.example.myassistant.data.LocalDocumentReader
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class LensMode(val label: String) {
    IMAGE_VISION("Private Lens · On-Device Vision"),
    PDF_TEXT("Private Lens · Local Document"),
    PDF_VISION("Private Lens · Scanned PDF Vision"),
}

sealed interface LensResult {
    data class Ok(
        val answer: String,
        val extractedContext: String,
        val mode: LensMode,
        val sourceTitle: String,
        val pageCount: Int = 1,
    ) : LensResult

    data class ModelMissing(val message: String) : LensResult
    data class VisionUnsupported(val message: String) : LensResult
    data class Error(val message: String) : LensResult
}

/**
 * On-device multimodal "Private Lens" engine (Gate L production path).
 *
 * - Analyzes camera photos and screenshots locally via LiteRT-LM (`Content.ImageFile` + CPU vision
 *   backend), temporarily unloading the text-only engine to stay inside mobile RAM budgets.
 * - Analyzes text-layer PDFs/TXT/MD/CSV locally via [LocalDocumentReader] + Gemma.
 * - Automatically renders scanned/image-only PDF pages via [PdfRenderer] to downscaled PNGs and
 *   passes them through on-device vision so even scanned receipts/forms work 100% offline.
 */
class PrivateLensEngine(
    private val modelManager: ModelManager,
    private val cacheDir: File,
) {
    private val mutex = Mutex()

    /** Analyzes a local image file (camera capture or screenshot) completely on-device. */
    suspend fun analyzeImage(
        imageFile: File,
        prompt: String = DEFAULT_IMAGE_PROMPT,
        sourceTitle: String = imageFile.name,
        mode: LensMode = LensMode.IMAGE_VISION,
    ): LensResult = mutex.withLock {
        val modelFile = modelManager.modelFile(modelManager.active)
        if (!modelFile.isFile || !modelFile.canRead() || modelFile.length() <= 0L) {
            return@withLock LensResult.ModelMissing(
                "Install the local Gemma multimodal model in the Engine tab to analyze images offline.",
            )
        }
        val cleanPrompt = prompt.trim().ifBlank { DEFAULT_IMAGE_PROMPT }
        withContext(Dispatchers.IO) {
            val prepared = prepareImageForVision(imageFile)
                ?: return@withContext LensResult.Error("Couldn't decode that image.")
            try {
                // Await full native teardown of the text engine before opening the vision engine
                // so LiteRT-LM never collides on native cacheDir locks or RAM (prevents INTERNAL error).
                if (!modelManager.unloadAndAwait()) {
                    return@withContext LensResult.Error("The local model is busy with another response. Try again in a moment.")
                }
                runVisionInference(
                    modelFile = modelFile,
                    imageFile = prepared,
                    prompt = buildVisionPrompt(cleanPrompt),
                    sourceTitle = sourceTitle,
                    mode = mode,
                )
            } finally {
                if (prepared != imageFile) runCatching { prepared.delete() }
            }
        }
    }

    /** Analyzes a PDF or text document URI via text-layer extraction or scanned-PDF vision fallback. */
    suspend fun analyzeDocument(
        context: Context,
        uri: Uri,
        mimeType: String? = null,
        prompt: String = DEFAULT_DOCUMENT_PROMPT,
    ): LensResult {
        val cleanPrompt = prompt.trim().ifBlank { DEFAULT_DOCUMENT_PROMPT }
        val doc = LocalDocumentReader.read(context, uri, mimeType)
            ?: return LensResult.Error("Unsupported or unreadable file. Choose a PDF, TXT, MD, or CSV file.")

        if (doc.text.isNotBlank()) {
            val llmPrompt = buildDocumentPrompt(doc.title, doc.text, cleanPrompt)
            val answer = if (modelManager.isInstalled(modelManager.active)) {
                try {
                    withTimeoutOrNull(35_000L) {
                        modelManager.llm.generate(llmPrompt, maxTokens = 320)
                    }?.trim()?.takeIf { it.isNotBlank() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Local document Q&A failed: ${e.message}")
                    null
                }
            } else {
                null
            }
            val finalAnswer = answer ?: buildFallbackDocumentPreview(doc.title, doc.text, doc.pageCount)
            return LensResult.Ok(
                answer = finalAnswer,
                extractedContext = doc.text,
                mode = LensMode.PDF_TEXT,
                sourceTitle = doc.title,
                pageCount = doc.pageCount,
            )
        }

        // Scanned / image-only PDF fallback: render page 1 via PdfRenderer and run Private Lens Vision.
        val renderedPage = withContext(Dispatchers.IO) { renderFirstPdfPage(context, uri) }
            ?: return LensResult.Error(
                doc.note ?: "No extractable text found in ${doc.title}, and page rendering failed.",
            )
        return try {
            val result = analyzeImage(
                imageFile = renderedPage,
                prompt = "$cleanPrompt (This is page 1 of a scanned PDF titled \"${doc.title}\".)",
                sourceTitle = doc.title,
                mode = LensMode.PDF_VISION,
            )
            if (result is LensResult.Ok) result.copy(pageCount = doc.pageCount) else result
        } finally {
            runCatching { renderedPage.delete() }
        }
    }

    private suspend fun runVisionInference(
        modelFile: File,
        imageFile: File,
        prompt: String,
        sourceTitle: String,
        mode: LensMode,
    ): LensResult = LiteRtLlmEngine.withNativeLifecycleLock {
        val rtCacheDir = File(cacheDir, LENS_RT_CACHE_DIR).apply { mkdirs() }
        val attempts = listOf(
            Backend.CPU() to 2048,
            Backend.GPU() to 2048,
            Backend.CPU() to 1024,
        )
        var lastError: Throwable? = null
        for ((visionBackend, maxTokens) in attempts) {
            var engine: Engine? = null
            try {
                Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
                val config = EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.CPU(),
                    maxNumTokens = maxTokens,
                    cacheDir = rtCacheDir.absolutePath,
                    visionBackend = visionBackend,
                )
                val created = Engine(config).also { engine = it }
                created.initialize()
                val reply = withTimeoutOrNull(VISION_TIMEOUT_MS) {
                    created.createConversation(ConversationConfig(automaticToolCalling = false)).use { conversation ->
                        conversation.sendMessage(
                            Contents.of(
                                Content.ImageFile(imageFile.absolutePath),
                                Content.Text(prompt),
                            ),
                        ).toString().trim()
                    }
                }
                return@withNativeLifecycleLock when {
                    reply == null -> LensResult.Error("On-device vision timed out. Try a simpler question or smaller image.")
                    reply.isBlank() -> LensResult.Error("The local model returned an empty vision response.")
                    else -> LensResult.Ok(
                        answer = reply,
                        extractedContext = reply,
                        mode = mode,
                        sourceTitle = sourceTitle,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                return@withNativeLifecycleLock LensResult.Error(
                    "Not enough free RAM for on-device vision right now. Close background apps and try again.",
                )
            } catch (e: Throwable) {
                lastError = e
                Log.w(TAG, "Vision attempt failed (backend=$visionBackend, tokens=$maxTokens): ${e.message}")
                if (GateL.classifyError(e.message) == GateLOutcome.REJECTED_UNSUPPORTED) {
                    return@withNativeLifecycleLock classifyLensFailure(e.message)
                }
            } finally {
                runCatching { engine?.close() }
                Engine.setNativeMinLogSeverity(LogSeverity.INFINITY)
            }
        }
        classifyLensFailure(lastError?.message)
    }

    private fun prepareImageForVision(source: File): File? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_VISION_EDGE_PX)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeFile(source.absolutePath, decodeOpts) ?: return null
            val (targetW, targetH) = scaleDimensions(decoded.width, decoded.height, MAX_VISION_EDGE_PX)
            val finalBitmap = if (targetW != decoded.width || targetH != decoded.height) {
                try {
                    Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
                } finally {
                    decoded.recycle()
                }
            } else {
                decoded
            }
            // Flatten onto an opaque white RGB canvas and save as JPEG so 3-channel vision
            // preprocessors never reject 4-channel RGBA PNGs with an INTERNAL error.
            var rgbBitmap: Bitmap? = null
            val dir = File(cacheDir, LENS_CACHE_DIR).apply { mkdirs() }
            val outFile = File(dir, "lens_${System.currentTimeMillis()}.jpg")
            try {
                val canvasBitmap = Bitmap.createBitmap(finalBitmap.width, finalBitmap.height, Bitmap.Config.ARGB_8888)
                rgbBitmap = canvasBitmap
                val canvas = Canvas(canvasBitmap)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(finalBitmap, 0f, 0f, null)
                FileOutputStream(outFile).use { out ->
                    canvasBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
            } finally {
                finalBitmap.recycle()
                rgbBitmap?.recycle()
            }
            outFile
        } catch (e: Exception) {
            Log.w(TAG, "prepareImageForVision failed: ${e.message}")
            null
        }
    }

    private fun renderFirstPdfPage(context: Context, uri: Uri): File? {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return null
                    renderer.openPage(0).use { page ->
                        val (w, h) = scaleDimensions(page.width * 2, page.height * 2, MAX_VISION_EDGE_PX)
                        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val dir = File(cacheDir, LENS_CACHE_DIR).apply { mkdirs() }
                            val outFile = File(dir, "pdf_page0_${System.currentTimeMillis()}.jpg")
                            FileOutputStream(outFile).use { out ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                            }
                            outFile
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "renderFirstPdfPage failed: ${e.message}")
            null
        }
    }

    companion object {
        private const val TAG = "PrivateLensEngine"
        private const val LENS_CACHE_DIR = "private_lens"
        private const val LENS_RT_CACHE_DIR = "private_lens_rt"
        private const val MAX_VISION_EDGE_PX = 1024
        private const val VISION_TIMEOUT_MS = 45_000L

        const val DEFAULT_IMAGE_PROMPT =
            "Describe what you see concisely and extract any important text, numbers, dates, or action items."
        const val TRANSLATE_TO_ENGLISH_PROMPT =
            "Read all visible text in this image (including Telugu or any Indian language script), transcribe it accurately, and translate it into clear English."
        const val TRANSLATE_TO_TELUGU_PROMPT =
            "Read all visible text in this image and translate it into natural Telugu script (తెలుగు), keeping names, numbers, and dates exact."
        const val EXTRACT_TEXT_PROMPT =
            "Extract all visible text, numbers, addresses, and dates from this image cleanly without guessing blurry letters."
        const val DEFAULT_DOCUMENT_PROMPT =
            "Summarize this document in 3 to 5 clear bullet points and highlight any dates, amounts, or action items."

        private val translationRequestRegex = Regex(
            """\b(?:translate|translation|telugu|తెలుగు|hindi|odia|tamil|kannada|english|transcribe|read\s+(?:the\s+)?(?:sign|text|board|script))\b""",
            RegexOption.IGNORE_CASE,
        )

        internal fun buildVisionPrompt(userPrompt: String): String {
            val clean = userPrompt.trim().ifBlank { DEFAULT_IMAGE_PROMPT }
            if (!translationRequestRegex.containsMatchIn(clean)) return clean
            return buildString {
                appendLine(clean)
                appendLine()
                appendLine("Strict OCR & Translation Rules:")
                appendLine("1. Examine all visible signs, headers, and printed text carefully.")
                appendLine("2. Transcribe visible text verbatim in its original script. If any word is too blurry or small to read reliably, write [unclear] instead of guessing or inventing characters.")
                appendLine("3. Provide a clear, natural translation in the requested language and preserve all numbers, measurements, and dates exactly.")
                append("Format clearly as Original Text followed by Translation.")
            }
        }

        /** Saves a camera preview [Bitmap] to a temporary PNG file in [cacheDir]. */
        fun saveBitmapToCache(bitmap: Bitmap, cacheDir: File): File {
            val dir = File(cacheDir, LENS_CACHE_DIR).apply { mkdirs() }
            val outFile = File(dir, "cam_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
            }
            return outFile
        }

        /** Copies an image [Uri] from Gallery/Screenshots into [cacheDir] and returns `(file, displayName)`. */
        fun copyUriToImageCache(context: Context, uri: Uri, cacheDir: File): Pair<File, String>? {
            return try {
                val title = queryDisplayName(context, uri) ?: "Screenshot"
                val dir = File(cacheDir, LENS_CACHE_DIR).apply { mkdirs() }
                val outFile = File(dir, "img_${System.currentTimeMillis()}.img")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                } ?: return null
                if (outFile.length() <= 0L) {
                    outFile.delete()
                    return null
                }
                outFile to title
            } catch (_: Exception) {
                null
            }
        }

        internal fun scaleDimensions(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
            val w = width.coerceAtLeast(1)
            val h = height.coerceAtLeast(1)
            val longest = maxOf(w, h)
            if (longest <= maxEdge) return w to h
            val scale = maxEdge.toFloat() / longest.toFloat()
            return (w * scale).toInt().coerceAtLeast(1) to (h * scale).toInt().coerceAtLeast(1)
        }

        internal fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
            var sample = 1
            while (width / (sample * 2) >= maxEdge && height / (sample * 2) >= maxEdge) {
                sample *= 2
            }
            return sample
        }

        internal fun buildDocumentPrompt(title: String, extractedText: String, question: String): String {
            val excerpt = extractedText.take(3_600)
            return """
                You are a private on-device assistant. Answer using ONLY the local document below.
                Do not invent facts. Keep the answer concise and directly useful.

                <document title="$title">
                $excerpt
                </document>

                Request: $question
            """.trimIndent()
        }

        internal fun buildFallbackDocumentPreview(title: String, extractedText: String, pageCount: Int): String {
            val pages = if (pageCount > 1) "$pageCount pages" else "1 page"
            val snippet = extractedText.replace(Regex("""\s+"""), " ").trim().take(420)
            return "Read \"$title\" ($pages) locally. Install Gemma in the Engine tab for full AI Q&A.\n\nPreview: $snippet"
        }

        internal fun classifyLensFailure(message: String?): LensResult {
            return when (GateL.classifyError(message)) {
                GateLOutcome.REJECTED_UNSUPPORTED -> LensResult.VisionUnsupported(
                    "The active on-device model is text-only and does not include a vision encoder. " +
                        "Side-load a multimodal Gemma .litertlm bundle (e.g. Gemma 3n / Gemma 4 vision) to analyze images offline.",
                )
                else -> LensResult.Error(
                    "On-device vision couldn't process that image${message?.let { ": ${it.take(120)}" }.orEmpty()}.",
                )
            }
        }

        private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.trim()?.takeIf { it.isNotEmpty() } else null
            }
        }.getOrNull()
    }
}
