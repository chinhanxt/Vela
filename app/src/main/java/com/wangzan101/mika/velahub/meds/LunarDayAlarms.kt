package com.wangzan101.mika.velahub.meds

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.R
import com.wangzan101.mika.core.reflex.LunarDay
import com.wangzan101.mika.core.reflex.LunarDays
import com.wangzan101.mika.core.reflex.live.LiveSteps
import com.wangzan101.mika.ui.MainActivity
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Death anniversaries and birthdays by the moon, told the evening before and in the morning of the day. */
internal object LunarDayAlarms {
    private const val TAG = "VelaMeds"
    private const val PREFS = "vela_lunar"
    private val EVENING = LocalTime.of(19, 0)
    private val MORNING = LocalTime.of(7, 0)
    private const val SOON_DAYS = 3

    fun all(context: Context): List<LunarDay> = runCatching {
        val a = JSONArray(prefs(context).getString("all", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { LunarDay(it.getString("n"), it.getInt("d"), it.getInt("m")) }
    }.getOrDefault(emptyList())

    fun add(context: Context, day: LunarDay): String {
        save(context, all(context).filterNot { same(it.name, day.name) } + day)
        val next = LunarDays.next(day.day, day.month, LocalDate.now())
        return "Đã ghi ${day.name}, ngày ${day.day} tháng ${day.month} âm lịch hằng năm. Lần tới là ngày ${next.dayOfMonth} tháng ${next.monthValue} dương lịch. Vela nhắc tối hôm trước và sáng hôm đó."
    }

    /** Null when nothing is called that. */
    fun remove(context: Context, name: String): String? {
        val hit = all(context).filter { same(it.name, name) }.ifEmpty { return null }
        save(context, all(context) - hit.toSet())
        return "Đã bỏ nhắc ${hit.first().name}."
    }

    /** What comes within the next days, for "hôm nay có gì"; empty when nothing does. */
    fun soon(context: Context, today: LocalDate = LocalDate.now()): String = all(context)
        .map { it.name to ChronoUnit.DAYS.between(today, LunarDays.next(it.day, it.month, today)).toInt() }
        .filter { it.second <= SOON_DAYS }.sortedBy { it.second }.joinToString(" ") { LunarDays.line(it.first, it.second) }

    /** One alarm, for whatever comes first; after any change, when it rang, and at boot. */
    fun rearm(context: Context) {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val today = LocalDate.now()
        val at = all(context).flatMap { d ->
            // the day itself may be over for today: the one after it counts then
            listOf(LunarDays.next(d.day, d.month, today), LunarDays.next(d.day, d.month, today.plusDays(1)))
        }.flatMap { listOf(it.minusDays(1).atTime(EVENING), it.atTime(MORNING)) }.map { it.atZone(zone).toInstant().toEpochMilli() }.filter { it > now + 5_000 }.minOrNull()
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(context, 0, Intent(context, LunarDayReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (at == null) return alarms.cancel(pending)
        runCatching {
            if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }.onFailure { Log.w(TAG, "no alarm for a lunar day", it) }
        Log.i(TAG, "next lunar day alarm ${java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime()}")
    }

    private fun save(context: Context, l: List<LunarDay>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("n", it.name).put("d", it.day).put("m", it.month)) }
        prefs(context).edit().putString("all", a.toString()).apply()
        rearm(context)
    }

    private fun same(a: String, b: String) = LiveSteps.fold(a) == LiveSteps.fold(b)
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

class LunarDayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? MikaApp ?: return
        LunarDayAlarms.rearm(app)
        // in the morning the day itself, in the evening the one after
        val morning = LocalTime.now().hour < 12
        val today = LocalDate.now()
        val text = LunarDayAlarms.all(app).mapNotNull { d ->
            val left = ChronoUnit.DAYS.between(today, LunarDays.next(d.day, d.month, today)).toInt()
            if (left == (if (morning) 0 else 1)) LunarDays.line(d.name, left) else null
        }.joinToString(" ").ifEmpty { return }
        runCatching {
            val manager = app.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Giỗ, sinh nhật âm lịch", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            manager.notify(NOTE_ID, Notification.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle("Vela nhắc").setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build())
        }.onFailure { Log.w("VelaMeds", "no notification for a lunar day", it) }
        val done = goAsync()
        CoroutineScope(Dispatchers.Main).launch { try { app.reflex.tell("Bác ơi. $text") } finally { done.finish() } }
    }

    private companion object {
        const val CHANNEL = "vela_lunar"
        const val NOTE_ID = 7_431
    }
}
