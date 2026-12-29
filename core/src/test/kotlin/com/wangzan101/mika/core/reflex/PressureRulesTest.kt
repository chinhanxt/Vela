package com.wangzan101.mika.core.reflex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PressureRulesTest {
    private fun a(s: Int, d: Int) = PressureRules.advice(Pressure(s, d, null, 0))

    @Test fun highNumbersAreTakenSeriouslyAndWrongOnesAreAskedAgain() {
        assertTrue(PressureRules.plausible(130, 80))
        for ((s, d) in listOf(80 to 130, 400 to 80, 130 to 20, 90 to 90)) assertFalse("$s/$d", PressureRules.plausible(s, d))
        assertTrue("115" in a(185, 121))
        assertTrue("115" in a(182, 90))
        assertTrue("bác sĩ" in a(145, 92))
        assertFalse("115" in a(145, 92))
        assertFalse("bác sĩ" in a(120, 78))
        assertTrue("thấp" in a(85, 55))
    }

    @Test fun theLastDaysAreToldInOneSentence() {
        val day = 86_400_000L
        val all = listOf(Pressure(150, 90, null, 0), Pressure(130, 80, 72, 9 * day), Pressure(140, 84, null, 10 * day))
        assertEquals("Lần gần nhất là 140 trên 84. Trung bình 2 lần đo trong 7 ngày qua là 135 trên 82.", PressureRules.recent(all, 10 * day + 1))
        assertEquals("Chưa ghi lần đo huyết áp nào.", PressureRules.recent(emptyList(), 0))
    }
}
