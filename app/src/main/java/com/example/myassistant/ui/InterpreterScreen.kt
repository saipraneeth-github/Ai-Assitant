package com.example.myassistant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.myassistant.llm.InterpreterLanguage
import com.example.myassistant.llm.TranslationSegments
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * 50/50 split-screen face-to-face AI interpreter:
 * - Top half: Speaker A (with optional 180-degree flip for across-the-table conversations).
 * - Center divider bar: Back, Swap, Auto-Turn toggle, live phase status, Flip, Log/Save, Clear/Stop.
 * - Bottom half: Speaker B (with quick-reply phrase chips and Replay).
 * Gemma translates locally. App packs or Android supply offline recognition and voices.
 */
@Composable
fun InterpreterScreen(viewModel: InterpreterViewModel = viewModel(), onBack: () -> Unit) {
    val session = viewModel.session
    val pair by session.pairFlow.collectAsState()
    val phase by session.phase.collectAsState()
    val translationProgress by session.translationProgress.collectAsState()
    val turns by session.turns.collectAsState()
    val partial by session.partial.collectAsState()
    val draft by session.draft.collectAsState()
    val voiceLevel by session.voiceLevel.collectAsState()
    val message by session.message.collectAsState()
    val activeSpeaker by session.activeSpeaker.collectAsState()
    val autoTurn by session.autoTurn.collectAsState()

    var flipTopHalf by rememberSaveable { mutableStateOf(false) }
    var typingFor by remember { mutableStateOf<InterpreterLanguage?>(null) }
    var showTranscript by remember { mutableStateOf(false) }
    var saveFeedback by remember { mutableStateOf<String?>(null) }

    val idle = phase == InterpreterSession.Phase.IDLE
    val colors = MaterialTheme.colorScheme

    BackHandler { onBack() }
    LaunchedEffect(Unit) { viewModel.preloadIfInstalled() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(session, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> session.background()
                Lifecycle.Event.ON_RESUME -> session.foreground()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(session) {
        // Both Back routes and replacement of this screen terminate the private session.
        onDispose { session.dispose() }
    }

    val displayedTurn by session.displayedTurn.collectAsState()
    val lastTurn = displayedTurn?.takeIf {
        partial.isBlank() && ((it.speaker == pair.a && it.target == pair.b) ||
            (it.speaker == pair.b && it.target == pair.a))
    }
    val lastTurnForTop = lastTurn?.takeIf { it.target == pair.a }
    val lastTurnForBottom = lastTurn?.takeIf { it.target == pair.b }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        AssistantHeader("Translate", onBack)
        // --- TOP HALF (50%): Speaker A ---
        InterpreterHalfPanel(
            language = pair.a,
            otherLanguage = pair.b,
            roleLabel = "A",
            isActive = activeSpeaker == pair.a,
            phase = phase,
            idle = idle,
            partial = if (activeSpeaker == pair.a) partial else "",
            voiceLevel = if (activeSpeaker == pair.a) voiceLevel else 0f,
            primaryText = when {
                activeSpeaker == pair.a && partial.isNotBlank() -> partial
                idle && draft?.speaker == pair.a -> draft?.text.orEmpty()
                lastTurn == null -> ""
                lastTurn.target == pair.a -> lastTurn.translated
                lastTurn.speaker == pair.a -> lastTurn.source
                else -> lastTurnForTop?.translated.orEmpty()
            },
            secondaryText = when {
                lastTurn == null -> ""
                lastTurn.target == pair.a -> "From ${lastTurn.speaker.label}: ${lastTurn.source}"
                lastTurn.speaker == pair.a -> "Translated to ${lastTurn.target.label}"
                else -> ""
            },
            accentColor = colors.primary,
            containerColor = colors.primaryContainer.copy(alpha = 0.28f),
            flipped = flipTopHalf,
            quickPhrases = emptyList(),
            canReplay = idle && lastTurnForTop != null,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            onSelectLanguage = session::setTopLanguage,
            onMicClick = {
                if (activeSpeaker == pair.a && !idle) session.stop()
                else session.startTurn(pair.a)
            },
            onTypeClick = { typingFor = pair.a },
            onReplayClick = { lastTurnForTop?.let(session::replay) },
            onQuickPhraseClick = {},
        )

        // --- CENTER DIVIDER BAR ---
        Surface(
            color = colors.surfaceContainer,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                HorizontalDivider(color = colors.outlineVariant)
                if (!viewModel.modelInstalled) {
                    Text(
                        text = "Install Gemma from Engine to translate offline.",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, start = 12.dp, end = 12.dp),
                    )
                }
                val bannerText = message ?: saveFeedback
                bannerText?.let { msg ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (message != null) colors.errorContainer else colors.secondaryContainer)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.End,
                    ) {
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (message != null) colors.onErrorContainer else colors.onSecondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row {
                            if (idle) draft?.let { failed ->
                                TextButton(onClick = { typingFor = failed.speaker }) { Text("Edit") }
                                TextButton(onClick = { session.typeInstead(failed.speaker, failed.text) }) { Text("Retry") }
                            }
                            TextButton(onClick = {
                                session.dismissMessage()
                                saveFeedback = null
                            }) { Text("OK") }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Surface(
                            onClick = { session.swapLanguages() },
                            enabled = idle,
                            shape = CircleShape,
                            color = colors.surfaceVariant,
                            border = BorderStroke(1.dp, colors.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                AssistantGlyph(AssistantIcon.TRANSLATE, Modifier.size(13.dp), colors.primary)
                                Text("Swap", style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
                            }
                        }
                        Surface(
                            onClick = session::toggleAutoTurn,
                            shape = CircleShape,
                            color = if (autoTurn) colors.secondaryContainer else colors.surfaceVariant,
                            border = BorderStroke(1.dp, if (autoTurn) colors.secondary else colors.outlineVariant),
                        ) {
                            Text(
                                text = if (autoTurn) "Auto ON" else "Auto",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (autoTurn) colors.onSecondaryContainer else colors.onSurface,
                            )
                        }
                    }

                    // Live phase indicator pill
                    Surface(
                        shape = CircleShape,
                        color = if (idle) colors.surfaceVariant else colors.primaryContainer,
                    ) {
                        Text(
                            text = when (phase) {
                                InterpreterSession.Phase.IDLE -> viewModel.modelWarmLabel?.let { "Ready · $it" } ?: "Ready"
                                InterpreterSession.Phase.LISTENING -> "Listening…"
                                InterpreterSession.Phase.TRANSLATING -> if (translationProgress.isEmpty()) "Translating…"
                                    else "Translating $translationProgress"
                                InterpreterSession.Phase.SPEAKING -> "Speaking…"
                            },
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (idle) colors.onSurfaceVariant else colors.onPrimaryContainer,
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Surface(
                            onClick = { flipTopHalf = !flipTopHalf },
                            shape = CircleShape,
                            color = if (flipTopHalf) colors.primaryContainer else colors.surfaceVariant,
                            border = BorderStroke(1.dp, colors.outlineVariant),
                        ) {
                            Text(
                                text = "Flip",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (flipTopHalf) colors.onPrimaryContainer else colors.onSurface,
                            )
                        }
                        if (!idle) {
                            Surface(
                                onClick = { session.stop() },
                                shape = CircleShape,
                                color = colors.error,
                            ) {
                                Text(
                                    text = "Stop",
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onError,
                                )
                            }
                        } else if (turns.isNotEmpty()) {
                            Surface(
                                onClick = { showTranscript = true },
                                shape = CircleShape,
                                color = colors.surfaceVariant,
                                border = BorderStroke(1.dp, colors.outlineVariant),
                            ) {
                                Text(
                                    text = "Log (${turns.size})",
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = colors.outlineVariant)
            }
        }

        // --- BOTTOM HALF (50%): You / Speaker B ---
        InterpreterHalfPanel(
            language = pair.b,
            otherLanguage = pair.a,
            roleLabel = "B",
            isActive = activeSpeaker == pair.b,
            phase = phase,
            idle = idle,
            partial = if (activeSpeaker == pair.b) partial else "",
            voiceLevel = if (activeSpeaker == pair.b) voiceLevel else 0f,
            primaryText = when {
                activeSpeaker == pair.b && partial.isNotBlank() -> partial
                idle && draft?.speaker == pair.b -> draft?.text.orEmpty()
                lastTurn == null -> ""
                lastTurn.target == pair.b -> lastTurn.translated
                lastTurn.speaker == pair.b -> lastTurn.source
                else -> lastTurnForBottom?.translated.orEmpty()
            },
            secondaryText = when {
                lastTurn == null -> ""
                lastTurn.target == pair.b -> "From ${lastTurn.speaker.label}: ${lastTurn.source}"
                lastTurn.speaker == pair.b -> "Translated to ${lastTurn.target.label}"
                else -> ""
            },
            accentColor = colors.secondary,
            containerColor = colors.surface,
            flipped = false,
            quickPhrases = if (pair.b == InterpreterLanguage.ENGLISH) {
                listOf("How much does this cost?", "Please speak a little slower.", "Thank you very much!")
            } else {
                emptyList()
            },
            canReplay = idle && lastTurnForBottom != null,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding(),
            onSelectLanguage = session::setBottomLanguage,
            onMicClick = {
                if (activeSpeaker == pair.b && !idle) session.stop()
                else session.startTurn(pair.b)
            },
            onTypeClick = { typingFor = pair.b },
            onReplayClick = { lastTurnForBottom?.let(session::replay) },
            onQuickPhraseClick = { phrase -> session.typeInstead(pair.b, phrase) },
        )
    }

    typingFor?.let { speaker ->
        TypeTranslateDialog(
            language = speaker,
            initialText = draft?.takeIf { it.speaker == speaker }?.text
                ?: lastTurn?.takeIf { it.speaker == speaker }?.source.orEmpty(),
            onDismiss = { typingFor = null },
            onSubmit = { text ->
                if (session.typeInstead(speaker, text)) typingFor = null
            },
        )
    }

    if (showTranscript) {
        InterpreterTranscriptDialog(
            turns = turns,
            onDismiss = { showTranscript = false },
            onClear = {
                session.clear()
                showTranscript = false
            },
            onReplayTurn = { turn ->
                showTranscript = false
                session.replay(turn)
            },
            onSaveToNotes = {
                viewModel.saveTranscriptToNotes { ok ->
                    showTranscript = false
                    saveFeedback = if (ok) "Transcript saved to Notes." else "Couldn't save transcript."
                }
            },
        )
    }
}

@Composable
private fun InterpreterHalfPanel(
    language: InterpreterLanguage,
    otherLanguage: InterpreterLanguage,
    roleLabel: String,
    isActive: Boolean,
    phase: InterpreterSession.Phase,
    idle: Boolean,
    partial: String,
    voiceLevel: Float,
    primaryText: String,
    secondaryText: String,
    accentColor: Color,
    containerColor: Color,
    flipped: Boolean,
    quickPhrases: List<String>,
    canReplay: Boolean,
    modifier: Modifier,
    onSelectLanguage: (InterpreterLanguage) -> Unit,
    onMicClick: () -> Unit,
    onTypeClick: () -> Unit,
    onReplayClick: () -> Unit,
    onQuickPhraseClick: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var langMenuOpen by remember { mutableStateOf(false) }
    val smoothLevel by animateFloatAsState(
        targetValue = if (isActive && phase == InterpreterSession.Phase.LISTENING) voiceLevel else 0f,
        animationSpec = tween(90),
        label = "interp-rms",
    )

    Column(
        modifier = modifier
            .background(containerColor)
            .graphicsLayer { rotationZ = if (flipped) 180f else 0f }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Header: language picker + role badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Surface(
                    onClick = { if (idle) langMenuOpen = true },
                    shape = CircleShape,
                    color = colors.surface,
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(7.dp).background(accentColor, CircleShape))
                        Text(
                            text = "${language.nativeLabel} · ${language.label}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        AssistantGlyph(AssistantIcon.CHEVRON_DOWN, Modifier.size(14.dp), colors.onSurfaceVariant)
                    }
                }
                DropdownMenu(expanded = langMenuOpen, onDismissRequest = { langMenuOpen = false }) {
                    InterpreterLanguage.entries.forEach { candidate ->
                        DropdownMenuItem(
                            text = { Text("${candidate.nativeLabel} (${candidate.label})") },
                            onClick = {
                                langMenuOpen = false
                                onSelectLanguage(candidate)
                            },
                        )
                    }
                }
            }
            Text(
                text = when {
                    isActive && phase == InterpreterSession.Phase.LISTENING -> "Listening: ${language.label}"
                    isActive && phase == InterpreterSession.Phase.SPEAKING -> "Playing: ${language.label}"
                    else -> "$roleLabel: ${language.label} \u2192 ${otherLanguage.label}"
                },
                modifier = Modifier.weight(1f).padding(start = 6.dp),
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }

        // Center: Large, readable live speech / translation area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (primaryText.isBlank()) {
                Text(
                    text = "Tap mic to speak ${language.label} → ${otherLanguage.label}",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = primaryText,
                        fontSize = 22.sp,
                        lineHeight = 30.sp,
                        fontWeight = if (isActive && partial.isNotBlank()) FontWeight.Normal else FontWeight.SemiBold,
                        fontStyle = if (isActive && partial.isNotBlank()) FontStyle.Italic else FontStyle.Normal,
                        color = colors.onSurface,
                    )
                    if (secondaryText.isNotBlank()) {
                        Text(
                            text = secondaryText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Optional quick-reply phrase strip (bottom half)
        if (idle && quickPhrases.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                quickPhrases.forEach { phrase ->
                    Surface(
                        onClick = { onQuickPhraseClick(phrase) },
                        shape = CircleShape,
                        color = colors.surfaceVariant,
                        border = BorderStroke(1.dp, colors.outlineVariant),
                    ) {
                        Text(
                            text = phrase,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface,
                        )
                    }
                }
            }
        }

        // Footer: Type button + Prominent Mic button + Replay button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onTypeClick,
                enabled = idle,
                shape = CircleShape,
                color = colors.surface,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AssistantGlyph(AssistantIcon.KEYBOARD, Modifier.size(16.dp), colors.onSurfaceVariant)
                    Text("Type", style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
                }
            }

            Box(contentAlignment = Alignment.Center) {
                if (isActive && !idle) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .scale(1.1f + smoothLevel * 0.35f)
                            .background(accentColor.copy(alpha = 0.25f), CircleShape),
                    )
                }
                Surface(
                    onClick = onMicClick,
                    enabled = idle || isActive,
                    shape = CircleShape,
                    color = if (isActive && !idle) colors.error else accentColor,
                    contentColor = Color.White,
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .size(56.dp)
                        .semantics {
                            contentDescription = if (isActive && !idle) "Stop"
                            else "Speak ${language.label}, translate to ${otherLanguage.label}"
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AssistantGlyph(
                            icon = if (isActive && !idle) AssistantIcon.STOP else AssistantIcon.MIC,
                            modifier = Modifier.size(22.dp),
                            color = Color.White,
                        )
                    }
                }
            }

            if (canReplay) {
                Surface(
                    onClick = onReplayClick,
                    shape = CircleShape,
                    color = colors.surface,
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        AssistantGlyph(AssistantIcon.WAVE, Modifier.size(15.dp), accentColor)
                        Text("Replay", style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
                    }
                }
            } else {
                Spacer(Modifier.size(64.dp))
            }
        }
    }
}

