package com.example.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.data.AppStateRegistry
import com.example.data.CapturedNotification

/**
 * Optional NotificationListenerService allowing connected AI MCP clients to inspect
 * active device notifications (automatically filtered through PiiPrivacyEngine).
 */
class RemoteNotificationListenerService : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: RemoteNotificationListenerService? = null
            private set
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        AppStateRegistry.setNotificationListenerConnected(true)
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (instance === this) instance = null
        AppStateRegistry.setNotificationListenerConnected(false)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshActiveNotifications()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshActiveNotifications()
    }

    fun refreshActiveNotifications(): List<CapturedNotification> {
        val list = runCatching {
            activeNotifications.orEmpty()
                .filter { it.packageName != packageName }
                .map { sbn ->
                    val extras = sbn.notification.extras
                    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                    val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                        ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                    val appLabel = runCatching {
                        val appInfo = packageManager.getApplicationInfo(sbn.packageName, 0)
                        packageManager.getApplicationLabel(appInfo).toString()
                    }.getOrDefault(sbn.packageName)

                    CapturedNotification(
                        key = sbn.key,
                        packageName = sbn.packageName,
                        appName = appLabel,
                        title = title,
                        text = text,
                        postTime = sbn.postTime
                    )
                }
                .sortedByDescending { it.postTime }
        }.getOrDefault(emptyList())

        AppStateRegistry.setActiveNotifications(list)
        return list
    }

    fun dismissNotification(key: String): Boolean {
        return runCatching {
            cancelNotification(key)
            refreshActiveNotifications()
            true
        }.getOrDefault(false)
    }

    fun dismissAllNotifications(): Boolean {
        return runCatching {
            cancelAllNotifications()
            refreshActiveNotifications()
            true
        }.getOrDefault(false)
    }
}
