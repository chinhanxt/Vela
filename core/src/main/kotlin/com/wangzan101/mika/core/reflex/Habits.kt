package com.wangzan101.mika.core.reflex

import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Something the person asked for, in their own words, and when. */
data class HabitMark(val said: String, val at: Long)

/** What somebody usually asks for at this time of the day. Only counted, on this phone. */
object Habits {
    fun usual(marks: List<HabitMark>, now: ZonedDateTime): String? {
        val minute = now.hour * 60 + now.minute
        return marks.map { it.said.trim() to Instant.ofEpochMilli(it.at).atZone(now.zone) }
            .filter { (_, t) -> !t.isAfter(now) && ChronoUnit.DAYS.between(t, now) < DAYS }
            .groupBy { it.first.lowercase() }.values
            .mapNotNull { all ->
                // already asked for a while ago: it need not be offered again today
                if (all.any { ChronoUnit.MINUTES.between(it.second, now) < JUST_DONE_MIN }) return@mapNotNull null
                val days = all.filter { (_, t) -> abs(t.hour * 60 + t.minute - minute).let { minOf(it, 1440 - it) } <= WINDOW_MIN }.map { it.second.toLocalDate() }.distinct().size
                if (days >= LEAST_DAYS) all.last().first to days else null
            }.maxByOrNull { it.second }?.first
    }

    private const val DAYS = 28
    private const val LEAST_DAYS = 3
    private const val WINDOW_MIN = 45
    private const val JUST_DONE_MIN = 180
}
