package com.example.myassistant.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.myassistant.service.NotificationAccessService
import com.example.myassistant.skills.MailPreview
import com.example.myassistant.skills.MailReview
import com.example.myassistant.skills.NotificationSkill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun MailReviewDialog(close: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var consent by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<MailPreview>?>(null) }
    var selected by remember { mutableStateOf<MailPreview?>(null) }
    var draft by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("Checking recent alerts…") }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) close() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(consent) {
        if (consent) {
            items = withContext(Dispatchers.IO) { MailReview.read(context) }
            message = if (items == null) "Unlock your phone and check notification access."
                else "No eligible email previews. Hidden or code-only alerts may be omitted."
        }
    }
    AlertDialog(
        onDismissRequest = close,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(if (selected == null) "Email review" else "Review draft") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val mail = selected
                when {
                    !consent -> Text("Read up to 20 recent active email previews once? Summaries and priority hints use local rules. Nothing is added to chat. Only an approved draft leaves this screen.")
                    mail != null -> {
                        Text(mail.title, style = MaterialTheme.typography.titleMedium)
                        Text(mail.summary)
                        OutlinedTextField(draft, { draft = it.take(1500) }, Modifier.fillMaxWidth(),
                            label = { Text("Suggested reply") }, minLines = 3)
                        Text("Approve to open a new email. Choose the recipient and send in your mail app.", style = MaterialTheme.typography.bodySmall)
                        if (message.startsWith("Could")) Text(message, color = MaterialTheme.colorScheme.error)
                    }
                    items.isNullOrEmpty() -> Text(message)
                    else -> {
                        Text("Priority hints · Check the original email before acting.", style = MaterialTheme.typography.bodySmall)
                        items.orEmpty().forEach { entry ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (entry.priority) Text("May need attention", color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelLarge)
                                    Text(entry.title, style = MaterialTheme.typography.titleMedium)
                                    Text(entry.summary)
                                    TextButton(onClick = { selected = entry; draft = entry.draft; message = "" }) { Text("Draft reply") }
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Close") } },
        confirmButton = {
            when {
                !consent -> Button(onClick = { consent = true }) { Text("Review once") }
                selected != null -> Button(enabled = draft.isNotBlank(), onClick = {
                    try {
                        if (NotificationSkill.isLocked(context) || !NotificationAccessService.isGranted(context)) close()
                        else {
                            context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:?body=" + Uri.encode(draft))))
                            close()
                        }
                    } catch (_: RuntimeException) { message = "Could not open a mail app. Check your email setup." }
                }) { Text("Approve draft") }
                else -> Unit
            }
        },
    )
}
