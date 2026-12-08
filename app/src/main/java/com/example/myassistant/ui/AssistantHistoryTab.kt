package com.example.myassistant.ui

import androidx.compose.foundation.BorderStroke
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
import com.example.myassistant.data.SavedChatSession
import com.example.myassistant.skills.ToolPermission
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class MemoryVaultSegment { CHATS, REMINDERS, MEMORY, POLICIES }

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
    onDeleteMemory: (Int) -> Unit = {},
    onClearMemory: () -> Unit = {},
    onDismissMemoryMessage: () -> Unit = {},
    onToolPolicyChange: (String, ToolPermission) -> Unit = { _, _ -> },
    onOpenSession: (String) -> Unit,
    onNewChat: () -> Unit,
    onDeleteSession: (String) -> Unit,
    onClearChats: () -> Unit,
    onDeleteReminder: (Long) -> Unit = {},
    onClearReminders: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    var segment by rememberSaveable { mutableStateOf(MemoryVaultSegment.MEMORY) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var memoryDraft by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmClearReminders by remember { mutableStateOf(false) }
    var confirmClearMemory by remember { mutableStateOf(false) }
    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateFormat = remember { DateTimeFormatter.ofPattern("MMM d, HH:mm") }
    val reminderFormat = remember { DateTimeFormatter.ofPattern("MMM d, h:mm a") }

    LaunchedEffect(Unit) { onRefreshMemory() }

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
                Text("Personal Memory & Vault", style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
                if (segment == MemoryVaultSegment.CHATS) {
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

        // AES-256-GCM Encrypted Vault Status Banner
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.secondaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, colors.secondary.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(colors.secondary, CircleShape),
                        )
                        Column {
                            Text(
                                text = "AES-256-GCM Vault",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "Encrypted via Android KeyStore · Private on-device",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = colors.secondaryContainer,
                    ) {
                        Text(
                            text = "LOCAL ONLY",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = PrototypeMono,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSecondaryContainer,
                        )
                    }
                }
            }
        }

        // 4-way Segment Pill Switcher
        item {
            Surface(
                shape = CircleShape,
                color = colors.surfaceContainerHigh,
                border = BorderStroke(1.dp, colors.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    listOf(
                        MemoryVaultSegment.MEMORY to "Memory (${memoryEntries.size})",
                        MemoryVaultSegment.REMINDERS to "Tasks (${reminders.size})",
                        MemoryVaultSegment.CHATS to "Chats (${chatSessions.size})",
                        MemoryVaultSegment.POLICIES to "Safety",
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
                                    style = MaterialTheme.typography.labelSmall,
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

        when (segment) {
            MemoryVaultSegment.MEMORY -> {
                item {
                    PrototypeCard {
                        Text(
                            text = "WHAT MYASSISTANT KNOWS",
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
                            title = "No saved personal facts yet",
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
                                        .semantics { contentDescription = "Delete memory" }
                                        .clickable(role = Role.Button) { onDeleteMemory(entry.index) },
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
                            placeholder = { Text("Search past conversations…") },
                            leadingIcon = { AssistantGlyph(AssistantIcon.SEARCH, Modifier.size(16.dp), colors.onSurfaceVariant) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                        )
                    }
                }
                if (filteredSessions.isEmpty()) {
                    item {
                        VaultEmptyCard(
                            icon = AssistantIcon.HOME,
                            title = if (searchQuery.isBlank()) "No saved chats yet" else "No matching conversations",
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
                            onClick = { onOpenSession(session.id) },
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
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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
