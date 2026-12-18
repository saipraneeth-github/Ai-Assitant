package com.example.myassistant.ui

import com.example.myassistant.core.CaptureStage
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
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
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
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.myassistant.BuildConfig
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.ApprovalPrompt
import com.example.myassistant.core.AssistantState
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.core.TranscriptCorrection
import com.example.myassistant.data.SavedChatSession
import com.example.myassistant.service.VoiceForegroundService
import com.example.myassistant.skills.PatternSuggestion
import com.example.myassistant.skills.ToolPermission
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.delay

private enum class AssistantTab(val label: String, val glyph: AssistantIcon) {
    HOME("Assistant", AssistantIcon.HOME),
    MEMORY("Memory", AssistantIcon.HISTORY),
    TOOLS("Tools", AssistantIcon.REMOTE),
    SETTINGS("Settings", AssistantIcon.SETTINGS),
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
    val savedTranscript by viewModel.transcript.collectAsState()
    val permissionContext = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun hasMicrophone() = ContextCompat.checkSelfPermission(
        permissionContext, Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED
    var microphoneGranted by remember(permissionContext) { mutableStateOf(hasMicrophone()) }
    DisposableEffect(lifecycle, permissionContext) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) microphoneGranted = hasMicrophone()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val transcript = remember(savedTranscript, microphoneGranted) {
        visibleChatEntries(savedTranscript, microphoneGranted)
    }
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
    val transcriptCorrection by viewModel.transcriptCorrection.collectAsState()
    val captureStage by viewModel.captureStage.collectAsState()
    val voiceLevel by viewModel.voiceLevel.collectAsState()
    val streamingResponse by viewModel.streamingResponse.collectAsState()
    val liveVoiceActive by viewModel.liveVoiceActive.collectAsState()
    val bargeInTriggered by viewModel.bargeInTriggered.collectAsState()
    val lensBusy by viewModel.lensBusy.collectAsState()
    val lensProgressText by viewModel.lensProgressText.collectAsState()
    val indexableLensDoc by viewModel.indexableLensDoc.collectAsState()
    val screenContext = LocalContext.current
    var showLensDialog by rememberSaveable { mutableStateOf(false) }
    var lensPickError by rememberSaveable { mutableStateOf<String?>(null) }
    fun failLensPick(message: String) {
        if (viewModel.takeLensPick() != null) lensPickError = message
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        val turn = viewModel.takeLensPick()
        if (bitmap != null && turn != null) viewModel.analyzeCameraBitmap(bitmap, turn)
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && viewModel.hasCurrentLensPick()) {
            runCatching { cameraLauncher.launch(null) }.onFailure { failLensPick("Camera unavailable. Choose a photo instead.") }
        } else {
            failLensPick("Camera access is off. Allow camera access in app settings or choose a photo.")
        }
    }
    val imagePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val turn = viewModel.takeLensPick()
        if (uri != null && turn != null) viewModel.analyzeImageUri(uri, turn)
    }
    val docPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val turn = viewModel.takeLensPick()
        if (uri != null && turn != null) {
            viewModel.analyzeDocumentUri(
                uri = uri,
                mimeType = screenContext.contentResolver.getType(uri),
                turn = turn,
            )
        }
    }
    val permission by viewModel.permissionRequest.collectAsState()
    val modelStatus by viewModel.modelStatus.collectAsState()
    val homeCity by viewModel.homeCity.collectAsState()
    val idleTimeoutMs by viewModel.idleTimeoutMs.collectAsState()
    val unlockModelRam by viewModel.unlockModelRam.collectAsState()
    val continuousVoiceChat by viewModel.continuousVoiceChat.collectAsState()
    val showQuickActions by viewModel.showQuickActions.collectAsState()
    val preferredMusicApp by viewModel.preferredMusicApp.collectAsState()
    val wakeStatus by VoiceForegroundService.wakeStatus.collectAsState()

    val requester = rememberPermissionRequester(
        permission = permission,
        rationale = rationaleFor(permission, screenContext.getString(com.example.myassistant.R.string.app_name)),
        onResult = viewModel::onPermissionResult,
    )
    LaunchedEffect(permission) { if (permission != null) requester.request() }
    requester.RationaleDialog()

    var activeTab by rememberSaveable { mutableStateOf(AssistantTab.HOME) }
    // Key both typed edits and spoken corrections before rendering. No draft goes into saved state.
    val chatOwner = viewModel.chatSelectionGeneration.collectAsState().value
    val editor = remember(chatOwner) { TranscriptComposerDraft(TextFieldState()) }
    val chatProblem by viewModel.chatProblem.collectAsState()
    fun editTranscript(id: Long) {
        val offered = viewModel.beginTranscriptCorrection(id) ?: return
        editor.begin(offered)
        activeTab = AssistantTab.HOME
    }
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
    val openLensEvent by viewModel.openLensEvent.collectAsState()
    LaunchedEffect(openLensEvent) {
        if (openLensEvent) {
            showSettings = false
            showVoiceSettings = false
            showMemory = false
            showCommuteMode = false
            showDiagnostics = false
            showInterpreter = false
            activeTab = AssistantTab.HOME
            showLensDialog = true
            viewModel.consumeOpenLensEvent()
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
            request = transcript.lastOrNull { it.kind == TranscriptEntry.Kind.HEARD }?.text.orEmpty(),
            assistantName = assistantName,
            state = state,
            voiceLevel = voiceLevel,
            captureStage = captureStage,
            liveTranscript = liveTranscript,
            streamingResponse = streamingResponse,
            bargeInTriggered = bargeInTriggered,
            lastResponse = lastAssistantReply,
            captureError = viewModel.captureError.collectAsState().value,
            approval = approval,
            onApproval = { approved -> approval?.let { viewModel.onApproval(it.id, approved) } },
            onInterrupt = viewModel::onTalk,
            onEndLive = viewModel::stopLiveVoice,
            tapToInterruptOnly = speechPreferences.localVoicePreview,
            onEditTranscript = transcriptCorrection?.takeIf {
                permission == null && approval == null && state != AssistantState.THINKING
            }?.let { offer -> { editTranscript(offer.id) } },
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
                    showQuickActions = showQuickActions,
                    onShowQuickActionsChange = viewModel::setShowQuickActions,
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
                    digestCalendar = viewModel.digestCalendar.collectAsState().value,
                    onDigestCalendar = viewModel::setDigestCalendar,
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

    val toolDetail = activeTab == AssistantTab.IR_LAB || activeTab == AssistantTab.ENGINE
    androidx.activity.compose.BackHandler(enabled = activeTab != AssistantTab.HOME && !showLensDialog) {
        activeTab = if (toolDetail) AssistantTab.TOOLS else AssistantTab.HOME
    }
    val wakeArmed = wakeStatus == VoiceForegroundService.WakeStatus.Enabled

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            chatProblem?.let { problem ->
                Snackbar(
                    modifier = Modifier.imePadding().padding(12.dp),
                    action = {
                        TextButton(onClick = viewModel::dismissChatProblem) {
                            Text("Dismiss", color = MaterialTheme.colorScheme.inversePrimary)
                        }
                    },
                ) { Text(problem) }
            }
        },
        topBar = {
            AssistantTopBar(
                title = if (activeTab == AssistantTab.HOME) assistantName else activeTab.label,
                internetLookups = internetLookups,
                showLookupMode = activeTab == AssistantTab.HOME,
                wakeArmed = wakeArmed,
                showNewChat = activeTab == AssistantTab.HOME && transcript.isNotEmpty(),
                onNewChat = viewModel::startNewChat,
                onCycleLookups = viewModel::cycleInternetLookups,
                onBack = if (toolDetail) ({ activeTab = AssistantTab.TOOLS }) else null,
            )
        },
        bottomBar = {
            AssistantNavigation(if (toolDetail) AssistantTab.TOOLS else activeTab) {
                if (it == AssistantTab.SETTINGS) showSettings = true else activeTab = it
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(Modifier.widthIn(max = 880.dp).fillMaxSize()) {
                when (activeTab) {
                    AssistantTab.HOME -> AssistantHomeContent(
                        assistantName = assistantName,
                        showQuickActions = showQuickActions,
                        state = state,
                        allowMailWatch = toolPolicies.any { it.name == "notifications" && it.policy == ToolPermission.AUTO_RUN },
                        transcript = transcript,
                        approval = approval,
                        liveTranscript = liveTranscript,
                        voiceLevel = voiceLevel,
                        captureStage = captureStage,
                        streamingResponse = streamingResponse,
                        internetLookups = internetLookups,
                        permissionActive = permission != null,
                        onTalk = viewModel::onTalk,
                        onStartLiveVoice = viewModel::startLiveVoice,
                        onOpenLens = { showLensDialog = true },
                        lensBusy = lensBusy,
                        lensProgressText = lensProgressText,
                        indexableLensTitle = indexableLensDoc?.title,
                        onIndexLensDoc = viewModel::indexLastLensDocument,
                        onDismissIndexLensDoc = viewModel::dismissIndexableLensDoc,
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
                        reminders = reminders,
                        onVoiceSettings = { showVoiceSettings = true },
                        onOpenIrRemote = {
                            irSweepCategory = null
                            activeTab = AssistantTab.IR_LAB
                        },
                        onText = { text ->
                            if (chatOwner == viewModel.chatSelectionGeneration.value) viewModel.onText(text)
                        },
                        onApproval = viewModel::onApproval,
                        command = editor.command,
                        editingTranscript = editor.correctionId != null,
                        correctionCurrent = editor.correctionId != null && editor.correctionId == transcriptCorrection?.id,
                        onSendCorrection = { text -> editor.send(text, viewModel::submitTranscriptCorrection) },
                        onCancelCorrection = editor::clear,
                        onEditTranscript = transcriptCorrection?.let { offer -> { editTranscript(offer.id) } },
                        regenerate = viewModel::alternativeAnswer,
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
                        onEditMemory = viewModel::editMemory,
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
                        onEditSession = viewModel::editChatSession,
                        onClearChats = viewModel::clearChatHistory,
                        onDeleteReminders = viewModel::deleteReminders,
                    )
                    AssistantTab.TOOLS -> AssistantTools(
                        enabled = state == AssistantState.IDLE && approval == null && permission == null,
                        onRemote = { irSweepCategory = null; activeTab = AssistantTab.IR_LAB },
                        onEngine = { activeTab = AssistantTab.ENGINE },
                        onTranslate = { showInterpreter = true },
                        onVoice = viewModel::startLiveVoice,
                        onLens = { activeTab = AssistantTab.HOME; showLensDialog = true },
                        onCommute = { showCommuteMode = true },
                    )
                    AssistantTab.SETTINGS -> Unit // Settings opens over the previous tab.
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

    lensPickError?.let { message ->
        AlertDialog(
            onDismissRequest = { lensPickError = null },
            title = { Text("Private Lens") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { lensPickError = null; showLensDialog = true }) { Text("Choose again") }
            },
            dismissButton = { TextButton(onClick = { lensPickError = null }) { Text("Close") } },
        )
    }

    if (showLensDialog) {
        PrivateLensDialog(
            onDismiss = { showLensDialog = false },
            onPickCamera = camera@{ prompt, save ->
                showLensDialog = false
                if (!viewModel.beginLensPick(prompt, save)) return@camera
                val hasCamera = ContextCompat.checkSelfPermission(
                    screenContext,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
                runCatching {
                    if (hasCamera) cameraLauncher.launch(null)
                    else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }.onFailure { failLensPick("Camera unavailable. Choose a photo instead.") }
            },
            onPickImage = { prompt, save ->
                showLensDialog = false
                if (viewModel.beginLensPick(prompt, save)) {
                    runCatching { imagePickerLauncher.launch("image/*") }.onFailure { failLensPick("Photo picker unavailable. Try the camera or a file.") }
                }
            },
            onPickDocument = { prompt, save ->
                showLensDialog = false
                if (viewModel.beginLensPick(prompt, save)) {
                    runCatching { docPickerLauncher.launch(arrayOf("application/pdf", "text/plain", "text/markdown", "text/csv")) }
                        .onFailure { failLensPick("File picker unavailable. Choose a photo or use Share from your files app.") }
                }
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
        listOf(AssistantTab.HOME, AssistantTab.MEMORY, AssistantTab.TOOLS, AssistantTab.SETTINGS).forEach { tab ->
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
    onBack: (() -> Unit)? = null,
) {
    AssistantHeader(title, onBack) {
        if (showLookupMode) {
            val mode = when (internetLookups) {
                InternetLookups.OFF -> "Web off"
                InternetLookups.SEARCH_ONLY -> "Web search"
                InternetLookups.ASK_FIRST -> "Web: ask"
                InternetLookups.AUTO -> "Web auto"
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
    }
}

/** Keeps the normal composer draft separate from an ephemeral voice correction. */
internal class TranscriptComposerDraft(private val typed: TextFieldState) {
    // Never write an unsubmitted spoken correction to Android's saved-state bundle.
    private val correction = TextFieldState()
    var correctionId by mutableStateOf<Long?>(null)
        private set
    val command: TextFieldState get() = if (correctionId == null) typed else correction

    fun begin(offer: TranscriptCorrection) {
        correction.edit {
            replace(0, length, offer.text)
            selection = TextRange(length)
        }
        correctionId = offer.id
    }

    fun send(text: String, submit: (Long, String) -> Boolean): Boolean {
        val id = correctionId ?: return false
        if (!submit(id, text)) return false
        clear()
        return true
    }

    fun clear() {
        correctionId = null
        correction.edit { replace(0, length, "") }
    }
}

@Composable
internal fun AssistantHomeContent(
    assistantName: String,
    showQuickActions: Boolean,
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
    lensProgressText: String? = null,
    indexableLensTitle: String? = null,
    onIndexLensDoc: () -> Unit = {},
    onDismissIndexLensDoc: () -> Unit = {},
    onFinishSpeaking: () -> Unit,
    undoBanner: UndoBanner? = null,
    patternSuggestion: PatternSuggestion? = null,
    onQuickUndo: (UndoBanner) -> Unit = {},
    onDismissUndo: () -> Unit = {},
    onDismissPattern: () -> Unit = {},
    bluetoothDevice: String? = null,
    onEnterCommute: () -> Unit = {},
    onDismissBluetooth: () -> Unit = {},
    userDisplayName: String = "",
    captureStage: CaptureStage = CaptureStage.READY,
    reminders: List<com.example.myassistant.data.ReminderEntity> = emptyList(),
    onVoiceSettings: () -> Unit = {},
    onOpenIrRemote: () -> Unit = {},
    onText: (String) -> Unit,
    onApproval: (Long, Boolean) -> Unit,
    command: TextFieldState,
    editingTranscript: Boolean,
    correctionCurrent: Boolean,
    onSendCorrection: (String) -> Boolean,
    onCancelCorrection: () -> Unit,
    onEditTranscript: (() -> Unit)?,
    regenerate: (suspend (String) -> String?)? = null,
    allowMailWatch: Boolean = false,
) {
    var watchMail by remember(allowMailWatch, showQuickActions) { mutableStateOf(false) }
    val commandFocus = remember { FocusRequester() }
    LaunchedEffect(editingTranscript) { if (editingTranscript) commandFocus.requestFocus() }
    var showShortcuts by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val idle = state == AssistantState.IDLE && !permissionActive
    val canType = !permissionActive && (idle || approval != null || state == AssistantState.SPEAKING)
    val canStartCommand = idle && approval == null
    val talking = state == AssistantState.LISTENING || state == AssistantState.THINKING
    val canSend = command.text.isNotBlank() &&
        (if (editingTranscript) canStartCommand && correctionCurrent else canType)

    fun send() {
        if (!canSend) return
        val text = command.text.toString().trim()
        if (editingTranscript) {
            if (!onSendCorrection(text)) return
        } else {
            onText(text)
            command.edit { replace(0, length, "") }
        }
        focus.clearFocus()
    }

    Column(Modifier.fillMaxSize()) {
        if (transcript.isEmpty()) {
            TodayCard(
                name = userDisplayName,
                reminders = reminders,
                enabled = canStartCommand && !editingTranscript && command.text.isBlank(),
                onCommand = onText,
            )
        }
        if (watchMail) MailWatch { watchMail = false }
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
            voiceLevel = voiceLevel,
            transcript = transcript,
            liveTranscript = liveTranscript,
            streamingResponse = streamingResponse,
            approval = approval,
            onApproval = onApproval,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            canRetry = canStartCommand && !editingTranscript && command.text.isBlank(),
            onRetry = onTalk,
            onCommand = onText,
            onDraft = { text ->
                if (canStartCommand && !editingTranscript && command.text.isBlank() && text.length <= 400) {
                    command.edit {
                        replace(0, length, text)
                        selection = TextRange(length)
                    }
                    commandFocus.requestFocus()
                }
            },
            regenerate = if (lensBusy) null else regenerate,
            onVoiceSettings = onVoiceSettings,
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
                    if (editingTranscript) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (correctionCurrent) "Edit transcript. Send starts a new request."
                                else "This transcript is no longer current.",
                                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodySmall,
                            )
                            TextButton(onClick = onCancelCorrection) { Text("Cancel edit") }
                        }
                    } else if (canStartCommand && onEditTranscript != null) {
                        TextButton(onClick = onEditTranscript) { Text("Edit last transcript") }
                    }
                    if (showQuickActions && canStartCommand && undoBanner == null && !editingTranscript) {
                        LazyRow(
                            modifier = Modifier.semantics { contentDescription = "Quick actions · On-device" },
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                                    onClick = { onText("show my reminders") },
                                    label = { Text("Reminders", style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = showShortcuts,
                                    onClick = { showShortcuts = !showShortcuts },
                                    label = { Text(if (showShortcuts) "Less" else "More") },
                                )
                            }
                        }
                        if (showShortcuts) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    FilterChip(
                                        selected = watchMail,
                                        onClick = {
                                            if (allowMailWatch) watchMail = !watchMail else onText("check my email")
                                        },
                                        label = { Text(if (allowMailWatch) "Watch email" else "Check email") },
                                    )
                                }
                                item {
                                    FilterChip(selected = false, onClick = onEnterCommute, label = { Text("Commute") })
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
                                    text = undoBanner.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { onQuickUndo(undoBanner) }) {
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
                                    text = lensProgressText?.let { "Private Lens · $it" } ?: "Private Lens · Analyzing on-device…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSecondaryContainer,
                                )
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    } else if (!indexableLensTitle.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceContainerHigh,
                            border = BorderStroke(1.dp, colors.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Save \"$indexableLensTitle\" to Second Brain?",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onIndexLensDoc) {
                                    Text("Index", style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(onClick = onDismissIndexLensDoc) {
                                    Text("Dismiss", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                    if (state != AssistantState.IDLE) {
                        VoiceActivityBanner(
                            request = transcript.lastOrNull { it.kind == TranscriptEntry.Kind.HEARD }?.text.orEmpty(),
                            state = state,
                            voiceLevel = voiceLevel,
                            captureStage = captureStage,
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
                                modifier = Modifier.padding(horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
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
                                    inputTransformation = InputTransformation.maxLength(if (editingTranscript) 2_000 else 400),
                                    modifier = Modifier.weight(1f).focusRequester(commandFocus).semantics {
                                        contentDescription = if (editingTranscript) "Edit spoken transcript" else "Type a command"
                                    },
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
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(sendBg)
                                        .semantics {
                                            contentDescription = if (editingTranscript) "Send corrected transcript" else "Run command"
                                        }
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
                                        .size(54.dp)
                                        .voiceHalo(state, voiceLevel)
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
                                    .size(54.dp)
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

internal fun captureLabel(stage: CaptureStage) = when (stage) {
    CaptureStage.PREPARING -> "Starting microphone…"
    CaptureStage.READY -> "Listening…"
    CaptureStage.PROCESSING -> "Recognizing speech…"
}

@Composable
private fun VoiceActivityBanner(
    request: String,
    state: AssistantState,
    voiceLevel: Float,
    captureStage: CaptureStage,
    hasLiveTranscript: Boolean,
    talking: Boolean,
    permissionActive: Boolean,
    onFinishSpeaking: () -> Unit,
    onTalk: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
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
            AnimatedVoiceFigure(
                state = state,
                voiceLevel = voiceLevel,
                cue = remember(state, request) { mascotCue(state, request) },
                orbSize = 38.dp,
            )
            Text(
                text = if (state == AssistantState.LISTENING) captureLabel(captureStage) else stateLabel(state),
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelLarge,
                color = colors.onPrimaryContainer,
            )
            if (state == AssistantState.LISTENING && captureStage == CaptureStage.READY && hasLiveTranscript) {
                TextButton(onClick = onFinishSpeaking, enabled = !permissionActive) {
                    Text("Send now", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            TextButton(onClick = onTalk, enabled = !permissionActive) {
                Text(if (talking) "Stop" else "Interrupt", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Conversation(
    assistantName: String,
    state: AssistantState,
    voiceLevel: Float,
    transcript: List<TranscriptEntry>,
    liveTranscript: String,
    streamingResponse: String,
    approval: ApprovalPrompt?,
    onApproval: (Long, Boolean) -> Unit,
    modifier: Modifier,
    canCheckOnline: Boolean,
    canRetry: Boolean,
    onCommand: (String) -> Unit,
    onDraft: (String) -> Unit,
    regenerate: (suspend (String) -> String?)?,
    onRetry: () -> Unit,
    onVoiceSettings: () -> Unit,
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
            state = state,
            voiceLevel = voiceLevel,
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
        items(entries) { entry ->
            val issue = voiceIssue(entry)
            if (issue == null) {
                val question = if (canRetry && entry === last) alternativeQuestion(entries) else null
                TranscriptBubble(
                    entry, canCheckOnline, onLookup,
                    onCommand = if (canRetry && entry === last) onCommand else null,
                    onDraft = if (canRetry && entry.kind == TranscriptEntry.Kind.HEARD &&
                        entry.text.length <= 400) onDraft else null,
                    alternative = if (question != null && regenerate != null) {
                        suspend { regenerate(question) }
                    } else null,
                )
            } else VoiceIssueCard(issue, entry.text, canRetry && entry === last, onRetry, onVoiceSettings)
        }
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
                ConfirmationCard(
                    approval = approval,
                    listeningForApproval = state == AssistantState.LISTENING,
                    onApproval = onApproval,
                )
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
                        style = MaterialTheme.typography.bodyLarge,
                        lineHeight = 23.sp,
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
    state: AssistantState,
    voiceLevel: Float,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(12.dp))
        AnimatedVoiceFigure(
            state = state,
            voiceLevel = voiceLevel,
            orbSize = 124.dp,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "What can I help with?",
            style = MaterialTheme.typography.headlineSmall,
            color = colors.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Tap the microphone to speak, or type a message.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 310.dp),
        )
    }
}

@Composable
private fun ConfirmationCard(
    approval: ApprovalPrompt,
    listeningForApproval: Boolean,
    onApproval: (Long, Boolean) -> Unit,
) {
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
                        text = if (listeningForApproval) "CONFIRMATION REQUIRED · LISTENING FOR YES / NO" else "CONFIRMATION REQUIRED",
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
                        fontSize = 13.sp,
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
private fun TranscriptBubble(
    entry: TranscriptEntry,
    canCheckOnline: Boolean,
    onLookup: (String) -> Unit,
    onCommand: ((String) -> Unit)?,
    onDraft: ((String) -> Unit)?,
    alternative: (suspend () -> String?)?,
) {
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
            color = if (isUser) colors.primaryContainer else colors.surface,
            contentColor = if (isUser) colors.onPrimaryContainer else colors.onSurface,
            modifier = Modifier.widthIn(max = maxWidth * if (isUser) 0.82f else 0.92f),
        ) {
            Column(
                modifier = Modifier.padding(start = 14.dp, end = 2.dp, bottom = if (isUser) 0.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f, fill = false).padding(vertical = 8.dp)) {
                        when {
                            isUser -> Text(entry.text, style = MaterialTheme.typography.bodyLarge)
                            entry.panel != null -> PanelHeading(entry.panel)
                            else -> OriginBadge(entry.origin)
                        }
                    }
                    MessageActions(entry, onDraft, alternative)
                }
                if (isUser) return@Column
                Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (entry.keyPoints.isNotEmpty() || entry.sources.isNotEmpty()) {
                        ResultsPanel(entry.text, entry.keyPoints, entry.sources)
                    } else if (entry.origin != AnswerOrigin.LOCAL) {
                        FormattedAnswer(entry.text)
                    } else {
                        Text(entry.text, style = MaterialTheme.typography.bodyLarge)
                    }
                    if (entry.panel != null && onCommand != null) PanelActions(entry.panel, onCommand)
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
}

@Composable
private fun OriginBadge(origin: AnswerOrigin) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.red < 0.5f
    val (label, ink) = when (origin) {
        AnswerOrigin.LOCAL -> "On device" to colors.secondary
        AnswerOrigin.GEMMA -> "Gemma AI · On-device" to colors.onPrimaryContainer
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
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ink)
        }
    }
}

@Composable
private fun Modifier.voiceHalo(state: AssistantState, voiceLevel: Float): Modifier {
    val smoothLevel by animateFloatAsState(
        targetValue = if (state == AssistantState.LISTENING && voiceLevel.isFinite()) voiceLevel.coerceIn(0f, 1f) else 0f,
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
    return graphicsLayer {
        val scale = if (state == AssistantState.LISTENING) 1.06f + smoothLevel * 0.34f else idlePulse
        scaleX = scale
        scaleY = scale
    }
}
