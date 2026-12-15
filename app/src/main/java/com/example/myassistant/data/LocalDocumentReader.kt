package com.example.myassistant.data

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class LocalDocumentResult(
    val title: String,
    val text: String,
    val pageCount: Int = 0,
    val note: String? = null,
    val exceedsLimit: Boolean = false,
)

/**
 * Zero-dependency on-device document reader for [com.example.myassistant.ui.ShareActivity].
 * Supports plain text files (`.txt`, `.md`, `.csv`, `text/plain`) and text-layer PDFs
 * (`application/pdf`) strictly offline via Android's [ContentResolver], with safe byte caps.
 */
internal object LocalDocumentReader {
    private const val MAX_TEXT_BYTES = 64 * 1024
    private const val MAX_PDF_BYTES = 4 * 1024 * 1024
    private const val MAX_OUTPUT_CHARS = PersonalDocumentStore.MAX_DOC_CHARS

    private fun tooLarge(title: String) = LocalDocumentResult(
        title, "", note = "File is too long. Share a shorter section (up to 18,000 characters; 64 KiB for text, 4 MiB for PDFs).",
        exceedsLimit = true,
    )

    suspend fun read(context: Context, uri: Uri, mimeType: String?): LocalDocumentResult? =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val resolvedMime = mimeType ?: resolver.getType(uri).orEmpty()
            val title = queryDisplayName(context, uri) ?: "Shared document"
            when {
                resolvedMime.equals("application/pdf", ignoreCase = true) || title.endsWith(".pdf", ignoreCase = true) -> {
                    readPdf(context, uri, title)
                }
                resolvedMime.startsWith("text/", ignoreCase = true) ||
                    title.endsWith(".txt", ignoreCase = true) ||
                    title.endsWith(".md", ignoreCase = true) ||
                    title.endsWith(".csv", ignoreCase = true) -> {
                    val bytes = readCappedBytes(context, uri, MAX_TEXT_BYTES) ?: return@withContext null
                    if (bytes.size > MAX_TEXT_BYTES) return@withContext tooLarge(title)
                    val text = bytes.toString(Charsets.UTF_8).trim()
                    if (text.length > MAX_OUTPUT_CHARS) return@withContext tooLarge(title)
                    if (text.isEmpty()) null else LocalDocumentResult(title = title, text = text)
                }
                else -> null
            }
        }

    private fun readPdf(context: Context, uri: Uri, title: String): LocalDocumentResult? {
        val pages = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            } ?: 0
        }.getOrDefault(0)
        val bytes = readCappedBytes(context, uri, MAX_PDF_BYTES) ?: return null
        if (bytes.size > MAX_PDF_BYTES) return tooLarge(title)
        val extracted = extractPdfText(bytes).trim()
        if (extracted.length > MAX_OUTPUT_CHARS) return tooLarge(title)
        return if (extracted.isNotBlank()) {
            LocalDocumentResult(title = title, text = extracted, pageCount = pages)
        } else {
            val pageNote = if (pages > 0) " ($pages pages)" else ""
            LocalDocumentResult(
                title = title,
                text = "",
                pageCount = pages,
                note = "No readable text extracted from this PDF$pageNote. Try Private Lens for scanned pages.",
            )
        }
    }

    /**
     * Extracts readable text operators (`Tj`, `TJ`) from uncompressed and Flate-compressed PDF
     * content streams without requiring heavy native PDF libraries.
     */
    internal fun extractPdfText(pdfBytes: ByteArray): String {
        val raw = String(pdfBytes, Charsets.ISO_8859_1)
        val chunks = StringBuilder()

        // 1. Scan uncompressed content blocks outside binary stream payloads.
        val streamToken = Regex("""(?<![A-Za-z])stream\r?\n""")
        val endStreamToken = Regex("""\r?\n?endstream(?![A-Za-z])""")
        val uncompressed = StringBuilder()
        var pos = 0
        while (pos < raw.length && chunks.length < MAX_OUTPUT_CHARS) {
            val startMatch = streamToken.find(raw, pos)
            if (startMatch == null) {
                uncompressed.append(raw, pos, raw.length)
                break
            }
            uncompressed.append(raw, pos, startMatch.range.first)
            val streamStart = startMatch.range.last + 1
            val endMatch = endStreamToken.find(raw, streamStart) ?: break
            val streamEnd = endMatch.range.first
            // Only the current object's dictionary describes this stream.
            val headerWindow = raw.substring(maxOf(pos, startMatch.range.first - 1024), startMatch.range.first)
                .substringAfterLast("endobj")
            if (headerWindow.contains("FlateDecode") && streamEnd > streamStart) {
                val compressed = pdfBytes.copyOfRange(streamStart, streamEnd)
                val inflated = inflateQuietly(compressed)
                if (inflated != null) {
                    extractTextOperators(String(inflated, Charsets.ISO_8859_1), chunks)
                }
            } else if (!headerWindow.contains("/Filter") && !headerWindow.contains("/Image") && streamEnd > streamStart) {
                extractTextOperators(raw.substring(streamStart, streamEnd), chunks)
            }
            pos = endMatch.range.last + 1
        }
        if (uncompressed.isNotEmpty() && chunks.length < MAX_OUTPUT_CHARS) {
            extractTextOperators(uncompressed.toString(), chunks)
        }
        return chunks.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun extractTextOperators(content: String, out: StringBuilder) {
        if (!content.contains("Tj") && !content.contains("TJ")) return
        val singleString = Regex("""\(([^()\\]*(?:\\.[^()\\]*)*)\)\s*Tj""")
        for (match in singleString.findAll(content)) {
            if (out.length >= MAX_OUTPUT_CHARS) return
            val piece = unescapePdfString(match.groupValues[1])
            if (piece.isNotBlank()) out.append(piece).append(' ')
        }
        val arrayStrings = Regex("""\[(.*?)\]\s*TJ""", RegexOption.DOT_MATCHES_ALL)
        val innerParen = Regex("""\(([^()\\]*(?:\\.[^()\\]*)*)\)""")
        for (match in arrayStrings.findAll(content)) {
            if (out.length >= MAX_OUTPUT_CHARS) return
            val block = StringBuilder()
            for (part in innerParen.findAll(match.groupValues[1])) {
                block.append(unescapePdfString(part.groupValues[1]))
            }
            if (block.isNotBlank()) out.append(block).append(' ')
        }
    }

    private fun unescapePdfString(s: String): String =
        Regex("""\\([nrt()\\])""").replace(s) { m ->
            when (m.groupValues[1]) {
                "n" -> "\n"
                "r" -> " "
                "t" -> " "
                "(" -> "("
                ")" -> ")"
                "\\" -> "\\"
                else -> m.value
            }
        }

    private fun inflateQuietly(data: ByteArray): ByteArray? = runCatching {
        val inflater = Inflater()
        try {
            inflater.setInput(data)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (!inflater.finished() && total < 256 * 1024) {
                val n = inflater.inflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            out.toByteArray().takeIf { it.isNotEmpty() }
        } finally {
            inflater.end()
        }
    }.getOrNull()

    private fun readCappedBytes(context: Context, uri: Uri, maxBytes: Int): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (total <= maxBytes) {
                val read = input.read(buf, 0, minOf(buf.size, maxBytes + 1 - total))
                if (read <= 0) break
                out.write(buf, 0, read)
                total += read
            }
            out.toByteArray()
        }
    }.getOrNull()

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.trim()?.takeIf { it.isNotEmpty() } else null
        }
    }.getOrNull()
}
