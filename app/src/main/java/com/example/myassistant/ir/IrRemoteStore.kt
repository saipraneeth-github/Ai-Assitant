package com.example.myassistant.ir

import com.example.myassistant.data.LocalFileCrypto
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Persists user-saved and Flipper Zero-imported `.ir` remotes in `files/ir_remotes/`.
 */
class IrRemoteStore(private val rootDir: File) {
    private val mutex = Mutex()

    suspend fun list(): List<IrRemoteProfile> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!rootDir.exists()) return@withLock emptyList()
            rootDir.listFiles { f -> f.isFile && f.extension.equals("ir", ignoreCase = true) }
                .orEmpty()
                .sortedBy { it.nameWithoutExtension.lowercase() }
                .mapNotNull { file ->
                    val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@mapNotNull null
                    val signals = FlipperIrFormat.parse(content)
                    if (signals.isEmpty()) null else {
                        val meta = parseHeaderMeta(content)
                        IrRemoteProfile(
                            id = file.nameWithoutExtension,
                            name = meta.first ?: file.nameWithoutExtension.replace('_', ' '),
                            category = meta.second ?: "Custom",
                            brand = meta.third ?: "Saved",
                            signals = signals,
                        )
                    }
                }
        }
    }

    suspend fun save(profile: IrRemoteProfile): IrRemoteProfile = write(profile, createOnly = false)

    private suspend fun write(profile: IrRemoteProfile, createOnly: Boolean): IrRemoteProfile = withContext(Dispatchers.IO) {
        require(profile.signals.isNotEmpty()) { "Cannot save an empty IR remote." }
        val safeId = sanitizeId(profile.id.ifBlank { profile.name })
        val header = buildString {
            // Place category and brand in the header block so metadata is preserved regardless of signal count.
            appendLine("# Category: ${profile.category.replace(Regex("[\r\n]+"), " ").trim()}")
            appendLine("# Brand: ${profile.brand.replace(Regex("[\r\n]+"), " ").trim()}")
        }
        mutex.withLock {
            rootDir.mkdirs()
            var id = safeId
            var index = 2
            while (createOnly && File(rootDir, "$id.ir").exists()) {
                val suffix = "_${index++}"
                id = safeId.take(48 - suffix.length).trimEnd('_') + suffix
            }
            val displayName = if (id == safeId) profile.name else "${profile.name} (${index - 1})"
            val content = header + FlipperIrFormat.serialize(displayName, profile.signals)
            val target = File(rootDir, "$id.ir").toPath()
            val temp = File(rootDir, "$id.ir.tmp").toPath()
            try {
                Files.write(temp, content.toByteArray(Charsets.UTF_8))
                LocalFileCrypto.atomicMoveWithFallback(temp, target)
            } finally {
                Files.deleteIfExists(temp)
            }
            profile.copy(id = id, name = displayName)
        }
    }

    suspend fun importFlipperIr(name: String, category: String, irText: String): IrRemoteProfile? {
        val signals = withContext(Dispatchers.Default) { FlipperIrFormat.parse(irText) }
        if (signals.isEmpty()) return null
        val cleanName = name.trim().ifEmpty { "Imported Remote" }.take(60)
        return write(
            IrRemoteProfile(
                id = sanitizeId(cleanName),
                name = cleanName,
                category = category.trim().ifEmpty { "Custom" },
                brand = "Flipper Import",
                signals = signals,
            ),
            createOnly = true,
        )
    }

    suspend fun exportFlipperIr(profile: IrRemoteProfile): String =
        FlipperIrFormat.serialize(profile.name, profile.signals)

    suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        val safeId = sanitizeId(id)
        mutex.withLock {
            Files.deleteIfExists(File(rootDir, "$safeId.ir").toPath())
        }
    }

    suspend fun findMatching(query: String): IrRemoteProfile? {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return null
        val all = list() + IrDatabase.builtInProfiles
        return all.firstOrNull { it.name.isNotBlank() && needle.contains(it.name.lowercase()) }
            ?: all.firstOrNull { it.brand.isNotBlank() && needle.contains(it.brand.lowercase()) }
            ?: all.firstOrNull { it.category.isNotBlank() && needle.contains(it.category.lowercase()) }
    }

    private fun parseHeaderMeta(content: String): Triple<String?, String?, String?> {
        var name: String? = null
        var category: String? = null
        var brand: String? = null
        for (line in content.lineSequence()) {
            if (!line.startsWith("#")) continue
            when {
                name == null && line.startsWith("# Remote:") -> name = line.removePrefix("# Remote:").trim().ifEmpty { null }
                category == null && line.startsWith("# Category:") -> category = line.removePrefix("# Category:").trim().ifEmpty { null }
                brand == null && line.startsWith("# Brand:") -> brand = line.removePrefix("# Brand:").trim().ifEmpty { null }
            }
            if (name != null && category != null && brand != null) break
        }
        return Triple(name, category, brand)
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "remote" }.take(48)
}
