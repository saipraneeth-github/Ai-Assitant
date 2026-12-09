package com.example.myassistant.voice

import android.util.Base64
import android.util.Log
import com.example.myassistant.core.SpeechRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/**
 * Events emitted by a live Tier-1 Sarvam AI `Saaras V4` Realtime Streaming WebSocket session.
 */
sealed interface SaarasStreamEvent {
    data object SessionBegin : SaarasStreamEvent
    data class Partial(val text: String, val detectedLanguage: String? = null) : SaarasStreamEvent
    data class Final(
        val text: String,
        val detectedLanguage: String? = null,
        val languageConfidence: Double? = null,
    ) : SaarasStreamEvent
    data class Failure(val code: String, val isFatal: Boolean, val detail: String = "") : SaarasStreamEvent
}

/**
 * Tier-1 online streaming ASR session backed by Sarvam AI `saaras:v4` Realtime Streaming WebSocket
 * (`wss://api.sarvam.ai/speech-to-text-realtime/ws`).
 *
 * Wire protocol (verified against Sarvam Realtime Streaming API docs):
 * - Auth header: `Api-Subscription-Key: <key>`
 * - Query params: `model=saaras:v4`, `language_code=auto|<BCP-47>`, `mode=codemix|translate|transcribe`,
 *   `stream_type=fast`, `endpointing=manual`, `encoding=linear16`, `sample_rate=16000`, `keyterms=[...]`
 * - Client -> Server: `{"event":"audio_input","audio":"<base64 linear16 PCM>"}` (<= 500ms / 16KB per frame),
 *   `{"event":"speech_start"}`, `{"event":"speech_end"}`, `{"event":"flush"}`, `{"event":"end"}`.
 * - Server -> Client: `session.begin`, `transcript.partial`, `transcript.final`, `error`, `session.end`.
 */
interface StreamingAsrSession : AutoCloseable {
    val events: Flow<SaarasStreamEvent>
    val isFailed: Boolean
    suspend fun awaitReady(timeoutMs: Long = 3_500L): Boolean
    fun sendSpeechStart(): Boolean
    fun sendPcmChunk(samples: ShortArray): Boolean
    fun sendSpeechEnd(): Boolean
    fun sendFlush(): Boolean
    override fun close()
}

