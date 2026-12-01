package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.DeviceAction
import com.example.myassistant.nlu.DeviceParser

/**
 * Local device controls (T-028): flashlight (CameraManager torch mode), media volume
 * (AudioManager), and launching installed apps (PackageManager). No runtime permissions needed;
 * querying launchable apps relies on the manifest <queries> block.
 */
class DeviceSkill : Skill {
    override val id = "device"

    override fun match(utterance: Utterance): Match? {
        val command = DeviceParser.parse(utterance.text) ?: return null
        return Match(1.0f, mapOf("action" to command.action.name, "appName" to (command.appName ?: "")))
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
        } catch (e: Exception) {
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
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
        return AssistantResponse("Volume at maximum.")
    }

    private fun openApp(context: Context, appName: String): AssistantResponse {
        if (appName.isEmpty()) return AssistantResponse("Which app should I open?")
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != context.packageName }
        val query = normalizeAppLabel(appName)
        if (query.isEmpty()) return AssistantResponse("Which app should I open?")
        val exact = apps.filter {
            normalizeAppLabel(it.loadLabel(pm).toString()) == query ||
                it.activityInfo.packageName.equals(appName, ignoreCase = true)
        }
        val matches = exact.ifEmpty { apps.filter { normalizeAppLabel(it.loadLabel(pm).toString()).contains(query) } }
            .distinctBy { it.activityInfo.packageName }
        if (matches.size > 1) {
            val labels = matches.take(4).joinToString(", ") { it.loadLabel(pm).toString() }
            return AssistantResponse("More than one app matches $appName. Try its full name. I found $labels.")
        }
        val match = matches.singleOrNull() ?: return AssistantResponse("I couldn't find an app called $appName.")
        val launchIntent = launcher.setClassName(match.activityInfo.packageName, match.activityInfo.name)
        return try {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            AssistantResponse("Opening ${match.loadLabel(pm)}.")
        } catch (_: ActivityNotFoundException) {
            AssistantResponse("I couldn't find an app called $appName.")
        } catch (_: SecurityException) {
            AssistantResponse("Android couldn't open that app from here.")
        }
    }
}

internal fun normalizeAppLabel(name: String): String = name.lowercase().filter(Char::isLetterOrDigit)
