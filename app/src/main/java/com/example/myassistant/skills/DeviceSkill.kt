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
            DeviceAction.VOLUME_MUTE -> adjustVolume(context, AudioManager.ADJUST_MUTE, "Muted.")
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
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        return AssistantResponse(message)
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
        val query = appName.lowercase()
        // Prefer an exact label match, then a label that contains the spoken name.
        val match = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == query }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(query) }
            ?: return AssistantResponse("I couldn't find an app called $appName.")

        val launchIntent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return AssistantResponse("I couldn't find an app called $appName.")
        return try {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            AssistantResponse("Opening ${match.loadLabel(pm)}.")
        } catch (e: ActivityNotFoundException) {
            AssistantResponse("I couldn't find an app called $appName.")
        }
    }
}
