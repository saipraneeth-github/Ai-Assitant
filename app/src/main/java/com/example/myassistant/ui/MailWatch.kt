package com.example.myassistant.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.myassistant.service.NotificationAccessService
import com.example.myassistant.skills.NotificationSkill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Explicit session only. Leaving Chat, locking or backgrounding stops the subscription.
@Composable
internal fun MailWatch(stop: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf("Checking email alerts") }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) stop()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(lifecycle, context) {
        NotificationAccessService.mailChanges.collect {
            val count = withContext(Dispatchers.IO) {
                try {
                    if (NotificationSkill.isLocked(context) || !NotificationAccessService.isGranted(context)) null
                    else NotificationAccessService.activeMailCount(context)
                        ?.takeUnless { NotificationSkill.isLocked(context) }
                } catch (_: RuntimeException) { null }
            }
            status = count?.let { NotificationSkill.mailLabel(it) }
                ?: "Email alerts unavailable. Unlock and check Android notification access."
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(status, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        var reviewing by remember { mutableStateOf(false) }
        TextButton(onClick = { reviewing = true }) { Text("Review") }
        TextButton(onClick = stop) { Text("Stop") }
        if (reviewing) MailReviewDialog { reviewing = false }
    }
}
