package com.wangzan101.mika.velahub.orb

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.R
import com.wangzan101.mika.enterForeground
import com.wangzan101.mika.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lets Vela go on hearing while it works inside other apps: Android silences the microphone of an app that is not in front
 * unless a service like this was started while it still was. It is started while Vela's screen is open, so that leaving
 * it does not leave Vela deaf, and runs until Vela is turned off (the bubble, this notification's button, "tạm biệt"),
 * with a notification all the while.
 */
class VelaEar : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_OFF) {
            // the notification's "Tắt": the service is already in front, so it is only told to go
            (application as? MikaApp)?.talk?.off()
            stopSelf()
            return START_NOT_STICKY
        }
        open = enterForeground(NOTIFICATION_ID, type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, typeSince = Build.VERSION_CODES.R) { notification() }
        if (!open || !wanted) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        open = false
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.vela_ear_title), NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); setShowBadge(false) },
        )
        val back = PendingIntent.getActivity(
            this, NOTIFICATION_ID, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val off = PendingIntent.getService(
            this, NOTIFICATION_ID + 1, Intent(this, VelaEar::class.java).setAction(ACTION_OFF),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = getString(R.string.vela_ear_text)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.vela_ear_title)).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, getString(R.string.vela_ear_off), off).build())
            .setContentIntent(back).setOngoing(true).setOnlyAlertOnce(true).build()
    }

    companion object {
        private const val CHANNEL = "vela_ear"
        private const val NOTIFICATION_ID = 90_214
        private const val ACTION_OFF = "com.wangzan101.mika.vela.EAR_OFF"

        private val opened = MutableStateFlow(false)

        /** [open], to watch. */
        val openState: StateFlow<Boolean> = opened.asStateFlow()

        /** The microphone works behind other apps right now. */
        var open: Boolean
            get() = opened.value
            private set(value) { opened.value = value }
        @Volatile private var wanted = false

        /** Only works while Vela is in front. */
        fun hold(context: Context) {
            if (open || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
            wanted = true
            runCatching { context.startForegroundService(Intent(context, VelaEar::class.java)) }
        }

        fun letGo(context: Context) {
            wanted = false
            // one that is still starting stops itself: stopping it before it is in the foreground would crash the app
            if (open) context.stopService(Intent(context, VelaEar::class.java))
        }
    }
}
