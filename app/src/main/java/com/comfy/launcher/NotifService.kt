package com.comfy.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Đếm thông báo theo từng app để hiện chấm trên icon (như Nova). */
class NotifService : NotificationListenerService() {
    companion object {
        @Volatile var counts: Map<String, Int> = emptyMap()
        var onChange: (() -> Unit)? = null

        fun enabled(ctx: Context): Boolean {
            val s = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
            return s.contains(ctx.packageName)
        }
    }

    private fun update() {
        val m = HashMap<String, Int>()
        try {
            val list = activeNotifications
            if (list != null) for (n in list) {
                if (n.isClearable && !n.isOngoing) m[n.packageName] = (m[n.packageName] ?: 0) + 1
            }
        } catch (e: Exception) {}
        counts = m
        Handler(Looper.getMainLooper()).post { onChange?.invoke() }
    }

    override fun onListenerConnected() { update() }
    override fun onListenerDisconnected() {
        counts = emptyMap()
        Handler(Looper.getMainLooper()).post { onChange?.invoke() }
    }
    override fun onNotificationPosted(sbn: StatusBarNotification?) { update() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { update() }
}
