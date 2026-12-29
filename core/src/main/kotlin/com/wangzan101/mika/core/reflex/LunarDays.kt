package com.wangzan101.mika.core.reflex

import com.wangzan101.mika.core.reflex.live.LiveSteps
import java.time.LocalDate

/** A day that comes back every year by the moon: a death anniversary, an old person's birthday. */
data class LunarDay(val name: String, val day: Int, val month: Int)

object LunarDays {
    /**
     * When [day]/[month] of the lunar calendar comes next, [from] itself included. A leap month does not count as the month
     * again, and the thirtieth of a month that has only 29 days is kept on its last day.
     */
    fun next(day: Int, month: Int, from: LocalDate): LocalDate {
        var d = from
        repeat(LONGEST_DAYS) {
            val l = lunar(d)
            if (l.month == month && !l.isLeapMonth && (l.day == day || day == 30 && l.day == 29 && lunar(d.plusDays(1)).day == 1)) return d
            d = d.plusDays(1)
        }
        error("no such lunar day: $day/$month")
    }

    private fun lunar(d: LocalDate) = VietnameseLunarAndMath.solarToLunar(d.year, d.monthValue, d.dayOfMonth)

    /** "12/12", "mùng 10 tháng 3", "23 tháng chạp" as day and month; null when it is no date. */
    fun read(text: String): Pair<Int, Int>? {
        val m = DATE.find(LiveSteps.fold(text.replace('/', ' ').replace('-', ' '))) ?: return null
        val day = m.groupValues[1].toInt()
        val month = when (val w = m.groupValues[2]) { "gieng" -> 1; "chap" -> 12; else -> w.toInt() }
        return (day to month).takeIf { day in 1..30 && month in 1..12 }
    }

    /** What the day is called, without the date and the asking around it. */
    fun name(said: String): String = said.trim().replace(ASKING, "").replace(WHEN, "").replace(MISHEARD, "giỗ").trim(' ', ',', '.').let { it.replaceFirstChar(Char::lowercase) }.ifEmpty { said.trim() }

    fun line(name: String, daysLeft: Int): String = when (daysLeft) {
        0 -> "Hôm nay là $name."
        1 -> "Ngày mai là $name."
        else -> "Còn $daysLeft ngày nữa là $name."
    }

    private val ASKING = Regex("^(?:mỗi năm |hằng năm )?(?:nhắc|nhớ)(?: (?:mẹ|bà|ông|bác|tôi|tui|con))? ", RegexOption.IGNORE_CASE)
    private val WHEN = Regex("[ ,]+(?:vào |là )*(?:(?:ngày|mùng|rằm|hôm)\\b.*|âm lịch.*|hằng năm.*|hàng năm.*|mỗi năm.*)$", RegexOption.IGNORE_CASE)
    private val MISHEARD = Regex("^dỗ\\b", RegexOption.IGNORE_CASE)
    private const val LONGEST_DAYS = 420
    private val DATE = Regex("(?:^| )(\\d{1,2})(?: thang)? (gieng|chap|\\d{1,2})(?: |$)")
}
