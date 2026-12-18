package com.example.myassistant.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.core.AssistantState
import org.junit.Test
import org.junit.runner.RunWith

/** Draw only synthetic content inside the test activity. No screen, audio or notification access. */
@RunWith(AndroidJUnit4::class)
class MascotMotionPhoneTest {
    @Test fun compareFrames() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val activity = inst.startActivitySync(
            Intent(inst.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MainActivity
        try {
            inst.runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        Column(Modifier.fillMaxSize().background(Color(0xFFF6F7FB)).systemBarsPadding()) {
                            Row(Modifier.weight(1f)) {
                                Sample("Ready", AssistantState.IDLE)
                                Sample("Listening", AssistantState.LISTENING)
                            }
                            Row(Modifier.weight(1f)) {
                                Sample("Thinking", AssistantState.THINKING)
                                Sample("Speaking", AssistantState.SPEAKING, MascotCue.MUSIC)
                            }
                            Row(Modifier.weight(1f)) {
                                Sample("Celebration", AssistantState.SPEAKING, MascotCue.CELEBRATE)
                                Sample("Retry", AssistantState.IDLE, MascotCue.CONFUSED)
                            }
                            AnimatedVoiceFigure(AssistantState.LISTENING, Modifier.align(Alignment.CenterHorizontally), voiceLevel = .65f, orbSize = 38.dp)
                        }
                    }
                }
            }
            SystemClock.sleep(1100)
            fun frame(): Bitmap {
                lateinit var sample: Bitmap
                inst.runOnMainSync {
                    val view = activity.window.decorView
                    sample = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(sample))
                }
                return sample
            }
            val first = frame()
            SystemClock.sleep(480)
            val second = frame()
            try {
                if (InstrumentationRegistry.getArguments().getString("preview") == "true") {
                    activity.openFileOutput("mascot-preview.png", 0).use { first.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) check(!first.sameAs(second)) { "Avatar frames did not change" }
            } finally {
                first.recycle()
                second.recycle()
            }
        } finally {
            inst.runOnMainSync { activity.finish() }
        }
    }

    @Composable
    private fun RowScope.Sample(label: String, state: AssistantState, cue: MascotCue = MascotCue.NONE) {
        val dark = state == AssistantState.THINKING || cue == MascotCue.MUSIC
        Column(
            Modifier.weight(1f).fillMaxHeight().background(if (dark) Color(0xFF10131B) else Color(0xFFF6F7FB)),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            AnimatedVoiceFigure(state, cue = cue, voiceLevel = .7f, orbSize = 172.dp)
            Text(label, color = if (dark) Color.White else Color(0xFF192442))
        }
    }
}
