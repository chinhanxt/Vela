package com.wangzan101.mika.core.reflex

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HabitsTest {
    private val z = ZoneId.of("Asia/Ho_Chi_Minh")
    private fun at(d: Int, h: Int, m: Int) = ZonedDateTime.of(2026, 12, d, h, m, 0, 0, z)
    private fun marks(vararg days: Int) = days.map { HabitMark("mở cải lương", at(it, 19, 30).toInstant().toEpochMilli()) }

    @Test fun aHabitNeedsSeveralDays() {
        assertEquals("mở cải lương", Habits.usual(marks(20, 22, 25, 27), at(29, 19, 45)))
        assertNull(Habits.usual(marks(20, 22, 25, 27), at(29, 10, 0)))
        assertNull(Habits.usual(marks(20, 22), at(29, 19, 45)))
        assertNull("three times on one evening are no habit", Habits.usual(marks(27, 27, 27), at(29, 19, 45)))
        assertNull("done today already", Habits.usual(marks(20, 22, 25, 29), at(29, 19, 45)))
        assertNull("long ago", Habits.usual(listOf(1, 2, 3).map { HabitMark("mở cải lương", ZonedDateTime.of(2026, 11, it, 19, 30, 0, 0, z).toInstant().toEpochMilli()) }, at(29, 19, 45)))
    }

    @Test fun midnightIsNoBorder() {
        val late = listOf(20, 21, 22).map { HabitMark("đọc truyện", at(it, 23, 50).toInstant().toEpochMilli()) }
        assertEquals("đọc truyện", Habits.usual(late, at(25, 0, 10)))
    }
}
