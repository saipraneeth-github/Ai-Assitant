package com.example.myassistant.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.web.PrivatePipeline
import kotlinx.coroutines.CancellationException

/** Android Share Sheet target for text/plain URLs or text (T-056). Summarizes locally and speaks. */
class ShareActivity : ComponentActivity() {
    private var sharedText by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as MyAssistantApp).container
        sharedText = intent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        setContent {
            MyAssistantTheme {
                ShareScreen(sharedText, container.privatePipeline) { finish() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
    }
}

@Composable
private fun ShareScreen(text: String, pipeline: PrivatePipeline, onClose: () -> Unit) {
    var response by remember(text) { mutableStateOf<AssistantResponse?>(null) }
    var error by remember(text) { mutableStateOf<String?>(null) }
    LaunchedEffect(text) {
        if (text.isBlank()) {
            error = "Nothing to summarize."
            return@LaunchedEffect
        }
        try {
            val url = extractCleanUrl(text)
            response = if (url != null) pipeline.summarizeUrl(url) else pipeline.summarizeText(text)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = "I couldn't summarize that share."
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("MyAssistant summary", style = MaterialTheme.typography.titleMedium)
        val currentError = error
        val currentResponse = response
        when {
            currentError != null -> Text(currentError)
            currentResponse == null -> CircularProgressIndicator()
            else -> {
                Text(currentResponse.display)
                currentResponse.keyPoints.forEach { Text("• $it") }
                currentResponse.sources.forEach { Text(it.url, style = MaterialTheme.typography.bodySmall) }
            }
        }
        Button(onClick = onClose) { Text("Close") }
    }
}

private fun extractCleanUrl(text: String): String? =
    Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
        .find(text)
        ?.value
        ?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'')
        ?.takeIf { it.length > 8 }
