package com.example.myassistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import com.example.myassistant.data.AppStorage
import com.example.myassistant.data.readAppStorage
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.myassistant.BuildConfig
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.ApprovalPrompt
import com.example.myassistant.core.AssistantState
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.data.SavedChatSession
import com.example.myassistant.skills.ToolPermission
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay


@Composable
internal fun ModelTabContent(
    viewModel: AssistantViewModel,
    state: AssistantState,
    permissionActive: Boolean,
    modelStatus: List<ModelStatus>,
    unlockModelRam: Boolean,
    onUnlockModelRamChange: (Boolean) -> Unit,
) {
    val run by viewModel.modelRun.collectAsState()
    var prompt by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(viewModel.isModelLoaded) }
    var memory by remember { mutableLongStateOf(0L) }
    val totalRamMiB = remember { viewModel.deviceTotalRamMiB() }
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(viewModel) {
        while (true) {
            loaded = viewModel.isModelLoaded
            memory = viewModel.appMemoryMiB()
            delay(1_000)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PrototypeCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = viewModel.activeModelId.uppercase(),
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = PrototypeMono),
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "LiteRT-LM · 8K/4K Context · ${if (unlockModelRam) "Warm RAM" else "Auto-Trim Safe"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                val ink = if (loaded) colors.secondary else colors.onSurfaceVariant
                Surface(
                    shape = CircleShape,
                    color = ink.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, ink.copy(alpha = 0.3f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(6.dp).background(ink, CircleShape))
                        Text(
                            text = if (loaded) "Loaded" else "Unloaded",
                            color = ink,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            if (totalRamMiB > 0L) {
                val fraction = (memory.toFloat() / totalRamMiB.toFloat()).coerceIn(0.02f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("App Memory (PSS / Device RAM)", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text(
                            "$memory MiB / ${String.format(Locale.ROOT, "%.1f", totalRamMiB / 1024f)} GiB",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = PrototypeMono,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                        color = if (loaded) colors.secondary else colors.primary,
                        trackColor = colors.surfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Unlock RAM Limit", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Disable Android trim/idle unload so local models stay hot in RAM.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Switch(
                    checked = unlockModelRam,
                    onCheckedChange = onUnlockModelRamChange,
                )
            }

            HorizontalDivider(color = colors.outlineVariant)

            Text("MODEL BUNDLES", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            modelStatus.forEach { status ->
                val isSelected = status.info.id == viewModel.activeModelId
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = status.info.fileName,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = PrototypeMono,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (status.installed && !isSelected) {
                            OutlinedButton(
                                onClick = { viewModel.switchModel(status.info) },
                                enabled = !run.running && state == AssistantState.IDLE,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            ) {
                                Text("Use", fontSize = 11.sp)
                            }
                        }
                        val statusBg = if (status.installed) colors.secondaryContainer else colors.surfaceVariant
                        val statusFg = if (status.installed) colors.onSecondaryContainer else colors.onSurfaceVariant
                        Surface(shape = RoundedCornerShape(8.dp), color = statusBg) {
                            Text(
                                text = when {
                                    isSelected && status.installed -> "Active"
                                    status.installed -> "Installed"
                                    else -> "Missing"
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = statusFg,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.outlineVariant)

            Text(
                text = "Side-load directory: ${viewModel.modelsDirPath}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = viewModel::refreshModelStatus,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Refresh", fontSize = 12.sp)
                }
                if (!loaded) {
                    Button(
                        onClick = viewModel::loadActiveModel,
                        enabled = !run.running && state == AssistantState.IDLE && !permissionActive,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Load Model", fontSize = 12.sp)
                    }
                } else {
                    OutlinedButton(
                        onClick = viewModel::unloadDebugModel,
                        enabled = !run.running && state == AssistantState.IDLE && !permissionActive,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Release Model", fontSize = 12.sp)
                    }
                }
            }
        }

        AppStorageCard()

        if (!BuildConfig.DEBUG) run.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (BuildConfig.DEBUG) {
            PrototypeCard {
                Text(
                    text = "BENCHMARK TELEMETRY",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Prompt") },
                    maxLines = 5,
                    enabled = !run.running,
                    shape = RoundedCornerShape(12.dp),
                )
                if (run.running) {
                    Button(
                        onClick = viewModel::cancelDebugGeneration,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                    ) {
                        Text("Cancel generation")
                    }
                } else {
                    Button(
                        onClick = { viewModel.generateDebug(prompt.ifBlank { "Explain in one sentence why the sky looks blue." }) },
                        enabled = state == AssistantState.IDLE && !permissionActive,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Stream Smoke Test")
                    }
                }
                run.loadMs?.let { Text("Model load: $it ms", style = MaterialTheme.typography.bodySmall, fontFamily = PrototypeMono) }
                run.firstChunkMs?.let { Text("First output: $it ms after load", style = MaterialTheme.typography.bodySmall, fontFamily = PrototypeMono) }
                run.chunksPerSecond?.let { Text("Approx. $it text chunks/sec", style = MaterialTheme.typography.bodySmall, fontFamily = PrototypeMono) }
                run.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                if (run.output.isNotBlank()) {
                    HorizontalDivider(color = colors.outlineVariant)
                    Text(run.output, style = MaterialTheme.typography.bodyMedium)
                }
            }

            PrototypeCard {
                Text("GATE L — IMAGE INPUT", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                Text(
                    "Debug probe: does this bundle accept an image? Vision features stay disabled until it passes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                val gateL by viewModel.gateL.collectAsState()
                val gateLRunning by viewModel.gateLRunning.collectAsState()
                Button(
                    onClick = viewModel::runGateL,
                    enabled = !gateLRunning && state == AssistantState.IDLE && !permissionActive,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(if (gateLRunning) "Probing…" else "Run Gate L (image input)")
                }
                gateL?.let { verdict ->
                    Text(
                        text = verdict.headline,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (verdict.proceedWithVision) colors.secondary else colors.onSurfaceVariant,
                    )
                    Text(verdict.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

internal fun stateLabel(state: AssistantState): String = when (state) {
    AssistantState.IDLE -> "Tap Talk and speak."
    AssistantState.LISTENING -> "Listening…"
    AssistantState.THINKING -> "Thinking…"
    AssistantState.SPEAKING -> "Speaking…"
}
