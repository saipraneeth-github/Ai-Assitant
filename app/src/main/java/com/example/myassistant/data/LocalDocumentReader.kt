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
)

/**
 * Zero-dependency on-device document reader for [com.example.myassistant.ui.ShareActivity].
 * Supports plain text files (`.txt`, `.md`, `.csv`, `text/plain`) and text-layer PDFs
 * (`application/pdf`) strictly offline via Android's [ContentResolver], with safe byte caps.
 */
internal object LocalDocumentReader {
    private const val MAX_TEXT_BYTES = 64 * 1024
    private const val MAX_PDF_BYTES = 4 * 1024 * 1024
    private const val MAX_OUTPUT_CHARS = 18_000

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
                    val text = bytes.toString(Charsets.UTF_8).trim().take(MAX_OUTPUT_CHARS)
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
        val extracted = extractPdfText(bytes).take(MAX_OUTPUT_CHARS).trim()
        return if (extracted.length >= 24) {
            LocalDocumentResult(title = title, text = extracted, pageCount = pages)
        } else {
            val pageNote = if (pages > 0) " ($pages pages)" else ""
            LocalDocumentResult(
                title = title,
                text = "",
                pageCount = pages,
                note = "This PDF$pageNote appears to be scanned/image-only without an embedded text layer.",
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

        // 1. Scan uncompressed content blocks.
        extractTextOperators(raw, chunks)

        // 2. Inflate FlateDecode streams and extract text operators from each.
        var searchFrom = 0
        while (searchFrom < raw.length && chunks.length < MAX_OUTPUT_CHARS) {
            val streamIdx = raw.indexOf("stream", searchFrom)
            if (streamIdx < 0) break
            var start = streamIdx + 6
            if (start < raw.length && raw[start] == '\r') start++
            if (start < raw.length && raw[start] == '\n') start++
            val end = raw.indexOf("endstream", start)
            if (end < 0) break
            searchFrom = end + 9

            val headerWindow = raw.substring((streamIdx - 180).coerceAtLeast(0), streamIdx)
            if (headerWindow.contains("FlateDecode")) {
                val compressed = pdfBytes.copyOfRange(start, end)
                val inflated = inflateQuietly(compressed)
                if (inflated != null) {
                    extractTextOperators(String(inflated, Charsets.ISO_8859_1), chunks)
                }
            }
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

    private fun unescapePdfString(s: String): String = s
        .replace("\\n", "\n")
        .replace("\\r", " ")
        .replace("\\t", " ")
        .replace("\\(", "(")
        .replace("\\)", ")")
        .replace("\\\\", "\\")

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
            while (total < maxBytes) {
                val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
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
