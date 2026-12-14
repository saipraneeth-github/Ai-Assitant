package com.example.myassistant.ui

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.core.AssistantEvent
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.Match
import com.example.myassistant.core.Orchestrator
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.SttEngine
import com.example.myassistant.core.SttResult
import com.example.myassistant.core.TtsEngine
import com.example.myassistant.core.Utterance
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Uses the production Home composer and editor state, with no microphone or real action sink. */
@RunWith(AndroidJUnit4::class)
class TranscriptCorrectionUiPhoneTest {
    @Test
    fun edits_only_on_explicit_send_preserves_typed_draft_and_blocks_stale_approval() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testTranscriptCorrection") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val micTurns = ArrayDeque(listOf("echo all canos", "echo next phrase"))
        val executions = AtomicInteger(0)
        val microphone = object : SttEngine {
            override suspend fun listen(): SttResult = SttResult.Text(micTurns.removeFirst())
            override fun cancel() = Unit
        }
        val speaker = object : TtsEngine {
            override suspend fun speak(text: String) = Unit
            override fun stop() = Unit
        }
        val skill = object : Skill {
            override val id = "correction-test-only"
            override fun match(utterance: Utterance) = Match(1f).takeIf {
                utterance.text.startsWith("echo ") || utterance.text == "test protected action"
            }
            override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match) =
                if (utterance.text.startsWith("echo ")) {
                    AssistantResponse(spoken = "", display = "Echo: ${utterance.text.removePrefix("echo ")}")
                } else AssistantResponse(spoken = "", display = "Test approval", pending = Confirm(onYes = {
                    executions.incrementAndGet()
                    AssistantResponse("Fake action")
                }))
        }
        val assistant = Orchestrator(
            microphone, speaker, SkillRouter(listOf(skill)),
            object : SkillContext { override val appContext = context },
            scope,
        )
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MainActivity
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    val state by assistant.state.collectAsState()
                    val approval by assistant.approval.collectAsState()
                    val offer by assistant.transcriptCorrection.collectAsState()
                    val typed = rememberTextFieldState()
                    val editor = remember(typed) { TranscriptComposerDraft(typed) }
                    val entries = remember { mutableStateListOf<TranscriptEntry>() }
                    LaunchedEffect(assistant) {
                        assistant.events.collect { event ->
                            when (event) {
                                is AssistantEvent.Heard -> entries.add(TranscriptEntry(TranscriptEntry.Kind.HEARD, event.text))
                                is AssistantEvent.Responded -> entries.add(TranscriptEntry(TranscriptEntry.Kind.RESPONDED, event.response.display))
                                is AssistantEvent.PermissionNeeded -> error("Test fixture must not request permissions")
                            }
                        }
                    }
                    MaterialTheme {
                        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().semantics {
                            contentDescription = "Synthetic transcript editor"
                        }) {
                            AssistantHomeContent(
                                assistantName = "Assistant",
                                showQuickActions = true,
                                state = state,
                                transcript = entries.toList(),
                                approval = approval,
                                liveTranscript = "",
                                voiceLevel = 0f,
                                streamingResponse = "",
                                internetLookups = InternetLookups.OFF,
                                permissionActive = false,
                                onTalk = assistant::onTalk,
                                onFinishSpeaking = assistant::onFinishSpeaking,
                                onText = assistant::onText,
                                onApproval = assistant::onApproval,
                                command = editor.command,
                                editingTranscript = editor.correctionId != null,
                                correctionCurrent = editor.correctionId != null && editor.correctionId == offer?.id,
                                onSendCorrection = { editor.send(it, assistant::submitTranscriptCorrection) },
                                onCancelCorrection = editor::clear,
                                onEditTranscript = offer?.let { turn ->
                                    { assistant.beginTranscriptCorrection(turn.id)?.let(editor::begin); Unit }
                                },
                            )
                        }
                    }
                }
            }

            // MainActivity initially renders its production composer with the same label.
            // Wait for replacement before targeting a field or dispatching a test click.
            node("Synthetic transcript editor")
            instrumentation.waitForIdleSync()
            setText("Type a command", "unsent typed draft")
            click("Talk")
            click("Edit last transcript")
            expectText("Edit spoken transcript", "echo all canos")
            node("Echo: all canos")
            click("Cancel edit")
            expectText("Type a command", "unsent typed draft")

            click("Edit last transcript")
            setText("Edit spoken transcript", "echo volcanoes")
            expectText("Edit spoken transcript", "echo volcanoes")
            node("Echo: all canos")
            assertTrue("Editing alone must not route the corrected request", find("Echo: volcanoes") == null)
            click("Send corrected transcript")
            node("Echo: volcanoes")
            node("Echo: all canos")
            expectText("Type a command", "unsent typed draft")

            click("Talk")
            click("Edit last transcript")
            instrumentation.runOnMainSync { assistant.onText("test protected action") }
            node("This transcript is no longer current.")
            assertFalse(node("Send corrected transcript").isEnabled)
            assertEquals(0, executions.get())
            click("Cancel edit")
            expectText("Type a command", "unsent typed draft")
        } finally {
            instrumentation.runOnMainSync {
                assistant.cancel()
                scope.cancel()
                activity.finish()
            }
        }
    }

    private fun click(label: String) {
        val button = awaitNode("enabled button '$label' with ACTION_CLICK") {
            actionable(label, AccessibilityNodeInfo.ACTION_CLICK)
        }
        assertTrue("Android rejected ACTION_CLICK for '$label'", button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun setText(label: String, value: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val labeled = node(label)
        val editor = actionable(label, AccessibilityNodeInfo.ACTION_SET_TEXT, editable = true)
        val accepted = editor?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }) ?: false
        if (!accepted) {
            // Compose may expose ACTION_SET_TEXT only after the real text field is focused.
            val target = android.graphics.Rect().also(labeled::getBoundsInScreen)
            check(!target.isEmpty) { "The labeled fixture composer is not visible" }
            automation.executeShellCommand("input tap ${target.centerX()} ${target.centerY()}").close()
            val focused = awaitNode("focused fixture composer '$label'") {
                actionable(label, AccessibilityNodeInfo.ACTION_SET_TEXT, editable = true)
                    ?: visibleNodes().firstOrNull { it.isFocused && it.isEditable }
            }
            assertTrue("Android rejected text entry for the focused fixture composer",
                focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
                }))
        }
        expectText(label, value)
    }

    private fun expectText(label: String, value: String) {
        val editor = awaitNode("editable composer '$label' showing the expected synthetic text") {
            // UiAutomation can retain the previous text while the IME changes focus.
            visibleNodes().firstOrNull {
                it.isEditable && it.refresh() && it.text?.toString() == value
            }
        }
        assertEquals(value, editor.text.toString())
    }

    private fun node(label: String): AccessibilityNodeInfo =
        awaitNode("accessibility node '$label'") { find(label) }

    private fun awaitNode(expected: String, lookup: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 4_000
        do {
            lookup()?.let { return it }
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("Missing $expected")
    }

    private fun matches(node: AccessibilityNodeInfo, label: String): Boolean =
        node.text?.toString() == label || node.contentDescription?.toString() == label

    private fun find(label: String): AccessibilityNodeInfo? =
        visibleNodes().firstOrNull { matches(it, label) }

    private fun actionable(label: String, action: Int, editable: Boolean = false): AccessibilityNodeInfo? {
        fun hasAction(node: AccessibilityNodeInfo): Boolean =
            node.isVisibleToUser && node.isEnabled && (!editable || node.isEditable) &&
                node.actionList.any { it.id == action }
        val labeled = visibleNodes().filter { matches(it, label) }.toList()
        // The label and editor/button may be different accessibility nodes in Compose.
        // Only an exact label, its close parent, or a close descendant can match.
        labeled.firstOrNull(::hasAction)?.let { return it }
        for (node in labeled) {
            walk(node, maxDepth = 2).firstOrNull(::hasAction)?.let { return it }
            generateSequence(node.parent) { it.parent }.take(2).firstOrNull(::hasAction)?.let { return it }
        }
        return null
    }

    private fun visibleNodes(): Sequence<AccessibilityNodeInfo> {
        val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow ?: return emptySequence()
        return walk(root).filter { it.isVisibleToUser }
    }

    private fun walk(root: AccessibilityNodeInfo, maxDepth: Int = Int.MAX_VALUE): Sequence<AccessibilityNodeInfo> = sequence {
        val queue = ArrayDeque(listOf(root to 0))
        while (queue.isNotEmpty()) {
            val (next, depth) = queue.removeFirst()
            yield(next)
            if (depth < maxDepth) {
                for (i in 0 until next.childCount) next.getChild(i)?.let { queue.addLast(it to depth + 1) }
            }
        }
    }
}
