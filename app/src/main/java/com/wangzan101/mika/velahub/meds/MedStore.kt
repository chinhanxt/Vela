package com.wangzan101.mika.velahub.meds

import android.content.Context
import com.wangzan101.mika.core.reflex.MedSlot
import org.json.JSONArray
import org.json.JSONObject

/** One medicine at one time of day, every day. */
data class MedPlan(val id: String, val name: String, val hour: Int, val minute: Int) {
    val slot get() = MedSlot(hour, minute)
}

/**
 * The medicine reminders, kept on the phone only. [pending] holds a dose that was asked about and not yet confirmed:
 * the plan id and the time the dose was due, so "tôi uống thuốc rồi" said between two reminders still counts.
 */
object MedStore {
    private const val PREFS = "vela_meds"
    private const val KEY_PLANS = "plans"
    private const val KEY_PENDING = "pending"
    private const val KEY_TELL_TAKEN = "tell_taken"

    fun plans(context: Context): List<MedPlan> = runCatching {
        val a = JSONArray(prefs(context).getString(KEY_PLANS, "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            MedPlan(o.getString("id"), o.getString("name"), o.getInt("h"), o.getInt("m"))
        }
    }.getOrDefault(emptyList()).sortedWith(compareBy({ it.hour }, { it.minute }))

    fun find(context: Context, id: String?): MedPlan? = plans(context).firstOrNull { it.id == id }

    /** Adds [name] at each of [slots]; the same medicine at the same time is kept once. */
    fun add(context: Context, name: String, slots: List<MedSlot>): List<MedPlan> {
        val old = plans(context)
        val added = slots.distinct()
            .filter { s -> old.none { it.name.equals(name, true) && it.hour == s.hour && it.minute == s.minute } }
            .map { MedPlan("m" + System.nanoTime().toString(36) + it.hour + it.minute, name, it.hour, it.minute) }
        save(context, old + added)
        return added
    }

    fun clear(context: Context) {
        save(context, emptyList())
        prefs(context).edit().remove(KEY_PENDING).apply()
    }

    private fun save(context: Context, list: List<MedPlan>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("h", it.hour).put("m", it.minute)) }
        prefs(context).edit().putString(KEY_PLANS, a.toString()).apply()
    }

    // ---- doses waiting for "uống rồi" ----
    fun setPending(context: Context, id: String, dueAt: Long) {
        val o = pendingJson(context).put(id, dueAt)
        prefs(context).edit().putString(KEY_PENDING, o.toString()).apply()
    }

    fun clearPending(context: Context, id: String) {
        val o = pendingJson(context).apply { remove(id) }
        prefs(context).edit().putString(KEY_PENDING, o.toString()).apply()
    }

    /** Doses asked about in the last few hours and not confirmed: plan to the time it was due. */
    fun pending(context: Context, now: Long = System.currentTimeMillis()): Map<MedPlan, Long> {
        val o = pendingJson(context)
        val plans = plans(context).associateBy { it.id }
        return o.keys().asSequence().mapNotNull { id ->
            val at = o.optLong(id)
            plans[id]?.takeIf { now - at in 0..PENDING_MS }?.let { it to at }
        }.toMap()
    }

    private fun pendingJson(context: Context) = runCatching { JSONObject(prefs(context).getString(KEY_PENDING, "{}")!!) }.getOrDefault(JSONObject())

    /** Tell family each time a dose is taken (the default), not only when one is missed. */
    fun tellsTaken(context: Context): Boolean = prefs(context).getBoolean(KEY_TELL_TAKEN, true)
    fun setTellsTaken(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_TELL_TAKEN, on).apply()

    /** Seconds until a dose is asked about again; shorter only in a debug test ([MedAlarms.test]). */
    fun againSeconds(context: Context): Int = prefs(context).getInt(KEY_AGAIN_S, com.wangzan101.mika.core.reflex.MedicineCare.ASK_AGAIN_MIN * 60)
    fun setAgainSeconds(context: Context, s: Int?) = prefs(context).edit().apply { if (s == null) remove(KEY_AGAIN_S) else putInt(KEY_AGAIN_S, s) }.apply()
    private const val KEY_AGAIN_S = "again_s"

    private const val PENDING_MS = 4 * 60 * 60_000L
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
