package com.example.myassistant.ui

import androidx.compose.material3.NavigationBarItem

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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import com.example.myassistant.service.VoiceForegroundService
import com.example.myassistant.skills.PatternSuggestion
import com.example.myassistant.skills.ToolPermission
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private enum class AssistantTab(val label: String, val glyph: AssistantIcon) {
    HOME("Assistant", AssistantIcon.HOME),
    MEMORY("Memory", AssistantIcon.HISTORY),
    IR_LAB("IR Lab", AssistantIcon.REMOTE),
    ENGINE("Engine", AssistantIcon.MODEL),
}

@Composable
fun AssistantScreen(viewModel: AssistantViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    val assistantName by viewModel.assistantName.collectAsState()
    val userDisplayName by viewModel.userDisplayName.collectAsState()
    val internetLookups by viewModel.internetLookups.collectAsState()
    val undoBanner by viewModel.undoBanner.collectAsState()
    val patternSuggestion by viewModel.patternSuggestion.collectAsState()
    val transcript by viewModel.transcript.collectAsState()
    val chatSessions by viewModel.chatSessions.collectAsState()
    val activeSessionId by viewModel.activeSessionId.collectAsState()
    val reminders by viewModel.reminders.collectAsState()
    val history by viewModel.history.collectAsState()
    val memoryEntries by viewModel.memoryEntries.collectAsState()
    val memoryMessage by viewModel.memoryMessage.collectAsState()
    val toolPolicies by viewModel.toolPolicies.collectAsState()
    val speechPreferences by viewModel.speechPreferences.collectAsState(initial = SpeechPreferences())
    val approval by viewModel.approval.collectAsState()
    val liveTranscript by viewModel.liveTranscript.collectAsState()
    val voiceLevel by viewModel.voiceLevel.collectAsState()
    val streamingResponse by viewModel.streamingResponse.collectAsState()
    val liveVoiceActive by viewModel.liveVoiceActive.collectAsState()
    val bargeInTriggered by viewModel.bargeInTriggered.collectAsState()
    val lensBusy by viewModel.lensBusy.collectAsState()
    val screenContext = LocalContext.current
    var showLensDialog by rememberSaveable { mutableStateOf(false) }
    var pendingLensPrompt by rememberSaveable { mutableStateOf("") }
    var pendingLensSave by rememberSaveable { mutableStateOf(true) }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) viewModel.analyzeCameraBitmap(bitmap, pendingLensPrompt, pendingLensSave)
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) runCatching { cameraLauncher.launch(null) }
    }
    val imagePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.analyzeImageUri(uri, pendingLensPrompt, pendingLensSave)
    }
    val docPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.analyzeDocumentUri(
                uri = uri,
                mimeType = screenContext.contentResolver.getType(uri),
                prompt = pendingLensPrompt,
                saveToSecondBrain = pendingLensSave,
            )
        }
    }
    val permission by viewModel.permissionRequest.collectAsState()
    val modelStatus by viewModel.modelStatus.collectAsState()
    val homeCity by viewModel.homeCity.collectAsState()
    val idleTimeoutMs by viewModel.idleTimeoutMs.collectAsState()
    val unlockModelRam by viewModel.unlockModelRam.collectAsState()
    val continuousVoiceChat by viewModel.continuousVoiceChat.collectAsState()
    val preferredMusicApp by viewModel.preferredMusicApp.collectAsState()
    val wakeStatus by VoiceForegroundService.wakeStatus.collectAsState()

    val requester = rememberPermissionRequester(
        permission = permission,
        rationale = rationaleFor(permission),
        onResult = viewModel::onPermissionResult,
    )
    LaunchedEffect(permission) { if (permission != null) requester.request() }
    requester.RationaleDialog()

    var activeTab by rememberSaveable { mutableStateOf(AssistantTab.HOME) }
    val pageState = rememberSaveableStateHolder()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showVoiceSettings by rememberSaveable { mutableStateOf(false) }
    var showInterpreter by rememberSaveable { mutableStateOf(false) }
    var showMemory by rememberSaveable { mutableStateOf(false) }
    var showCommuteMode by rememberSaveable { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    val openInterpreterEvent by viewModel.openInterpreterEvent.collectAsState()
    LaunchedEffect(openInterpreterEvent) {
        if (openInterpreterEvent) {
            showSettings = false
            showVoiceSettings = false
            showMemory = false
            showCommuteMode = false
            showDiagnostics = false
            showInterpreter = true
            viewModel.consumeOpenInterpreterEvent()
        }
    }
    val dailyDigestEnabled by viewModel.dailyDigestEnabled.collectAsState()
    val savedPlaces by viewModel.savedPlaces.collectAsState()
    val connectedBt by viewModel.connectedBluetoothAudio.collectAsState()
    val btDismissed by viewModel.btBannerDismissed.collectAsState()
    val openCommuteModeEvent by viewModel.openCommuteModeEvent.collectAsState()
    LaunchedEffect(openCommuteModeEvent) {
        if (openCommuteModeEvent) {
            showSettings = false
            showVoiceSettings = false
            showInterpreter = false
            showMemory = false
            showDiagnostics = false
            showCommuteMode = true
            viewModel.consumeOpenCommuteModeEvent()
        }
    }
    var irSweepCategory by rememberSaveable { mutableStateOf<String?>(null) }
    val openIrEvent by viewModel.openIrRemoteEvent.collectAsState()
    LaunchedEffect(openIrEvent) {
        val req = openIrEvent ?: return@LaunchedEffect
        irSweepCategory = req.takeUnless { it == "__OPEN__" }
        showSettings = false
        showVoiceSettings = false
        showInterpreter = false
        showMemory = false
        showCommuteMode = false
        showDiagnostics = false
        activeTab = AssistantTab.IR_LAB
        viewModel.consumeOpenIrRemoteEvent()
    }
    if (liveVoiceActive) {
        val lastAssistantReply = transcript.lastOrNull { it.kind == TranscriptEntry.Kind.RESPONDED }?.text
        LiveVoiceOverlay(
            assistantName = assistantName,
            state = state,
            voiceLevel = voiceLevel,
            liveTranscript = liveTranscript,
            streamingResponse = streamingResponse,
            bargeInTriggered = bargeInTriggered,
            lastResponse = lastAssistantReply,
            approval = approval,
            onApproval = { approved -> approval?.let { viewModel.onApproval(it.id, approved) } },
            onInterrupt = viewModel::onTalk,
            onEndLive = viewModel::stopLiveVoice,
        )
        return
    }
    if (showVoiceSettings) {
        VoiceSettingsScreen(viewModel) { showVoiceSettings = false }
        return
    }
    if (showInterpreter) {
        InterpreterScreen(onBack = { showInterpreter = false })
        return
    }
    if (showMemory) {
        MemoryScreen(viewModel) { showMemory = false }
        return
    }
    if (showCommuteMode) {
        CommuteModeScreen(viewModel) { showCommuteMode = false }
        return
    }
    if (showDiagnostics) {
        DiagnosticsScreen(viewModel) { showDiagnostics = false }
        return
    }
    if (showSettings) {
        pageState.SaveableStateProvider("settings") {
            SettingsOverlayScreen(onBack = { showSettings = false }) {
                SettingsTabContent(
                    assistantName = assistantName,
                    onSaveAssistantName = viewModel::setAssistantName,
                    userDisplayName = userDisplayName,
                    onSaveUserDisplayName = viewModel::setUserDisplayName,
                    internetLookups = internetLookups,
                    onInternetLookupsChange = viewModel::setInternetLookups,
                    homeCity = homeCity,
                    idleTimeoutMs = idleTimeoutMs,
                    unlockModelRam = unlockModelRam,
                    onUnlockModelRamChange = viewModel::setUnlockModelRam,
                    continuousVoiceChat = continuousVoiceChat,
                    onContinuousVoiceChatChange = viewModel::setContinuousVoiceChat,
                    speechRate = speechPreferences.rate,
                    onSpeechRateChange = viewModel::setSpeechRate,
                    onSaveHomeCity = viewModel::setHomeCity,
                    voiceSettingsEnabled = state == AssistantState.IDLE && approval == null && permission == null,
                    onVoiceSettings = { showVoiceSettings = true },
                    onIdleTimeoutChange = viewModel::setIdleTimeoutMs,
                    toolPolicies = toolPolicies,
                    onToolPolicyChange = viewModel::setToolPolicy,
                    preferredMusicApp = preferredMusicApp,
                    onPreferredMusicAppChange = viewModel::setPreferredMusicApp,
                    onOpenMemory = { showMemory = true },
                    onOpenIrRemote = {
                        showSettings = false
                        irSweepCategory = null
                        activeTab = AssistantTab.IR_LAB
                    },
                    onOpenDiagnostics = { showDiagnostics = true },
                    dailyDigestEnabled = dailyDigestEnabled,
                    onDailyDigestChange = viewModel::setDailyDigestEnabled,
                    homeAddress = savedPlaces["home"].orEmpty(),
                    workAddress = savedPlaces["work"].orEmpty(),
                    onSavePlace = viewModel::savePlace,
                )
            }
        }
        return
    }

    val wakeArmed = wakeStatus == VoiceForegroundService.WakeStatus.Enabled

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AssistantTopBar(
                title = if (activeTab == AssistantTab.HOME) assistantName else activeTab.label,
                internetLookups = internetLookups,
                showLookupMode = activeTab == AssistantTab.HOME,
                wakeArmed = wakeArmed,
                showNewChat = activeTab == AssistantTab.HOME && transcript.isNotEmpty(),
                onNewChat = viewModel::startNewChat,
                onCycleLookups = viewModel::cycleInternetLookups,
                onStartLiveVoice = viewModel::startLiveVoice,
                onOpenInterpreter = { showInterpreter = true },
                onOpenSettings = { showSettings = true },
            )
        },
        bottomBar = { AssistantNavigation(activeTab) { activeTab = it } },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(Modifier.widthIn(max = 880.dp).fillMaxSize()) {
                when (activeTab) {
                    AssistantTab.HOME -> AssistantHomeContent(
                        assistantName = assistantName,
                        state = state,
                        transcript = transcript,
                        approval = approval,
                        liveTranscript = liveTranscript,
                        voiceLevel = voiceLevel,
                        streamingResponse = streamingResponse,
                        internetLookups = internetLookups,
                        permissionActive = permission != null,
                        onTalk = viewModel::onTalk,
                        onStartLiveVoice = viewModel::startLiveVoice,
                        onOpenLens = { showLensDialog = true },
                        lensBusy = lensBusy,
                        onFinishSpeaking = viewModel::onFinishSpeaking,
                        undoBanner = undoBanner,
                        patternSuggestion = patternSuggestion,
                        onQuickUndo = viewModel::triggerQuickUndo,
                        onDismissUndo = viewModel::dismissUndoBanner,
                        onDismissPattern = viewModel::dismissPatternSuggestion,
                        bluetoothDevice = if (btDismissed) null else connectedBt,
                        onEnterCommute = { showCommuteMode = true },
                        onDismissBluetooth = viewModel::dismissBluetoothBanner,
                        userDisplayName = userDisplayName,
                        pendingReminderCount = reminders.size,
                        onOpenIrRemote = {
                            irSweepCategory = null
                            activeTab = AssistantTab.IR_LAB
                        },
                        onText = viewModel::onText,
                        onApproval = viewModel::onApproval,
                    )
                    AssistantTab.MEMORY -> HistoryTabContent(
                        chatSessions = chatSessions,
                        activeSessionId = activeSessionId,
                        reminders = reminders,
                        actionEntries = history,
                        memoryEntries = memoryEntries,
                        memoryMessage = memoryMessage,
                        toolPolicies = toolPolicies,
                        onRefreshMemory = viewModel::refreshMemory,
                        onAddMemory = viewModel::addMemory,
                        onDeleteMemory = viewModel::deleteMemory,
                        onClearMemory = viewModel::clearMemory,
                        onDismissMemoryMessage = viewModel::dismissMemoryMessage,
                        onToolPolicyChange = viewModel::setToolPolicy,
                        onOpenSession = { id ->
                            viewModel.openChatSession(id)
                            activeTab = AssistantTab.HOME
                        },
                        onNewChat = {
                            viewModel.startNewChat()
                            activeTab = AssistantTab.HOME
                        },
                        onDeleteSession = viewModel::deleteChatSession,
                        onClearChats = viewModel::clearChatHistory,
                        onDeleteReminder = viewModel::deleteReminder,
                        onClearReminders = viewModel::clearAllReminders,
                    )
                    AssistantTab.IR_LAB -> IrRemoteScreen(
                        viewModel = viewModel,
                        initialSweepCategory = irSweepCategory,
                        embedded = true,
                        onClose = {
                            activeTab = AssistantTab.HOME
                            irSweepCategory = null
                        },
                    )
                    AssistantTab.ENGINE -> ModelTabContent(
                        viewModel = viewModel,
                        state = state,
                        permissionActive = permission != null,
                        modelStatus = modelStatus,
                        unlockModelRam = unlockModelRam,
                        onUnlockModelRamChange = viewModel::setUnlockModelRam,
                        onOpenSettings = { showSettings = true },
                        onOpenVoiceSettings = { showVoiceSettings = true },
                        onOpenDiagnostics = { showDiagnostics = true },
                    )
                }
            }
        }
    }

    if (showLensDialog) {
        PrivateLensDialog(
            onDismiss = { showLensDialog = false },
            onPickCamera = { prompt, save ->
                showLensDialog = false
                pendingLensPrompt = prompt
                pendingLensSave = save
                val hasCamera = ContextCompat.checkSelfPermission(
                    screenContext,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasCamera) runCatching { cameraLauncher.launch(null) }
                else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            },
            onPickImage = { prompt, save ->
                showLensDialog = false
                pendingLensPrompt = prompt
                pendingLensSave = save
                runCatching { imagePickerLauncher.launch("image/*") }
            },
            onPickDocument = { prompt, save ->
                showLensDialog = false
                pendingLensPrompt = prompt
                pendingLensSave = save
                runCatching { docPickerLauncher.launch(arrayOf("application/pdf", "text/plain", "text/markdown", "text/csv")) }
            },
        )
    }
}

