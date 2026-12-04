package com.example.myassistant.data

import android.app.usage.StorageStats
import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class AppStorage(
    val android: StorageStats?,
    val groups: List<Pair<String, Long>>,
    val bundles: List<Pair<String, Long>>,
)

internal suspend fun readAppStorage(context: Context): AppStorage = withContext(Dispatchers.IO) {
    val android = runCatching {
        context.getSystemService(StorageStatsManager::class.java)?.queryStatsForPackage(
            context.applicationInfo.storageUuid, context.packageName, Process.myUserHandle(),
        )
    }.getOrNull()
    val appFiles = context.filesDir
    val internalModels = appFiles.resolve("models")
    val externalStorage = context.getExternalFilesDir(null)
    val externalModels = externalStorage?.resolve("models")
    val speech = appFiles.resolve("recognition")
    val voices = appFiles.resolve("voices")
    val cache = context.cacheDir
    val compiledCache = context.codeCacheDir
    val externalCache = context.externalCacheDir
    val internalGroups = listOf(internalModels, speech, voices, cache, compiledCache)
    val groups = listOf(
        "Private model files" to internalModels.sizeOnDisk(),
        "External model files" to externalModels.sizeOnDisk(),
        "Offline recognition packs" to speech.sizeOnDisk(),
        "Offline playback packs" to voices.sizeOnDisk(),
        "App cache (includes LiteRT)" to cache.sizeOnDisk(),
        "Compiled code cache" to compiledCache.sizeOnDisk(),
        "External cache" to externalCache.sizeOnDisk(),
        "Other private data (chat, settings, databases)" to
            File(context.applicationInfo.dataDir).sizeOnDisk(internalGroups),
        "Other external files" to externalStorage.sizeOnDisk(listOfNotNull(externalModels)),
    )
    val bundles = listOf("Private" to internalModels, "External" to externalModels)
        .flatMap { (location, dir) ->
            dir?.listFiles().orEmpty().filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }.map {
                "$location · ${it.name}" to it.length()
            }
        }.sortedByDescending { it.second }
    AppStorage(android, groups, bundles)
}

private fun File?.sizeOnDisk(excluded: List<File> = emptyList()): Long {
    if (this == null) return 0L
    val countedLinks = mutableSetOf<Pair<Long, Long>>()
    return walkTopDown()
        .onEnter { it !in excluded && !Files.isSymbolicLink(it.toPath()) }
        .filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }
        .sumOf { file ->
            try {
                val info = Os.stat(file.path)
                if (info.st_nlink <= 1 || countedLinks.add(info.st_dev to info.st_ino)) info.st_size else 0L
            } catch (_: ErrnoException) {
                // Files may disappear while Android cleans a cache.
                file.length()
            }
        }
}
