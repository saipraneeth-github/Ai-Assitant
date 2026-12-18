package com.example.myassistant.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.example.myassistant.llm.ModelInfo
import com.example.myassistant.llm.ModelManager
import com.example.myassistant.llm.ModelManager.Integrity

@Composable
internal fun ModelIntegrityCheck(manager: ModelManager, info: ModelInfo, enabled: Boolean) {
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Integrity?>(null) }
    if (checking) {
        LaunchedEffect(manager, info) {
            try {
                result = manager.integrity(info)
            } catch (_: SecurityException) {
                result = Integrity.UNREADABLE
            } finally {
                checking = false
            }
        }
    }
    OutlinedButton(
        onClick = { result = null; checking = true },
        enabled = enabled && !checking,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (checking) "Checking SHA-256…" else "Verify model")
    }
    Text(
        when (result) {
            Integrity.MATCH -> "File matches the tested Gemma release. If loading fails, try CPU."
            Integrity.DIFFERENT -> "File differs from the tested release. Check the download or model version."
            Integrity.MISSING -> "No model file found. Refresh after copying the bundle."
            Integrity.UNREADABLE -> "Could not read the model. Check file access."
            Integrity.CHANGED -> "The file changed during verification. Retry after copying finishes."
            Integrity.NO_REFERENCE -> "No published checksum configured."
            null -> if (checking) "Reading the file locally. Stay on this screen." else "Compare the file with the tested release. No upload or model load."
        },
        style = MaterialTheme.typography.bodySmall,
    )
}
