package com.example.myassistant.ui

import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.data.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickActionsUiPhoneTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun topLevelBackReturnsHomeAndDeviceListsEmitter() {
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MainActivity
        try {
            await("Talk")
            repeat(2) {
                click("Memory")
                await("Chats")
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                await("Talk")
                click("Tools")
                await("IR Lab")
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                await("Talk")
            }
            click("Memory")
            await("Chats")
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await("Talk")
            click("Tools")
            click("Engine")
            click("Device")
            await("IR emitter")
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await("IR Lab")
            assertNull(findVisible("IR emitter"))
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await("Talk")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun settingsToggleHidesOnlyQuickActionsAndPersists() {
        val context = instrumentation.targetContext
        val settings = SettingsStore(context)
        val original = runBlocking { settings.showQuickActions.first() }
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MainActivity
        try {
            runBlocking { settings.setShowQuickActions(true) }
            await("Quick actions · On-device")
            click("Settings")
            click("Show Quick actions")
            runBlocking { withTimeout(5_000) { settings.showQuickActions.first { !it } } }
            click("Back")
            await("Talk")
            assertNull(findVisible("Quick actions · On-device"))
            assertNotNull(findVisible("Talk"))

            click("Settings")
            click("Show Quick actions")
            runBlocking { withTimeout(5_000) { settings.showQuickActions.first { it } } }
            click("Back")
            await("Quick actions · On-device")
            await("Talk")
        } finally {
            try {
                runBlocking { settings.setShowQuickActions(original) }
            } finally {
                instrumentation.runOnMainSync { activity.finish() }
            }
        }
    }

    private fun click(label: String) {
        var node: AccessibilityNodeInfo? = await(label)
        while (node != null && !node.isClickable) node = node.parent
        assertTrue("Could not click $label", node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
    }

    private fun await(label: String): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        do {
            findVisible(label)?.let { return it }
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("Missing visible label: $label")
    }

    private fun findVisible(label: String): AccessibilityNodeInfo? =
        instrumentation.uiAutomation.rootInActiveWindow?.let { find(it, label) }

    private fun find(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (node.isVisibleToUser && (node.text?.toString()?.contains(label) == true ||
                node.contentDescription?.toString() == label)
        ) return node
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { find(it, label) }?.let { return it }
        }
        return null
    }
}