@Composable
private fun AssistantNavigation(activeTab: AssistantTab, onSelect: (AssistantTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    androidx.compose.material3.NavigationBar(
        containerColor = colors.surface,
        tonalElevation = 0.dp,
    ) {
        AssistantTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = activeTab == tab,
                onClick = { onSelect(tab) },
                icon = { AssistantGlyph(tab.glyph, Modifier.size(22.dp)) },
                label = { Text(tab.label, maxLines = 1) },
            )
        }
    }
}

@Composable
private fun AssistantTopBar(
    title: String,
    internetLookups: InternetLookups,
    showLookupMode: Boolean,
    wakeArmed: Boolean = false,
    showNewChat: Boolean,
    onNewChat: () -> Unit,
    onCycleLookups: () -> Unit = {},
    onStartLiveVoice: () -> Unit = {},
    onOpenInterpreter: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    AssistantHeader(title) {
        if (showLookupMode) {
            val mode = when (internetLookups) {
                InternetLookups.OFF -> "Offline"
                InternetLookups.SEARCH_ONLY -> "Search"
                InternetLookups.ASK_FIRST -> "Ask first"
                InternetLookups.AUTO -> "Online"
            }
            TextButton(
                onClick = onCycleLookups,
                modifier = Modifier.semantics {
                    contentDescription = "Internet lookup mode: $mode${if (wakeArmed) ". Wake word on" else ""}"
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (wakeArmed) Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.secondary, CircleShape))
                    Text(mode, maxLines = 1)
                }
            }
        }
        if (showNewChat) AssistantIconAction(AssistantIcon.PLUS, "New chat", onNewChat)
        if (showLookupMode) AssistantIconAction(AssistantIcon.LIVE, "Live Voice", onStartLiveVoice)
        AssistantIconAction(AssistantIcon.TRANSLATE, "Translate", onOpenInterpreter)
        AssistantIconAction(AssistantIcon.SETTINGS, "Settings", onOpenSettings)
    }
}

