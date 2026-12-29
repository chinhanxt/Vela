package com.wangzan101.mika.velahub.meds

import android.content.Context
import com.wangzan101.mika.core.reflex.Pressure
import com.wangzan101.mika.core.reflex.PressureRules
import com.wangzan101.mika.velahub.family.FamilyLog
import org.json.JSONArray
import org.json.JSONObject

/** The readings of the blood pressure meter of the last three months, on this phone only. */
internal object PressureStore {
    private const val PREFS = "vela_pressure"
    private const val KEEP_MS = 90 * 86_400_000L

    fun all(context: Context): List<Pressure> = runCatching {
        val a = JSONArray(prefs(context).getString("all", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { Pressure(it.getInt("s"), it.getInt("d"), it.optInt("p").takeIf { p -> p > 0 }, it.getLong("at")) }
    }.getOrDefault(emptyList())

    /** Writes it down and gives what to say about it. */
    fun add(context: Context, sys: Int, dia: Int, pulse: Int?, now: Long = System.currentTimeMillis()): String {
        val one = Pressure(sys, dia, pulse, now)
        val a = JSONArray()
        (all(context).filter { now - it.at < KEEP_MS } + one).forEach { a.put(JSONObject().put("s", it.sys).put("d", it.dia).put("p", it.pulse ?: 0).put("at", it.at)) }
        prefs(context).edit().putString("all", a.toString()).apply()
        FamilyLog.add(context, "bp", "$sys/$dia")
        return "Đã ghi $sys trên $dia${pulse?.let { ", mạch $it" }.orEmpty()}. ${PressureRules.advice(one)}" + if (sys >= 180 || dia >= 120) " Hỏi người dùng có muốn gọi cho con ngay không." else ""
    }

    fun recent(context: Context): String = PressureRules.recent(all(context), System.currentTimeMillis())

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
