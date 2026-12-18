package com.example.myassistant.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import com.example.myassistant.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal fun eligibleAlert(
    ownApp: Boolean, visibility: Int, flags: Int, category: String?, emailOnly: Boolean,
): Boolean = !ownApp && visibility != Notification.VISIBILITY_SECRET &&
    flags and Notification.FLAG_GROUP_SUMMARY == 0 && (!emailOnly || category == Notification.CATEGORY_EMAIL)

/**
 * The single opt-in notification listener for the whole app (T-082 hygiene). Granting Notification
 * Access once authorizes both media-session control ([MediaSkill] passes this component to
 * `MediaSessionManager.getActiveSessions`), on-demand notification reading, and live Google Maps
 * traffic/delay alerts when navigating.
 */
class NotificationAccessService : NotificationListenerService() {
    private var lastAlertKey: String? = null
    private var lastAlertText = ""
    private var lastAlertAtMs = 0L

    override fun onListenerConnected() {
        connected = this
        invalidateMail()
    }

    override fun onListenerDisconnected() {
        if (connected === this) {
            connected = null
            invalidateMail()
        }
        clearTrafficAlert()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        invalidateMail()
        val entry = sbn ?: return
        if (entry.packageName != MAPS_PACKAGE) return
        val status = entry.mapsTrafficText()
        if (status == null) {
            if (entry.key == lastAlertKey) clearTrafficAlert()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (entry.key == lastAlertKey && status == lastAlertText && now - lastAlertAtMs < ALERT_COOLDOWN_MS) return
        if (postTrafficAlert(status, entry.notification.contentIntent)) {
            lastAlertKey = entry.key
            lastAlertText = status
            lastAlertAtMs = now
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        invalidateMail()
        if (sbn != null && sbn.key == lastAlertKey) clearTrafficAlert()
    }

    override fun onDestroy() {
        onListenerDisconnected()
        super.onDestroy()
    }

    private fun clearTrafficAlert() {
        if (lastAlertKey == null) return
        lastAlertKey = null
        lastAlertText = ""
        lastAlertAtMs = 0L
        getSystemService(NotificationManager::class.java)?.cancel(TRAFFIC_NOTIFICATION_ID)
    }

    private fun postTrafficAlert(text: String, openMaps: PendingIntent?): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(
            NotificationChannel(TRAFFIC_CHANNEL_ID, "Maps traffic alerts", NotificationManager.IMPORTANCE_DEFAULT),
        )
        if (manager.getNotificationChannel(TRAFFIC_CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val alert = Notification.Builder(this, TRAFFIC_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Google Maps traffic")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openMaps)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setTimeoutAfter(ALERT_COOLDOWN_MS)
            .build()
        return try {
            manager.notify(TRAFFIC_NOTIFICATION_ID, alert)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        internal const val MAPS_PACKAGE = "com.google.android.apps.maps"
        private const val TRAFFIC_CHANNEL_ID = "maps_traffic"
        private const val TRAFFIC_NOTIFICATION_ID = 8912
        private const val ALERT_COOLDOWN_MS = 180_000L
        private val trafficAlertPattern = Regex(
            """\b(?:heavy traffic|traffic ahead|delay|delayed|slowdown|congestion|accident|min slower|standstill)\b""",
            RegexOption.IGNORE_CASE,
        )

        // Invalidate even when an update drops the email category. Never retain notification data.
        private val revision = MutableStateFlow(0)
        internal val mailChanges = revision.asStateFlow()
        private fun invalidateMail() {
            if (revision.subscriptionCount.value > 0) revision.value++
        }

        internal fun StatusBarNotification.readableBy(owner: String, emailOnly: Boolean = false) =
            eligibleAlert(packageName == owner, notification.visibility, notification.flags, notification.category, emailOnly)

        internal fun activeMailCount(context: Context): Int? = snapshot()?.count {
            it.readableBy(context.packageName, emailOnly = true)
        }

        @Volatile private var connected: NotificationAccessService? = null
        internal fun isGranted(context: Context): Boolean = context.getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(ComponentName(context, NotificationAccessService::class.java)) == true

        internal fun snapshot(): Array<StatusBarNotification>? = connected?.activeNotifications

        internal fun latestMapsTraffic(): String? = try {
            snapshot()?.asSequence()
                ?.filter { it.packageName == MAPS_PACKAGE }
                ?.sortedByDescending { it.postTime }
                ?.firstNotNullOfOrNull { it.mapsTrafficText() }
        } catch (_: SecurityException) {
            null
        }

        private fun StatusBarNotification.mapsTrafficText(): String? {
            val extras = notification.extras ?: return null
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
            val status = listOf(title, text).filter { it.isNotEmpty() }.distinct().joinToString(" · ")
            return status.takeIf { trafficAlertPattern.containsMatchIn(it) }
        }
    }
}
