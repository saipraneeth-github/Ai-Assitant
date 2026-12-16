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
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
        val usedModel: Boolean = true,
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
    internal enum class DocumentFailure { MODEL_MISSING, TIMEOUT, EMPTY, GENERATION_FAILED }

    internal data class DocumentGeneration(val answer: String?, val failure: DocumentFailure?)

    internal data class ScanPageRequest(val first: Int?, val last: Int?, val question: String) {
        val isValid: Boolean get() = first != null && last != null && first > 0 && last >= first
    }

    private val mutex = Mutex()

    /** Analyzes a local image file (camera capture or screenshot) completely on-device. */
    suspend fun analyzeImage(
        imageFile: File,
        prompt: String = DEFAULT_IMAGE_PROMPT,
        sourceTitle: String = imageFile.name,
        mode: LensMode = LensMode.IMAGE_VISION,
    ): LensResult = mutex.withLock {
        val cleanPrompt = prompt.trim().ifBlank { DEFAULT_IMAGE_PROMPT }
        withContext(Dispatchers.IO) {
            modelManager.withVisionModel { modelFile ->
                if (!modelFile.isFile || !modelFile.canRead() || modelFile.length() <= 0L) {
                    return@withVisionModel LensResult.ModelMissing(
                        "Install the local Gemma multimodal model in the Engine tab to analyze images offline.",
                    )
                }
                val prepared = prepareImageForVision(imageFile)
                    ?: return@withVisionModel LensResult.Error("Couldn't decode that image.")
                try {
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
            } ?: modelBusy()
        }
    }

    /** Analyzes a PDF or text document URI via text-layer extraction or scanned-PDF vision fallback. */
    suspend fun analyzeDocument(
        context: Context,
        uri: Uri,
        mimeType: String? = null,
        prompt: String = DEFAULT_DOCUMENT_PROMPT,
        onPageProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
    ): LensResult {
        val cleanPrompt = prompt.trim().ifBlank { DEFAULT_DOCUMENT_PROMPT }
        val doc = LocalDocumentReader.read(context, uri, mimeType)
            ?: return LensResult.Error("Unsupported or unreadable file. Choose a PDF, TXT, MD, or CSV file.")

        if (doc.exceedsLimit) return LensResult.Error(checkNotNull(doc.note))
        val pageRequest = parseScanPageRequest(cleanPrompt)
        if (pageRequest?.isValid == false) {
            return LensResult.Error("Choose a positive page number or an ascending range, such as Pages 2-4: Translate.")
        }
        if (doc.text.isNotBlank()) {
            if (pageRequest != null) {
                return LensResult.Error(
                    "Page selection is available for scanned PDFs only. Split a text PDF to analyze particular pages.",
                )
            }
            val generation = generateDocumentAnswer(modelManager.isInstalled(modelManager.active)) {
                modelManager.llm.generate(buildDocumentPrompt(doc.title, doc.text, cleanPrompt), maxTokens = 320)
            }
            return LensResult.Ok(
                answer = generation.answer?.let { documentAnswer(it, doc.text) }
                    ?: buildFallbackDocumentPreview(doc.title, doc.text, doc.pageCount, generation.failure),
                extractedContext = doc.text,
                mode = LensMode.PDF_TEXT,
                sourceTitle = doc.title,
                pageCount = doc.pageCount,
                usedModel = generation.answer != null,
            )
        }

        // Reuse the multimodal engine, but generate a separate response for each page. This
        // avoids both loading the large model for every page and cross-page prompt buildup.
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                modelManager.withVisionModel { modelFile ->
                    if (!modelFile.isFile || !modelFile.canRead() || modelFile.length() <= 0L) {
                        return@withVisionModel LensResult.ModelMissing(
                            "Install the local Gemma multimodal model in the Engine tab to analyze scanned PDFs offline.",
                        )
                    }
                    try {
                        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
                            ?: return@withVisionModel LensResult.Error("Couldn't open that PDF.")
                        val renderer = try {
                            PdfRenderer(descriptor)
                        } catch (e: Exception) {
                            descriptor.close()
                            throw e
                        }
                        renderer.use { pdf ->
                            val firstPage = pageRequest?.first ?: 1
                            val lastPage = pageRequest?.last ?: pdf.pageCount
                            if (firstPage > pdf.pageCount || lastPage > pdf.pageCount) {
                                return@withVisionModel LensResult.Error("That PDF has ${pdf.pageCount} pages. Choose a range within the document.")
                            }
                            val question = pageRequest?.question ?: cleanPrompt
                            withVisionEngine(modelFile) { engine ->
                                val start = System.nanoTime()
                                scanPdfPages(doc.title, pdf.pageCount, MAX_SCAN_PAGES, firstPage, lastPage, onPageProgress) { index ->
                                    val remainingMs = SCAN_TIME_BUDGET_MS - (System.nanoTime() - start) / 1_000_000L
                                    if (remainingMs <= 0L) return@scanPdfPages null
                                    val renderedPage = renderPdfPage(pdf, index)
                                        ?: return@scanPdfPages LensResult.Error("Couldn't render this page.")
                                    try {
                                        val pagePrompt = buildVisionPrompt(
                                            "$question\n\nThis is page ${index + 1} of ${pdf.pageCount} " +
                                                "of a scanned PDF. Use only this page; say when the answer is not visible here.",
                                        )
                                        evaluateVisionPage(
                                            engine, renderedPage, pagePrompt, doc.title, LensMode.PDF_VISION,
                                            timeoutMs = minOf(VISION_TIMEOUT_MS, remainingMs),
                                        )
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        // Retry a backend failure on the first page as for ordinary images.
                                        if (index == 0) throw e
                                        Log.w(TAG, "A scanned PDF page could not be analyzed.")
                                        LensResult.Error("The local model couldn't analyze this page.")
                                    } finally {
                                        renderedPage.delete()
                                    }
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Scanned PDF could not be opened.")
                        LensResult.Error(doc.note ?: "Couldn't open that PDF for on-device analysis.")
                    }
                } ?: modelBusy()
            }
        }
    }

    private fun modelBusy() =
        LensResult.Error("The local model is busy with another response. Try again in a moment.")

    private suspend fun runVisionInference(
        modelFile: File,
        imageFile: File,
        prompt: String,
        sourceTitle: String,
        mode: LensMode,
    ): LensResult = withVisionEngine(modelFile) { engine ->
        evaluateVisionPage(engine, imageFile, prompt, sourceTitle, mode)
    }

    private suspend fun evaluateVisionPage(
        engine: Engine,
        imageFile: File,
        prompt: String,
        sourceTitle: String,
        mode: LensMode,
        timeoutMs: Long = VISION_TIMEOUT_MS,
    ): LensResult {
        val reply = withTimeoutOrNull(timeoutMs) {
            engine.createConversation(ConversationConfig(automaticToolCalling = false)).use { conversation ->
                conversation.sendMessage(
                    Contents.of(Content.ImageFile(imageFile.absolutePath), Content.Text(prompt)),
                ).toString().trim()
            }
        }
        return when {
            reply == null -> LensResult.Error("On-device vision timed out. Try a simpler question or smaller image.")
            reply.isBlank() -> LensResult.Error("The local model returned an empty vision response.")
            else -> LensResult.Ok(
                answer = reply,
                extractedContext = reply,
                mode = mode,
                sourceTitle = sourceTitle,
            )
        }
    }

    private suspend fun withVisionEngine(
        modelFile: File,
        analyze: suspend (Engine) -> LensResult,
    ): LensResult = LiteRtLlmEngine.withNativeLifecycleLock {
        val rtCacheDir = File(cacheDir, LENS_RT_CACHE_DIR).apply { mkdirs() }
        val attempts = listOf(
            Backend.CPU() to 2048,
            Backend.GPU() to 2048,
            Backend.CPU() to 1024,
        )
        var lastError: Throwable? = null
        for ((visionBackend, maxTokens) in attempts) {
            currentCoroutineContext().ensureActive()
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
                return@withNativeLifecycleLock analyze(created)
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                return@withNativeLifecycleLock LensResult.Error(
                    "Not enough free RAM for on-device vision right now. Close background apps and try again.",
                )
            } catch (e: Throwable) {
                lastError = e
                Log.w(TAG, "Vision attempt failed (backend=$visionBackend, tokens=$maxTokens)")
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
            try {
                val canvasBitmap = Bitmap.createBitmap(finalBitmap.width, finalBitmap.height, Bitmap.Config.ARGB_8888)
                rgbBitmap = canvasBitmap
                val canvas = Canvas(canvasBitmap)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(finalBitmap, 0f, 0f, null)
                writeImageCache(cacheDir, "lens_", ".jpg") { out ->
                    canvasBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
            } finally {
                finalBitmap.recycle()
                rgbBitmap?.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Log.w(TAG, "Image preparation failed.")
            null
        }
    }

    private fun renderPdfPage(renderer: PdfRenderer, pageIndex: Int): File? {
        var outFile: File? = null
        try {
            renderer.openPage(pageIndex).use { page ->
                val (w, h) = scaleDimensions(page.width * 2, page.height * 2, MAX_VISION_EDGE_PX)
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                try {
                    Canvas(bitmap).drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val dir = File(cacheDir, LENS_CACHE_DIR).apply { mkdirs() }
                    val file = File.createTempFile("pdf_page_", ".jpg", dir)
                    outFile = file
                    val written = FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                    }
                    if (written) return file
                } finally {
                    bitmap.recycle()
                }
            }
        } catch (_: Exception) {
            Log.w(TAG, "A PDF page could not be rendered.")
        }
        outFile?.delete()
        return null
    }
    companion object {
        private const val TAG = "PrivateLensEngine"
        private const val LENS_CACHE_DIR = "private_lens"
        private const val LENS_RT_CACHE_DIR = "private_lens_rt"
        private const val MAX_VISION_EDGE_PX = 1024
        private const val VISION_TIMEOUT_MS = 45_000L
        private const val MAX_SCAN_PAGES = 4
        private const val SCAN_TIME_BUDGET_MS = 120_000L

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

        /** Transfer ownership only after a complete, nonempty write and successful stream close. */
        internal fun writeImageCache(
            cacheDir: File,
            prefix: String,
            suffix: String,
            write: (OutputStream) -> Boolean,
        ): File {
            val dir = File(cacheDir, LENS_CACHE_DIR).apply { mkdirs() }
            val file = File.createTempFile(prefix, suffix, dir)
            var complete = false
            try {
                if (!file.outputStream().use(write) || file.length() == 0L) {
                    throw IOException("Could not prepare a temporary image.")
                }
                complete = true
                return file
            } finally {
                if (!complete) runCatching { file.delete() }
            }
        }

        /** Own the file even if cancellation discards the IO result on return to the UI. */
        internal suspend fun withCachedImage(
            prepare: () -> Pair<File, String>?,
            analyze: suspend (File, String) -> LensResult,
        ): LensResult {
            var owned: File? = null
            try {
                val image = withContext(Dispatchers.IO) {
                    try {
                        prepare()?.also { owned = it.first }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                } ?: return LensResult.Error("I couldn't prepare that image. Check storage or choose another image.")
                currentCoroutineContext().ensureActive()
                return analyze(image.first, image.second)
            } finally {
                owned?.let { file ->
                    withContext(NonCancellable) {
                        withContext(Dispatchers.IO) { runCatching { file.delete() } }
                    }
                }
            }
        }

        /** Saves a camera preview [Bitmap] to a temporary PNG file in [cacheDir]. */
        fun saveBitmapToCache(bitmap: Bitmap, cacheDir: File): File =
            writeImageCache(cacheDir, "cam_", ".png") { bitmap.compress(Bitmap.CompressFormat.PNG, 92, it) }

        /** Copies an image [Uri] from Gallery/Screenshots into [cacheDir] and returns `(file, displayName)`. */
        fun copyUriToImageCache(context: Context, uri: Uri, cacheDir: File): Pair<File, String>? {
            return try {
                val title = queryDisplayName(context, uri) ?: "Screenshot"
                val outFile = writeImageCache(cacheDir, "img_", ".img") { output ->
                    context.contentResolver.openInputStream(uri)?.use { input -> input.copyTo(output) > 0L } == true
                }
                outFile to title
            } catch (e: CancellationException) {
                throw e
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

        private const val DOCUMENT_PROMPT_LIMIT = 3_600

        internal fun documentAnswer(answer: String, text: String): String =
            if (text.length <= DOCUMENT_PROMPT_LIMIT) answer
            else "Partial answer: only the first $DOCUMENT_PROMPT_LIMIT of ${text.length} characters were analyzed. " +
                "For later details, share a shorter section.\n\n$answer"

        internal fun buildDocumentPrompt(title: String, extractedText: String, question: String): String {
            val excerpt = extractedText.take(DOCUMENT_PROMPT_LIMIT)
            return """
                You are a private on-device assistant. Answer using ONLY the local document below.
                Do not invent facts. Keep the answer concise and directly useful.

                <document title="$title">
                $excerpt
                </document>

                Request: $question
            """.trimIndent()
        }

        internal suspend fun generateDocumentAnswer(
            modelInstalled: Boolean,
            timeoutMs: Long = 35_000L,
            generate: suspend () -> String,
        ): DocumentGeneration {
            if (!modelInstalled) return DocumentGeneration(null, DocumentFailure.MODEL_MISSING)
            return try {
                val answer = withTimeoutOrNull(timeoutMs) { generate().trim() }
                when {
                    answer == null -> DocumentGeneration(null, DocumentFailure.TIMEOUT)
                    answer.isBlank() -> DocumentGeneration(null, DocumentFailure.EMPTY)
                    else -> DocumentGeneration(answer, null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                DocumentGeneration(null, DocumentFailure.GENERATION_FAILED)
            }
        }

        internal fun buildFallbackDocumentPreview(
            title: String,
            extractedText: String,
            pageCount: Int,
            failure: DocumentFailure?,
        ): String {
            val pages = if (pageCount > 1) " ($pageCount pages)" else ""
            val snippet = extractedText.replace(Regex("""\s+"""), " ").trim().take(420)
            val next = when (failure) {
                DocumentFailure.MODEL_MISSING -> "Install Gemma in the Engine tab for full AI Q&A."
                DocumentFailure.TIMEOUT -> "The installed model ran out of time. Try a shorter question."
                DocumentFailure.EMPTY -> "The installed model returned no answer. Try rephrasing your question."
                else -> "The installed model couldn't answer. Try again or check its status in the Engine tab."
            }
            return "Read \"$title\"$pages locally. $next\n\nPreview: $snippet"
        }

        private val scanPageRequestPattern = Regex("""^pages?\s+(\d+)(?:\s*[-–]\s*(\d+))?\s*:\s*""", RegexOption.IGNORE_CASE)

        internal fun parseScanPageRequest(prompt: String): ScanPageRequest? {
            val range = scanPageRequestPattern.find(prompt.trimStart()) ?: return null
            val first = range.groupValues[1].toIntOrNull()
            val last = range.groups[2]?.value?.toIntOrNull()
                ?: if (range.groups[2] == null) first else null
            val question = prompt.trimStart().substring(range.range.last + 1).trim().ifBlank { DEFAULT_DOCUMENT_PROMPT }
            return ScanPageRequest(first, last, question)
        }

        internal suspend fun scanPdfPages(
            title: String,
            pageCount: Int,
            pageLimit: Int,
            firstPage: Int = 1,
            lastPage: Int = pageCount,
            onPageProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
            analyzePage: suspend (index: Int) -> LensResult?,
        ): LensResult {
            if (firstPage < 1 || lastPage < firstPage || lastPage > pageCount || pageLimit < 1) {
                return LensResult.Error("No scanned PDF pages could be analyzed.")
            }
            val requestedCount = lastPage - firstPage + 1
            val limitedCount = minOf(requestedCount, pageLimit)
            val pages = mutableListOf<Pair<Int, LensResult.Ok>>()
            val failed = mutableListOf<Int>()
            var firstError: LensResult.Error? = null
            var attempted = 0
            for (index in (firstPage - 1) until (firstPage - 1 + limitedCount)) {
                currentCoroutineContext().ensureActive()
                onPageProgress(attempted + 1, limitedCount)
                val result = analyzePage(index) ?: break // Caller time limit.
                attempted++
                when (result) {
                    is LensResult.Ok -> pages += (index + 1) to result
                    is LensResult.Error -> {
                        failed += index + 1
                        if (firstError == null) firstError = result
                    }
                    else -> return result // Model install or capability problem.
                }
            }
            if (pages.isEmpty()) return firstError ?: LensResult.Error("No scanned PDF pages could be analyzed.")
            if (pageCount == 1) return pages.single().second.copy(pageCount = 1)
            val coverage = buildString {
                if (pages.size == pageCount) {
                    append("Analyzed all $pageCount pages on-device.")
                } else if (pages.size == requestedCount) {
                    append("Analyzed requested pages ${pageRangeLabel(firstPage, lastPage)} on-device ($pageCount-page PDF).")
                } else {
                    val scope = if (requestedCount == pageCount) "" else " requested"
                    append("Partial result: analyzed ${pages.size} of $requestedCount$scope pages on-device.")
                    if (failed.isNotEmpty()) append(" Could not analyze pages ${failed.joinToString(", ")}.")
                    if (attempted < requestedCount) {
                        val nextFirst = firstPage + attempted
                        val nextLast = nextFirst + minOf(pageLimit - 1, lastPage - nextFirst)
                        append(" Not processed: ${pageRangeLabel(nextFirst, lastPage)} (scan limit).")
                        append(" To continue, start your prompt with \"Pages ${pageRangeLabel(nextFirst, nextLast)}:\".")
                    }
                }
            }
            fun sections(value: (LensResult.Ok) -> String) =
                coverage + "\n\n" + pages.joinToString("\n\n") { (page, result) -> "Page $page\n${value(result)}" }
            return LensResult.Ok(
                answer = sections { it.answer },
                extractedContext = sections { it.extractedContext },
                mode = LensMode.PDF_VISION,
                sourceTitle = title,
                pageCount = pageCount,
            )
        }

        private fun pageRangeLabel(first: Int, last: Int): String = if (first == last) "$first" else "$first-$last"

        internal fun classifyLensFailure(message: String?): LensResult {
            return when (GateL.classifyError(message)) {
                GateLOutcome.REJECTED_UNSUPPORTED -> LensResult.VisionUnsupported(
                    "The active on-device model is text-only and does not include a vision encoder. " +
                        "Side-load a multimodal Gemma .litertlm bundle (e.g. Gemma 3n / Gemma 4 vision) to analyze images offline.",
                )
                else -> LensResult.Error(
                    "On-device vision couldn't process that image. Try a smaller image or a simpler question.",
                )
            }
        }

        private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.trim()?.takeIf { it.isNotEmpty() } else null
            }
        }.getOrElse { if (it is CancellationException) throw it else null }
    }
}
