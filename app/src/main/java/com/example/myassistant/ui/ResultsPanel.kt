package com.example.myassistant.ui

import android.content.Context
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.myassistant.core.Source

/**
 * Renders a web answer (T-041): the summary, numbered key points, and tappable sources that open
 * in a Custom Tab (falling back to a regular browser if none is installed).
 */
@Composable
fun ResultsPanel(text: String, keyPoints: List<String>, sources: List<Source>) {
    val context = LocalContext.current
    Column {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        if (keyPoints.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            keyPoints.forEachIndexed { index, point ->
                Text("${index + 1}. $point", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (sources.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("Sources", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            sources.forEach { source ->
                TextButton(onClick = { openInCustomTab(context, source.url) }) {
                    Text(source.title.ifBlank { source.url })
                }
            }
        }
    }
}

private fun openInCustomTab(context: Context, url: String) {
    runCatching {
        CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
    }
}
