package com.example.myassistant.service

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * The single opt-in notification listener for the whole app (T-082 hygiene). Granting Notification
 * Access once authorizes both media-session control ([MediaSkill] passes this component to
 * `MediaSessionManager.getActiveSessions`), on-demand notification reading, and live Google Maps
 * traffic/delay alerts when navigating.
 */
class NotificationAccessService : NotificationListenerService() {
    override fun onListenerConnected() {
        connected = this
    }

    override fun onListenerDisconnected() {
        if (connected === this) connected = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val entry = sbn ?: return
        if (entry.packageName != MAPS_PACKAGE) return
        val extras = entry.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val combined = listOf(title, text).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
        if (combined.isBlank()) return
        lastMapsStatus = combined
        lastMapsAtMs = SystemClock.elapsedRealtime()
        if (trafficAlertPattern.containsMatchIn(combined)) {
            val now = SystemClock.elapsedRealtime()
            if (combined != lastAlertEmitted || now - lastAlertAtMs > ALERT_COOLDOWN_MS) {
                lastAlertEmitted = combined
                lastAlertAtMs = now
                _trafficAlerts.tryEmit(combined)
            }
        }
    }

    override fun onDestroy() {
        if (connected === this) connected = null
        super.onDestroy()
    }

    companion object {
        private const val MAPS_PACKAGE = "com.google.android.apps.maps"
        private const val ALERT_COOLDOWN_MS = 180_000L
        private val trafficAlertPattern = Regex(
            """\b(?:heavy traffic|traffic ahead|delay|delayed|slowdown|congestion|accident|min slower|standstill)\b""",
            RegexOption.IGNORE_CASE,
        )

        @Volatile private var connected: NotificationAccessService? = null
        @Volatile private var lastMapsStatus: String = ""
        @Volatile private var lastMapsAtMs: Long = 0L
        @Volatile private var lastAlertEmitted: String = ""
        @Volatile private var lastAlertAtMs: Long = 0L

        private val _trafficAlerts = MutableSharedFlow<String>(extraBufferCapacity = 8)
        internal val trafficAlerts: SharedFlow<String> = _trafficAlerts.asSharedFlow()

        internal fun isGranted(context: Context): Boolean = context.getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(ComponentName(context, NotificationAccessService::class.java)) == true

        internal fun snapshot(): Array<StatusBarNotification>? = connected?.activeNotifications

        internal fun latestMapsTraffic(): String? {
            val live = snapshot()?.firstOrNull { it.packageName == MAPS_PACKAGE }?.let { entry ->
                val extras = entry.notification.extras ?: return@let null
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                    ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
                listOf(title, text).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
            }
            if (!live.isNullOrBlank()) return live
            val ageMs = SystemClock.elapsedRealtime() - lastMapsAtMs
            return lastMapsStatus.takeIf { it.isNotBlank() && ageMs in 0..600_000L }
        }
    }
}
