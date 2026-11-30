package com.example.myassistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.myassistant.core.AssistantMode

/**
 * Web-mode switcher (T-057): ONLINE / PRIVATE / OFFLINE as a chip row; the selected chip is the
 * active mode, so the current mode is always visible (ARCHITECTURE §9). Persisted via
 * SettingsStore.setMode — survives restarts. The full settings screen arrives in T-060.
 */
@Composable
fun ModeToggle(
    mode: AssistantMode,
    onModeChange: (AssistantMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistantMode.entries.forEach { candidate ->
            FilterChip(
                selected = candidate == mode,
                onClick = { onModeChange(candidate) },
                label = { Text(candidate.name.lowercase().replaceFirstChar { it.uppercase() }) },
            )
        }
    }
}
