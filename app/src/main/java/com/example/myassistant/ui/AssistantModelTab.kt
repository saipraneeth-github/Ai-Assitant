package com.example.myassistant.ui

import android.Manifest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.speech.SpeechRecognizer
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import com.example.myassistant.voice.EnglishPackState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.myassistant.BuildConfig
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AssistantState
import com.example.myassistant.service.AssistantVoiceInteractionService
import com.example.myassistant.service.NotificationAccessService
import com.example.myassistant.service.VoiceForegroundService
import com.example.myassistant.voice.OnnxWakeWord
import kotlinx.coroutines.delay


@Composable
internal fun ModelTabContent(
    viewModel: AssistantViewModel,
    state: AssistantState,
    permissionActive: Boolean,
    modelStatus: List<ModelStatus>,
    unlockModelRam: Boolean,
    onUnlockModelRamChange: (Boolean) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenVoiceSettings: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
) {
    val context = LocalContext.current
    val container = (context.applicationContext as MyAssistantApp).container
    // Do not recompose the entire tab for every streamed delta.
    val selected by container.modelManager.selection.collectAsState()
    val modelRun = viewModel.modelRun.collectAsState()
    val running by remember(modelRun) { derivedStateOf { modelRun.value.running } }
    val wakeStatus by VoiceForegroundService.wakeStatus.collectAsState()
    val wakeMicPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) VoiceForegroundService.enable(context)
    }
    var prompt by remember { mutableStateOf("") }
    var loaded by remember(selected) { mutableStateOf(viewModel.isModelLoaded) }
    var performance by remember(container, selected) { mutableStateOf(container.modelManager.textPerformance) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Models") }
    if (section == "Models" || section == "Tests") {
        LaunchedEffect(lifecycleOwner, viewModel, section, running, selected) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    performance = container.modelManager.textPerformance
                    loaded = viewModel.isModelLoaded
                    delay(if (running) 500L else 1_000L)
                }
            }
        }
    }

    // Live internal component checks (Speech packs, System roles, Hardware, Security)
    val isDefaultAssistant = remember(refreshTick) {
        VoiceInteractionService.isActiveService(
            context,
            ComponentName(context, AssistantVoiceInteractionService::class.java),
        )
    }
    val hasNotificationAccess = remember(refreshTick) { NotificationAccessService.isGranted(context) }
    val hasMicPerm = remember(refreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val hasBtPerm = remember(refreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
    val hasNotifPerm = remember(refreshTick) {
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val btDevices = remember(refreshTick) {
        runCatching {
            val am = context.getSystemService(AudioManager::class.java)
            am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
                .filter {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                }
                .map { it.productName?.toString()?.ifBlank { "Bluetooth Audio" } ?: "Bluetooth Audio" }
                .distinct()
        }.getOrDefault(emptyList())
    }
    val wakeModelInstalled = remember(refreshTick) {
        OnnxWakeWord.isInstalled(context.filesDir.resolve(OnnxWakeWord.DIRECTORY))
    }
    val androidOnDeviceAvailable = remember(refreshTick) { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }
    val moonshineInstalled = remember(refreshTick) { container.englishCommandSpeechRecognition.isInstalled() }
    val englishPack by container.englishPackState.collectAsState()
    val teluguInstalled = remember(refreshTick) { container.indicSpeechRecognition.isInstalled("te") }
    val odiaInstalled = remember(refreshTick) { container.indicSpeechRecognition.isInstalled("or") }
    val odiaVoiceInstalled = remember(refreshTick) { container.indicVoicePlayback.isInstalled("or") }
    val wakeEnabled = wakeStatus == VoiceForegroundService.WakeStatus.Enabled ||
        wakeStatus == VoiceForegroundService.WakeStatus.Starting

    val sectionScroll = remember(section) { androidx.compose.foundation.ScrollState(0) }
    Column(Modifier.fillMaxSize()) {
        AssistantSectionTabs(
            options = if (BuildConfig.DEBUG) listOf("Models", "Speech", "Device", "Tests") else listOf("Models", "Speech", "Device"),
            current = section,
            label = { it },
            onSelect = { section = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(sectionScroll).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (section == "Device") {
                AssistantPageHeading("System checks") {
                    TextButton(onClick = {
                        refreshTick++
                        viewModel.refreshModelStatus()
                    }) { Text("Refresh") }
                }
            }
            when (section) {
                "Models" -> {
                    // 1. Local AI Engine Hero Card
                    PrototypeCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = selected.id.uppercase(),
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = PrototypeMono),
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "LiteRT-LM · Local model · ${if (unlockModelRam) "Idle unload off" else "Auto-Trim Safe"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = PrototypeMono,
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
                                        text = if (loaded) "LOADED" else "NOT LOADED",
                                        color = ink,
                                        fontFamily = PrototypeMono,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                        if (running && !loaded) {
                            Text("Loading model...", style = MaterialTheme.typography.bodyMedium)
                        }
                        PerformanceDashboard(performance, viewModel)
                        BackendComparison(viewModel, container.modelManager.active.fileName,
                            enabled = !running && state == AssistantState.IDLE && !permissionActive)
                        HorizontalDivider(color = colors.outlineVariant)
                        performance?.let { snapshot ->
                            val idle = !running && state == AssistantState.IDLE && !permissionActive
                            if (container.previewBackend != null) {
                                PreviewBackendControls(container, snapshot, enabled = idle)
                            } else {
                                BackendChoice(snapshot.requested, snapshot, enabled = !loaded && idle) { option ->
                                    container.modelManager.selectTextBackend(option)
                                    performance = container.modelManager.textPerformance
                                }
                                Text(
                                    "GPU and Auto are experimental. This session only. Restart defaults to CPU.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        HorizontalDivider(color = colors.outlineVariant)
                        // Keep Model Warm in RAM
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Keep Model Warm in RAM", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "Disable idle unload so local Gemma responds immediately.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = unlockModelRam,
                                onCheckedChange = onUnlockModelRamChange,
                            )
                        }
                        // Hey Echo Wake Word (ONNX) live toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Hey Echo Wake Word (ONNX)", style = MaterialTheme.typography.labelLarge)
                                val wakeSubtitle = when (val s = wakeStatus) {
                                    VoiceForegroundService.WakeStatus.Enabled -> "Listening on-device via foreground mic service"
                                    VoiceForegroundService.WakeStatus.Starting -> "Starting wake-word engine…"
                                    VoiceForegroundService.WakeStatus.Off ->
                                        if (wakeModelInstalled) "Model installed · toggle on for hands-free wake"
                                        else "Install wake model in Voice & Language"
                                    is VoiceForegroundService.WakeStatus.Error -> s.message
                                }
                                Text(
                                    text = wakeSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (wakeStatus is VoiceForegroundService.WakeStatus.Error) colors.error else colors.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = wakeEnabled,
                                onCheckedChange = { enable ->
                                    if (enable) {
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                            VoiceForegroundService.enable(context)
                                        } else {
                                            wakeMicPermission.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    } else {
                                        VoiceForegroundService.disable(context)
                                    }
                                },
                            )
                        }
                        HorizontalDivider(color = colors.outlineVariant)
                        Text("MODEL BUNDLES", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        modelStatus.forEach { status ->
                            val isSelected = status.info.id == selected.id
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
                                            enabled = !running && state == AssistantState.IDLE,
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
                                            text = bundleStatusLabel(isSelected, status.installed, loaded),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = statusFg,
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    refreshTick++
                                    viewModel.refreshModelStatus()
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text("Refresh", fontSize = 12.sp)
                            }
                            if (!loaded) {
                                Button(
                                    onClick = viewModel::loadActiveModel,
                                    enabled = modelStatus.selectedInstalled(selected.id) && !running && state == AssistantState.IDLE && !permissionActive,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Text("Load Model", fontSize = 12.sp)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = viewModel::unloadDebugModel,
                                    enabled = !running && state == AssistantState.IDLE && !permissionActive,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Text("Release Model", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    if (modelStatus.selectedInstalled(selected.id) && selected.sha256 != null) {
                        androidx.compose.runtime.key(selected, refreshTick) {
                            ModelIntegrityCheck(container.modelManager, selected, !running && state == AssistantState.IDLE)
                        }
                    }
                    ModelRunMessage(viewModel)
                }
                "Speech" -> {
                    // 2. Live Offline Speech & Voice Packs Check
                    PrototypeCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Installed speech and voices", style = MaterialTheme.typography.labelSmall, color = colors.primary)
                            Surface(
                                onClick = onOpenVoiceSettings,
                                shape = CircleShape,
                                color = colors.primaryContainer,
                            ) {
                                Text(
                                    text = "Manage",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onPrimaryContainer,
                                )
                            }
                        }
                        EngineCheckRow("Android on-device recognition", if (androidOnDeviceAvailable) "AVAILABLE" else "UNAVAILABLE", androidOnDeviceAvailable)
                        HorizontalDivider(color = colors.outlineVariant)
                        EngineCheckRow("Whisper Base", when (englishPack) {
                            EnglishPackState.CHECKING -> "CHECKING"
                            EnglishPackState.READY -> "INSTALLED"
                            EnglishPackState.MISSING -> "MISSING"
                            EnglishPackState.INCOMPLETE -> "INCOMPLETE"
                            EnglishPackState.FAILED -> "SETUP FAILED"
                        }, englishPack == EnglishPackState.READY)
                        HorizontalDivider(color = colors.outlineVariant)
                        EngineCheckRow("English Command (Moonshine)", if (moonshineInstalled) "INSTALLED" else "MISSING", moonshineInstalled)
                        HorizontalDivider(color = colors.outlineVariant)
                        EngineCheckRow("Telugu (te-IN) · IndicConformer", if (teluguInstalled) "INSTALLED" else "MISSING", teluguInstalled)
                        HorizontalDivider(color = colors.outlineVariant)
                        EngineCheckRow("Odia (or-IN) · IndicConformer", if (odiaInstalled) "INSTALLED" else "MISSING", odiaInstalled)
                        HorizontalDivider(color = colors.outlineVariant)
                        EngineCheckRow("Odia Offline Voice (TTS)", if (odiaVoiceInstalled) "INSTALLED" else "MISSING", odiaVoiceInstalled)
                    }
                }
                "Device" -> {
                    // 3. Live Internal Components — System Roles, Permissions & Hardware
                    PrototypeCard {
                        Text("INTERNAL COMPONENTS & HARDWARE", style = MaterialTheme.typography.labelSmall, color = colors.primary)
                        EngineCheckRow("Default Digital Assistant", if (isDefaultAssistant) "ACTIVE" else "NOT SET", isDefaultAssistant)
                        EngineCheckRow("Notification Access", if (hasNotificationAccess) "GRANTED" else "OFF", hasNotificationAccess)
                        EngineCheckRow("Mic · BT · Notif Permissions", if (hasMicPerm && hasBtPerm && hasNotifPerm) "ALL GRANTED" else "CHECK", hasMicPerm && hasBtPerm && hasNotifPerm)
                        EngineCheckRow(
                            "Bluetooth Audio",
                            if (btDevices.isEmpty()) "NONE" else btDevices.first(),
                            btDevices.isNotEmpty(),
                        )
                        val irRanges = viewModel.irCarrierRanges.joinToString(", ") {
                            if (it.first == it.last) "${it.first / 1000}" else "${it.first / 1000}–${it.last / 1000}"
                        }
                        EngineCheckRow(
                            "IR emitter",
                            if (viewModel.irSupported) "READY" else "UNAVAILABLE",
                            viewModel.irSupported,
                        )
                        if (viewModel.irSupported && irRanges.isNotEmpty()) {
                            Text("Carrier frequencies: $irRanges kHz", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("Assistant Role", fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("Notif Access", fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    // 4. Security & Privacy Posture
                    PrototypeCard {
                        Text("Privacy", style = MaterialTheme.typography.labelSmall, color = colors.primary)
                        EngineCheckRow("Local Vault Encryption", "AES-256-GCM", true)
                        EngineCheckRow("Network Security Config", "HTTPS-ONLY", true)
                        EngineCheckRow("Web article reader", if (BuildConfig.DEBUG) "EXPERIMENTAL" else "STATIC ONLY", true)
                    }
                    // 5. Full Control Center & Diagnostics Shortcuts
                    PrototypeCard {
                        Text("System settings", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        Text(
                            "Configure Assistant Name, Your Name, Saved Places (Home & Work), Preferred Music App, Speech Rate, and Morning Daily Digest.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = onOpenSettings,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text("Open Settings", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = onOpenDiagnostics,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text("Full Diagnostics", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    AppStorageCard()
                }
                "Tests" -> {
                    if (BuildConfig.DEBUG) {
                        PrototypeCard {
                            Text(
                                text = "Text generation test",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = prompt,
                                onValueChange = { prompt = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Prompt") },
                                maxLines = 5,
                                enabled = !running,
                                shape = RoundedCornerShape(12.dp),
                            )
                            if (running) {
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
                            DebugRunOutput(viewModel, performance)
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
                else -> Unit
            }
        }
    }
}

@Composable
private fun EngineCheckRow(label: String, status: String, ok: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurface,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Surface(
            shape = CircleShape,
            color = if (ok) colors.secondaryContainer else colors.surfaceVariant,
        ) {
            Text(
                text = status,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = PrototypeMono,
                fontWeight = FontWeight.SemiBold,
                color = if (ok) colors.onSecondaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}

internal fun stateLabel(state: AssistantState): String = when (state) {
    AssistantState.IDLE -> "Tap Talk and speak."
    AssistantState.LISTENING -> "Listening…"
    AssistantState.THINKING -> "Thinking…"
    AssistantState.SPEAKING -> "Speaking…"
}
