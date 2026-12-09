package com.example.myassistant.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Local saved-memory manager (T-083): view, add, edit, individually delete, and a confirmed
 * "Clear all". Everything stays in app-private `files/memory.md`; nothing is synced or logged.
 * Entries are shown newest-first but edits/deletes use the stable file-order [MemoryEntry.index].
 */
@Composable
internal fun MemoryScreen(viewModel: AssistantViewModel, onClose: () -> Unit) {
    val entries by viewModel.memoryEntries.collectAsState()
    val message by viewModel.memoryMessage.collectAsState()
    val secondBrainDocs by viewModel.secondBrainDocs.collectAsState()
    val secondBrainStats by viewModel.secondBrainStats.collectAsState()
    val context = LocalContext.current
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importDocumentToSecondBrain(uri, context.contentResolver.getType(uri))
        }
    }
    var newEntry by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<MemoryEntry?>(null) }
    var deleting by remember { mutableStateOf<MemoryEntry?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    LaunchedEffect(Unit) {
        viewModel.refreshMemory()
        viewModel.refreshSecondBrain()
    }
    BackHandler { onClose() }

    Scaffold(
        containerColor = colors.background,
        topBar = { AssistantHeader("Saved memory", onClose) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            message?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.errorContainer,
                    border = BorderStroke(1.dp, colors.error.copy(alpha = 0.35f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = colors.onErrorContainer, modifier = Modifier.weight(1f))
                        TextButton(onClick = viewModel::dismissMemoryMessage) {
                            Text("Dismiss", color = colors.onErrorContainer)
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceContainerHigh,
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.25f)),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "SECOND BRAIN INDEX",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary,
                        )
                        val modeBadge = if (secondBrainStats?.neuralEnabled == true) "Neural + BM25" else "Hybrid BM25"
                        Text(
                            modeBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    val statsSummary = secondBrainStats?.let { s ->
                        "${s.totalChunks} indexed chunks · ${s.notes} notes · ${s.memories} memories · " +
                            "${s.reminders} reminders · ${s.lists} list items · ${s.places} places · ${s.documents} docs"
                    } ?: "Indexing local notes, memories, lists, places, and documents…"
                    Text(
                        text = statsSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { docPicker.launch(arrayOf("application/pdf", "text/plain", "text/markdown", "text/csv")) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Import PDF / Text into Second Brain")
                    }
                    if (secondBrainDocs.isNotEmpty()) {
                        secondBrainDocs.forEach { doc ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${doc.title} (${doc.sourceType.uppercase()})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = { viewModel.deleteSecondBrainDocument(doc.id) },
                                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                                ) {
                                    Text("Remove", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "ADD A MEMORY",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = newEntry,
                        onValueChange = { newEntry = it.take(500) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("e.g. My passport is in the top desk drawer") },
                        singleLine = false,
                        minLines = 2,
                        shape = RoundedCornerShape(12.dp),
                    )
                    Button(
                        enabled = newEntry.isNotBlank(),
                        onClick = { viewModel.addMemory(newEntry); newEntry = "" },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Save memory")
                    }
                }
            }

            if (entries.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, colors.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("No saved memories yet", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                        Text(
                            "Say \"remember that…\" in chat or add a note above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(
                    "SAVED ITEMS",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                entries.asReversed().forEach { entry ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(entry.text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(onClick = { editing = entry }) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                        AssistantGlyph(AssistantIcon.EDIT, Modifier.size(14.dp), colors.primary)
                                        Text("Edit", fontSize = 12.sp)
                                    }
                                }
                                TextButton(
                                    onClick = { deleting = entry },
                                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                        AssistantGlyph(AssistantIcon.DELETE, Modifier.size(14.dp), colors.error)
                                        Text("Delete", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = { confirmClear = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.error.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                ) {
                    Text("Clear all memory", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    editing?.let { entry ->
        var draft by remember(entry.index) { mutableStateOf(entry.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit memory") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(500) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    shape = RoundedCornerShape(12.dp),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = draft.isNotBlank(),
                    onClick = { viewModel.editMemory(entry.index, draft); editing = null },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }

    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this memory?") },
            text = { Text(entry.text) },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.deleteMemory(entry.index); deleting = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all saved memory?") },
            text = { Text("This permanently deletes every saved memory on this phone. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.clearMemory(); confirmClear = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) { Text("Clear all") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}
