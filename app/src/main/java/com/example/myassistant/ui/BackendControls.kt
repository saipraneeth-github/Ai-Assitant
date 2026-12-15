package com.example.myassistant.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.myassistant.AppContainer
import com.example.myassistant.llm.GpuGuard
import com.example.myassistant.llm.TextBackend
import com.example.myassistant.llm.TextPerformance
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun PreviewBackendCard(container: AppContainer) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val models = container.modelManager
    var snapshot by remember(models) { mutableStateOf(models.textPerformance) }
    var releasing by remember(models) { mutableStateOf(false) }
    var releaseBusy by remember(models) { mutableStateOf(false) }
    LaunchedEffect(lifecycle, models) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                snapshot = models.textPerformance
                delay(1_000)
            }
        }
    }
    PrototypeCard {
        Text("AI Model", style = MaterialTheme.typography.titleMedium)
        PreviewBackendControls(container, snapshot, enabled = !releasing)
        if (snapshot?.active != null) {
            OutlinedButton(enabled = !releasing, onClick = {
                releasing = true
                releaseBusy = false
                container.scope.launch {
                    try {
                        releaseBusy = !models.unloadAndAwait()
                        snapshot = models.textPerformance
                    } finally {
                        releasing = false
                    }
                }
            }) { Text(if (releasing) "Releasing model…" else "Release model") }
            if (releaseBusy) Text(if (models.stopping) "Model still stopping. Retry release or restart the app." else "Finish the current turn first.")
        }
    }
}

/** Both Settings and Engine observe the same application-scoped selection and guard. */
@Composable
internal fun PreviewBackendControls(
    container: AppContainer,
    snapshot: TextPerformance?,
    enabled: Boolean = true,
) {
    val preferences = container.previewBackend ?: return
    val state by preferences.state.collectAsState()
    LaunchedEffect(preferences) { preferences.restore() }
    if (!state.ready) {
        Text("Reading backend settings...")
        return
    }
    val available = enabled && !state.working && state.guard != GpuGuard.UNAVAILABLE
    val canSelect = available && snapshot?.active == null
    BackendChoice(state.preferred, snapshot, canSelect) { option ->
        container.scope.launch { preferences.choose(option) }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
            value = state.remember,
            enabled = available,
            role = Role.Switch,
            onValueChange = { value -> container.scope.launch { preferences.remember(value) } },
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Remember my backend", Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = state.remember, onCheckedChange = null, enabled = available)
    }
    Text(
        if (state.remember) "Restart keeps your selected backend, even after a CPU fallback."
        else "This session only. Restart defaults to CPU.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (!state.working && (state.guard == GpuGuard.FAILED || state.guard == GpuGuard.PENDING)) {
        Text(
            if (state.guard == GpuGuard.FAILED) "GPU startup failed. New loads use CPU until you retry."
            else "GPU startup wasn't confirmed. New loads use CPU until you retry.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (state.preferred != TextBackend.CPU) {
            OutlinedButton(
                enabled = canSelect,
                onClick = { container.scope.launch { preferences.retryGpu() } },
            ) { Text("Retry GPU on next load") }
        }
    }
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Text("GPU and Auto are experimental. Only startup can retry on CPU.", style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun BackendChoice(
    selected: TextBackend,
    snapshot: TextPerformance?,
    enabled: Boolean,
    onChoose: (TextBackend) -> Unit,
) {
    Text("Processing backend", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        if (maxWidth < 224.dp * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextBackend.entries.forEach {
                    BackendOption(it, selected, enabled, onChoose, Modifier.fillMaxWidth())
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextBackend.entries.forEach {
                    BackendOption(it, selected, enabled, onChoose, Modifier.weight(1f))
                }
            }
        }
    }
    Text("Selected: ${selected.label}")
    Text("Currently running on: ${snapshot?.active?.label ?: "Not loaded"}")
    backendNotice(snapshot)?.let {
        Text(
            it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
        )
    }
    Text("Automatic CPU fallback: Enabled", style = MaterialTheme.typography.bodySmall)
    if (snapshot?.active != null) {
        Text("Finish the current turn and release the model to change backend.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BackendOption(
    option: TextBackend,
    selected: TextBackend,
    enabled: Boolean,
    onChoose: (TextBackend) -> Unit,
    modifier: Modifier,
) {
    val chosen = option == selected
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (chosen) colors.primaryContainer else colors.surface,
        border = BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) colors.primary else colors.outlineVariant),
        modifier = modifier,
    ) {
        Box(
            Modifier.heightIn(min = 48.dp).selectable(
                selected = chosen, enabled = enabled, role = Role.RadioButton,
                onClick = { if (!chosen) onChoose(option) },
            ).padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                option.label,
                style = MaterialTheme.typography.labelLarge,
                color = if (chosen) colors.onPrimaryContainer else colors.onSurfaceVariant,
                fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
            )
        }
    }
}
