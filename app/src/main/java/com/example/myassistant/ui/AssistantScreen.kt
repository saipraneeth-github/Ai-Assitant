package com.example.myassistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.SpeechPreferences
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.myassistant.BuildConfig
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.ApprovalPrompt
import com.example.myassistant.core.AssistantState
import com.example.myassistant.skills.ToolPermission
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.sp

private enum class AssistantTab(val label: String, val glyph: AssistantIcon) {
    HOME("Assistant", AssistantIcon.HOME),
    HISTORY("History", AssistantIcon.HISTORY),
    SETTINGS("Settings", AssistantIcon.SETTINGS),
    MODEL("Model", AssistantIcon.MODEL),
}

private val QuickSuggestions = listOf(
    "Timer 5m" to "Set a timer for 5 minutes",
    "Call Amma" to "Call Amma",
    "Offline Q&A" to "Why does the sky look blue?",
    "Web Q&A" to "Search electric car news",
)

@Composable
fun AssistantScreen(viewModel: AssistantViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    val internetLookups by viewModel.internetLookups.collectAsState()
    val transcript by viewModel.transcript.collectAsState()
    val history by viewModel.history.collectAsState()
    val toolPolicies by viewModel.toolPolicies.collectAsState()
    val speechPreferences by viewModel.speechPreferences.collectAsState(initial = SpeechPreferences())
    val approval by viewModel.approval.collectAsState()
    val liveTranscript by viewModel.liveTranscript.collectAsState()
    val permission by viewModel.permissionRequest.collectAsState()
    val modelStatus by viewModel.modelStatus.collectAsState()
    val homeCity by viewModel.homeCity.collectAsState()
    val idleTimeoutMs by viewModel.idleTimeoutMs.collectAsState()
    val preferredMusicApp by viewModel.preferredMusicApp.collectAsState()

    var activeTab by rememberSaveable { mutableStateOf(AssistantTab.HOME) }
    var showVoiceSettings by rememberSaveable { mutableStateOf(false) }
    var showInterpreter by rememberSaveable { mutableStateOf(false) }
    var showMemory by rememberSaveable { mutableStateOf(false) }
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
                internetLookups = internetLookups,
                modelInstalled = anyModelInstalled,
                onInternetLookupsChange = viewModel::setInternetLookups,
                onOpenInterpreter = { showInterpreter = true },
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
                    state = state,
                    transcript = transcript,
                    approval = approval,
                    liveTranscript = liveTranscript,
                    internetLookups = internetLookups,
                    permissionActive = permission != null,
                    onTalk = viewModel::onTalk,
                    onFinishSpeaking = viewModel::onFinishSpeaking,
                    onText = viewModel::onText,
                    onApproval = viewModel::onApproval,
                )
                AssistantTab.HISTORY -> HistoryTabContent(history)
                AssistantTab.SETTINGS -> SettingsTabContent(
                    homeCity = homeCity,
                    idleTimeoutMs = idleTimeoutMs,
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
                )
                AssistantTab.MODEL -> ModelTabContent(
                    viewModel = viewModel,
                    state = state,
                    permissionActive = permission != null,
                    modelStatus = modelStatus,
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
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AssistantTab.entries.forEach { tab ->
                    val active = activeTab == tab
                    val shape = RoundedCornerShape(12.dp)
                    val ink = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
                    Column(
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                            .background(if (active) colors.primaryContainer else Color.Transparent)
                            .semantics { selected = active }
                            .clickable(role = Role.Tab) { onSelect(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        AssistantGlyph(tab.glyph, Modifier.size(16.dp), ink)
                        Text(tab.label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantTopBar(
    internetLookups: InternetLookups,
    modelInstalled: Boolean,
    onInternetLookupsChange: (InternetLookups) -> Unit,
    onOpenInterpreter: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.background) {
        Column(Modifier.statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(shape = RoundedCornerShape(10.dp), color = PrototypeBlue, modifier = Modifier.size(28.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("M", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("MyAssistant", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 17.sp)
                    val badgeInk = if (modelInstalled) colors.secondary else colors.onSurfaceVariant
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(6.dp).background(badgeInk, CircleShape))
                        Text(
                            if (modelInstalled) "Gemma-4-E2B · Ready" else "Gemma-4-E2B · Idle",
                            color = badgeInk,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                        )
                    }
                }
                TextButton(onClick = onOpenInterpreter) { Text("Interpreter", fontSize = 12.sp) }
                InternetLookupsSetting(setting = internetLookups, onChange = onInternetLookupsChange)
            }
            HorizontalDivider(color = colors.outlineVariant)
        }
    }
}

@Composable
private fun AssistantHomeContent(
    state: AssistantState,
    transcript: List<TranscriptEntry>,
    approval: ApprovalPrompt?,
    liveTranscript: String,
    internetLookups: InternetLookups,
    permissionActive: Boolean,
    onTalk: () -> Unit,
    onFinishSpeaking: () -> Unit,
    onText: (String) -> Unit,
    onApproval: (Long, Boolean) -> Unit,
) {
    val command = rememberTextFieldState()
    val focus = LocalFocusManager.current
    val idle = state == AssistantState.IDLE && !permissionActive
    val canType = !permissionActive && (idle || approval != null)
    val canStartCommand = idle && approval == null
    val talking = state == AssistantState.LISTENING || state == AssistantState.THINKING
    fun send() {
        if (!canType || command.text.isBlank()) return
        onText(command.text.toString().trim())
        command.edit { replace(0, length, "") }
        focus.clearFocus()
    }

    Column(Modifier.fillMaxSize()) {
        Conversation(
            transcript, liveTranscript, approval, onApproval,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            canCheckOnline = canStartCommand && internetLookups.enabled,
            onLookup = { onText("find online $it") },
        )
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
            Column {
                val colors = MaterialTheme.colorScheme
                HorizontalDivider(color = colors.outlineVariant)
                Column(
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (state != AssistantState.IDLE) {
                        Surface(
                            color = colors.primaryContainer,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, PrototypeBlue.copy(alpha = .4f)),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AssistantGlyph(AssistantIcon.WAVE, Modifier.size(16.dp), colors.onPrimaryContainer)
                                Text(
                                    stateLabel(state),
                                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                                    fontSize = 12.sp,
                                    color = colors.onPrimaryContainer,
                                )
                                if (state == AssistantState.LISTENING && liveTranscript.isNotBlank()) {
                                    TextButton(onClick = onFinishSpeaking, enabled = !permissionActive) {
                                        Text("Use transcript", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                TextButton(onClick = onTalk, enabled = !permissionActive) {
                                    Text(if (talking) "Stop" else "Talk", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(QuickSuggestions) { (label, suggestion) ->
                            Surface(
                                shape = CircleShape,
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, colors.outline),
                            ) {
                                Box(
                                    Modifier.height(28.dp).clip(CircleShape)
                                        .clickable(enabled = canStartCommand, role = Role.Button) { onText(suggestion) }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text(label, fontSize = 11.sp) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            Modifier.weight(1f).heightIn(min = 48.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.outline),
                            shape = CircleShape,
                        ) {
                            Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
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
                                        Box {
                                            if (command.text.isEmpty()) Text("Type a command…", fontSize = 14.sp, color = colors.onSurfaceVariant)
                                            field()
                                        }
                                    },
                                )
                                Box(
                                    Modifier.size(48.dp)
                                        .semantics { contentDescription = "Run command" }
                                        .clickable(enabled = canType && command.text.isNotBlank(), role = Role.Button) { send() },
                                    contentAlignment = Alignment.Center,
                                ) { AssistantGlyph(AssistantIcon.SEND, color = colors.onPrimaryContainer) }
                            }
                        }
                        Surface(
                            onClick = onTalk,
                            enabled = !permissionActive,
                            shape = CircleShape,
                            color = if (talking) colors.error else PrototypeBlue,
                            contentColor = if (talking) colors.onError else Color.White,
                            shadowElevation = 4.dp,
                            modifier = Modifier.size(48.dp).semantics { contentDescription = if (talking) "Stop" else "Talk" },
                        ) {
                            Box(contentAlignment = Alignment.Center) { AssistantGlyph(if (talking) AssistantIcon.STOP else AssistantIcon.MIC) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Conversation(
    transcript: List<TranscriptEntry>,
    liveTranscript: String,
    approval: ApprovalPrompt?,
    onApproval: (Long, Boolean) -> Unit,
    modifier: Modifier,
    canCheckOnline: Boolean,
    onLookup: (String) -> Unit,
) {
    val last = transcript.lastOrNull()
    val entries = if (approval != null && last?.kind == TranscriptEntry.Kind.RESPONDED &&
        last.text == approval.preview && last.keyPoints.isEmpty() && last.sources.isEmpty()
    ) transcript.dropLast(1) else transcript
    val listState = rememberLazyListState()
    val count = entries.size + (if (liveTranscript.isBlank()) 0 else 1) + (if (approval == null) 0 else 1)
    LaunchedEffect(count, last, liveTranscript, approval?.id) {
        if (count > 0) listState.scrollToItem(count - 1)
    }
    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(entries) { entry -> TranscriptBubble(entry, canCheckOnline, onLookup) }
        if (liveTranscript.isNotBlank()) {
            item(key = "live-transcript") {
                Column(Modifier.padding(vertical = 6.dp)) {
                    Text("You · listening", style = MaterialTheme.typography.labelMedium)
                    Text(liveTranscript, fontSize = 17.sp, fontStyle = FontStyle.Italic)
                }
            }
        }
        if (approval != null) item(key = "approval-${approval.id}") {
            ConfirmationCard(approval, onApproval)
        }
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
    val dark = colors.background.red < .5f
    val ink = if (dark) Color(0xFFFCD34D) else Color(0xFF92400E)
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (dark) PrototypeAmber.copy(alpha = .10f) else Color(0xFFFFFBEB),
        border = BorderStroke(1.dp, PrototypeAmber.copy(alpha = if (dark) .4f else .65f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text("CONFIRMATION REQUIRED", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ink)
                    Text(approval.preview, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp)
                }
                Text("${(remaining + 999) / 1000}s", color = ink, fontSize = 12.sp, fontFamily = PrototypeMono)
            }
            LinearProgressIndicator(
                progress = { remaining / 45_000f },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = PrototypeAmber,
                trackColor = PrototypeAmber.copy(alpha = .20f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onApproval(approval.id, false) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
                Button(
                    onClick = { onApproval(approval.id, true) },
                    enabled = remaining > 0,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Confirm") }
            }
        }
    }
}

@Composable
private fun TranscriptBubble(entry: TranscriptEntry, canCheckOnline: Boolean, onLookup: (String) -> Unit) {
    val isUser = entry.kind == TranscriptEntry.Kind.HEARD
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            border = if (isUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(
                topStart = if (isUser) 16.dp else 4.dp,
                topEnd = if (isUser) 4.dp else 16.dp,
                bottomStart = 16.dp,
                bottomEnd = 16.dp,
            ),
            color = if (isUser) {
                PrototypeBlue
            } else {
                MaterialTheme.colorScheme.surface
            },
            modifier = Modifier.widthIn(max = maxWidth * if (isUser) .82f else .92f),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!isUser) OriginBadge(entry.origin)
                if (!isUser && (entry.keyPoints.isNotEmpty() || entry.sources.isNotEmpty())) {
                    ResultsPanel(entry.text, entry.keyPoints, entry.sources)
                } else {
                    Text(
                        text = entry.text,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isUser) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                if (canCheckOnline && entry.lookupSuggestion != null) {
                    TextButton(onClick = { onLookup(entry.lookupSuggestion) }) { Text("Check online") }
                }
            }
        }
    }
}

@Composable
private fun OriginBadge(origin: AnswerOrigin) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.red < .5f
    val (label, ink) = when (origin) {
        AnswerOrigin.LOCAL -> "Local Rule" to colors.secondary
        AnswerOrigin.GEMMA -> "Gemma-4-E2B · Offline" to colors.onPrimaryContainer
        AnswerOrigin.WEB -> "Consent-Gated Web" to if (dark) Color(0xFFFCD34D) else Color(0xFF92400E)
    }
    Surface(shape = CircleShape, color = ink.copy(alpha = .12f), border = BorderStroke(1.dp, ink.copy(alpha = .3f))) {
        Text(label, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 10.sp, color = ink)
    }
}

@Composable
private fun HistoryTabContent(entries: List<HistoryEntry>) {
    val colors = MaterialTheme.colorScheme
    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm") }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("Action History", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("Saved on this phone. No note text, contacts, or queries are stored here.", fontSize = 12.sp, color = colors.onSurfaceVariant)
        }
        if (entries.isEmpty()) item { Text("No recorded actions yet.", color = colors.onSurfaceVariant) }
        items(entries) { entry ->
            PrototypeCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.opType.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(entry.time.format(timeFormat), fontSize = 11.sp, color = colors.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = colors.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                        Text(entry.outcome, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 10.sp, fontFamily = PrototypeMono)
                    }
                    if (entry.undone) Text("Undone", fontSize = 11.sp, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PrototypeCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Suppress("DEPRECATION") // The value-based Material slider keeps the editable and saved rates separate.
@Composable
private fun SettingsTabContent(
    homeCity: String,
    idleTimeoutMs: Long,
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
) {
    var cityDraft by remember(homeCity) { mutableStateOf(homeCity) }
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
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PrototypeCard {
                Text("ASSISTANT PREFERENCES", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    )
                    Button(enabled = cityDraft.trim() != homeCity, onClick = { onSaveHomeCity(cityDraft) }) {
                        Text("Save")
                    }
                }

                Text("Saved memory", style = MaterialTheme.typography.labelLarge)
                OutlinedButton(onClick = onOpenMemory, modifier = Modifier.fillMaxWidth()) {
                    Text("Manage saved memory")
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
                    )
                    Button(enabled = musicDraft.trim() != preferredMusicApp, onClick = { onPreferredMusicAppChange(musicDraft) }) {
                        Text("Save")
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("TTS Speech Rate", style = MaterialTheme.typography.labelLarge)
                    Text(String.format(java.util.Locale.ROOT, "%.1fx", rateDraft), fontFamily = PrototypeMono, fontSize = 12.sp)
                }
                Slider(
                    value = rateDraft,
                    onValueChange = { rateDraft = it },
                    onValueChangeFinished = { onSpeechRateChange(rateDraft) },
                    valueRange = SpeechPreferences.MIN_RATE..SpeechPreferences.MAX_RATE,
                    steps = 8,
                )
                Text("Local model idle unload", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    timeoutOptions.forEach { (label, ms) ->
                        FilterChip(
                            selected = idleTimeoutMs == ms,
                            onClick = { onIdleTimeoutChange(ms) },
                            label = { Text(label) },
                        )
                    }
                }
                TextButton(onClick = onVoiceSettings, enabled = voiceSettingsEnabled) { Text("Voice and language") }
        }
        PrototypeCard {
            Text("TOOL POLICIES", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Calls, messages, WhatsApp, and destructive clears always require review or can be disabled.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            toolPolicies.forEach { setting ->
                HorizontalDivider()
                Text(setting.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                    fontSize = 10.sp,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelTabContent(
    viewModel: AssistantViewModel,
    state: AssistantState,
    permissionActive: Boolean,
    modelStatus: List<ModelStatus>,
) {
    val run by viewModel.modelRun.collectAsState()
    var prompt by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(viewModel.isModelLoaded) }
    var memory by remember { mutableLongStateOf(0L) }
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
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Gemma-4-E2B-it", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    val ink = if (loaded) colors.secondary else colors.onSurfaceVariant
                    Surface(shape = CircleShape, color = ink.copy(alpha = .12f)) {
                        Text(if (loaded) "Loaded" else "Unloaded", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = ink, fontSize = 10.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("App Memory (PSS)", fontSize = 11.sp, color = colors.onSurfaceVariant)
                    Text("$memory MiB", fontSize = 11.sp, fontFamily = PrototypeMono)
                }
                LinearProgressIndicator(
                    progress = { (memory / 2_400f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = PrototypeBlue, trackColor = colors.surfaceVariant,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("LiteRT-LM 0.18.0 Backend", fontSize = 12.sp, color = colors.onSurfaceVariant)
                    Surface(color = colors.primaryContainer, shape = RoundedCornerShape(8.dp)) {
                        Text("CPU", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 11.sp)
                    }
                }
                modelStatus.forEach { status ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(status.info.fileName, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (status.installed) "Installed" else "Missing",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (status.installed) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
                HorizontalDivider()
                Text(
                    text = "Side-load directory: ${viewModel.modelsDirPath}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::refreshModelStatus) {
                        Text("Refresh status")
                    }
                    OutlinedButton(
                        onClick = viewModel::unloadDebugModel,
                        enabled = !run.running && state == AssistantState.IDLE && !permissionActive,
                    ) {
                        Text("Release Model")
                    }
                }
        }

        if (!BuildConfig.DEBUG) run.message?.let { Text(it) }
        if (BuildConfig.DEBUG) {
            PrototypeCard {
                    Text(
                        text = "BENCHMARK TELEMETRY",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Prompt") },
                        maxLines = 5,
                        enabled = !run.running,
                    )
                    if (run.running) {
                        Button(onClick = viewModel::cancelDebugGeneration) {
                            Text("Cancel generation")
                        }
                    } else {
                        Button(
                            onClick = { viewModel.generateDebug(prompt.ifBlank { "Explain in one sentence why the sky looks blue." }) },
                            enabled = state == AssistantState.IDLE && !permissionActive,
                        ) {
                            Text("Stream Smoke Test")
                        }
                    }
                    run.loadMs?.let { Text("Model load: ${it} ms", style = MaterialTheme.typography.bodySmall) }
                    run.firstChunkMs?.let { Text("First output: ${it} ms after load", style = MaterialTheme.typography.bodySmall) }
                    run.chunksPerSecond?.let { Text("Approx. $it text chunks/sec", style = MaterialTheme.typography.bodySmall) }
                    run.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (run.output.isNotBlank()) {
                        HorizontalDivider()
                        Text(run.output, style = MaterialTheme.typography.bodyMedium)
                    }
            }

            PrototypeCard {
                    Text("GATE L — IMAGE INPUT", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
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
                    ) { Text(if (gateLRunning) "Probing…" else "Run Gate L (image input)") }
                    gateL?.let { verdict ->
                        Text(
                            verdict.headline,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (verdict.proceedWithVision) colors.secondary else colors.onSurfaceVariant,
                        )
                        Text(verdict.detail, style = MaterialTheme.typography.bodySmall)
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
