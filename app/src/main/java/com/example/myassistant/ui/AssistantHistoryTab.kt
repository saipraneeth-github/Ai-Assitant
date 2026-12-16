package com.example.myassistant.ui

import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.data.ChatEdit
import com.example.myassistant.data.SavedChatSession
import com.example.myassistant.skills.ToolPermission
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private enum class MemoryVaultSegment { CHATS, REMINDERS, POLICIES, MEMORY }

@Composable
internal fun HistoryTabContent(
    chatSessions: List<SavedChatSession>,
    activeSessionId: String?,
    reminders: List<ReminderEntity> = emptyList(),
    actionEntries: List<HistoryEntry>,
    memoryEntries: List<MemoryEntry> = emptyList(),
    memoryMessage: String? = null,
    toolPolicies: List<ToolPolicySetting> = emptyList(),
    onRefreshMemory: () -> Unit = {},
    onAddMemory: (String) -> Unit = {},
    onEditMemory: (MemoryEntry, String) -> Unit = { _, _ -> },
    onDeleteMemory: (MemoryEntry) -> Unit = {},
    onClearMemory: () -> Unit = {},
    onDismissMemoryMessage: () -> Unit = {},
    onToolPolicyChange: (String, ToolPermission) -> Unit = { _, _ -> },
    onOpenSession: (String) -> Unit,
    onNewChat: () -> Unit,
    onDeleteSession: (String) -> Unit,
    onClearChats: () -> Unit,
    onDeleteReminders: (List<ReminderEntity>) -> Unit = {},
    onEditSession: (String, ChatEdit) -> Unit = { _, _ -> },
) {
    val colors = MaterialTheme.colorScheme
    var segment by rememberSaveable { mutableStateOf(MemoryVaultSegment.CHATS) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var memoryDraft by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var deletion by remember { mutableStateOf<List<ReminderEntity>>(emptyList()) }
    var editingMemory by remember { mutableStateOf<MemoryEntry?>(null) }
    var confirmClearMemory by remember { mutableStateOf(false) }
    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateFormat = remember { DateTimeFormatter.ofPattern("MMM d, HH:mm") }
    val reminderFormat = remember { DateTimeFormatter.ofPattern("MMM d, h:mm a") }

    LaunchedEffect(Unit) { onRefreshMemory() }

    var archived by rememberSaveable { mutableStateOf(false) }
    val request = ChatSearchRequest(chatSessions, searchQuery.trim(), archived)
    // A different query, archive filter, or committed snapshot gets a fresh result slot immediately.
    // Late work cannot replace a newer result, even for A -> B -> A edits.
    val results = remember(request) { mutableStateOf<List<SavedChatSession>?>(null) }
    LaunchedEffect(request, segment) {
        if (segment == MemoryVaultSegment.CHATS) results.value = request.search()
    }
    val filteredSessions = results.value

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(segment, archived) { listState.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        AssistantSectionTabs(
            options = MemoryVaultSegment.entries,
            current = segment,
            label = {
                when (it) {
                    MemoryVaultSegment.MEMORY -> "Saved facts"
                    MemoryVaultSegment.REMINDERS -> "Reminders"
                    MemoryVaultSegment.CHATS -> "Chats"
                    MemoryVaultSegment.POLICIES -> "Activity"
                }
            },
            onSelect = { segment = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (segment == MemoryVaultSegment.CHATS) {
                item {
                    AssistantPageHeading("Conversations") {
                        TextButton(onClick = onNewChat) { Text("New chat") }
                    }
                }
            }
            when (segment) {
                MemoryVaultSegment.MEMORY -> {
                    item {
                        PrototypeCard {
                            Text(
                                text = "Add a memory",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedTextField(
                                    value = memoryDraft,
                                    onValueChange = { memoryDraft = it.take(240) },
                                    modifier = Modifier.weight(1f),
                                    placeholder = { Text("Teach a fact or preference…", fontSize = 13.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                Button(
                                    onClick = {
                                        val clean = memoryDraft.trim()
                                        if (clean.isNotEmpty()) {
                                            onAddMemory(clean)
                                            memoryDraft = ""
                                        }
                                    },
                                    enabled = memoryDraft.isNotBlank(),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.heightIn(min = 50.dp),
                                ) {
                                    Text("Save", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (!memoryMessage.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = memoryMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.error,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = onDismissMemoryMessage) { Text("Dismiss") }
                                }
                            }
                        }
                    }
                    if (memoryEntries.isEmpty()) {
                        item {
                            VaultEmptyCard(
                                icon = AssistantIcon.HISTORY,
                                title = "No saved facts",
                                body = "Add facts above or say \"Remember that my bike is parked on level 2\" — they stay encrypted on your phone.",
                            )
                        }
                    } else {
                        items(memoryEntries, key = { "${it.index}_${it.text.hashCode()}" }) { entry ->
                            PrototypeCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = entry.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .semantics { contentDescription = "Edit memory" }
                                            .clickable(role = Role.Button) { editingMemory = entry },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AssistantGlyph(AssistantIcon.EDIT, Modifier.size(15.dp), colors.onSurfaceVariant)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .semantics { contentDescription = "Delete memory" }
                                            .clickable(role = Role.Button) { onDeleteMemory(entry) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AssistantGlyph(AssistantIcon.DELETE, Modifier.size(15.dp), colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        item {
                            OutlinedButton(
                                onClick = { confirmClearMemory = true },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                            ) {
                                Text("Clear all saved memory", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                MemoryVaultSegment.CHATS -> {
                    if (chatSessions.isNotEmpty()) {
                        item {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it.take(100) },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text(if (archived) "Search archived chats" else "Search past conversations…") },
                                leadingIcon = { AssistantGlyph(AssistantIcon.SEARCH, Modifier.size(16.dp), colors.onSurfaceVariant) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                            )
                        }
                    }
                    if (chatSessions.any { it.archived } || archived) {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(!archived, { archived = false }, label = { Text("Chats") })
                                FilterChip(archived, { archived = true }, label = { Text("Archived") })
                            }
                        }
                    }
                    if (filteredSessions == null) {
                        item { Text(if (searchQuery.isBlank()) "Loading chats…" else "Searching…") }
                    } else if (filteredSessions.isEmpty()) {
                        item {
                            VaultEmptyCard(
                                icon = AssistantIcon.HOME,
                                title = when {
                                    searchQuery.isNotBlank() -> "No matching conversations"
                                    archived -> "No archived chats"
                                    else -> "No saved chats yet"
                                },
                                body = "Conversations stay encrypted privately on your phone so you can pick up right where you left off.",
                            )
                        }
                    } else {
                        items(filteredSessions, key = { it.id }) { session ->
                            val isCurrent = session.id == activeSessionId
                            val preview = session.messages.lastOrNull()?.text.orEmpty()
                            val stamp = Instant.ofEpochMilli(session.updatedAtMs)
                                .atZone(ZoneId.systemDefault())
                                .format(dateFormat)
                            Surface(
                                onClick = {
                                    if (!session.archived) onOpenSession(session.id)
                                    else onEditSession(session.id, ChatEdit.Archive(false))
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                color = colors.surfaceContainerHigh,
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
                                            text = if (session.pinned) "Pinned · ${session.title}" else session.title,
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
                                        ChatOptions(session, onEditSession, onDeleteSession)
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
                                            text = if (session.archived) "Tap to restore" else "${session.messages.size} messages",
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
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                            ) {
                                Text("Clear all chat history", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                MemoryVaultSegment.REMINDERS -> {
                    item {
                        ReminderReadinessCard()
                    }
                    if (reminders.isEmpty()) {
                        item {
                            VaultEmptyCard(
                                icon = AssistantIcon.HISTORY,
                                title = "No active reminders",
                                body = "Ask the assistant to remind you, or clear old reminders here at any time.",
                            )
                        }
                    } else {
                        val nowMs = System.currentTimeMillis()
                        items(reminders, key = { it.id }) { reminder ->
                            val statusLabel = when {
                                reminder.fired -> "Triggered"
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
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .semantics { contentDescription = "Delete reminder" }
                                            .clickable(role = Role.Button) { deletion = listOf(reminder) },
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
                                            fontSize = 12.sp,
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
                                reminder.triggeredAt?.let { time ->
                                    val actual = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(reminderFormat)
                                    Text("Triggered at $actual", style = MaterialTheme.typography.bodyMedium)
                                }
                                if (reminder.notificationRequested == false) {
                                    Text("Couldn’t post a notification", color = colors.error)
                                }
                            }
                        }
                        item {
                            OutlinedButton(
                                onClick = { deletion = reminders.toList() },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                            ) {
                                Text("Delete all reminders", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                MemoryVaultSegment.POLICIES -> {
                    if (toolPolicies.isNotEmpty()) {
                        item {
                            PrototypeCard {
                                Text(
                                    text = "TOOL SAFETY POLICIES",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                                Text(
                                    text = "Calls, SMS, WhatsApp, and destructive clears always require confirmation or can be turned off.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                                toolPolicies.forEach { setting ->
                                    HorizontalDivider(color = colors.outlineVariant)
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = setting.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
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
                    item {
                        Text(
                            text = "RECENT DEVICE ACTIONS (PII-FREE)",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (actionEntries.isEmpty()) {
                        item {
                            VaultEmptyCard(
                                icon = AssistantIcon.HISTORY,
                                title = "No recorded actions yet",
                                body = "Timers, reminders, notes, IR blasts, and tool runs appear here without recording personal text.",
                            )
                        }
                    } else {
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
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all chat history?") },
            text = { Text("This deletes all conversations on this phone, including pinned and archived chats. Saved memories and notes are not affected.") },
            confirmButton = {
                TextButton(
                    onClick = { onClearChats(); confirmClear = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) { Text("Clear all") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
    if (deletion.isNotEmpty()) {
        val single = deletion.singleOrNull()
        val count = deletion.size
        AlertDialog(
            onDismissRequest = { deletion = emptyList() },
            title = { Text(if (single != null) "Delete this reminder?" else "Delete $count reminders?") },
            text = { Text(single?.text ?: "This cancels the selected reminders. New or changed reminders will stay.") },
            confirmButton = {
                TextButton(
                    onClick = { onDeleteReminders(deletion); deletion = emptyList() },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletion = emptyList() }) { Text("Cancel") } },
        )
    }
    editingMemory?.let { target ->
        var draft by remember(target.index, target.text) { mutableStateOf(target.text) }
        AlertDialog(
            onDismissRequest = { editingMemory = null },
            title = { Text("Edit memory") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(240) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val clean = draft.trim()
                        if (clean.isNotEmpty()) {
                            onEditMemory(target, clean)
                            editingMemory = null
                        }
                    },
                    enabled = draft.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingMemory = null }) { Text("Cancel") } },
        )
    }
    if (confirmClearMemory) {
        AlertDialog(
            onDismissRequest = { confirmClearMemory = false },
            title = { Text("Clear all saved memory?") },
            text = { Text("This erases every personal fact stored in your encrypted memory vault.") },
            confirmButton = {
                TextButton(
                    onClick = { onClearMemory(); confirmClearMemory = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) { Text("Clear all") }
            },
            dismissButton = { TextButton(onClick = { confirmClearMemory = false }) { Text("Cancel") } },
        )
    }
}

/** The store publishes immutable snapshots. Compare by identity, not 200,000 message bodies. */
internal class ChatSearchRequest(
    private val sessions: List<SavedChatSession>,
    private val query: String,
    private val archived: Boolean,
) {
    override fun equals(other: Any?): Boolean = other is ChatSearchRequest &&
        sessions === other.sessions && query == other.query && archived == other.archived

    override fun hashCode(): Int = 31 * (31 * System.identityHashCode(sessions) + query.hashCode()) + archived.hashCode()

    suspend fun search(): List<SavedChatSession> {
        if (query.isNotBlank()) delay(180)
        return withContext(Dispatchers.Default) {
            visibleChats(sessions, query, archived) { ensureActive() }
        }
    }
}

internal fun visibleChats(
    sessions: List<SavedChatSession>,
    query: String,
    archived: Boolean,
    checkActive: () -> Unit = {},
): List<SavedChatSession> {
    val search = query.trim()
    // Only reorder for display. Pinning must not change the most recent chat on cold start.
    return sessions.filter { chat ->
        checkActive()
        chat.archived == archived && (search.isEmpty() || chat.title.contains(search, ignoreCase = true) ||
            chat.messages.any { message ->
                checkActive()
                message.text.contains(search, ignoreCase = true)
            })
    }.sortedByDescending { it.pinned }
}

@Composable
private fun ChatOptions(
    session: SavedChatSession,
    edit: (String, ChatEdit) -> Unit,
    delete: (String) -> Unit,
) {
    var expanded by remember(session.id) { mutableStateOf(false) }
    var name by remember(session.id) { mutableStateOf<String?>(null) }
    var deleting by remember(session.id) { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { expanded = true },
            modifier = Modifier.semantics { contentDescription = "Conversation options" },
        ) { Text("More") }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem(text = { Text("Rename") }, onClick = {
                expanded = false
                name = session.title
            })
            DropdownMenuItem(text = { Text(if (session.pinned) "Unpin" else "Pin") }, onClick = {
                expanded = false
                edit(session.id, ChatEdit.Pin(!session.pinned))
            })
            DropdownMenuItem(text = { Text(if (session.archived) "Restore" else "Archive") }, onClick = {
                expanded = false
                edit(session.id, ChatEdit.Archive(!session.archived))
            })
            DropdownMenuItem(text = { Text("Delete", color = MaterialTheme.colorScheme.error) }, onClick = {
                expanded = false
                deleting = true
            })
        }
    }
    name?.let { draft ->
        AlertDialog(
            onDismissRequest = { name = null },
            title = { Text("Rename chat") },
            text = {
                OutlinedTextField(
                    value = draft, onValueChange = { if (it.length <= 80) name = it },
                    label = { Text("Chat name") }, singleLine = true,
                )
            },
            confirmButton = {
                TextButton(enabled = draft.isNotBlank(), onClick = {
                    name = null
                    edit(session.id, ChatEdit.Rename(draft))
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { name = null }) { Text("Cancel") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete this chat?") },
            text = { Text(session.title) },
            confirmButton = {
                TextButton(onClick = { deleting = false; delete(session.id) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun VaultEmptyCard(
    icon: AssistantIcon,
    title: String,
    body: String,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerHigh.copy(alpha = 0.7f),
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
                AssistantGlyph(icon, Modifier.size(20.dp), colors.onPrimaryContainer)
            }
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ReminderReadinessCard() {
    val context = LocalContext.current
    val notificationsOn = remember { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    val exactAlarmsOn = remember {
        context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() ?: true
    }
    if (notificationsOn && exactAlarmsOn) return
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.errorContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.4f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Reminder delivery needs attention",
                style = MaterialTheme.typography.titleSmall,
                color = colors.onErrorContainer,
            )
            val missing = buildList {
                if (!notificationsOn) add("Notifications are off")
                if (!exactAlarmsOn) add("Exact alarms are restricted (reminders may fire late)")
            }.joinToString(" · ")
            Text(
                text = missing,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onErrorContainer,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!notificationsOn) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    },
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("Notifications", fontSize = 12.sp) }
                }
                if (!exactAlarmsOn) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    },
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("Exact alarms", fontSize = 12.sp) }
                }
            }
        }
    }
}