class SaarasV4WebSocketClient(
    private val httpClient: OkHttpClient,
    private val apiKeyProvider: () -> String,
    private val baseUrl: String = DEFAULT_ENDPOINT,
) {
    fun isConfigured(): Boolean = apiKeyProvider().isNotBlank()

    fun openSession(request: SpeechRequest, keyterms: List<String> = emptyList()): StreamingAsrSession {
        val apiKey = apiKeyProvider()
        val url = buildWsUrl(baseUrl, request, keyterms)
        val wsRequest = Request.Builder()
            .url(url)
            .header("Api-Subscription-Key", apiKey)
            .build()
        return LiveSaarasSession(httpClient, wsRequest)
    }

    companion object {
        private const val TAG = "SaarasV4WS"
        const val DEFAULT_ENDPOINT = "https://api.sarvam.ai/speech-to-text-realtime/ws"
        private val supportedLanguages = "en hi bn kn ml mr or pa ta te gu as ur ne kok ks sd sa sat mni brx mai doi".split(" ").toSet()
        private const val MAX_CHUNK_SAMPLES = 3_200 // 200ms at 16kHz (6,400 bytes, safely below 16,000 byte cap)

        /**
         * Builds the verified `saaras:v4` WebSocket URL with query parameters.
         * Maps `"unknown"` (legacy) transparently to `"auto"` (realtime v4).
         */
        internal fun buildWsUrl(
            baseEndpoint: String,
            request: SpeechRequest,
            keyterms: List<String>,
        ): String {
            val normalizedLang = when (val base = request.languageCode.trim().lowercase().substringBefore('-').substringBefore('_')) {
                "", "unknown", "auto" -> "auto"
                "od" -> "or-IN"
                in supportedLanguages -> "$base-IN"
                else -> "auto"
            }
            val builder = baseEndpoint.toHttpUrl().newBuilder()
                .addQueryParameter("model", "saaras:v4")
                .addQueryParameter("language_code", normalizedLang)
                .addQueryParameter("mode", request.mode.wireValue)
                .addQueryParameter("stream_type", "fast")
                .addQueryParameter("endpointing", "manual")
                .addQueryParameter("encoding", "linear16")
                .addQueryParameter("sample_rate", AudioCaptureManager.SAMPLE_RATE.toString())

            val cleanTerms = KeytermProvider.sanitize(request.keyterms + keyterms)
            if (cleanTerms.isNotEmpty()) {
                val arr = JSONArray()
                cleanTerms.forEach { arr.put(it) }
                builder.addQueryParameter("keyterms", arr.toString())
            }
            return builder.build().toString().replaceFirst("https://", "wss://")
        }

        internal fun parseServerMessage(rawJson: String): SaarasStreamEvent? = runCatching {
            val obj = JSONObject(rawJson)
            when (obj.optString("event").ifEmpty { obj.optString("type") }) {
                "session.begin" -> SaarasStreamEvent.SessionBegin
                "transcript.partial" -> {
                    val text = obj.optString("text").trim()
                    val lang = obj.optString("language").ifBlank { null }
                    if (text.isNotEmpty()) SaarasStreamEvent.Partial(text, lang) else null
                }
                "transcript.final" -> {
                    val text = obj.optString("text").trim()
                    val lang = obj.optString("language").ifBlank { null }
                    val conf = if (obj.has("language_confidence")) obj.optDouble("language_confidence") else null
                    SaarasStreamEvent.Final(text, lang, conf)
                }
                "error" -> {
                    val code = obj.optString("code", "unknown_error")
                    val fatal = obj.optBoolean("is_fatal", true)
                    val msg = obj.optString("message", "")
                    SaarasStreamEvent.Failure(code, fatal, msg)
                }
                else -> null
            }
        }.getOrNull()

        internal fun pcm16ToLittleEndianBytes(samples: ShortArray, offset: Int = 0, length: Int = samples.size): ByteArray {
            val bb = ByteBuffer.allocate(length * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in offset until offset + length) {
                bb.putShort(samples[i])
            }
            return bb.array()
        }

        internal fun encodeAudioInputJson(pcmBytes: ByteArray): String {
            val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
            return JSONObject()
                .put("event", "audio_input")
                .put("audio", b64)
                .toString()
        }
    }

    private class LiveSaarasSession(
        httpClient: OkHttpClient,
        wsRequest: Request,
    ) : StreamingAsrSession {

        private val eventChannel = Channel<SaarasStreamEvent>(capacity = Channel.UNLIMITED)
        private val readyDeferred = CompletableDeferred<Boolean>()
        private val closed = AtomicBoolean(false)
        private val failed = AtomicBoolean(false)

        override val events: Flow<SaarasStreamEvent> = eventChannel.receiveAsFlow()
        override val isFailed: Boolean get() = failed.get()

        private val ws: WebSocket = httpClient.newWebSocket(wsRequest, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.i(TAG, "ws=opened code=${response.code}")
                readyDeferred.complete(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val parsed = parseServerMessage(text) ?: return
                if (parsed is SaarasStreamEvent.SessionBegin) {
                    readyDeferred.complete(true)
                } else if (parsed is SaarasStreamEvent.Failure && parsed.isFatal) {
                    failed.set(true)
                    readyDeferred.complete(false)
                }
                eventChannel.trySend(parsed)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.i(TAG, "ws=closing code=$code")
                if (code != 1000) {
                    failed.set(true)
                    readyDeferred.complete(false)
                    eventChannel.trySend(SaarasStreamEvent.Failure("ws_close_$code", isFatal = true))
                }
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                readyDeferred.complete(false)
                eventChannel.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "ws=failure type=${t.javaClass.simpleName} http=${response?.code}")
                failed.set(true)
                readyDeferred.complete(false)
                eventChannel.trySend(
                    SaarasStreamEvent.Failure(
                        code = "ws_failure_${response?.code ?: 0}",
                        isFatal = true,
                        detail = t.javaClass.simpleName,
                    ),
                )
                eventChannel.close()
            }
        })

        override suspend fun awaitReady(timeoutMs: Long): Boolean =
            withTimeoutOrNull(timeoutMs) { readyDeferred.await() } == true && !failed.get()

        override fun sendSpeechStart(): Boolean = sendJson("""{"event":"speech_start"}""")

        override fun sendPcmChunk(samples: ShortArray): Boolean {
            if (closed.get() || failed.get() || samples.isEmpty()) return false
            var pos = 0
            while (pos < samples.size) {
                val len = minOf(MAX_CHUNK_SAMPLES, samples.size - pos)
                val bytes = pcm16ToLittleEndianBytes(samples, pos, len)
                if (!ws.send(encodeAudioInputJson(bytes))) {
                    failed.set(true)
                    return false
                }
                pos += len
            }
            return true
        }

        override fun sendSpeechEnd(): Boolean = sendJson("""{"event":"speech_end"}""")

        override fun sendFlush(): Boolean = sendJson("""{"event":"flush"}""")

        private fun sendJson(payload: String): Boolean {
            if (closed.get() || failed.get()) return false
            return ws.send(payload).also { ok -> if (!ok) failed.set(true) }
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                val handshakeDone = readyDeferred.isCompleted
                readyDeferred.complete(false)
                if (handshakeDone && !failed.get()) {
                    runCatching { ws.send("""{"event":"end"}""") }
                    runCatching { ws.close(1000, "done") }
                } else {
                    runCatching { ws.cancel() }
                }
                eventChannel.close()
            }
        }
    }
}
