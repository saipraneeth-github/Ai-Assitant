package com.example.myassistant.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * Compose permission helper (T-003). Shows a one-line rationale dialog, then the system prompt.
 * Denial never crashes: [onResult] is called with `false` and the caller degrades gracefully.
 *
 * [permission] may be null (nothing to request); the UI drives it from permission events (T-013).
 */
class PermissionRequester internal constructor(
    private val permission: String?,
    private val rationale: String,
    private val onResult: (Boolean) -> Unit,
    private val launch: (String) -> Unit,
    private val awaitingResult: () -> Boolean = { false },
) {
    var showRationale by mutableStateOf(false)
        internal set

    /** Shows the rationale dialog (or no-op when there is no permission to request). */
    fun request() {
        if (permission != null && !awaitingResult()) showRationale = true
    }

    internal fun onAllow() {
        showRationale = false
        permission?.let { launch(it) }
    }

    internal fun onDismiss() {
        showRationale = false
        onResult(false)
    }

    @Composable
    fun RationaleDialog() {
        if (showRationale && permission != null) {
            AlertDialog(
                onDismissRequest = { onDismiss() },
                title = { Text("Permission needed") },
                text = { Text(rationale) },
                confirmButton = { TextButton(onClick = { onAllow() }) { Text("Allow") } },
                dismissButton = { TextButton(onClick = { onDismiss() }) { Text("Not now") } },
            )
        }
    }
}

@Composable
fun rememberPermissionRequester(
    permission: String?,
    rationale: String,
    onResult: (Boolean) -> Unit = {},
): PermissionRequester {
    val context = LocalContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    val currentPermission by rememberUpdatedState(permission)
    var inFlight by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val requested = inFlight
        inFlight = null
        if (requested != null && requested == currentPermission) currentOnResult(granted)
    }
    return remember(permission, rationale) {
        PermissionRequester(
            permission = permission,
            rationale = rationale,
            onResult = { currentOnResult(it) },
            awaitingResult = { inFlight == permission },
            launch = { p ->
                if (ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED) {
                    currentOnResult(true)
                } else if (inFlight == null) {
                    inFlight = p
                    launcher.launch(p)
                } else if (inFlight != p) {
                    currentOnResult(false)
                }
            },
        )
    }
}

/** One-line, in-context reason for each permission (plan.md §11). */
fun rationaleFor(permission: String?, appName: String): String = when (permission) {
    Manifest.permission.RECORD_AUDIO -> "$appName needs the microphone for voice input. If Android no longer asks, open App settings, then Permissions > Microphone. You can always type instead."
    Manifest.permission.READ_CONTACTS -> "$appName needs your contacts to find who to call or text."
    Manifest.permission.CALL_PHONE -> "$appName needs permission to place calls for you."
    Manifest.permission.BLUETOOTH_CONNECT -> "Allow $appName to use Bluetooth for headset input and replies."
    Manifest.permission.CAMERA -> "Allow $appName to use your camera for Lens."
    Manifest.permission.READ_CALENDAR -> "Allow $appName to read your calendar."
    Manifest.permission.WRITE_CALENDAR -> "Allow $appName to save the confirmed calendar event."
    Manifest.permission.POST_NOTIFICATIONS -> "$appName needs notifications to show reminders and the morning digest."
    else -> "$appName needs this permission to do that."
}
