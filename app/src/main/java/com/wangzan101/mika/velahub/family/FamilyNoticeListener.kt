package com.wangzan101.mika.velahub.family

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.velahub.callscam.VelaCallScamGuardian

/**
 * Sees every message notification, also the ones the accessibility service is not told about: a second message in the same
 * chat only updates the notification, and with "Không làm phiền" on nothing is announced at all. Feeds the family requests
 * and the scam check; each of them drops what the accessibility service already brought.
 */
class FamilyNoticeListener : NotificationListenerService() {
    override fun onListenerConnected() {
        current = this
        Log.i(TAG, "listener connected")
        // what is already in the shade can be answered and opened too; it is not read out again
        runCatching { activeNotifications?.forEach { NoticeHub.posted(it) } }
    }
    override fun onListenerDisconnected() { if (current === this) current = null }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn?.notification ?: return
        val pkg = sbn.packageName
        // a call that rings is an ongoing notification, unlike every message
        if (n.category == Notification.CATEGORY_CALL && pkg != packageName) (application as? MikaApp)?.let { a -> runCatching { com.wangzan101.mika.velahub.callscam.IncomingStranger.get(a).onCallNotice(pkg, n) } }
        if (sbn.isOngoing || pkg == packageName || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val app = application as? MikaApp ?: return
        runCatching {
            if (app.phone.smsLogin.isPrivate(pkg)) return
            NoticeHub.posted(sbn)
            FamilyInbox.get(app).onNotification(pkg, n)
            VelaCallScamGuardian.get(app).onNotificationEvent(pkg, n, emptyList())
        }.onFailure { Log.w(TAG, "notification not read: ${it.javaClass.simpleName}") }
    }

    companion object {
        private const val TAG = "VelaFamily"
        @Volatile private var current: FamilyNoticeListener? = null

        /** What is in the notification shade now ("đọc thông báo"); null when Vela may not read it. */
        fun active(): Array<StatusBarNotification>? = current?.let { l -> runCatching { l.activeNotifications }.getOrNull() }

        /** "Xoá hết thông báo"; false when Vela may not. */
        fun clear(): Boolean = current?.let { l -> runCatching { l.cancelAllNotifications() }.isSuccess } ?: false

        fun allowed(context: Context): Boolean =
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty().split(':')
                .any { ComponentName.unflattenFromString(it) == ComponentName(context, FamilyNoticeListener::class.java) }

        /** The system page where the person allows it (its own page from Android 11, else the list). */
        fun askFor(context: Context) {
            val me = ComponentName(context, FamilyNoticeListener::class.java)
            val direct = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me.flattenToString()) else null
            val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            for (i in listOfNotNull(direct, list)) if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }
}
