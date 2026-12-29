package com.wangzan101.mika.velahub

import android.content.Context
import com.wangzan101.mika.core.reflex.HabitMark
import com.wangzan101.mika.core.reflex.Habits
import com.wangzan101.mika.core.reflex.live.LiveSteps
import java.time.ZonedDateTime
import org.json.JSONArray
import org.json.JSONObject

/** What the person asks for again and again, in their own words: only harmless errands, no names and no messages. On this phone only. */
internal object HabitStore {
    private const val MOST = 300
    private const val LONGEST = 60
    private const val KEEP_MS = 28 * 86_400_000L
    /** A sentence with a message or a person in it is never kept. */
    private val SOMEBODY = Regex("\\b(?:nhan|gui|goi|noi|bao|tra loi|tin nhan|zalo cua)\\b")
    /** The commands whose sentence may be offered again: opening, listening, looking up. */
    private val KEPT = setOf("mo_ung_dung", "mo_video", "xem_thong_tin", "doc_truyen_bao", "xem_nhac_thuoc")

    fun note(context: Context, command: String, said: String, now: Long = System.currentTimeMillis()) {
        val words = said.trim().trimEnd('.', '!', '?')
        if (command !in KEPT || words.length !in 4..LONGEST || words.any(Char::isDigit) || SOMEBODY.containsMatchIn(LiveSteps.fold(words))) return
        val a = JSONArray()
        (all(context).filter { now - it.at < KEEP_MS } + HabitMark(words, now)).takeLast(MOST).forEach { a.put(JSONObject().put("s", it.said).put("at", it.at)) }
        prefs(context).edit().putString("all", a.toString()).apply()
    }

    fun usual(context: Context): String? = Habits.usual(all(context), ZonedDateTime.now())

    fun clear(context: Context) = prefs(context).edit().clear().apply()

    private fun all(context: Context): List<HabitMark> = runCatching {
        val a = JSONArray(prefs(context).getString("all", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { HabitMark(it.getString("s"), it.getLong("at")) }
    }.getOrDefault(emptyList())

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("vela_habits", Context.MODE_PRIVATE)
}
