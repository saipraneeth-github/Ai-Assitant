package com.example.myassistant.ui

import android.app.ActivityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.myassistant.llm.TextBackend
import com.example.myassistant.llm.TextPerformance
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Only the completed native benchmark is a token count. A stream delta is not a token. */
internal fun decodeLabel(snapshot: TextPerformance?): String {
    if (snapshot?.active == null) return "Not loaded"
    val rate = snapshot.decodeTokensPerSecond?.takeIf { it.isFinite() && it > 0 }
        ?: return "Not measured"
    return if (rate < 0.1) "<0.1 tokens/s" else String.format(Locale.ROOT, "%.1f tokens/s", rate)
}

internal fun backendNotice(snapshot: TextPerformance?): String? {
    if (snapshot?.active == null) return null
    val note = snapshot.note?.takeIf { it.isNotBlank() }
    if (snapshot.active != TextBackend.CPU || snapshot.requested == TextBackend.CPU) return note
    val label = if (snapshot.requested == TextBackend.GPU) "GPU fallback" else "Auto chose CPU"
    return "$label: ${note ?: "Reason unavailable."}"
}

@Composable
internal fun PerformanceDashboard(snapshot: TextPerformance?, viewModel: AssistantViewModel) {
    Text(
        "Model performance",
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    val loaded = snapshot?.takeIf { it.active != null }
    MetricPair(
        "Model load", loaded?.loadMs?.let { "$it ms" } ?: "Not measured",
        "Last decode", decodeLabel(snapshot),
    )
    Text(
        "Load is measured once per model start. Native token speed is available only after generation.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (loaded != null) {
        MetricPair(
            "Context limit", loaded.contextTokens?.let { "$it tokens" } ?: "Unknown",
            "RAM above reserve before load", loaded.headroomMiB?.let { "$it MiB" } ?: "Unknown",
        )
    }
    AppMemory(viewModel)
}

@Composable
private fun MetricPair(left: String, leftValue: String, right: String, rightValue: String) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 264.dp * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric(left, leftValue)
                Metric(right, rightValue)
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Metric(left, leftValue, Modifier.weight(1f))
                Metric(right, rightValue, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AppMemory(viewModel: AssistantViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current.applicationContext
    var total by remember { mutableStateOf<Long?>(null) }
    var pss by remember { mutableStateOf<Long?>(null) }
    // Keep the relatively expensive PSS read off the main thread and independent of backend refresh.
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            total = withContext(Dispatchers.IO) {
                try {
                    val info = ActivityManager.MemoryInfo()
                    context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
                    (info.totalMem / 1_048_576L).takeIf { it > 0 }
                } catch (_: RuntimeException) {
                    null
                }
            }
            while (true) {
                pss = try {
                    viewModel.appMemoryMiB().takeIf { it > 0 }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: RuntimeException) {
                    null
                }
                delay(3_000)
            }
        }
    }
    MetricPair(
        "App memory (PSS)", pss?.let { "$it MiB" } ?: "Unavailable",
        "Total device RAM", total?.let { "$it MiB" } ?: "Unavailable",
    )
}

@Composable
internal fun ModelRunMessage(viewModel: AssistantViewModel) {
    val run by viewModel.modelRun.collectAsState()
    run.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

// Confine output and rapidly changing chunk-rate updates to the visible debug test.
@Composable
internal fun DebugRunOutput(viewModel: AssistantViewModel, snapshot: TextPerformance?) {
    val run by viewModel.modelRun.collectAsState()
    if (run.message == null) {
        run.loadMs?.let { Text("Test load call: $it ms (may already be loaded)") }
        run.firstChunkMs?.let { Text("First test output: $it ms after load") }
        run.chunksPerSecond?.let {
            Text("${if (run.running) "Live" else "Last test"}: $it text chunks/s (not tokens)")
        }
    }
    if (snapshot?.active != null) {
        Text("Currently running on: ${snapshot.active.label}")
        if (!run.running) Text("Last engine decode: ${decodeLabel(snapshot)}")
    }
    run.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    if (run.output.isNotBlank()) Text(run.output, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun BackendComparison(viewModel: AssistantViewModel, model: String, enabled: Boolean) {
    val trials by viewModel.trials.collectAsState()
    val run by viewModel.modelRun.collectAsState()
    Text("Compare CPU and GPU", style = MaterialTheme.typography.titleSmall)
    Text("Run the same 96-token limit on each backend. Release the model before switching. Results show the actual backend and exclude load time.",
        style = MaterialTheme.typography.bodySmall)
    for (trial in trials.filter { it.model == model }.sortedBy { it.performance.active?.name }) {
        val label = trial.performance.active?.label.orEmpty()
        MetricPair("$label decode", decodeLabel(trial.performance), "First text / total", "${trial.firstMs} / ${trial.totalMs} ms")
    }
    run.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    if (run.running) {
        androidx.compose.material3.TextButton(onClick = viewModel::cancelDebugGeneration) { Text("Cancel") }
    } else {
        androidx.compose.material3.OutlinedButton(onClick = viewModel::runBackendTrial, enabled = enabled) { Text("Benchmark selected backend") }
    }
}
