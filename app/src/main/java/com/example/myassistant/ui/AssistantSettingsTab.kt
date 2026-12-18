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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import androidx.compose.foundation.selection.toggleable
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
internal fun PrototypeCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun SettingsOverlayScreen(
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    androidx.activity.compose.BackHandler { onBack() }
    Scaffold(
        containerColor = colors.background,
        topBar = { AssistantHeader("Settings", onBack) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Suppress("DEPRECATION") // The value-based Material slider keeps the editable and saved rates separate.
@Composable
internal fun SettingsTabContent(
    assistantName: String,
    onSaveAssistantName: (String) -> Unit,
    userDisplayName: String = "",
    onSaveUserDisplayName: (String) -> Unit = {},
    internetLookups: InternetLookups,
    onInternetLookupsChange: (InternetLookups) -> Unit,
    homeCity: String,
    idleTimeoutMs: Long,
    unlockModelRam: Boolean,
    onUnlockModelRamChange: (Boolean) -> Unit,
    continuousVoiceChat: Boolean,
    onContinuousVoiceChatChange: (Boolean) -> Unit,
    showQuickActions: Boolean,
    onShowQuickActionsChange: (Boolean) -> Unit,
    speechRate: Float,
    onSpeechRateChange: (Float) -> Unit,
    onSaveHomeCity: (String) -> Unit,
    voiceSettingsEnabled: Boolean,
    onVoiceSettings: () -> Unit,
    onIdleTimeoutChange: (Long) -> Unit,
    toolPolicies: List<ToolPolicySetting>,
    onToolPolicyChange: (String, ToolPermission) -> Unit,
    preferredMusicApp: String = "",
    onPreferredMusicAppChange: (String) -> Unit = {},
    onOpenMemory: () -> Unit = {},
    onOpenIrRemote: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    digestCalendar: Boolean = false,
    onDigestCalendar: (Boolean) -> Unit = {},
    dailyDigestEnabled: Boolean = false,
    onDailyDigestChange: (Boolean) -> Unit = {},
    homeAddress: String = "",
    workAddress: String = "",
    onSavePlace: (String, String) -> Unit = { _, _ -> },
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val preview = (context.applicationContext as? com.example.myassistant.MyAssistantApp)
        ?.container?.takeIf { it.previewBackend != null }
    var nameDraft by remember(assistantName) { mutableStateOf(assistantName) }
    var userNameDraft by remember(userDisplayName) { mutableStateOf(userDisplayName) }
    var cityDraft by remember(homeCity) { mutableStateOf(homeCity) }
    var permTick by remember { mutableStateOf(0) }
    val appLabel = context.getString(com.example.myassistant.R.string.app_name)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permTick++
    }
    var rateDraft by remember(speechRate) { mutableStateOf(speechRate) }
    var musicDraft by remember(preferredMusicApp) { mutableStateOf(preferredMusicApp) }
    val timeoutOptions = listOf(
        "5 min" to 5L * 60_000L,
        "10 min" to 10L * 60_000L,
        "30 min" to 30L * 60_000L,
        "Never" to Long.MAX_VALUE,
    )

    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("General") }
    val sectionScroll = remember(section) { androidx.compose.foundation.ScrollState(0) }
    Column(Modifier.fillMaxSize()) {
        AssistantSectionTabs(
            if (preview != null) listOf("General", "Voice & AI", "AI Model", "Privacy")
            else listOf("General", "Voice & AI", "Privacy"),
            section,
            { it },
            { section = it },
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(sectionScroll).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (section) {
                "General" -> {
                    PrototypeCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = showQuickActions,
                                    role = Role.Switch,
                                    onValueChange = onShowQuickActionsChange,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Show Quick actions", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "Show shortcuts above the chat box.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            androidx.compose.material3.Switch(
                                checked = showQuickActions,
                                onCheckedChange = null,
                            )
                        }
                    }
                    PrototypeCard {
                        Text(
                            text = "Identity and internet access",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                        OutlinedButton(onClick = {
                            try {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                            } catch (_: android.content.ActivityNotFoundException) {
                                android.widget.Toast.makeText(context, "Open Android Settings and search for Default apps.", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }) { Text("Choose default assistant") }
                        OutlinedButton(onClick = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", "com.google.android.googlequicksearchbox", null),
                            )
                            runCatching { context.startActivity(intent) }
                                .onFailure {
                                    android.widget.Toast.makeText(
                                        context,
                                        "Open Settings -> Apps -> Google -> Open by default -> Clear.",
                                        android.widget.Toast.LENGTH_LONG,
                                    ).show()
                                }
                        }) { Text("Clear Google BT shortcut default") }
                        Text(
                            "Use the $appLabel Quick Settings tile or home-screen widget to talk. If a Bluetooth headset shortcut still opens Digital assistant settings, open Google above -> Open by default -> Clear, then press your headset button and pick $appLabel (Always).",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        SettingsTextSaveField(
                            label = "Assistant name",
                            value = nameDraft,
                            onValueChange = { nameDraft = it.take(32) },
                            placeholder = "e.g. Nova, Jarvis, MyAssistant",
                            saveEnabled = nameDraft.trim().isNotEmpty() && nameDraft.trim() != assistantName,
                            onSave = { onSaveAssistantName(nameDraft) },
                        )
                        SettingsTextSaveField(
                            label = "Your name (greetings & reminders)",
                            value = userNameDraft,
                            onValueChange = { userNameDraft = it.take(32) },
                            placeholder = "e.g. Sai (leave blank for neutral)",
                            saveEnabled = userNameDraft.trim() != userDisplayName,
                            onSave = { onSaveUserDisplayName(userNameDraft) },
                        )
                        Text("Internet lookups", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Gemma runs on this phone. Choose when Jarvis can offer web lookups. The app shows what would be shared before a search.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        InternetLookupsSetting(
                            setting = internetLookups,
                            onChange = onInternetLookupsChange,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    PrototypeCard {
                        Text(
                            text = "Everyday preferences",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                        Text("Home city (Open-Meteo weather)", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = cityDraft,
                                onValueChange = { cityDraft = it.take(80) },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("e.g. Hyderabad") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                            )
                            Button(
                                enabled = cityDraft.trim() != homeCity,
                                onClick = { onSaveHomeCity(cityDraft) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.heightIn(min = 52.dp),
                            ) {
                                Text("Save")
                            }
                        }
                        Text("Preferred music app (commute / play)", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = musicDraft,
                                onValueChange = { musicDraft = it.take(60) },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("e.g. Spotify") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                            )
                            Button(
                                enabled = musicDraft.trim() != preferredMusicApp,
                                onClick = { onPreferredMusicAppChange(musicDraft) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.heightIn(min = 52.dp),
                            ) {
                                Text("Save")
                            }
                        }
                        HorizontalDivider(color = colors.outlineVariant)
                        SettingsNavigationRow(
                            title = "Manage saved memory",
                            subtitle = "View, edit, or clear facts saved on this phone",
                            enabled = true,
                            onClick = onOpenMemory,
                        )
                        SettingsNavigationRow(
                            title = "Voice and language",
                            subtitle = "Choose offline speech language and voice",
                            enabled = voiceSettingsEnabled,
                            onClick = onVoiceSettings,
                        )
                        SettingsNavigationRow(
                            title = "IR Blaster & Flipper .ir Lab",
                            subtitle = "Universal remote, auto-sweep scanner, and .ir file importer",
                            enabled = true,
                            onClick = onOpenIrRemote,
                        )
                        SettingsNavigationRow(
                            title = "Voice & Hardware Diagnostics",
                            subtitle = "Check Default Assistant role, Bluetooth audio, IR blaster, and speech packs",
                            enabled = true,
                            onClick = onOpenDiagnostics,
                        )
                        val blocked = remember(context, permTick, dailyDigestEnabled) {
                            dailyDigestEnabled && !com.example.myassistant.service.DailyDigestReceiver.canNotify(context)
                        }
                        SettingsNavigationRow(
                            title = when {
                                blocked -> "Morning Daily Digest · BLOCKED"
                                dailyDigestEnabled -> "Morning Daily Digest · ON (8:00 AM)"
                                else -> "Morning Daily Digest · OFF"
                            },
                            subtitle = if (blocked) "Notifications are off. Enable app and Morning Daily Digest notifications below or tap this row to turn off the digest."
                                else "Tap to toggle a local 8:00 AM briefing notification of pending reminders and notes",
                            enabled = true,
                            onClick = { onDailyDigestChange(!dailyDigestEnabled) },
                        )
                        if (dailyDigestEnabled) {
                            val calendarGranted = remember(context, permTick) {
                                context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) ==
                                    android.content.pm.PackageManager.PERMISSION_GRANTED
                            }
                            SettingsNavigationRow(
                                title = "Include next calendar time " + if (digestCalendar) "(on)" else "(off)",
                                subtitle = if (calendarGranted) "Today's next busy event time only. Event titles stay private."
                                    else "Ask for today's calendar to grant access first.",
                                enabled = calendarGranted || digestCalendar,
                                onClick = { onDigestCalendar(!digestCalendar) },
                            )
                        }
                        if (blocked) {
                            OutlinedButton(onClick = {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                runCatching { context.startActivity(intent) }.onFailure {
                                    android.widget.Toast.makeText(context,
                                        "Open Android Settings > Apps > $appLabel > Notifications.",
                                        android.widget.Toast.LENGTH_LONG).show()
                                }
                            }) { Text("Open notification settings") }
                        }
                    }
                    PrototypeCard {
                        var homeDraft by remember(homeAddress) { mutableStateOf(homeAddress) }
                        var workDraft by remember(workAddress) { mutableStateOf(workAddress) }
                        Text("Saved Places (Commute & Navigation)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Used when you say \"drive home\", \"start my commute\", or tap Drive Home / Drive Work.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = homeDraft,
                            onValueChange = { homeDraft = it.take(180) },
                            label = { Text("Home address") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        )
                        OutlinedTextField(
                            value = workDraft,
                            onValueChange = { workDraft = it.take(180) },
                            label = { Text("Work / Office address") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        )
                        Button(
                            onClick = {
                                onSavePlace("home", homeDraft)
                                onSavePlace("work", workDraft)
                            },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Save Places")
                        }
                    }
                }
                "AI Model" -> preview?.let { PreviewBackendCard(it) }
                "Voice & AI" -> {
                    PrototypeCard {
                        Text(
                            text = "Speech and models",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("TTS Speech Rate", style = MaterialTheme.typography.labelLarge)
                            Surface(shape = RoundedCornerShape(8.dp), color = colors.primaryContainer) {
                                Text(
                                    text = String.format(Locale.ROOT, "%.1fx", rateDraft),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    fontFamily = PrototypeMono,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onPrimaryContainer,
                                )
                            }
                        }
                        Slider(
                            value = rateDraft,
                            onValueChange = { rateDraft = it },
                            onValueChangeFinished = { onSpeechRateChange(rateDraft) },
                            valueRange = SpeechPreferences.MIN_RATE..SpeechPreferences.MAX_RATE,
                            steps = 8,
                        )
                        Text("Local model idle unload", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            timeoutOptions.forEach { (label, ms) ->
                                FilterChip(
                                    selected = !unlockModelRam && idleTimeoutMs == ms,
                                    enabled = !unlockModelRam,
                                    onClick = { onIdleTimeoutChange(ms) },
                                    label = { Text(label, fontSize = 12.sp) },
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Unlock model RAM limit", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "Keep Gemma loaded in RAM across apps without background/idle eviction.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            androidx.compose.material3.Switch(
                                checked = unlockModelRam,
                                onCheckedChange = onUnlockModelRamChange,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Continuous Voice Chat", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "Keep listening after replies so you can have multi-turn voice chats.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            androidx.compose.material3.Switch(
                                checked = continuousVoiceChat,
                                onCheckedChange = onContinuousVoiceChatChange,
                            )
                        }
                    }
                }
                "Privacy" -> {
                    PrototypeCard {
                        val requiredPermissions = remember {
                            buildList {
                                add(Manifest.permission.RECORD_AUDIO to "Microphone (voice & interpreter)")
                                add(Manifest.permission.CAMERA to "Camera (Lens)")
                                add(Manifest.permission.READ_CALENDAR to "Calendar (read events)")
                                add(Manifest.permission.WRITE_CALENDAR to "Calendar (save confirmed events)")
                                add(Manifest.permission.READ_CONTACTS to "Contacts (find who to call or text)")
                                add(Manifest.permission.CALL_PHONE to "Phone (place calls directly)")
                                add(Manifest.permission.SEND_SMS to "SMS (send a confirmed text)")
                                if (Build.VERSION.SDK_INT >= 33) {
                                    add(Manifest.permission.POST_NOTIFICATIONS to "Notifications (reminders & digest)")
                                }
                                add(Manifest.permission.BLUETOOTH_CONNECT to "Bluetooth (headset audio)")
                            }
                        }
                        Text(
                            text = "APP PERMISSIONS",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            "Check which Android permissions are granted. If a prompt doesn't appear, open Android App Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        OutlinedButton(onClick = {
                            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null))
                            runCatching { context.startActivity(intent) }
                        }) { Text("Exact reminder alarms") }
                        requiredPermissions.forEach { (perm, label) ->
                            val granted = remember(permTick, perm) {
                                ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                                if (granted) {
                                    Surface(shape = RoundedCornerShape(8.dp), color = colors.secondaryContainer) {
                                        Text(
                                            "Granted",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.onSecondaryContainer,
                                        )
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { permLauncher.launch(perm) },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Text("Grant", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Open Android App Settings", fontSize = 12.sp)
                        }
                    }
                    PrototypeCard {
                        Text(
                            text = "Tool approvals",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            "Calls, messages, WhatsApp, and destructive clears always require review or can be disabled.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        toolPolicies.forEach { setting ->
                            HorizontalDivider(color = colors.outlineVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = setting.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ToolPermission.entries.forEach { permission ->
                                        FilterChip(
                                            selected = setting.policy == permission,
                                            onClick = { onToolPolicyChange(setting.name, permission) },
                                            enabled = permission != ToolPermission.AUTO_RUN || !setting.safetyFloor,
                                            label = {
                                                Text(
                                                    when (permission) {
                                                        ToolPermission.AUTO_RUN -> "Auto"
                                                        ToolPermission.ASK_FIRST -> "Ask"
                                                        ToolPermission.DISABLED -> "Off"
                                                    },
                                                    fontSize = 11.sp,
                                                )
                                            },
                                        )
                                    }
                                }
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
private fun SettingsTextSaveField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    saveEnabled: Boolean,
    onSave: () -> Unit,
) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text(placeholder) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
        )
        Button(
            enabled = saveEnabled,
            onClick = onSave,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.heightIn(min = 52.dp),
        ) {
            Text("Save")
        }
    }
}

@Composable
private fun SettingsNavigationRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            AssistantGlyph(AssistantIcon.CHEVRON_RIGHT, Modifier.size(16.dp), colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun AppStorageCard() {
    val context = LocalContext.current.applicationContext
    var storage by remember { mutableStateOf<AppStorage?>(null) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(context, refresh) {
        storage = readAppStorage(context)
    }
    PrototypeCard {
        Text("Storage on this phone", style = MaterialTheme.typography.titleMedium)
        val result = storage
        if (result == null) {
            Text("Measuring storage…")
        } else {
            val android = result.android
            if (android != null) {
                Text("Android total  ${Formatter.formatFileSize(context, android.appBytes + android.dataBytes)}")
                StorageRows(
                    context, listOf(
                        "Installed app and native libraries" to android.appBytes,
                        "User data excluding cache" to (android.dataBytes - android.cacheBytes).coerceAtLeast(0),
                        "Cache included in Android total" to android.cacheBytes,
                    ),
                )
            }
            HorizontalDivider()
            Text("Files measured by ${context.getString(com.example.myassistant.R.string.app_name)}", style = MaterialTheme.typography.labelLarge)
            StorageRows(context, result.groups)
            if (result.bundles.isNotEmpty()) {
                Text("Model files within the totals above", style = MaterialTheme.typography.labelLarge)
                StorageRows(context, result.bundles)
            }
            OutlinedButton(onClick = { refresh++ }) { Text("Refresh storage") }
        }
    }
}

@Composable
private fun StorageRows(context: android.content.Context, rows: List<Pair<String, Long>>) {
    rows.forEach { (label, bytes) ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, modifier = Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodySmall)
            Text(Formatter.formatFileSize(context, bytes), style = MaterialTheme.typography.bodySmall)
        }
    }
}

