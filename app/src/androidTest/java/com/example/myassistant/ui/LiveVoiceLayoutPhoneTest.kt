package com.example.myassistant.ui

import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.core.AssistantState
import com.example.myassistant.core.Spoken
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise the actual overlay with synthetic states. No microphone, TTS or device settings changes. */
@RunWith(AndroidJUnit4::class)
class LiveVoiceLayoutPhoneTest {
    @Test fun statesAndExitStayVisible() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val activity = inst.startActivitySync(
            Intent(inst.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MainActivity
        val mode = mutableStateOf(AssistantState.IDLE)
        val failed = mutableStateOf(false)
        val bounds = mutableStateOf(320 to 520)
        val states = listOf(
            AssistantState.IDLE to "Live Voice ready",
            AssistantState.LISTENING to "Listening",
            AssistantState.THINKING to "Thinking",
            AssistantState.SPEAKING to "Speaking",
            AssistantState.SPEAKING to "Voice input paused",
        )
        try {
            inst.runOnMainSync {
                activity.setContent {
                    val (width, height) = bounds.value
                    val density = minOf(
                        activity.window.decorView.width.toFloat() / width,
                        activity.window.decorView.height.toFloat() / height,
                    ).coerceAtLeast(0.5f)
                    CompositionLocalProvider(LocalDensity provides Density(density, if (width == 320) 1.3f else 1f)) {
                        MaterialTheme {
                            Box(Modifier.requiredSize(width.dp, height.dp)) {
                                LiveVoiceOverlay(
                                    assistantName = "Jarvis",
                                    state = mode.value,
                                    voiceLevel = 0.6f,
                                    liveTranscript = "",
                                    streamingResponse = "",
                                    bargeInTriggered = false,
                                    lastResponse = "Test",
                                    captureError = if (failed.value) Spoken.BUSY else null,
                                    onInterrupt = {},
                                    onEndLive = {},
                                )
                            }
                        }
                    }
                }
            }
            for (size in listOf(320 to 520, 412 to 860, 1024 to 720)) {
                for ((state, label) in states) {
                    inst.runOnMainSync {
                        bounds.value = size
                        mode.value = state
                        failed.value = label == "Voice input paused"
                    }
                    val deadline = SystemClock.elapsedRealtime() + 5000
                    while (true) {
                        SystemClock.sleep(100)
                        val root = inst.uiAutomation.rootInActiveWindow
                        // Compose exposes virtual children. Some Android builds skip them in text search.
                        fun visible(node: AccessibilityNodeInfo?, target: String): Boolean {
                            if (node == null) return false
                            if (node.isVisibleToUser && (node.text?.contains(target) == true ||
                                    node.contentDescription?.contains(target) == true)) return true
                            return (0 until node.childCount).any { visible(node.getChild(it), target) }
                        }
                        val headline = visible(root, label)
                        val exit = visible(root, "End Live")
                        val interrupt = visible(root, "Interrupt assistant")
                        if (headline && exit && interrupt == (state == AssistantState.SPEAKING)) break
                        check(SystemClock.elapsedRealtime() < deadline) {
                            "Controls for $label at $size: headline=$headline exit=$exit interrupt=$interrupt"
                        }
                    }
                }
            }
        } finally {
            inst.runOnMainSync { activity.finish() }
        }
    }
}
