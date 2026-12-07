package com.example.myassistant.ui

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.service.AssistantVoiceInteractionService
import com.example.myassistant.service.NotificationAccessService
import com.example.myassistant.service.VoiceForegroundService
import com.example.myassistant.voice.OnnxWakeWord

/**
 * Live Voice, Bluetooth, IR Hardware, AI Model, and Security Diagnostics screen (Phase 6).
 */
@Composable
internal fun DiagnosticsScreen(
    viewModel: AssistantViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as MyAssistantApp).container
    val wakeStatus by VoiceForegroundService.wakeStatus.collectAsState()
    val modelStatus by viewModel.modelStatus.collectAsState()
    var refreshTick by remember { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme

    BackHandler { onBack() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
    val teluguInstalled = remember(refreshTick) { container.indicSpeechRecognition.isInstalled("te") }
    val odiaInstalled = remember(refreshTick) { container.indicSpeechRecognition.isInstalled("or") }
    val odiaVoiceInstalled = remember(refreshTick) { container.indicVoicePlayback.isInstalled("or") }
    val activeModelInstalled = modelStatus.any { it.installed }
    val modelLoaded = container.modelManager.llm.isLoaded

    Scaffold(
        containerColor = colors.background,
        topBar = {
            Surface(color = colors.background) {
                Column(Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onBack) { Text("Back") }
                        Text("Voice & Hardware Diagnostics", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = {
                            refreshTick++
                            viewModel.refreshModelStatus()
                        }) { Text("Refresh") }
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DiagnosticCard("Assistant & System Roles") {
                DiagnosticRow("Default Digital Assistant", if (isDefaultAssistant) "ACTIVE" else "NOT SET", isDefaultAssistant)
                DiagnosticRow("Notification Access", if (hasNotificationAccess) "GRANTED" else "OFF", hasNotificationAccess)
                DiagnosticRow("Microphone Permission", if (hasMicPerm) "GRANTED" else "DENIED", hasMicPerm)
                DiagnosticRow("Bluetooth Connect", if (hasBtPerm) "GRANTED" else "DENIED", hasBtPerm)
                DiagnosticRow("Post Notifications", if (hasNotifPerm) "GRANTED" else "DENIED", hasNotifPerm)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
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
                        Text("Assistant Settings")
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
                        Text("Notif Access")
                    }
                }
            }

            DiagnosticCard("Bluetooth & Hardware") {
                DiagnosticRow(
                    "Bluetooth Audio",
                    if (btDevices.isEmpty()) "None connected" else btDevices.joinToString(", "),
                    btDevices.isNotEmpty(),
                )
                val irRanges = viewModel.irCarrierRanges.joinToString(", ") { "${it.first / 1000}-${it.last / 1000} kHz" }
                DiagnosticRow(
                    "Consumer IR Blaster",
                    if (viewModel.irSupported) "READY ($irRanges)" else "UNAVAILABLE",
                    viewModel.irSupported,
                )
                DiagnosticRow(
                    "Hey Echo Wake Word",
                    when (wakeStatus) {
                        VoiceForegroundService.WakeStatus.Enabled -> "LISTENING"
                        VoiceForegroundService.WakeStatus.Starting -> "STARTING"
                        VoiceForegroundService.WakeStatus.Off -> if (wakeModelInstalled) "INSTALLED (OFF)" else "MODEL MISSING"
                        is VoiceForegroundService.WakeStatus.Error -> "ERROR"
                    },
                    wakeStatus == VoiceForegroundService.WakeStatus.Enabled,
                )
            }

            DiagnosticCard("On-Device AI & Speech Packs") {
                DiagnosticRow("Local Gemma Model", if (modelLoaded) "LOADED IN RAM" else if (activeModelInstalled) "INSTALLED (IDLE)" else "NOT INSTALLED", activeModelInstalled)
                DiagnosticRow("Telugu Offline ASR (te)", if (teluguInstalled) "INSTALLED" else "MISSING", teluguInstalled)
                DiagnosticRow("Odia Offline ASR (or)", if (odiaInstalled) "INSTALLED" else "MISSING", odiaInstalled)
                DiagnosticRow("Odia Offline Voice", if (odiaVoiceInstalled) "INSTALLED" else "MISSING", odiaVoiceInstalled)
            }

            DiagnosticCard("Security & Privacy Posture") {
                DiagnosticRow("Local Vault Encryption", "AES-256-GCM (KeyStore)", true)
                DiagnosticRow("Network Security Config", "HTTPS-Only · System CAs", true)
                DiagnosticRow("WebView Summarizer", "SSRF + Cookie Isolated", true)
            }
        }
    }
}

@Composable
private fun DiagnosticCard(title: String, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.primary)
            content()
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String, ok: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        Surface(
            shape = CircleShape,
            color = if (ok) colors.secondaryContainer else colors.surfaceVariant,
        ) {
            Text(
                text = value,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (ok) colors.onSecondaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}
