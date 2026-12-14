package com.example.myassistant.ui

import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.core.InternetLookups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the production option selector without touching the owner's stored preferences. */
@RunWith(AndroidJUnit4::class)
class LookupSettingsUiPhoneTest {
    @Test fun allLookupModesUseTheirOwnRadioSelection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MainActivity
        try {
            val selection = java.util.concurrent.atomic.AtomicReference(InternetLookups.SEARCH_ONLY)
            instrumentation.runOnMainSync {
                activity.setContent {
                    var mode by remember { mutableStateOf(selection.get()) }
                    MaterialTheme {
                        InternetLookupsSetting(mode, {
                            mode = it
                            selection.set(it)
                        })
                    }
                }
            }
            assertTrue(isSelected(awaitRadio("Search providers only")))
            for ((label, mode) in listOf(
                "Ask first" to InternetLookups.ASK_FIRST,
                "Auto" to InternetLookups.AUTO,
                "Off" to InternetLookups.OFF,
                "Search providers only" to InternetLookups.SEARCH_ONLY,
            )) {
                val node = awaitRadio(label)
                assertTrue("Android rejected radio selection for $label", node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                awaitRadio(label, selected = true)
                assertEquals(mode, selection.get())
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun productionNavigationReachesEveryTopLevelSectionWithoutChangingSettings() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MainActivity
        try {
            fun tap(label: String) {
                val target = awaitRadio(label)
                // Compose removes the click action from the selected tab.
                if (!target.isClickable && isSelected(target)) return
                assertTrue("Android rejected navigation to $label", target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            }
            tap("Memory")
            awaitRadio("Chats", selected = true)
            for (label in listOf("Reminders", "Activity", "Saved facts", "Chats")) {
                tap(label)
                awaitRadio(label, selected = true)
            }
            tap("Tools")
            tap("Engine")
            for (label in listOf("Models", "Speech", "Device")) {
                tap(label)
                awaitRadio(label, selected = true)
            }
            tap("Back")
            tap("IR Lab")
            for (label in listOf("Remote", "Sweep", "Import", "Saved")) {
                tap(label)
                awaitRadio(label, selected = true)
            }
            tap("Assistant")
            tap("Settings")
            for (label in listOf("General", "Voice & AI", "Privacy")) {
                tap(label)
                awaitRadio(label, selected = true)
            }
            tap("Back")
            tap("Tools")
            tap("Translate")
            tap("Back")
            awaitRadio("Settings")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun isSelected(node: AccessibilityNodeInfo): Boolean =
        node.isSelected || (node.isCheckable && node.isChecked)

    private fun awaitRadio(label: String, selected: Boolean? = null): AccessibilityNodeInfo {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.elapsedRealtime() + 5_000
        do {
            val root = automation.rootInActiveWindow
            val radio = root?.let { find(it, label) }
            if (radio != null && (selected == null || isSelected(radio) == selected)) return radio
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("Missing selectable option $label (selected=$selected)")
    }

    private fun find(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (node.text?.toString() == label || node.contentDescription?.toString() == label) {
            var candidate: AccessibilityNodeInfo? = node
            while (candidate != null) {
                if (candidate.isVisibleToUser && (candidate.isClickable || isSelected(candidate))) return candidate
                candidate = candidate.parent
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            find(child, label)?.let { return it }
        }
        return null
    }
}
