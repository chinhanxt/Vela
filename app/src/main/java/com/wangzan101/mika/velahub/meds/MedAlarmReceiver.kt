package com.wangzan101.mika.velahub.meds

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.wangzan101.mika.R
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility

/**
 * A dose is due. The alarm wakes this receiver, not the screen itself: since Android 15 an alarm may not open an
 * activity. From here it may, through the accessibility service or the "show over other apps" permission. When the phone
 * still refuses, a full-screen notification takes its place, so a dose is never passed over in silence.
 */
class MedAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val plan = intent.getStringExtra(MedAlarms.EXTRA_PLAN) ?: return
        // tomorrow's alarm first: whatever happens to today's screen, the next dose is not lost
        MedAlarms.rearm(app)
        // the phone may be asleep: awake until the screen is up
        runCatching {
            app.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vela:medicine")?.acquire(WAKE_MS)
        }
        val screen = Intent(app, MedReminderActivity::class.java).setData(intent.data).putExtras(intent)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        MedReminderActivity.shown = null
        com.wangzan101.mika.voice.SecondEar.prewarmBoth(app)
        runCatching { (ScreenAccessibility.instance.value ?: app).startActivity(screen) }
            .onFailure { Log.w(TAG, "could not open the reminder", it) }
        val done = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({
            if (MedReminderActivity.shown != plan) {
                Log.w(TAG, "the reminder screen did not open: notification instead")
                runCatching { notify(app, plan, screen) }.onFailure { Log.w(TAG, "no notification either", it) }
            }
            done.finish()
        }, OPEN_MS)
    }

    private fun notify(app: Context, planId: String, screen: Intent) {
        val plan = MedStore.find(app, planId) ?: return
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Nhắc uống thuốc", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(app, planId.hashCode(), screen, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            NOTE_ID,
            Notification.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_notification).setCategory(Notification.CATEGORY_ALARM)
                .setContentTitle("Tới giờ uống ${plan.name}").setContentText("Bấm vào đây để báo đã uống")
                .setContentIntent(open).setFullScreenIntent(open, true).setAutoCancel(true).setOngoing(true).build(),
        )
    }

    companion object {
        private const val TAG = "VelaMeds"
        private const val CHANNEL = "vela_medicine"
        internal const val NOTE_ID = 71_204
        private const val WAKE_MS = 20_000L
        private const val OPEN_MS = 3_000L
    }
}
