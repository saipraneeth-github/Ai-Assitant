package com.example.myassistant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.myassistant.BuildConfig
import com.example.myassistant.core.AssistantState

@Composable
fun AssistantScreen(viewModel: AssistantViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    val mode by viewModel.mode.collectAsState()
    val transcript by viewModel.transcript.collectAsState()
    val permission by viewModel.permissionRequest.collectAsState()
    val modelStatus by viewModel.modelStatus.collectAsState()
    var showModelTest by remember { mutableStateOf(false) }
    var command by remember { mutableStateOf("") }

    if (showModelTest) {
        ModelTestScreen(viewModel) {
            viewModel.cancelDebugGeneration()
            showModelTest = false
        }
        return
    }

    val requester = rememberPermissionRequester(
        permission = permission,
        rationale = rationaleFor(permission),
        onResult = viewModel::onPermissionResult,
    )
    LaunchedEffect(permission) { if (permission != null) requester.request() }
    requester.RationaleDialog()

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
        ) {
            Text("MyAssistant", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text(stateLabel(state), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            // T-057: the selected chip is the active web mode (always visible, ARCHITECTURE §9).
            ModeToggle(mode = mode, onModeChange = viewModel::setMode)
            Spacer(Modifier.height(8.dp))

            // Debug model status (T-051): side-load with adb push, then tap Refresh.
            Text("Models (debug)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            modelStatus.forEach { status ->
                Text(
                    "Model installed: ${if (status.installed) "yes" else "no"} — ${status.info.fileName}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("Push files to: ${viewModel.modelsDirPath}", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = viewModel::refreshModelStatus) { Text("Refresh model status") }
            if (BuildConfig.DEBUG) {
                TextButton(
                    onClick = { showModelTest = true },
                    enabled = state == AssistantState.IDLE && permission == null,
                ) { Text("Test local model") }
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(modifier = Modifier.weight(1f)) {
                items(transcript) { entry -> TranscriptRow(entry) }
            }

            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = command,
                onValueChange = { command = it.take(400) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Type a command") },
                singleLine = true,
                trailingIcon = {
                    TextButton(
                        enabled = state == AssistantState.IDLE && permission == null && command.isNotBlank(),
                        onClick = { viewModel.onText(command.trim()); command = "" },
                    ) { Text("Run") }
                },
            )
            Button(
                onClick = viewModel::onTalk,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                Text(
                    if (state == AssistantState.IDLE) "Talk" else "Stop",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun ModelTestScreen(viewModel: AssistantViewModel, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val run by viewModel.modelRun.collectAsState()
    var prompt by remember { mutableStateOf("") }
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            TextButton(onClick = onClose) { Text("Back to assistant") }
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Prompt") },
                maxLines = 6,
                enabled = !run.running,
            )
            if (run.running) {
                Button(onClick = viewModel::cancelDebugGeneration) { Text("Cancel generation") }
            } else {
                Button(onClick = { viewModel.generateDebug(prompt) }, enabled = prompt.isNotBlank()) {
                    Text("Generate (streamed)")
                }
                TextButton(onClick = viewModel::unloadDebugModel) { Text("Release model") }
            }
            run.loadMs?.let { Text("Model load ${it} ms") }
            run.firstChunkMs?.let { Text("First output ${it} ms after load") }
            run.chunksPerSecond?.let { Text("Approx. $it text chunks/sec") }
            run.message?.let { Text(it) }
            Text(run.output)
        }
    }
}

@Composable
private fun TranscriptRow(entry: TranscriptEntry) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        val label = if (entry.kind == TranscriptEntry.Kind.HEARD) "You" else "Assistant"
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        if (entry.kind == TranscriptEntry.Kind.RESPONDED &&
            (entry.keyPoints.isNotEmpty() || entry.sources.isNotEmpty())
        ) {
            ResultsPanel(entry.text, entry.keyPoints, entry.sources)
        } else {
            Text(entry.text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private fun stateLabel(state: AssistantState): String = when (state) {
    AssistantState.IDLE -> "Tap Talk and speak."
    AssistantState.LISTENING -> "Listening…"
    AssistantState.THINKING -> "Thinking…"
    AssistantState.SPEAKING -> "Speaking…"
}
