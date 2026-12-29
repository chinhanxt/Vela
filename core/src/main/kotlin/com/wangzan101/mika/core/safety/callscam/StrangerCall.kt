package com.wangzan101.mika.core.safety.callscam

import com.wangzan101.mika.core.reflex.live.LiveSteps

enum class Caller { Known, Stranger, Unsure }

/** Who is ringing, as far as the phone's own contacts can tell. A child must never be called a stranger. */
object StrangerCall {
    /**
     * [title]: what the phone app shows for the caller; it shows the bare number only for somebody who is not saved.
     * [saved]: whether [number] is in the contacts, null when Vela may not look.
     */
    fun judge(title: String?, number: String?, saved: Boolean?): Caller {
        val shown = title?.trim().orEmpty()
        val digits = NUMBER.matches(shown.replace(MARKS, ""))
        return when {
            saved == true -> Caller.Known
            LiveSteps.fold(shown) in HIDDEN || digits -> Caller.Stranger
            saved == false && !number.isNullOrBlank() -> Caller.Stranger
            shown.isNotEmpty() -> Caller.Known
            else -> Caller.Unsure
        }
    }

    /** What Vela says while it rings; null when there is nothing to say. [label]: what the network calls the number. */
    fun line(c: Caller, label: String?): String? =
        if (c != Caller.Stranger) null else "Số này không có trong danh bạ${label?.let { ", nhà mạng ghi là $it" }.orEmpty()}. Bác cẩn thận nhé."

    private val MARKS = Regex("[\\s().\\-\\u200e\\u202a-\\u202e\\u2066-\\u2069]")
    private val NUMBER = Regex("\\+?\\d{3,15}")
    private val HIDDEN = setOf("khong xac dinh", "so an", "an so", "so rieng", "so rieng tu", "so la", "khong ro", "khong hien thi so", "private number", "private", "unknown", "unknown caller", "no caller id")
}