@Composable
private fun InterpreterTranscriptDialog(
    turns: List<InterpreterSession.Turn>,
    onDismiss: () -> Unit,
    onClear: () -> Unit,
    onReplayTurn: (InterpreterSession.Turn) -> Unit,
    onSaveToNotes: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Conversation Log (${turns.size})") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                turns.forEach { turn ->
                    Surface(
                        onClick = { onReplayTurn(turn) },
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceVariant,
                        border = BorderStroke(1.dp, colors.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "${turn.speaker.label}: ${turn.source}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                                Text(
                                    text = "${turn.target.label}: ${turn.translated}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                )
                            }
                            Surface(
                                onClick = { onReplayTurn(turn) },
                                shape = CircleShape,
                                color = colors.primaryContainer,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    AssistantGlyph(AssistantIcon.WAVE, Modifier.size(13.dp), colors.onPrimaryContainer)
                                    Text(
                                        text = "Replay",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSaveToNotes) { Text("Save to Notes") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onClear) { Text("Clear", color = colors.error) }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

@Composable
private fun TypeTranslateDialog(
    language: InterpreterLanguage,
    initialText: String,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var text by remember(language, initialText) { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Type in ${language.label}") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                isError = text.length > TranslationSegments.EDIT_LIMIT,
                supportingText = { Text("${text.length} / ${TranslationSegments.EDIT_LIMIT}") },
                label = { Text("${language.nativeLabel} (${language.label}) message") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = RoundedCornerShape(12.dp),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(text) }, enabled = text.isNotBlank() &&
                text.length <= TranslationSegments.EDIT_LIMIT) { Text("Translate") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
