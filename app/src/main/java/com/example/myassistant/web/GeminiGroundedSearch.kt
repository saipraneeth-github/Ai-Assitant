package com.example.myassistant.web

import com.example.myassistant.BuildConfig
import com.example.myassistant.core.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Grounded web search via the Gemini API `generateContent` endpoint with the `google_search` tool
 * (T-040). Verified 2026-11-28 against ai.google.dev/gemini-api/docs/google-search:
 *  - POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent
 *  - header x-goog-api-key; body {contents:[{parts:[{text}]}], tools:[{google_search:{}}]}
 *  - text at candidates[0].content.parts[*].text; sources at
 *    candidates[0].groundingMetadata.groundingChunks[*].web.{uri,title}
 *
 * The model defaults to gemini-2.5-flash (listed as Search-grounding capable, and the model used by
 * the kit's [HUMAN] fixture curl in docs/PROMPTS.md). Newer Flash-class models also work.
 * Never throws: returns null on a blank key, HTTP error (429/5xx), timeout, or parse failure.
 */
class GeminiGroundedSearch(
    private val client: OkHttpClient,
    private val apiKey: String = BuildConfig.GEMINI_API_KEY,
    private val model: String = MODEL,
) : SearchProvider {

    override suspend fun search(query: String): SearchResult? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext null
        try {
            val prompt = PROMPT_TEMPLATE.replace("{query}", query)
            val bodyJson = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                .put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
                .toString()
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .header("x-goog-api-key", apiKey)
                .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.providerText()
                GeminiResponseParser.parseResponse(body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val MODEL = "gemini-2.5-flash"
        const val PROMPT_TEMPLATE = "Answer the question using current web results.\n" +
            "Reply in EXACTLY this format, no markdown, no extra text:\n" +
            "Give the direct answer first. Use natural sentences without ordinals or point labels. Do not repeat facts.\n" +
            "For sports match the requested teams and format, keep different matches separate and verify dates before calling a score live.\n" +
            "SUMMARY: <one short sentence answering the question>\n" +
            "KEY POINTS:\n" +
            "- <most important point first>\n" +
            "- <2 or 3 distinct supporting facts under 20 words each, fewer if evidence is limited>\n" +
            "Question: {query}"
    }
}

/** Parses a Gemini generateContent response into a [SearchResult]. */
object GeminiResponseParser {

    /** Full JSON envelope → SearchResult, or null when there is no usable answer. */
    fun parseResponse(json: String): SearchResult? = try {
        val root = JSONObject(json)
        val candidates = root.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val candidate = candidates.getJSONObject(0)
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts") ?: return null
        val text = StringBuilder()
        for (i in 0 until parts.length()) {
            text.append(parts.getJSONObject(i).optString("text", ""))
        }
        val (summary, keyPoints) = parseFormattedText(text.toString())
        if (summary.isEmpty()) null else SearchResult(summary, keyPoints, extractSources(candidate))
    } catch (e: Exception) {
        null
    }

    private fun extractSources(candidate: JSONObject): List<Source> {
        val chunks = candidate.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
            ?: return emptyList()
        val sources = mutableListOf<Source>()
        for (i in 0 until chunks.length()) {
            val web = chunks.getJSONObject(i).optJSONObject("web") ?: continue
            val uri = web.optString("uri", "")
            if (uri.isNotEmpty()) sources.add(Source(web.optString("title", uri), uri))
        }
        return sources
    }

    /**
     * Pure parser for the SUMMARY / KEY POINTS text format (no org.json, so it is JVM-testable).
     * Tolerates a missing SUMMARY label (uses the first paragraph) and bullets using -, *, • or numbers.
     */
    fun parseFormattedText(text: String): Pair<String, List<String>> {
        val summaryParts = mutableListOf<String>()
        val keyPoints = mutableListOf<String>()
        var inKeyPoints = false
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val lower = line.lowercase()
            when {
                lower.startsWith("summary:") -> {
                    summaryParts.add(line.substringAfter(":").trim()); inKeyPoints = false
                }
                lower.startsWith("key points:") || lower.startsWith("keypoints:") -> inKeyPoints = true
                isBullet(line) -> keyPoints.add(stripBullet(line))
                !inKeyPoints -> summaryParts.add(line)
            }
        }
        return summaryParts.joinToString(" ").trim() to keyPoints.take(5)
    }

    private fun isBullet(line: String): Boolean =
        line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") ||
            Regex("""^\d+[.)]\s+""").containsMatchIn(line)

    private fun stripBullet(line: String): String =
        line.replaceFirst(Regex("""^(?:[-*•]|\d+[.)])\s+"""), "").trim()
}
