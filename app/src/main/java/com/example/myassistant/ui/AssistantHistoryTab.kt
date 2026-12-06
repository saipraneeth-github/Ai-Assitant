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
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.data.SavedChatSession
import com.example.myassistant.skills.ToolPermission
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay


private enum class HistorySegment { CHATS, REMINDERS, ACTIONS }

@Composable
internal fun HistoryTabContent(
    chatSessions: List<SavedChatSession>,
    activeSessionId: String?,
    reminders: List<ReminderEntity> = emptyList(),
    actionEntries: List<HistoryEntry>,
    onOpenSession: (String) -> Unit,
    onNewChat: () -> Unit,
    onDeleteSession: (String) -> Unit,
    onClearChats: () -> Unit,
    onDeleteReminder: (Long) -> Unit = {},
    onClearReminders: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    var segment by rememberSaveable { mutableStateOf(HistorySegment.CHATS) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmClearReminders by remember { mutableStateOf(false) }
    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateFormat = remember { DateTimeFormatter.ofPattern("MMM d, HH:mm") }
    val reminderFormat = remember { DateTimeFormatter.ofPattern("MMM d, h:mm a") }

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
                if (segment == HistorySegment.CHATS) {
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
                    listOf(
                        HistorySegment.CHATS to "Chats (${chatSessions.size})",
                        HistorySegment.REMINDERS to "Reminders (${reminders.size})",
                        HistorySegment.ACTIONS to "Actions (${actionEntries.size})",
                    ).forEach { (tab, label) ->
                        val active = segment == tab
                        Surface(
                            onClick = { segment = tab },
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
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (segment == HistorySegment.CHATS) {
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
            } else if (segment == HistorySegment.REMINDERS) {
            if (reminders.isEmpty()) {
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
                            Text("No saved reminders", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                            Text(
                                "Ask the assistant to remind you, or delete old reminders here at any time.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                val nowMs = System.currentTimeMillis()
                items(reminders, key = { it.id }) { reminder ->
                    val statusLabel = when {
                        reminder.fired -> "Fired"
                        reminder.triggerAt <= nowMs -> "Overdue"
                        else -> "Scheduled"
                    }
                    val statusBg = if (reminder.fired) colors.surfaceVariant else colors.secondaryContainer
                    val statusFg = if (reminder.fired) colors.onSurfaceVariant else colors.onSecondaryContainer
                    val stamp = Instant.ofEpochMilli(reminder.triggerAt)
                        .atZone(ZoneId.systemDefault())
                        .format(reminderFormat)
                    PrototypeCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = reminder.text,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .semantics { contentDescription = "Delete reminder" }
                                    .clickable(role = Role.Button) { onDeleteReminder(reminder.id) },
                                contentAlignment = Alignment.Center,
                            ) {
                                AssistantGlyph(AssistantIcon.DELETE, Modifier.size(15.dp), colors.onSurfaceVariant)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(color = statusBg, shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    text = statusLabel,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = statusFg,
                                )
                            }
                            Text(
                                text = stamp,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = PrototypeMono,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { confirmClearReminders = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                    ) {
                        Text("Delete all reminders", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
        } else if (segment == HistorySegment.REMINDERS) {
            if (reminders.isEmpty()) {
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
                            Text("No saved reminders", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                            Text(
                                "Ask the assistant to remind you, or delete old reminders here at any time.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                val nowMs = System.currentTimeMillis()
                items(reminders, key = { it.id }) { reminder ->
                    val statusLabel = when {
                        reminder.fired -> "Fired"
                        reminder.triggerAt <= nowMs -> "Overdue"
                        else -> "Scheduled"
                    }
                    val statusBg = if (reminder.fired) colors.surfaceVariant else colors.secondaryContainer
                    val statusFg = if (reminder.fired) colors.onSurfaceVariant else colors.onSecondaryContainer
                    val stamp = Instant.ofEpochMilli(reminder.triggerAt)
                        .atZone(ZoneId.systemDefault())
                        .format(reminderFormat)
                    PrototypeCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = reminder.text,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .semantics { contentDescription = "Delete reminder" }
                                    .clickable(role = Role.Button) { onDeleteReminder(reminder.id) },
                                contentAlignment = Alignment.Center,
                            ) {
                                AssistantGlyph(AssistantIcon.DELETE, Modifier.size(15.dp), colors.onSurfaceVariant)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(color = statusBg, shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    text = statusLabel,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = statusFg,
                                )
                            }
                            Text(
                                text = stamp,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = PrototypeMono,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { confirmClearReminders = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                    ) {
                        Text("Delete all reminders", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
    if (confirmClearReminders) {
        AlertDialog(
            onDismissRequest = { confirmClearReminders = false },
            title = { Text("Delete all reminders?") },
            text = { Text("This deletes all saved reminders and cancels their scheduled alarms.") },
            confirmButton = {
                TextButton(
                    onClick = { onClearReminders(); confirmClearReminders = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) { Text("Delete all") }
            },
            dismissButton = { TextButton(onClick = { confirmClearReminders = false }) { Text("Cancel") } },
        )
    }
}

