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

private enum class AssistantTab(val label: String, val glyph: AssistantIcon) {
    HOME("Assistant", AssistantIcon.HOME),
    HISTORY("History", AssistantIcon.HISTORY),
    SETTINGS("Settings", AssistantIcon.SETTINGS),
    MODEL("Model", AssistantIcon.MODEL),
}

@Composable
fun AssistantScreen(viewModel: AssistantViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    val assistantName by viewModel.assistantName.collectAsState()
    val internetLookups by viewModel.internetLookups.collectAsState()
    val transcript by viewModel.transcript.collectAsState()
    val chatSessions by viewModel.chatSessions.collectAsState()
    val activeSessionId by viewModel.activeSessionId.collectAsState()
    val history by viewModel.history.collectAsState()
    val toolPolicies by viewModel.toolPolicies.collectAsState()
    val speechPreferences by viewModel.speechPreferences.collectAsState(initial = SpeechPreferences())
    val approval by viewModel.approval.collectAsState()
    val liveTranscript by viewModel.liveTranscript.collectAsState()
    val voiceLevel by viewModel.voiceLevel.collectAsState()
    val streamingResponse by viewModel.streamingResponse.collectAsState()
    val permission by viewModel.permissionRequest.collectAsState()
    val modelStatus by viewModel.modelStatus.collectAsState()
    val homeCity by viewModel.homeCity.collectAsState()
    val idleTimeoutMs by viewModel.idleTimeoutMs.collectAsState()
    val unlockModelRam by viewModel.unlockModelRam.collectAsState()
    val continuousVoiceChat by viewModel.continuousVoiceChat.collectAsState()
    val preferredMusicApp by viewModel.preferredMusicApp.collectAsState()

    var activeTab by rememberSaveable { mutableStateOf(AssistantTab.HOME) }
    var showVoiceSettings by rememberSaveable { mutableStateOf(false) }
    var showInterpreter by rememberSaveable { mutableStateOf(false) }
    var showMemory by rememberSaveable { mutableStateOf(false) }
    var showIrRemote by rememberSaveable { mutableStateOf(false) }
    var irSweepCategory by rememberSaveable { mutableStateOf<String?>(null) }
    val openIrEvent by viewModel.openIrRemoteEvent.collectAsState()
    LaunchedEffect(openIrEvent) {
        val req = openIrEvent ?: return@LaunchedEffect
        irSweepCategory = req.takeUnless { it == "__OPEN__" }
        showIrRemote = true
        viewModel.consumeOpenIrRemoteEvent()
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
    if (showIrRemote) {
        IrRemoteScreen(viewModel, initialSweepCategory = irSweepCategory) {
            showIrRemote = false
            irSweepCategory = null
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

    val anyModelInstalled = modelStatus.any { it.installed }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AssistantTopBar(
                assistantName = assistantName,
                internetLookups = internetLookups,
                modelInstalled = anyModelInstalled,
                showNewChat = activeTab == AssistantTab.HOME && transcript.isNotEmpty(),
                onNewChat = viewModel::startNewChat,
                onOpenInterpreter = { showInterpreter = true },
                onOpenIrRemote = {
                    irSweepCategory = null
                    showIrRemote = true
                },
            )
        },
        bottomBar = { PrototypeNavigation(activeTab) { activeTab = it } },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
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
                    onFinishSpeaking = viewModel::onFinishSpeaking,
                    onText = viewModel::onText,
                    onApproval = viewModel::onApproval,
                )
                AssistantTab.HISTORY -> HistoryTabContent(
                    chatSessions = chatSessions,
                    activeSessionId = activeSessionId,
                    actionEntries = history,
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
                )
                AssistantTab.SETTINGS -> SettingsTabContent(
                    assistantName = assistantName,
                    onSaveAssistantName = viewModel::setAssistantName,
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
                        irSweepCategory = null
                        showIrRemote = true
                    },
                )
                AssistantTab.MODEL -> ModelTabContent(
                    viewModel = viewModel,
                    state = state,
                    permissionActive = permission != null,
                    modelStatus = modelStatus,
                    unlockModelRam = unlockModelRam,
                    onUnlockModelRamChange = viewModel::setUnlockModelRam,
                )
            }
        }
    }
}