@Composable
private fun AssistantHomeContent(
    assistantName: String,
    state: AssistantState,
    transcript: List<TranscriptEntry>,
    approval: ApprovalPrompt?,
    liveTranscript: String,
    voiceLevel: Float,
    streamingResponse: String,
    internetLookups: InternetLookups,
    permissionActive: Boolean,
    onTalk: () -> Unit,
    onStartLiveVoice: () -> Unit = {},
    onOpenLens: () -> Unit = {},
    lensBusy: Boolean = false,
    onFinishSpeaking: () -> Unit,
    undoBanner: String? = null,
    patternSuggestion: PatternSuggestion? = null,
    onQuickUndo: () -> Unit = {},
    onDismissUndo: () -> Unit = {},
    onDismissPattern: () -> Unit = {},
    bluetoothDevice: String? = null,
    onEnterCommute: () -> Unit = {},
    onDismissBluetooth: () -> Unit = {},
    userDisplayName: String = "",
    pendingReminderCount: Int = 0,
    onOpenIrRemote: () -> Unit = {},
    onText: (String) -> Unit,
    onApproval: (Long, Boolean) -> Unit,
) {
    val command = rememberTextFieldState()
    var showShortcuts by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val idle = state == AssistantState.IDLE && !permissionActive
    val canType = !permissionActive && (idle || approval != null || state == AssistantState.SPEAKING)
    val canStartCommand = idle && approval == null
    val talking = state == AssistantState.LISTENING || state == AssistantState.THINKING
    val canSend = canType && command.text.isNotBlank()

    fun send() {
        if (!canSend) return
        onText(command.text.toString().trim())
        command.edit { replace(0, length, "") }
        focus.clearFocus()
    }

    val smoothLevel by animateFloatAsState(
        targetValue = if (state == AssistantState.LISTENING) voiceLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(90),
        label = "voice-level",
    )
    val pulseTransition = rememberInfiniteTransition(label = "mic-pulse")
    val idlePulse by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mic-pulse-scale",
    )
    val haloScale = if (state == AssistantState.LISTENING) 1.06f + smoothLevel * 0.34f else idlePulse

    Column(Modifier.fillMaxSize()) {
        if (transcript.isEmpty()) {
            val hour = remember(transcript.size) { LocalTime.now().hour }
            val timeGreeting = when (hour) {
                in 5..11 -> "Good morning"
                in 12..16 -> "Good afternoon"
                else -> "Good evening"
            }
            val personalGreeting = if (userDisplayName.isNotBlank()) "$timeGreeting, $userDisplayName" else timeGreeting
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceContainerHigh,
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.22f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = personalGreeting,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = when (pendingReminderCount) {
                                0 -> "No pending reminders"
                                1 -> "1 reminder pending"
                                else -> "$pendingReminderCount reminders pending"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        onClick = { onText("daily briefing") },
                        enabled = canStartCommand,
                        shape = CircleShape,
                        color = colors.primary,
                    ) {
                        Text(
                            text = "Briefing",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onPrimary,
                        )
                    }
                }
            }
        }
        if (bluetoothDevice != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = colors.secondaryContainer.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, colors.secondary.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "$bluetoothDevice connected",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onEnterCommute) {
                        Text("Commute Mode", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = onDismissBluetooth) {
                        Text("Hide", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        if (patternSuggestion != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = colors.primaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.25f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = patternSuggestion.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        onText(patternSuggestion.actionPrompt)
                        onDismissPattern()
                    }) {
                        Text("Open", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = onDismissPattern) {
                        Text("Hide", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Conversation(
            assistantName = assistantName,
            state = state,
            transcript = transcript,
            liveTranscript = liveTranscript,
            streamingResponse = streamingResponse,
            approval = approval,
            onApproval = onApproval,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            canCheckOnline = canStartCommand && internetLookups.enabled,
            onLookup = { onText("find online $it") },
        )
        Surface(color = colors.background, modifier = Modifier.fillMaxWidth()) {
            Column {
                HorizontalDivider(color = colors.outlineVariant)
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (canStartCommand && undoBanner == null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Quick actions · On-device",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                            if (transcript.isNotEmpty()) {
                                TextButton(
                                    onClick = { showShortcuts = !showShortcuts },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                ) {
                                    Text(
                                        text = if (showShortcuts) "Hide" else "Show all",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp),
                        ) {
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = onStartLiveVoice,
                                    label = { Text("Live Voice", style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = onOpenLens,
                                    label = { Text("Private Lens", style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = onEnterCommute,
                                    label = { Text("Commute", style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = { onText("show my reminders") },
                                    label = { Text("Reminders", style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = { onText("battery level") },
                                    label = { Text("Battery", style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = { onText("turn on do not disturb") },
                                    label = { Text("DND", style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                            if (transcript.isEmpty() || showShortcuts) {
                                item {
                                    FilterChip(
                                        selected = false,
                                        onClick = { onText("start stopwatch") },
                                        label = { Text("Stopwatch", style = MaterialTheme.typography.labelMedium) },
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = false,
                                        onClick = { onText("where did i park") },
                                        label = { Text("Parked?", style = MaterialTheme.typography.labelMedium) },
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = false,
                                        onClick = { onText("silent mode") },
                                        label = { Text("Silent", style = MaterialTheme.typography.labelMedium) },
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = false,
                                        onClick = { onText("good night") },
                                        label = { Text("Goodnight", style = MaterialTheme.typography.labelMedium) },
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = false,
                                        onClick = onOpenIrRemote,
                                        label = { Text("IR Lab", style = MaterialTheme.typography.labelMedium) },
                                    )
                                }
                            }
                        }
                    }
                    if (undoBanner != null && state == AssistantState.IDLE) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceVariant,
                            border = BorderStroke(1.dp, colors.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = undoBanner,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onQuickUndo) {
                                    Text("Undo", fontWeight = FontWeight.SemiBold, color = colors.primary)
                                }
                                TextButton(onClick = onDismissUndo) {
                                    Text("Dismiss", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    if (lensBusy) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.secondaryContainer,
                            border = BorderStroke(1.dp, colors.secondary.copy(alpha = 0.35f)),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Private Lens · Analyzing on-device…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSecondaryContainer,
                                )
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    if (state != AssistantState.IDLE) {
                        VoiceActivityBanner(
                            state = state,
                            voiceLevel = smoothLevel,
                            hasLiveTranscript = liveTranscript.isNotBlank(),
                            talking = talking,
                            permissionActive = permissionActive,
                            onFinishSpeaking = onFinishSpeaking,
                            onTalk = onTalk,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.outlineVariant),
                            shape = RoundedCornerShape(26.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 8.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .semantics { contentDescription = "Private Lens" }
                                        .clickable(enabled = !permissionActive && !lensBusy, role = Role.Button) {
                                            onOpenLens()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AssistantGlyph(
                                        icon = AssistantIcon.LENS,
                                        modifier = Modifier.size(19.dp),
                                        color = if (lensBusy) colors.onSurfaceVariant.copy(alpha = 0.4f) else colors.primary,
                                    )
                                }
                                BasicTextField(
                                    state = command,
                                    inputTransformation = InputTransformation.maxLength(400),
                                    modifier = Modifier.weight(1f).semantics { contentDescription = "Type a command" },
                                    lineLimits = TextFieldLineLimits.SingleLine,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                                    cursorBrush = SolidColor(colors.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    onKeyboardAction = { send() },
                                    decorator = TextFieldDecorator { field ->
                                        Box(contentAlignment = Alignment.CenterStart) {
                                            if (command.text.isEmpty()) {
                                                Text(
                                                    "Ask me anything…",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = colors.onSurfaceVariant,
                                                )
                                            }
                                            field()
                                        }
                                    },
                                )
                                val sendBg by animateColorAsState(
                                    targetValue = if (canSend) colors.primary else colors.surfaceVariant,
                                    animationSpec = tween(160),
                                    label = "send-bg",
                                )
                                val sendFg by animateColorAsState(
                                    targetValue = if (canSend) colors.onPrimary else colors.onSurfaceVariant,
                                    animationSpec = tween(160),
                                    label = "send-fg",
                                )
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(sendBg)
                                        .semantics { contentDescription = "Run command" }
                                        .clickable(enabled = canSend, role = Role.Button) { send() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AssistantGlyph(AssistantIcon.SEND, Modifier.size(18.dp), sendFg)
                                }
                            }
                        }
                        Box(contentAlignment = Alignment.Center) {
                            if (talking || state == AssistantState.SPEAKING) {
                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .scale(haloScale)
                                        .background(
                                            (if (talking) colors.error else colors.primary).copy(alpha = 0.24f),
                                            CircleShape,
                                        ),
                                )
                            }
                            Surface(
                                onClick = onTalk,
                                enabled = !permissionActive,
                                shape = CircleShape,
                                color = if (talking) colors.error else colors.primary,
                                contentColor = if (talking) colors.onError else colors.onPrimary,
                                shadowElevation = 3.dp,
                                modifier = Modifier
                                    .size(50.dp)
                                    .semantics { contentDescription = if (talking) "Stop" else "Talk" },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    AssistantGlyph(
                                        icon = if (talking) AssistantIcon.STOP else AssistantIcon.MIC,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceActivityBanner(
    state: AssistantState,
    voiceLevel: Float,
    hasLiveTranscript: Boolean,
    talking: Boolean,
    permissionActive: Boolean,
    onFinishSpeaking: () -> Unit,
    onTalk: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val waveTransition = rememberInfiniteTransition(label = "wave-phase")
    val phase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.283f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Restart),
        label = "wave-angle",
    )
    Surface(
        color = colors.primaryContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Canvas(Modifier.size(width = 26.dp, height = 20.dp)) {
                val barCount = 5
                val step = size.width / (barCount + 1)
                val centerY = size.height / 2f
                val energy = if (state == AssistantState.LISTENING) {
                    (0.25f + voiceLevel * 0.75f)
                } else {
                    0.55f
                }
                for (i in 0 until barCount) {
                    val osc = kotlin.math.sin(phase + i * 0.9f).toFloat()
                    val halfH = (size.height * 0.16f) + (size.height * 0.32f * energy * ((osc + 1f) / 2f))
                    val x = step * (i + 1)
                    drawLine(
                        color = colors.onPrimaryContainer,
                        start = Offset(x, centerY - halfH),
                        end = Offset(x, centerY + halfH),
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
            Text(
                text = stateLabel(state),
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelLarge,
                color = colors.onPrimaryContainer,
            )
            if (state == AssistantState.LISTENING && hasLiveTranscript) {
                TextButton(onClick = onFinishSpeaking, enabled = !permissionActive) {
                    Text("Send now", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            TextButton(onClick = onTalk, enabled = !permissionActive) {
                Text(if (talking) "Stop" else "Interrupt", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Conversation(
    assistantName: String,
    state: AssistantState,
    transcript: List<TranscriptEntry>,
    liveTranscript: String,
    streamingResponse: String,
    approval: ApprovalPrompt?,
    onApproval: (Long, Boolean) -> Unit,
    modifier: Modifier,
    canCheckOnline: Boolean,
    onLookup: (String) -> Unit,
) {
    val last = transcript.lastOrNull()
    val entries = if (approval != null && last?.kind == TranscriptEntry.Kind.RESPONDED &&
        last.text == approval.preview && last.keyPoints.isEmpty() && last.sources.isEmpty()
    ) {
        transcript.dropLast(1)
    } else {
        transcript
    }
    val showThinking = state == AssistantState.THINKING || streamingResponse.isNotBlank()
    val listState = rememberLazyListState()
    val count = entries.size +
        (if (liveTranscript.isBlank()) 0 else 1) +
        (if (showThinking) 1 else 0) +
        (if (approval == null) 0 else 1)

    LaunchedEffect(count, last, liveTranscript, streamingResponse.length, approval?.id) {
        if (count > 0) listState.scrollToItem(count - 1)
    }

    if (count == 0) {
        AssistantEmptyState(
            assistantName = assistantName,
            modifier = modifier,
        )
        return
    }

    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(entries) { entry -> TranscriptBubble(entry, canCheckOnline, onLookup) }
        if (liveTranscript.isNotBlank()) {
            item(key = "live-transcript") {
                BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    val colors = MaterialTheme.colorScheme
                    Surface(
                        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 6.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
                        color = colors.primaryContainer.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.widthIn(max = maxWidth * 0.84f),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AssistantGlyph(AssistantIcon.WAVE, Modifier.size(13.dp), colors.onPrimaryContainer)
                                Text(
                                    "Listening…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.onPrimaryContainer,
                                )
                            }
                            Text(
                                text = liveTranscript,
                                style = MaterialTheme.typography.bodyLarge,
                                fontStyle = FontStyle.Italic,
                                color = colors.onSurface,
                            )
                        }
                    }
                }
            }
        }
        if (showThinking) {
            item(key = "streaming-ai") {
                StreamingAssistantBubble(streamingResponse)
            }
        }
        if (approval != null) {
            item(key = "approval-${approval.id}") {
                ConfirmationCard(approval, onApproval)
            }
        }
    }
}

@Composable
private fun StreamingAssistantBubble(streamingText: String) {
    val colors = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "stream-pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "cursor-alpha",
    )
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Surface(
            border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(topStart = 6.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
            color = colors.surface,
            modifier = Modifier.widthIn(max = maxWidth * 0.92f),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(7.dp).background(colors.primary.copy(alpha = alpha), CircleShape))
                    Text(
                        text = if (streamingText.isBlank()) "Thinking…" else "Gemma AI · Responding",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                    )
                }
                if (streamingText.isNotBlank()) {
                    Text(
                        text = "$streamingText▍",
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 21.sp,
                        color = colors.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantEmptyState(
    assistantName: String,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val glowBrush = remember {
        Brush.linearGradient(listOf(PrototypeBlue, Color(0xFF6366F1)))
    }
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .size(68.dp)
                .background(colors.primaryContainer.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(glowBrush),
                contentAlignment = Alignment.Center,
            ) {
                AssistantGlyph(AssistantIcon.HOME, Modifier.size(22.dp), Color.White)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "What can I help with?",
            style = MaterialTheme.typography.headlineSmall,
            color = colors.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Tap Talk or type what you need in your own words.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 310.dp),
        )
    }
}

@Composable
private fun ConfirmationCard(approval: ApprovalPrompt, onApproval: (Long, Boolean) -> Unit) {
    var remaining by remember(approval.id) { mutableLongStateOf(approval.remainingMs) }
    LaunchedEffect(approval.id) {
        while (remaining > 0) {
            delay(250)
            remaining = approval.remainingMs
        }
    }
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.red < 0.5f
    val ink = if (dark) Color(0xFFFCD34D) else Color(0xFF92400E)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (dark) PrototypeAmber.copy(alpha = 0.12f) else Color(0xFFFFFBEB),
        border = BorderStroke(1.dp, PrototypeAmber.copy(alpha = if (dark) 0.45f else 0.65f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "CONFIRMATION REQUIRED",
                        style = MaterialTheme.typography.labelSmall,
                        color = ink,
                    )
                    Text(
                        text = approval.preview,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = PrototypeAmber.copy(alpha = 0.18f),
                ) {
                    Text(
                        text = "${(remaining + 999) / 1000}s",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        color = ink,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PrototypeMono,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { (remaining / 45_000f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                color = PrototypeAmber,
                trackColor = PrototypeAmber.copy(alpha = 0.22f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { onApproval(approval.id, false) },
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = { onApproval(approval.id, true) },
                    enabled = remaining > 0,
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Confirm")
                }
            }
        }
    }
}

@Composable
private fun TranscriptBubble(entry: TranscriptEntry, canCheckOnline: Boolean, onLookup: (String) -> Unit) {
    val isUser = entry.kind == TranscriptEntry.Kind.HEARD
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            border = if (isUser) null else BorderStroke(1.dp, colors.outlineVariant),
            shape = RoundedCornerShape(
                topStart = if (isUser) 18.dp else 6.dp,
                topEnd = if (isUser) 6.dp else 18.dp,
                bottomStart = 18.dp,
                bottomEnd = 18.dp,
            ),
            color = if (isUser) colors.primary else colors.surface,
            modifier = Modifier.widthIn(max = maxWidth * if (isUser) 0.82f else 0.92f),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!isUser) OriginBadge(entry.origin)
                if (!isUser && (entry.keyPoints.isNotEmpty() || entry.sources.isNotEmpty())) {
                    ResultsPanel(entry.text, entry.keyPoints, entry.sources)
                } else {
                    Text(
                        text = entry.text,
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 21.sp,
                        color = if (isUser) colors.onPrimary else colors.onSurface,
                    )
                }
                if (canCheckOnline && entry.lookupSuggestion != null) {
                    Surface(
                        onClick = { onLookup(entry.lookupSuggestion) },
                        shape = CircleShape,
                        color = colors.primaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            AssistantGlyph(AssistantIcon.EXTERNAL_LINK, Modifier.size(12.dp), colors.onPrimaryContainer)
                            Text(
                                text = "Check online",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OriginBadge(origin: AnswerOrigin) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.red < 0.5f
    val (label, ink) = when (origin) {
        AnswerOrigin.LOCAL -> "On-Device Action" to colors.secondary
        AnswerOrigin.GEMMA -> "Gemma AI · Offline" to colors.onPrimaryContainer
        AnswerOrigin.WEB -> "Grounded Web" to if (dark) Color(0xFFFCD34D) else Color(0xFF92400E)
    }
    Surface(
        shape = CircleShape,
        color = ink.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, ink.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.size(5.dp).background(ink, CircleShape))
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = ink)
        }
    }
}

