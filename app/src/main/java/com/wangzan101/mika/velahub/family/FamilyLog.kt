package com.wangzan101.mika.velahub.family

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The few things a family wants to know about a parent's day, kept on the phone for two days: when the phone was last
 * used, and falls, alarms, scam warnings, photos looked at, requests from the family. Nothing else, no message text.
 */
object FamilyLog {
    private const val PREFS = "vela_family_log"
    private const val KEY_EVENTS = "events"
    private const val KEY_ACTIVE = "active"
    private const val KEEP_MS = 48 * 3600_000L
    private const val ACTIVE_EVERY_MS = 60_000L
    private const val MAX = 60

    @Volatile private var lastActiveWrite = 0L

    /** The person touched the phone (called often: written at most once a minute). */
    fun active(context: Context, now: Long = System.currentTimeMillis()) {
        if (now - lastActiveWrite < ACTIVE_EVERY_MS) return
        lastActiveWrite = now
        prefs(context).edit().putLong(KEY_ACTIVE, now).apply()
    }

    fun lastActive(context: Context): Long? = prefs(context).getLong(KEY_ACTIVE, 0L).takeIf { it > 0 }

    @Synchronized fun add(context: Context, kind: String, text: String, now: Long = System.currentTimeMillis()) {
        val kept = events(context, now) + FamilyEvent(now, kind, text.take(80))
        val a = JSONArray()
        kept.takeLast(MAX).forEach { a.put(JSONObject().put("at", it.atMs).put("kind", it.kind).put("text", it.text)) }
        prefs(context).edit().putString(KEY_EVENTS, a.toString()).apply()
    }

    /** Events of the last two days, oldest first. */
    fun events(context: Context, now: Long = System.currentTimeMillis()): List<FamilyEvent> {
        val raw = prefs(context).getString(KEY_EVENTS, null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.getJSONObject(it) }.map { FamilyEvent(it.optLong("at"), it.optString("kind"), it.optString("text")) }
                .filter { now - it.atMs < KEEP_MS }
        }.getOrDefault(emptyList())
    }

    /** Since midnight today. */
    fun today(context: Context, now: Long = System.currentTimeMillis()): List<FamilyEvent> {
        val midnight = java.util.Calendar.getInstance().apply {
            timeInMillis = now; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0)
        }.timeInMillis
        return events(context, now).filter { it.atMs >= midnight }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