@Composable
private fun PrototypeNavigation(activeTab: AssistantTab, onSelect: (AssistantTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer) {
        Column {
            HorizontalDivider(color = colors.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AssistantTab.entries.forEach { tab ->
                    val active = activeTab == tab
                    val bg by animateColorAsState(
                        targetValue = if (active) colors.primaryContainer else Color.Transparent,
                        animationSpec = tween(180),
                        label = "nav-bg",
                    )
                    val ink by animateColorAsState(
                        targetValue = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        animationSpec = tween(180),
                        label = "nav-ink",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(bg)
                            .semantics { selected = active }
                            .clickable(role = Role.Tab) { onSelect(tab) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    ) {
                        AssistantGlyph(tab.glyph, Modifier.size(19.dp), ink)
                        Text(
                            text = tab.label,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = ink,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantTopBar(
    assistantName: String,
    internetLookups: InternetLookups,
    modelInstalled: Boolean,
    showNewChat: Boolean,
    onNewChat: () -> Unit,
    onOpenInterpreter: () -> Unit = {},
    onOpenIrRemote: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val brandBrush = remember {
        Brush.linearGradient(listOf(PrototypeBlue, Color(0xFF4F46E5)))
    }
    Surface(color = colors.background) {
        Column(Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(brandBrush),
                    contentAlignment = Alignment.Center,
                ) {
                    AssistantGlyph(AssistantIcon.HOME, Modifier.size(18.dp), Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = assistantName,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val badgeInk = if (modelInstalled) colors.secondary else colors.onSurfaceVariant
                    val modeText = if (internetLookups == InternetLookups.OFF) "Offline only" else "Auto AI"
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(6.dp).background(badgeInk, CircleShape))
                        Text(
                            text = if (modelInstalled) "$modeText · Gemma Ready" else "$modeText · Local",
                            color = badgeInk,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (showNewChat) {
                    Surface(
                        onClick = onNewChat,
                        shape = CircleShape,
                        color = colors.primaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AssistantGlyph(AssistantIcon.PLUS, Modifier.size(13.dp), colors.onPrimaryContainer)
                            Text(
                                text = "New",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onPrimaryContainer,
                            )
                        }
                    }
                }
                Surface(
                    onClick = onOpenIrRemote,
                    shape = CircleShape,
                    color = colors.surfaceVariant,
                    border = BorderStroke(1.dp, colors.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AssistantGlyph(AssistantIcon.REMOTE, Modifier.size(14.dp), colors.primary)
                        Text(
                            text = "IR",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                    }
                }
                Surface(
                    onClick = onOpenInterpreter,
                    shape = CircleShape,
                    color = colors.surfaceVariant,
                    border = BorderStroke(1.dp, colors.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        AssistantGlyph(AssistantIcon.TRANSLATE, Modifier.size(14.dp), colors.primary)
                        Text(
                            text = "Interpreter",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                    }
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
        }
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
    onFinishSpeaking: () -> Unit,
    onText: (String) -> Unit,
    onApproval: (Long, Boolean) -> Unit,
) {
    val command = rememberTextFieldState()
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val idle = state == AssistantState.IDLE && !permissionActive
    val canType = !permissionActive && (idle || approval != null)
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
                                modifier = Modifier.padding(start = 16.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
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
            text = "Hi, I'm $assistantName",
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

@Composable
private fun HistoryTabContent(
    chatSessions: List<SavedChatSession>,
    activeSessionId: String?,
    actionEntries: List<HistoryEntry>,
    onOpenSession: (String) -> Unit,
    onNewChat: () -> Unit,
    onDeleteSession: (String) -> Unit,
    onClearChats: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var showChats by rememberSaveable { mutableStateOf(true) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateFormat = remember { DateTimeFormatter.ofPattern("MMM d, HH:mm") }

    val filteredSessions = remember(chatSessions, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) chatSessions
        else chatSessions.filter { session ->
            session.title.contains(q, ignoreCase = true) ||
                session.messages.any { it.text.contains(q, ignoreCase = true) }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("History", style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
                if (showChats) {
                    Surface(
                        onClick = onNewChat,
                        shape = CircleShape,
                        color = colors.primaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AssistantGlyph(AssistantIcon.PLUS, Modifier.size(13.dp), colors.onPrimaryContainer)
                            Text(
                                "New chat",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }
        item {
            Surface(
                shape = CircleShape,
                color = colors.surfaceVariant,
                border = BorderStroke(1.dp, colors.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(true to "Chats (${chatSessions.size})", false to "Actions (${actionEntries.size})").forEach { (isChats, label) ->
                        val active = showChats == isChats
                        Surface(
                            onClick = { showChats = isChats },
                            shape = CircleShape,
                            color = if (active) colors.primary else Color.Transparent,
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier.height(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showChats) {
            if (chatSessions.isNotEmpty()) {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it.take(100) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Search past conversations…") },
                        leadingIcon = { AssistantGlyph(AssistantIcon.SEARCH, Modifier.size(16.dp), colors.onSurfaceVariant) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                    )
                }
            }
            if (filteredSessions.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, colors.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .background(colors.primaryContainer.copy(alpha = 0.6f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                AssistantGlyph(AssistantIcon.HOME, Modifier.size(20.dp), colors.onPrimaryContainer)
                            }
                            Text(
                                text = if (searchQuery.isBlank()) "No saved chats yet" else "No matching conversations",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "Conversations stay saved privately on your phone so you can pick up right where you left off.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                items(filteredSessions, key = { it.id }) { session ->
                    val isCurrent = session.id == activeSessionId
                    val preview = session.messages.lastOrNull()?.text.orEmpty()
                    val stamp = Instant.ofEpochMilli(session.updatedAtMs)
                        .atZone(ZoneId.systemDefault())
                        .format(dateFormat)
                    Surface(
                        onClick = { onOpenSession(session.id) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surface,
                        border = BorderStroke(
                            width = if (isCurrent) 1.5.dp else 1.dp,
                            color = if (isCurrent) colors.primary.copy(alpha = 0.55f) else colors.outlineVariant,
                        ),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = session.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (isCurrent) {
                                    Surface(shape = CircleShape, color = colors.primaryContainer) {
                                        Text(
                                            "Active",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onPrimaryContainer,
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .semantics { contentDescription = "Delete conversation" }
                                        .clickable(role = Role.Button) { onDeleteSession(session.id) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AssistantGlyph(AssistantIcon.DELETE, Modifier.size(15.dp), colors.onSurfaceVariant)
                                }
                            }
                            if (preview.isNotBlank()) {
                                Text(
                                    text = preview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${session.messages.size} messages",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurfaceVariant,
                                )
                                Text(
                                    text = stamp,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = PrototypeMono,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { confirmClear = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                    ) {
                        Text("Clear all chat history", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            item {
                Text(
                    "PII-free device action log. No note text, contacts, or queries are recorded here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (actionEntries.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, colors.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .background(colors.primaryContainer.copy(alpha = 0.6f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                AssistantGlyph(AssistantIcon.HISTORY, Modifier.size(20.dp), colors.onPrimaryContainer)
                            }
                            Text("No recorded actions yet", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                            Text(
                                "Timers, reminders, notes, and tool runs will appear here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
            items(actionEntries) { entry ->
                val outcomeLower = entry.outcome.lowercase(Locale.ROOT)
                val outcomeBg = when {
                    outcomeLower.contains("ok") || outcomeLower.contains("success") || outcomeLower.contains("done") ->
                        colors.secondaryContainer
                    outcomeLower.contains("error") || outcomeLower.contains("fail") || outcomeLower.contains("denied") ->
                        colors.errorContainer
                    else -> colors.surfaceVariant
                }
                val outcomeFg = when {
                    outcomeLower.contains("ok") || outcomeLower.contains("success") || outcomeLower.contains("done") ->
                        colors.onSecondaryContainer
                    outcomeLower.contains("error") || outcomeLower.contains("fail") || outcomeLower.contains("denied") ->
                        colors.onErrorContainer
                    else -> colors.onSurfaceVariant
                }
                PrototypeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = entry.opType.replace('_', ' ').lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                        )
                        Text(
                            text = entry.time.format(timeFormat),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = PrototypeMono,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(color = outcomeBg, shape = RoundedCornerShape(8.dp)) {
                            Text(
                                text = entry.outcome,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PrototypeMono,
                                color = outcomeFg,
                            )
                        }
                        if (entry.undone) {
                            Surface(color = colors.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    text = "Undone",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    fontSize = 10.sp,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all chat history?") },
            text = { Text("This deletes all saved conversations on this phone. Saved memories and notes are not affected.") },
            confirmButton = {
                TextButton(
                    onClick = { onClearChats(); confirmClear = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) { Text("Clear all") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PrototypeCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Suppress("DEPRECATION") // The value-based Material slider keeps the editable and saved rates separate.
@Composable
private fun SettingsTabContent(
    assistantName: String,
    onSaveAssistantName: (String) -> Unit,
    internetLookups: InternetLookups,
    onInternetLookupsChange: (InternetLookups) -> Unit,
    homeCity: String,
    idleTimeoutMs: Long,
    unlockModelRam: Boolean,
    onUnlockModelRamChange: (Boolean) -> Unit,
    continuousVoiceChat: Boolean,
    onContinuousVoiceChatChange: (Boolean) -> Unit,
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
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var nameDraft by remember(assistantName) { mutableStateOf(assistantName) }
    var cityDraft by remember(homeCity) { mutableStateOf(homeCity) }
    var permTick by remember { mutableStateOf(0) }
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PrototypeCard {
            Text(
                text = "ASSISTANT IDENTITY & MODE",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
            OutlinedButton(onClick = {
                try {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                } catch (_: android.content.ActivityNotFoundException) {
                    android.widget.Toast.makeText(context, "Open Android Settings and search for Default apps.", android.widget.Toast.LENGTH_LONG).show()
                }
            }) { Text("Choose default assistant") }
            Text(
                "Use the MyAssistant Quick Settings tile or home-screen widget to talk. Choose Power menu in your phone’s power-button settings to restore restart and shutdown. Select MyAssistant as the digital assistant for supported headset voice buttons.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Assistant name", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it.take(32) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("e.g. Nova, Jarvis, MyAssistant") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
                Button(
                    enabled = nameDraft.trim().isNotEmpty() && nameDraft.trim() != assistantName,
                    onClick = { onSaveAssistantName(nameDraft) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.heightIn(min = 52.dp),
                ) {
                    Text("Save")
                }
            }
            Text("Connectivity mode", style = MaterialTheme.typography.labelLarge)
            Text(
                "In Auto mode, the AI stays offline for local/personal tasks and only checks the web when live info is needed.",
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
            val requiredPermissions = remember {
                buildList {
                    add(Manifest.permission.RECORD_AUDIO to "Microphone (voice & interpreter)")
                    add(Manifest.permission.READ_CONTACTS to "Contacts (find who to call or text)")
                    add(Manifest.permission.CALL_PHONE to "Phone (place calls directly)")
                    add(Manifest.permission.SEND_SMS to "SMS (send a confirmed text)")
                    if (Build.VERSION.SDK_INT >= 33) {
                        add(Manifest.permission.POST_NOTIFICATIONS to "Notifications (reminders)")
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
                text = "ASSISTANT PREFERENCES",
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
        }

        PrototypeCard {
            Text(
                text = "SPEECH & LOCAL MODEL",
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

        PrototypeCard {
            Text(
                text = "TOOL POLICIES",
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
private fun AppStorageCard() {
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
            Text("Files measured by MyAssistant", style = MaterialTheme.typography.labelLarge)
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

@Composable
private fun ModelTabContent(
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
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(viewModel.activeModelId.uppercase(), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                    Text("LiteRT-LM 0.18.0 · 8K/4K Context · RAM ${if (unlockModelRam) "Unlocked" else "Auto-trim"}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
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

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("App Memory (PSS / Device RAM)", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Text(
                        "$memory MiB / ${String.format(Locale.ROOT, "%.1f", totalRamMiB / 1024f)} GiB",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = PrototypeMono,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                LinearProgressIndicator(
                    progress = { (memory.toFloat() / totalRamMiB.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                    color = colors.primary,
                    trackColor = colors.surfaceVariant,
                )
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

private fun stateLabel(state: AssistantState): String = when (state) {
    AssistantState.IDLE -> "Tap Talk and speak."
    AssistantState.LISTENING -> "Listening…"
    AssistantState.THINKING -> "Thinking…"
    AssistantState.SPEAKING -> "Speaking…"
}
