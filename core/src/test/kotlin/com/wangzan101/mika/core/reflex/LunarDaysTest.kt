package com.wangzan101.mika.core.reflex

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LunarDaysTest {
    private fun next(d: Int, m: Int, from: String) = LunarDays.next(d, m, LocalDate.parse(from)).toString()

    @Test fun everyYearHasItsDayOnce() {
        assertEquals("2027-04-16", next(10, 3, "2026-12-29"))
        assertEquals("2027-01-19", next(12, 12, "2026-12-29"))
        // this twelfth month has only 29 days
        assertEquals("2027-02-05", next(30, 12, "2026-12-29"))
        // the fifth month comes twice in 2028: the second one is not another anniversary
        assertEquals("2028-06-07", next(15, 5, "2028-01-01"))
        assertEquals("2029-06-26", next(15, 5, "2028-06-20"))
        assertEquals("the day itself still counts", "2027-01-19", next(12, 12, "2027-01-19"))
    }

    @Test fun theDayIsReadAsPeopleSayIt() {
        assertEquals(12 to 12, LunarDays.read("12/12"))
        assertEquals(10 to 3, LunarDays.read("mùng 10 tháng 3"))
        assertEquals(15 to 1, LunarDays.read("15 tháng giêng"))
        assertEquals(23 to 12, LunarDays.read("23 tháng chạp"))
        assertNull(LunarDays.read("31/2"))
        assertNull(LunarDays.read("hôm nào đó"))
    }

    /** The server sends the whole sentence along; only the name is kept, and "dỗ" is how its ear writes "giỗ". */
    @Test fun onlyTheNameIsKept() {
        assertEquals("giỗ ông nội", LunarDays.name("Dỗ ông nội ngày 12 tháng Chạp âm lịch"))
        assertEquals("giỗ ông nội", LunarDays.name("nhắc giỗ ông nội"))
        assertEquals("sinh nhật bà", LunarDays.name("Sinh nhật bà mùng 5 tháng 3 hằng năm"))
        assertEquals("giỗ tổ", LunarDays.name("giỗ tổ"))
    }

    @Test fun itIsSaidBeforehand() {
        assertEquals("Hôm nay là giỗ ông nội.", LunarDays.line("giỗ ông nội", 0))
        assertEquals("Ngày mai là giỗ ông nội.", LunarDays.line("giỗ ông nội", 1))
        assertEquals("Còn 3 ngày nữa là giỗ ông nội.", LunarDays.line("giỗ ông nội", 3))
    }
}
