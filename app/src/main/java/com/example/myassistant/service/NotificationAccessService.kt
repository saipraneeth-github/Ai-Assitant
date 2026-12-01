package com.example.myassistant.service

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Active notifications are requested on demand and are never stored by the service. */
class NotificationAccessService : NotificationListenerService() {
    override fun onListenerConnected() {
        connected = this
    }

    override fun onListenerDisconnected() {
        if (connected === this) connected = null
    }

    override fun onDestroy() {
        if (connected === this) connected = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var connected: NotificationAccessService? = null

        internal fun isGranted(context: Context): Boolean = context.getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(ComponentName(context, NotificationAccessService::class.java)) == true

        internal fun snapshot(): Array<StatusBarNotification>? = connected?.activeNotifications
    }
}
