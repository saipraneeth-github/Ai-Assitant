package com.example.myassistant.llm

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * State of the current model download (T-051). Exposed as a hot [StateFlow] so a ViewModel can
 * re-collect it after a rotation and still see the in-flight progress.
 */
sealed interface DownloadState {
    data object Idle : DownloadState
    data class Downloading(val modelId: String, val bytesDone: Long, val totalBytes: Long) : DownloadState
    data class Verifying(val modelId: String) : DownloadState
    data class Ready(val modelId: String) : DownloadState
    data class Failed(val modelId: String, val reason: String) : DownloadState
}

/**
 * Downloads and manages on-device model files (T-051). Files live in `filesDir/models/` and are
 * never bundled in the APK. Downloads run in the application-owned [scope], so they survive an
 * Activity rotation; progress is observable through [downloadState].
 *
 * Owner additions: per-model [ModelSpec.keepAliveMinutes], [preload], and [onTrimMemory] (unloads the
 * engine). The concrete [LlmEngine] is wired in T-052; until then [engine] is null, [preload] only
 * ensures the file is present, and [onTrimMemory]/[unloadIfIdle] are no-ops.
 */
class ModelManager(
    private val context: Context,
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val engine: LlmEngine? = null,
    /** Returns a Hugging Face token for gated downloads, or null. Provided by the owner (T-051). */
    private val hfTokenProvider: () -> String? = { null },
) {

    private val modelsDir = File(context.filesDir, "models")

    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    private var downloadJob: Job? = null
    private var activeModelId: String? = null
    @Volatile private var lastUsedMs: Long = 0L

    val catalog: List<ModelSpec> get() = ModelCatalog.models

    /** The on-disk file for a model (whether or not it exists yet). */
    fun fileFor(modelId: String): File =
        File(modelsDir, ModelCatalog.byId(modelId)?.fileName ?: "$modelId.bin")

    /** True when the file exists and matches the catalog size. */
    fun isDownloaded(modelId: String): Boolean {
        val spec = ModelCatalog.byId(modelId) ?: return false
        val file = fileFor(modelId)
        return file.isFile && file.length() == spec.sizeBytes
    }

    /** Free bytes on the partition holding the models directory. */
    fun freeSpaceBytes(): Long = context.filesDir.usableSpace

    /** Deletes a model file, unloading it first if it is the active one. */
    fun delete(modelId: String): Boolean {
        if (activeModelId == modelId) {
            engine?.unload()
            activeModelId = null
        }
        return fileFor(modelId).delete()
    }

    /** Starts (or resumes) a download in the application scope. One download at a time. */
    fun download(modelId: String) {
        val spec = ModelCatalog.byId(modelId)
        if (spec == null) {
            _downloadState.value = DownloadState.Failed(modelId, "unknown model")
            return
        }
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { downloadBlocking(spec) }
                _downloadState.value = DownloadState.Verifying(spec.id)
                val ok = withContext(Dispatchers.IO) {
                    ModelManagerLogic.verifyIntegrity(
                        expectedSha256 = spec.sha256,
                        actualSha256 = ModelManagerLogic.sha256Hex(file),
                        expectedSize = spec.sizeBytes,
                        actualSize = file.length(),
                    )
                }
                if (ok) {
                    _downloadState.value = DownloadState.Ready(spec.id)
                } else {
                    file.delete()
                    _downloadState.value = DownloadState.Failed(spec.id, "checksum mismatch (corrupted file)")
                }
            } catch (e: Exception) {
                _downloadState.value = DownloadState.Failed(spec.id, e.message ?: "download failed")
            }
        }
    }

    /** Cancels an in-flight download; the partial file is kept so it can resume later. */
    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _downloadState.value = DownloadState.Idle
    }

    /**
     * Ensures the model is downloaded, then loads it into the engine when one is wired (T-052).
     * Safe to call repeatedly; a no-op download if the file is already present.
     */
    fun preload(modelId: String = ModelCatalog.DEFAULT_MODEL_ID) {
        activeModelId = modelId
        if (!isDownloaded(modelId)) {
            download(modelId)
            return
        }
        touch()
        val e = engine ?: return
        scope.launch { runCatching { e.load() } }
    }

    /**
     * Called from `Application.onTrimMemory` (owner addition). Unloads the model to free RAM; it can
     * be reloaded lazily on the next request. No-op until an engine is wired in T-052.
     */
    fun onTrimMemory(level: Int) {
        engine?.unload()
    }

    /**
     * Unloads the active model if it has been idle longer than its [ModelSpec.keepAliveMinutes].
     * T-052 calls this from its idle scheduler. Returns true if it unloaded.
     */
    fun unloadIfIdle(nowMs: Long = System.currentTimeMillis()): Boolean {
        val id = activeModelId ?: return false
        val spec = ModelCatalog.byId(id) ?: return false
        val e = engine ?: return false
        if (e.isLoaded && ModelManagerLogic.isIdleExpired(lastUsedMs, nowMs, spec.keepAliveMinutes)) {
            e.unload()
            return true
        }
        return false
    }

    /** Records activity so the keep-alive window restarts. */
    fun touch() {
        lastUsedMs = System.currentTimeMillis()
    }

    /** Blocking download with resume support. Runs on [Dispatchers.IO]. */
    private fun downloadBlocking(spec: ModelSpec): File {
        modelsDir.mkdirs()
        val file = fileFor(spec.id)
        val existing = if (file.isFile) file.length() else 0L
        if (existing == spec.sizeBytes) return file // already complete
        if (existing > spec.sizeBytes) file.delete() // stale/oversized partial → start over
        val startFrom = if (file.isFile) file.length() else 0L
        if (!ModelManagerLogic.hasSpace(freeSpaceBytes(), spec.sizeBytes - startFrom)) {
            throw IOException("not enough free space for ${spec.displayName}")
        }

        val builder = Request.Builder().url(spec.downloadUrl)
        ModelManagerLogic.resumeRangeHeader(startFrom)?.let { builder.header("Range", it) }
        hfTokenProvider()?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }

        http.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for ${spec.displayName}")
            val body = response.body ?: throw IOException("empty response body")
            // 206 = server honored the Range request → append; otherwise restart from zero.
            val append = response.code == 206 && startFrom > 0
            val remaining = body.contentLength()
            val total = if (append && remaining >= 0) startFrom + remaining else spec.sizeBytes
            val sink = FileOutputStream(file, append)
            sink.use { out ->
                val input = body.byteStream()
                val buffer = ByteArray(64 * 1024)
                var done = if (append) startFrom else 0L
                _downloadState.value = DownloadState.Downloading(spec.id, done, total)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    done += read
                    _downloadState.value = DownloadState.Downloading(spec.id, done, total)
                }
            }
        }
        return file
    }
}
