package com.wangzan101.mika.velahub.meds

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.wangzan101.mika.core.reflex.MedicineCare
import com.wangzan101.mika.ui.MainActivity
import java.util.Calendar

/**
 * The alarms behind the medicine reminders. Each wakes [MedAlarmReceiver], which opens
 * [MedReminderActivity] over the lock screen; as an alarm clock it comes at the exact minute, also in Doze. One daily alarm per plan,
 * plus one "ask again" alarm while a dose waits for an answer.
 */
object MedAlarms {
    const val EXTRA_PLAN = "plan"
    const val EXTRA_ROUND = "round"
    const val EXTRA_DUE = "due"
    private const val TAG = "VelaMeds"

    /** Every plan's next daily alarm; call after any change, at boot, and when the clock or time zone changes. */
    fun rearm(context: Context, now: Long = System.currentTimeMillis()) {
        MedStore.plans(context).forEach { plan ->
            val at = next(plan.hour, plan.minute, now)
            set(context, at, intent(context, plan.id, round = 0, due = at, kind = "daily"))
        }
    }

    /** Asks about the same dose again in [MedicineCare.ASK_AGAIN_MIN] minutes ([seconds] for a test). */
    fun askAgain(context: Context, planId: String, round: Int, due: Long, seconds: Int = MedStore.againSeconds(context)) {
        set(context, System.currentTimeMillis() + seconds * 1000L, intent(context, planId, round, due, kind = "again"))
    }

    /** Debug test: [planId]'s reminder in [seconds], as if it were due then. */
    fun test(context: Context, planId: String, seconds: Int) {
        val at = System.currentTimeMillis() + seconds * 1000L
        set(context, at, intent(context, planId, round = 0, due = at, kind = "again"))
    }

    fun cancelAgain(context: Context, planId: String) = cancel(context, intent(context, planId, 0, 0, kind = "again"))

    /** Before the plans are removed: their alarms go too. */
    fun cancelAll(context: Context) = MedStore.plans(context).forEach {
        cancel(context, intent(context, it.id, 0, 0, kind = "daily"))
        cancelAgain(context, it.id)
    }

    /** The next time [hour]:[minute] comes, at least a few seconds from [now]. */
    fun next(hour: Int, minute: Int, now: Long): Long = Calendar.getInstance().run {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= now + 5_000) add(Calendar.DAY_OF_YEAR, 1)
        timeInMillis
    }

    // one PendingIntent per plan and kind, told apart by its data
    private fun intent(context: Context, planId: String, round: Int, due: Long, kind: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            Intent(context, MedAlarmReceiver::class.java)
                .setData(Uri.parse("vela-med://$kind/$planId"))
                .putExtra(EXTRA_PLAN, planId).putExtra(EXTRA_ROUND, round).putExtra(EXTRA_DUE, due),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun set(context: Context, at: Long, pending: PendingIntent) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        runCatching {
            if (exact) {
                val show = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pending)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        }.onFailure { Log.w(TAG, "could not set an alarm", it) }
        Log.i(TAG, "alarm at ${java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale.ROOT).format(at)} (exact $exact)")
    }

    private fun cancel(context: Context, pending: PendingIntent) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pending)
        pending.cancel()
    }
}
