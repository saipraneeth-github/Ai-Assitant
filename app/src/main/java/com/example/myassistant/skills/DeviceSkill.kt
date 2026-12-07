package com.example.myassistant.skills

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.DeviceAction
import com.example.myassistant.nlu.DeviceParser
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Local device controls (T-028): flashlight, media volume, and intelligent installed-app launching.
 *
 * App discovery inspects every launchable app via PackageManager (both activity label, application
 * label, and package name) using:
 * 1. Fast exact / prefix / token / fuzzy matching.
 * 2. On-device Gemma semantic resolution when a name is descriptive, abbreviated, or ambiguous
 *    (e.g. "open my music player", "open Tune" -> InnerTune / ViTune / YouTube Music) — no
 *    hardcoded aliases required.
 */
class DeviceSkill(private val llm: LlmEngine? = null) : Skill {
    override val id = "device"

    override fun match(utterance: Utterance): Match? {
        val command = DeviceParser.parse(utterance.text) ?: return null
        val score = if (command.action == DeviceAction.OPEN_APP) 0.75f else 1f
        return Match(score, mapOf("action" to command.action.name, "appName" to (command.appName ?: "")))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val action = DeviceAction.valueOf(match.slots.getValue("action"))
        val context = ctx.appContext
        return when (action) {
            DeviceAction.FLASHLIGHT_ON -> setTorch(context, true)
            DeviceAction.FLASHLIGHT_OFF -> setTorch(context, false)
            DeviceAction.VOLUME_UP -> adjustVolume(context, AudioManager.ADJUST_RAISE, "Volume up.")
            DeviceAction.VOLUME_DOWN -> adjustVolume(context, AudioManager.ADJUST_LOWER, "Volume down.")
            DeviceAction.VOLUME_MUTE -> adjustVolume(context, AudioManager.ADJUST_MUTE, "Media volume muted.")
            DeviceAction.VOLUME_UNMUTE -> adjustVolume(context, AudioManager.ADJUST_UNMUTE, "Media volume unmuted.")
            DeviceAction.VOLUME_MAX -> maxVolume(context)
            DeviceAction.OPEN_APP -> openApp(context, match.slots.getValue("appName"))
        }
    }

    private fun setTorch(context: Context, on: Boolean): AssistantResponse {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return try {
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return AssistantResponse("This device has no flashlight.")
            cameraManager.setTorchMode(cameraId, on)
            AssistantResponse(if (on) "Flashlight on." else "Flashlight off.")
        } catch (_: Exception) {
            AssistantResponse(Spoken.failed("control the flashlight"))
        }
    }

