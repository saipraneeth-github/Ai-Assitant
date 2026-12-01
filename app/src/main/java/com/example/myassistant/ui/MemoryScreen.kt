package com.example.myassistant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.dp

/**
 * Local saved-memory manager (T-083): view, add, edit, individually delete, and a confirmed
 * "Clear all". Everything stays in app-private `files/memory.md`; nothing is synced or logged.
 * Entries are shown newest-first but edits/deletes use the stable file-order [MemoryEntry.index].
 */
@Composable
internal fun MemoryScreen(viewModel: AssistantViewModel, onClose: () -> Unit) {
    val entries by viewModel.memoryEntries.collectAsState()
    val message by viewModel.memoryMessage.collectAsState()
    var newEntry by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<MemoryEntry?>(null) }
    var deleting by remember { mutableStateOf<MemoryEntry?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refreshMemory() }
    BackHandler { onClose() }

    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(onClick = onClose) { Text("Back to assistant") }
            Text("Saved memory", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Facts you asked me to remember. Stored only on this phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            message?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = viewModel::dismissMemoryMessage) { Text("Dismiss") }
            }

            OutlinedTextField(
                value = newEntry,
                onValueChange = { newEntry = it.take(500) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Remember something new") },
                singleLine = false,
            )
            Button(
                enabled = newEntry.isNotBlank(),
                onClick = { viewModel.addMemory(newEntry); newEntry = "" },
            ) { Text("Save memory") }

            HorizontalDivider()

            if (entries.isEmpty()) {
                Text("No saved memories yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("${entries.size} saved", style = MaterialTheme.typography.labelLarge)
                entries.asReversed().forEach { entry ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(entry.text, style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { editing = entry }) { Text("Edit") }
                            TextButton(onClick = { deleting = entry }) { Text("Delete") }
                        }
                        HorizontalDivider()
                    }
                }
                OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Clear all memory")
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
                TextButton(onClick = { viewModel.deleteMemory(entry.index); deleting = null }) { Text("Delete") }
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
                TextButton(onClick = { viewModel.clearMemory(); confirmClear = false }) { Text("Clear all") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}