    private fun adjustVolume(context: Context, direction: Int, message: String): AssistantResponse {
        val audio = context.getSystemService(AudioManager::class.java)
            ?: return AssistantResponse(Spoken.failed("change the media volume"))
        return try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
            AssistantResponse(message)
        } catch (_: SecurityException) {
            AssistantResponse(Spoken.failed("change the media volume"))
        }
    }

    private fun maxVolume(context: Context): AssistantResponse {
        val audio = context.getSystemService(AudioManager::class.java)
            ?: return AssistantResponse(Spoken.failed("change the media volume"))
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
        return AssistantResponse("Volume at maximum.")
    }

    private data class InstalledApp(
        val info: ResolveInfo,
        val activityLabel: String,
        val appLabel: String,
        val packageName: String,
    ) {
        val displayLabel: String get() = activityLabel.ifBlank { appLabel }.ifBlank { packageName }
    }

    private suspend fun openApp(context: Context, appName: String): AssistantResponse {
        if (appName.isEmpty()) return AssistantResponse("Which app should I open?")
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val rawApps: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcher, 0)
        }.filter { it.activityInfo.packageName != context.packageName }

        val installed = rawApps.distinctBy { it.activityInfo.packageName }.map { info ->
            val actLabel = info.loadLabel(pm)?.toString()?.trim().orEmpty()
            val appLabel = runCatching { pm.getApplicationLabel(info.activityInfo.applicationInfo).toString().trim() }
                .getOrDefault("")
            InstalledApp(info, actLabel, appLabel, info.activityInfo.packageName)
        }

        val query = normalizeAppLabel(appName)
        if (query.isEmpty()) return AssistantResponse("Which app should I open?")

        // Stage 1: Fast deterministic + fuzzy ranking across activity label, app label, and package name.
        val scored = installed.mapNotNull { app ->
            val score = maxOf(
                scoreAppMatch(query, app.activityLabel, app.packageName, appName),
                scoreAppMatch(query, app.appLabel, app.packageName, appName),
            )
            if (score > 0f) app to score else null
        }.sortedWith(
            compareByDescending<Pair<InstalledApp, Float>> { it.second }.thenBy { it.first.displayLabel.length },
        )

        val exact = installed.filter {
            normalizeAppLabel(it.activityLabel) == query || normalizeAppLabel(it.appLabel) == query ||
                it.packageName.equals(appName, ignoreCase = true)
        }
        if (exact.size == 1) return launchApp(context, pm, exact.single())

        if (exact.isEmpty()) {
            if (query == "whatsapp" || query == "whatsappbusiness") {
                return AssistantResponse("I couldn't find $appName on this phone.")
            }
            val proposed = scored.singleOrNull()?.first ?: if (scored.isEmpty()) resolveWithGemma(appName, installed) else null
            if (proposed != null) return AssistantResponse("Did you mean ${proposed.displayLabel}?",
                pending = Confirm(onYes = { launchApp(context, pm, proposed) }))
        }

        if (scored.size > 1) {
            val labels = scored.take(4).joinToString(", ") { it.first.displayLabel }
            return AssistantResponse(
                "More than one app matches $appName: $labels. Try saying the full app name.",
                origin = AnswerOrigin.LOCAL,
            )
        }

        return AssistantResponse("I couldn't find an installed app matching $appName.", origin = AnswerOrigin.LOCAL)
    }

    private suspend fun resolveWithGemma(query: String, installed: List<InstalledApp>): InstalledApp? {
        val engine = llm ?: return null
        if (installed.isEmpty()) return null
        val catalog = installed.take(120).mapIndexed { idx, app ->
            "${idx + 1}. ${app.displayLabel}"
        }.joinToString("\n")
        val prompt = """
            The user wants to open an Android app by saying: "$query"
            Pick the SINGLE best matching app from this installed apps list (handle abbreviations, typos, or descriptions like "music player" or "cab app").
            Reply with ONLY the exact app name from the list, or NONE if no app matches.

            Installed apps:
            $catalog
        """.trimIndent()
        val raw = runCatching {
            withTimeoutOrNull(8_000L) { engine.generate(prompt, maxTokens = 24) }
        }.getOrNull()?.trim()?.trim('"', '\'', '.') ?: return null
        if (raw.isBlank() || raw.equals("NONE", ignoreCase = true)) return null
        val norm = normalizeAppLabel(raw)
        return installed.firstOrNull {
            it.displayLabel.equals(raw, ignoreCase = true) ||
                normalizeAppLabel(it.displayLabel) == norm ||
                normalizeAppLabel(it.appLabel) == norm
        }
    }

    private fun launchApp(context: Context, pm: PackageManager, app: InstalledApp): AssistantResponse {
        if (context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true) {
            return AssistantResponse("Unlock your phone to open ${app.displayLabel}.", origin = AnswerOrigin.LOCAL)
        }
        val pkg = app.packageName
        val launchIntent = pm.getLaunchIntentForPackage(pkg)
            ?: Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(pkg, app.info.activityInfo.name)
        return try {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            AssistantResponse("Opening ${app.displayLabel}.", origin = AnswerOrigin.LOCAL)
        } catch (_: ActivityNotFoundException) {
            AssistantResponse("I found ${app.displayLabel}, but Android couldn't launch it.", origin = AnswerOrigin.LOCAL)
        } catch (_: SecurityException) {
            AssistantResponse("Android blocked opening ${app.displayLabel} from here.", origin = AnswerOrigin.LOCAL)
        }
    }

    private fun scoreAppMatch(queryNorm: String, label: String, pkg: String, rawQuery: String): Float {
        if (label.isBlank()) return 0f
        val labelNorm = normalizeAppLabel(label)
        val pkgTail = normalizeAppLabel(pkg.substringAfterLast('.'))
        if (labelNorm == queryNorm || pkg.equals(rawQuery, ignoreCase = true) || pkgTail == queryNorm) return 1.0f
        if (labelNorm.startsWith(queryNorm)) return 0.92f
        val labelWords = label.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (labelWords.any { it == queryNorm }) return 0.90f
        if (labelWords.any { queryNorm.length >= 3 && it.startsWith(queryNorm) }) return 0.82f
        if (labelNorm.contains(queryNorm) && queryNorm.length >= 3) return 0.78f
        if (pkgTail.contains(queryNorm) && queryNorm.length >= 3) return 0.72f

        val bestWordDist = labelWords.minOfOrNull { ContactMatcher.levenshtein(queryNorm, it) } ?: Int.MAX_VALUE
        val fullDist = ContactMatcher.levenshtein(queryNorm, labelNorm)
        val dist = minOf(bestWordDist, fullDist)
        return when {
            dist == 1 && queryNorm.length >= 3 -> 0.65f
            dist == 2 && queryNorm.length >= 5 -> 0.55f
            else -> 0f
        }
    }
}

internal fun normalizeAppLabel(name: String): String = name.lowercase().filter(Char::isLetterOrDigit)
